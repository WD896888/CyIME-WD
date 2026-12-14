package com.kingzcheung.xime.sticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.kingzcheung.xime.util.FileLogger
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 图片表情「可写库」：在只读的内置包之上叠加用户维护，产出检索与管理共用的有效表情集合。
 *
 * 为什么要单独一层：内置 [StickerPackRepository] 从 assets 解包到 `filesDir/sticker_packs/core`，
 * 版本变化时会 `deleteRecursively` 整体重解包，任何写进那个目录的用户数据都会被抹掉。所以本库的
 * 一切数据都放在另一个目录 `filesDir/sticker_library/`：
 *  - `catalog.json`：对内置表情的编辑（改触发词 / 停用）、用户自定义表情、手动排序；
 *  - `images/`：用户从相册添加的表情图片。
 * 这样内置包升级重解包也不影响用户维护；用户删过的内置表情是「隐藏」（可从管理页恢复），不是删文件。
 *
 * 触发词权重沿用 [StickerLexicalIndex]：`text` / `aliases` 主力（1.0），`tags` 次之（0.95）。
 * 用户编辑只改这三项里的 aliases / tags / text；emotion/intent/caption/ocr 保持内置值。
 *
 * 排序：`order` 里的 id 排前面、按列表顺序，其余按内置顺序补在后面。检索打分相同时，
 * [StickerLexicalIndex] 用稳定排序，因此这个顺序会作为同分表的次序体现到推荐条上。
 */
internal object StickerCatalog {

    /** 管理页展示与编辑用的一行；`file` 为 null 表示图片缺失（内置解包异常或被手动清掉）。 */
    data class Entry(
        val id: String,
        val isCustom: Boolean,
        val file: File?,
        val text: String,
        val tags: List<String>,
        val aliases: List<String>,
        val caption: String,
        val hidden: Boolean,
        /** 内置包的语义元数据，用于筛选分组；自定义表情为空串。 */
        val emotion: String = "",
        val series: String = "",
        /** 每个触发词 → 排序等级（数字越大越靠前）。管理页逐词维护，命中时严格按它定序。 */
        val termRanks: Map<String, Int> = emptyMap(),
    )

    @Serializable
    private data class Doc(
        val schema: Int = 1,
        var custom: List<Custom> = emptyList(),
        var edits: Map<String, Edit> = emptyMap(),
        var order: List<String> = emptyList(),
    )

    @Serializable
    private data class Custom(
        val id: String,
        val file: String,
        val text: String = "",
        val aliases: List<String> = emptyList(),
        val tags: List<String> = emptyList(),
        val caption: String = "",
        val termRanks: Map<String, Int> = emptyMap(),
    )

    @Serializable
    private data class Edit(
        val text: String? = null,
        val aliases: List<String>? = null,
        val tags: List<String>? = null,
        val hidden: Boolean = false,
        val termRanks: Map<String, Int> = emptyMap(),
    )

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }
    private val writeMutex = Mutex()

    /** 内置包解包缓存在进程内复用；首次用到时按 applicationContext 建一次。 */
    @Volatile
    private var baseRepo: StickerPackRepository? = null

    private fun repo(context: Context): StickerPackRepository =
        baseRepo ?: synchronized(this) {
            baseRepo ?: StickerPackRepository(context.applicationContext).also { baseRepo = it }
        }

    // ---- 检索入口：控制器与推荐条用这个 ----

    /** 合并内置 + 用户维护后的有效表情，按手动顺序排列；供 [StickerLexicalIndex.rank]。 */
    suspend fun load(context: Context): List<StickerItem> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val doc = read(app)
        val merged = LinkedHashMap<String, StickerItem>()
        for (item in repo(app).load()) {
            val edit = doc.edits[item.id]
            if (edit?.hidden == true) continue
            merged[item.id] = if (edit == null) item else item.copy(
                text = edit.text ?: item.text,
                aliases = edit.aliases ?: item.aliases,
                tags = edit.tags ?: item.tags,
                termRanks = edit.termRanks,
            )
        }
        val images = imagesDir(app)
        for (c in doc.custom) {
            if (doc.edits[c.id]?.hidden == true) continue
            val file = File(images, c.file)
            if (!file.isFile) continue
            merged[c.id] = StickerItem(
                id = c.id, file = file, text = c.text, tags = c.tags, aliases = c.aliases,
                caption = c.caption, ocr = c.text, emotion = "", intent = "", series = "user", popularity = 0.5f,
                termRanks = c.termRanks,
            )
        }
        order(doc, merged)
    }

    // ---- 管理入口：设置页用这个 ----

    /** 管理页列表：包含被隐藏的内置表情（带 `hidden` 标记），好让用户能再打开。 */
    suspend fun snapshot(context: Context): List<Entry> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val doc = read(app)
        val list = ArrayList<Entry>()
        for (item in repo(app).load()) {
            val edit = doc.edits[item.id]
            list += Entry(
                id = item.id, isCustom = false, file = item.file,
                text = edit?.text ?: item.text,
                tags = edit?.tags ?: item.tags,
                aliases = edit?.aliases ?: item.aliases,
                caption = item.caption,
                hidden = edit?.hidden == true,
                emotion = item.emotion,
                series = item.series,
                termRanks = edit?.termRanks ?: emptyMap(),
            )
        }
        val images = imagesDir(app)
        for (c in doc.custom) {
            val edit = doc.edits[c.id]
            list += Entry(
                id = c.id, isCustom = true, file = File(images, c.file).takeIf { it.isFile },
                text = edit?.text ?: c.text,
                tags = edit?.tags ?: c.tags,
                aliases = edit?.aliases ?: c.aliases,
                caption = c.caption,
                hidden = edit?.hidden == true,
                termRanks = c.termRanks,
            )
        }
        val byId = list.associateBy { it.id }
        order(doc, byId)
    }

    /**
     * 「情景匹配」：给一个你在聊天里打的词，按 [StickerLexicalIndex] 的打分返回当前会命中它的表情，
     * 强→弱排序。管理页据此呈现「这个情景下所有表情包」并就地维护。`minScore` 调低可放宽召回。
     */
    suspend fun scenarioMatches(
        context: Context, query: String, minScore: Float = 0.4f, limit: Int = 200,
    ): List<Entry> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        if (StickerTextNormalizer.normalize(query).isEmpty()) return@withContext emptyList()
        val ranked = StickerLexicalIndex().rank(load(app), query, emptySet(), limit, minScore)
        ranked.map { item ->
            Entry(item.id, item.series == "user", item.file, item.text, item.tags, item.aliases,
                item.caption, false, item.emotion, item.series)
        }
    }

    /** 改某张表情的触发词（text/aliases/tags）。内置表情写成 edit 覆盖层，自定义表情直接改条目。 */
    suspend fun setTerms(context: Context, id: String, text: String, aliases: List<String>, tags: List<String>) =
        mutate(context) { app, doc ->
            val cleanAliases = normalizeList(aliases)
            val cleanTags = normalizeList(tags)
            val customIndex = doc.custom.indexOfFirst { it.id == id }
            if (customIndex >= 0) {
                doc.custom = doc.custom.toMutableList().also {
                    it[customIndex] = it[customIndex].copy(text = text, aliases = cleanAliases, tags = cleanTags)
                }
                // 自定义表情就地改，不留多余 edit（除非它被隐藏过）。
                val prev = doc.edits[id]
                doc.edits = if (prev != null && prev.hidden) mapWith(id, Edit(text = null, aliases = null, tags = null, hidden = true), doc.edits)
                            else doc.edits - id
            } else {
                val base = repo(app).load().firstOrNull { it.id == id } ?: return@mutate doc
                val edited = Edit(
                    text = text.takeIf { it != base.text },
                    aliases = cleanAliases.takeIf { it != base.aliases },
                    tags = cleanTags.takeIf { it != base.tags },
                    hidden = doc.edits[id]?.hidden == true,
                    termRanks = doc.edits[id]?.termRanks ?: emptyMap(),
                )
                doc.edits = if (edited == Edit(hidden = doc.edits[id]?.hidden == true)) doc.edits - id
                            else mapWith(id, edited, doc.edits)
            }
            doc
        }

    /**
     * 保存某张表情每个触发词的排序等级（word → 数字，越大越靠前）。空 map = 全部清除自定义等级。
     * 与改词分开写：等级是纯排序覆盖层，内置/自定义都记各自处，不受包重解包影响。
     */
    suspend fun setTermRanks(context: Context, id: String, ranks: Map<String, Int>) = mutate(context) { app, doc ->
        val clean = ranks.filterKeys { it.isNotBlank() }
        val customIndex = doc.custom.indexOfFirst { it.id == id }
        if (customIndex >= 0) {
            doc.custom = doc.custom.toMutableList().also {
                it[customIndex] = it[customIndex].copy(termRanks = clean)
            }
        } else {
            val base = repo(app).load().firstOrNull { it.id == id }
            val current = doc.edits[id] ?: Edit()
            val updated = current.copy(termRanks = clean)
            val isNoop = base != null && current.text == null && current.aliases == null &&
                current.tags == null && !current.hidden && clean.isEmpty()
            doc.edits = if (isNoop) doc.edits - id else mapWith(id, updated, doc.edits)
        }
        doc
    }

    /** 隐藏（内置表情不能真删文件，隐藏即从检索/推荐里消失）或恢复。 */
    suspend fun setHidden(context: Context, id: String, hidden: Boolean) = mutate(context) { app, doc ->
        val customIndex = doc.custom.indexOfFirst { it.id == id }
        if (customIndex >= 0) {
            // 自定义表情：隐藏就记 edit.hidden；取消隐藏清掉 edit。
            doc.edits = if (hidden) mapWith(id, (doc.edits[id] ?: Edit()).copy(hidden = true), doc.edits)
                        else doc.edits - id
        } else {
            val base = repo(app).load().firstOrNull { it.id == id }
            val current = doc.edits[id] ?: Edit()
            val updated = current.copy(hidden = hidden)
            val isNoop = base != null && current.text == null && current.aliases == null && current.tags == null
            doc.edits = if (hidden || !isNoop) mapWith(id, updated, doc.edits) else doc.edits - id
        }
        doc
    }

    /** 重置为内置默认：丢掉覆盖层编辑（仅对内置表情有意义）。 */
    suspend fun reset(context: Context, id: String) = mutate(context) { _, doc ->
        doc.edits = doc.edits - id
        doc
    }

    /**
     * 删除一张表情。自定义表情删条目并删图片文件；内置表情没有可删的文件，等价于隐藏（可在管理页恢复）。
     * @return true 表示真正删除了文件；false 表示内置表情仅被隐藏。
     */
    suspend fun delete(context: Context, id: String): Boolean = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        var reallyDeleted = false
        writeMutex.withLock {
            val doc = read(app)
            val target = doc.custom.firstOrNull { it.id == id }
            if (target != null) {
                doc.custom = doc.custom.filterNot { it.id == id }
                doc.edits = doc.edits - id
                doc.order = doc.order.filterNot { it == id }
                runCatching { File(imagesDir(app), target.file).delete() }
                reallyDeleted = true
            } else {
                doc.edits = mapWith(id, (doc.edits[id] ?: Edit()).copy(hidden = true), doc.edits)
            }
            write(app, doc)
        }
        FileLogger.i(TAG, "delete id=$id custom=$reallyDeleted")
        reallyDeleted
    }

    /**
     * 把相册里的一张图加为自定义表情。图片按内容嗅探扩展名后存进 `images/`，再登记触发词。
     * @return 新表情的 id；读图失败返回 null。
     */
    suspend fun addCustom(
        context: Context, uri: Uri, text: String, aliases: List<String>, tags: List<String>,
    ): String? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val id = "user_" + System.currentTimeMillis().toString(16) + "_" + nextSalt.getAndIncrement()
        val name = storeImage(app, uri, id) ?: return@withContext null
        writeMutex.withLock {
            val doc = read(app)
            doc.custom = doc.custom + Custom(
                id = id, file = name, text = text.trim(),
                aliases = normalizeList(aliases), tags = normalizeList(tags), caption = "",
            )
            doc.order = doc.order + id
            write(app, doc)
        }
        FileLogger.i(TAG, "added custom sticker id=$id file=$name")
        id
    }

    /**
     * 从网络图片直链导入一张表情（技术测试）：下载 → 走与相册导入同一套 normalizeForStorage（缩到内置同档、按内容定扩展名）→ 入库。
     * 渠道无关：Giphy 的 media.giphy.com 直链、国内可达的随机表情接口返回的图片都能用（前提是该 URL 在设备网络上可访问）。
     * @return 新表情 id；取图失败返回 null。
     */
    suspend fun importFromUrl(
        context: Context, url: String, text: String, aliases: List<String>, tags: List<String>,
    ): String? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val bytes = fetchImageBytes(url)
        if (bytes == null || bytes.isEmpty()) return@withContext null
        val id = "net_" + System.currentTimeMillis().toString(16) + "_" + nextSalt.getAndIncrement()
        val norm = normalizeForStorage(bytes)
        val name = "$id." + norm.first
        val wrote = try {
            File(imagesDir(app), name).writeBytes(norm.second)
            true
        } catch (e: Exception) {
            FileLogger.w(TAG, "import write failed", e)
            false
        }
        if (!wrote) return@withContext null
        writeMutex.withLock {
            val doc = read(app)
            doc.custom = doc.custom + Custom(id, name, text.trim(), normalizeList(aliases), tags, "")
            doc.order = doc.order + id
            write(app, doc)
        }
        FileLogger.i(TAG, "imported from url id=$id url=$url")
        id
    }

    /** 下载一张网络图（≤12MB，跟随重定向）；失败返回 null。 */
    private fun fetchImageBytes(url: String): ByteArray? {
        var conn: java.net.HttpURLConnection? = null
        return try {
            conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            val code = conn.responseCode
            if (code < 200 || code > 299) {
                null
            } else {
                val baos = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                val input = conn.inputStream
                var n = input.read(buf)
                var total = 0
                while (n != -1 && total < MAX_FETCH_BYTES) {
                    baos.write(buf, 0, n)
                    total += n
                    n = input.read(buf)
                }
                input.close()
                baos.toByteArray()
            }
        } catch (e: Exception) {
            FileLogger.w(TAG, "fetch image failed: $url", e)
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** 编辑一张自定义表情（图片换不换都行，这里只改词；换图后续可扩展）。 */
    suspend fun updateCustom(
        context: Context, id: String, text: String, aliases: List<String>, tags: List<String>,
    ) = setTerms(context, id, text, aliases, tags)

    /** 整体写回手动顺序（管理页拖动/上下移动后调用）。 */
    suspend fun setOrder(context: Context, ids: List<String>) = mutate(context) { _, doc ->
        doc.order = ids
        doc
    }

    /** 把 [id] 往前(delta<0)/后(delta>0)挪一位，返回调整后的完整顺序，方便管理页就地刷新。 */
    suspend fun move(context: Context, id: String, delta: Int): List<String> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        writeMutex.withLock {
            val doc = read(app)
            val allIds = ArrayList<String>()
            for (item in repo(app).load()) allIds += item.id
            for (c in doc.custom) if (c.id !in allIds) allIds += c.id
            val current = order(doc, allIds.associateWith { it }).toMutableList()
            val from = current.indexOf(id)
            if (from >= 0) {
                val to = (from + delta).coerceIn(0, current.lastIndex)
                if (to != from) {
                    current.add(to, current.removeAt(from))
                    doc.order = current
                    write(app, doc)
                }
            }
            current
        }
    }

    // ---- 内部：文件读写与合并 ----

    private suspend fun mutate(context: Context, block: suspend (Context, Doc) -> Doc) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        writeMutex.withLock { write(app, block(app, read(app))) }
        Unit
    }

    private fun read(context: Context): Doc = runCatching {
        jsonParser.decodeFromString<Doc>(File(context.filesDir, "sticker_library/catalog.json").readText())
    }.getOrDefault(Doc())

    private fun write(context: Context, doc: Doc) {
        runCatching {
            val dir = File(context.filesDir, "sticker_library")
            dir.mkdirs()
            File(dir, "catalog.json").writeText(jsonParser.encodeToString(doc))
        }.onFailure { FileLogger.e(TAG, "failed to persist sticker catalog", it) }
    }

    private fun imagesDir(context: Context): File =
        File(File(context.filesDir, "sticker_library"), "images").apply { mkdirs() }

    /** 按 doc.order 排出 [items] 的顺序：order 里的先到，其余按原顺序补后。 */
    private fun <T> order(doc: Doc, items: Map<String, T>): List<T> {
        if (doc.order.isEmpty()) return items.values.toList()
        val out = ArrayList<T>(items.size)
        val seen = HashSet<String>(items.size)
        for (id in doc.order) {
            val v = items[id]
            if (v != null && seen.add(id)) out += v
        }
        for ((id, v) in items) if (seen.add(id)) out += v
        return out
    }

    /** 把相册 uri 落进 images/，存前先缩到内置包同档（见 [normalizeForStorage]）。 */
    private fun storeImage(context: Context, uri: Uri, id: String): String? {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        val (ext, out) = normalizeForStorage(bytes)
        val name = "$id.$ext"
        return runCatching {
            File(imagesDir(context), name).writeBytes(out)
            name
        }.getOrNull()
    }

    /**
     * 存前把上传图缩到内置包同档（长边 [MAX_SIDE]）再编码：既让发送时显示正常大小，又避免整张原图入库。
     * 有透明通道存 PNG，纯照片存 JPEG；GIF 原样保留（重编码会丢动画，且动图本就较小）。解码失败按原图存。
     */
    private fun normalizeForStorage(bytes: ByteArray): Pair<String, ByteArray> {
        if (isGif(bytes)) return "gif" to bytes
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching sniffExtension(bytes) to bytes
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE)
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: return@runCatching sniffExtension(bytes) to bytes
            val final = if (decoded.width > MAX_SIDE || decoded.height > MAX_SIDE) {
                val ratio = MAX_SIDE.toFloat() / maxOf(decoded.width, decoded.height)
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true,
                )
            } else decoded
            val alpha = final.hasAlpha()
            val out = ByteArrayOutputStream()
            val ok = final.compress(
                if (alpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,
                if (alpha) 100 else 90, out,
            )
            if (final !== decoded) final.recycle()
            decoded.recycle()
            if (ok && out.size() > 0) (if (alpha) "png" else "jpg") to out.toByteArray()
            else sniffExtension(bytes) to bytes
        }.getOrElse { FileLogger.w(TAG, "resize failed, storing original", it); sniffExtension(bytes) to bytes }
    }

    /** 2 的幂降采样：让解出来的宽高都落在 [target, 2*target) 之间，避免整幅大图进内存。 */
    private fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        var vw = width
        var vh = height
        while (vw / 2 >= target && vh / 2 >= target) { vw /= 2; vh /= 2; sample *= 2 }
        return sample
    }

    private fun isGif(bytes: ByteArray): Boolean =
        bytes.size >= 3 && bytes[0].u8() == 'G'.code && bytes[1].u8() == 'I'.code && bytes[2].u8() == 'F'.code

    /** 按文件头嗅探真实扩展名（PNG/JPEG/GIF/WebP 都如实存，供发送时透传或按类型处理）。 */
    private fun sniffExtension(bytes: ByteArray): String = when {
        bytes.size >= 4 && bytes[0].u8() == 0x89 && bytes[1].u8() == 0x50 -> "png"
        bytes.size >= 3 && bytes[0].u8() == 0xFF && bytes[1].u8() == 0xD8 -> "jpg"
        bytes.size >= 3 && bytes[0].u8() == 'G'.code && bytes[1].u8() == 'I'.code && bytes[2].u8() == 'F'.code -> "gif"
        bytes.size >= 12 && bytes[0].u8() == 'R'.code && bytes[1].u8() == 'I'.code &&
            bytes[2].u8() == 'F'.code && bytes[3].u8() == 'F'.code &&
            bytes[8].u8() == 'W'.code && bytes[9].u8() == 'E'.code &&
            bytes[10].u8() == 'B'.code && bytes[11].u8() == 'P'.code -> "webp"
        else -> "png"
    }

    private fun Byte.u8(): Int = this.toInt() and 0xFF

    private fun normalizeList(values: List<String>): List<String> =
        values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun mapWith(id: String, edit: Edit, map: Map<String, Edit>): Map<String, Edit> =
        LinkedHashMap<String, Edit>(map).apply { put(id, edit) }

    private val nextSalt = java.util.concurrent.atomic.AtomicInteger(0)

    /** 自定义表情存库时的长边上限，与内置包 512×512 同档，发送时显示才正常。 */
    private const val MAX_SIDE = 512

    /** 网络导入单张图体积上限（字节），防超大图打爆内存。 */
    private const val MAX_FETCH_BYTES = 12 * 1024 * 1024

    private const val TAG = "StickerCatalog"
}
