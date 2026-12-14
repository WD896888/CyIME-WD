package com.kingzcheung.xime.sticker

import android.content.Context
import com.kingzcheung.xime.util.FileLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** 一张可上屏的图片表情。文件已经解包到应用私有目录，可直接交给 commitImage。 */
internal data class StickerItem(
    val id: String,
    val file: File,
    val text: String,
    val tags: List<String>,
    val aliases: List<String>,
    val caption: String,
    val ocr: String,
    val emotion: String,
    val intent: String,
    val series: String,
    val popularity: Float,
    /** 每个触发词 → 用户设定的排序等级（数字越大越靠前，未设=排最后）；命中该词时严格按它定序。 */
    val termRanks: Map<String, Int> = emptyMap(),
)

/**
 * 内置表情包仓库：首次使用时把 assets/stickers/core 解包到 filesDir，之后按 version.txt 判断是否更新。
 *
 * 内置包全部由 tools/sticker/generate_core_pack.py 现场绘制（CC0-1.0），不依赖网络。
 * 解析失败时返回空表，推荐条自动隐藏，不影响正常输入。
 */
internal class StickerPackRepository(context: Context) {
    private val appContext = context.applicationContext

    @Volatile
    private var cache: List<StickerItem>? = null
    /** 首次使用时可能有两个检索同时进来，只让一个解包，另一个等结果。 */
    private val installMutex = Mutex()

    suspend fun load(): List<StickerItem> = withContext(Dispatchers.IO) {
        cache ?: installMutex.withLock {
            cache ?: runCatching { installAndRead() }.getOrElse { error ->
                FileLogger.e(TAG, "Failed to load built-in sticker pack", error)
                emptyList()
            }.also { cache = it }
        }
    }

    private fun installAndRead(): List<StickerItem> {
        val root = File(appContext.filesDir, "sticker_packs/core")
        val assetVersion = readAsset("$ASSET_ROOT/version.txt").trim().ifEmpty { "1" }
        val installedVersion = runCatching { File(root, "version.txt").readText().trim() }.getOrDefault("")
        val indexFile = File(root, "index.json")
        if (installedVersion != assetVersion || !indexFile.exists()) {
            root.deleteRecursively()
            copyAsset(ASSET_ROOT, root)
            File(root, "version.txt").writeText(assetVersion)
        }
        return parse(indexFile.readText(), root)
    }

    private fun parse(json: String, root: File): List<StickerItem> =
        jsonParser.decodeFromString<StickerPackIndex>(json).stickers.mapNotNull { entry ->
            val file = File(root, entry.file)
            if (!file.isFile) return@mapNotNull null
            StickerItem(
                id = entry.id,
                file = file,
                text = entry.text,
                tags = entry.tags,
                aliases = entry.aliases,
                caption = entry.caption,
                ocr = entry.ocr,
                emotion = entry.emotion,
                intent = entry.intent,
                series = entry.series,
                popularity = entry.popularity,
            )
        }

    private fun readAsset(path: String): String = runCatching {
        appContext.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrDefault("")

    private fun copyAsset(assetPath: String, target: File) {
        val children = appContext.assets.list(assetPath).orEmpty()
        if (children.isNotEmpty()) {
            target.mkdirs()
            for (child in children) copyAsset("$assetPath/$child", File(target, child))
        } else {
            target.parentFile?.mkdirs()
            appContext.assets.open(assetPath).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    @Serializable
    private data class StickerPackIndex(
        val schema: Int = 1,
        val packId: String = "core",
        val name: String = "",
        val version: String = "",
        val license: String = "",
        val stickers: List<StickerPackEntry> = emptyList(),
    )

    @Serializable
    private data class StickerPackEntry(
        val id: String,
        val file: String,
        val width: Int = 0,
        val height: Int = 0,
        val text: String = "",
        val tags: List<String> = emptyList(),
        val aliases: List<String> = emptyList(),
        val caption: String = "",
        val ocr: String = "",
        val emotion: String = "",
        val intent: String = "",
        val series: String = "",
        val popularity: Float = 0.5f,
    )

    private companion object {
        const val TAG = "StickerPack"
        const val ASSET_ROOT = "stickers/core"
        val jsonParser = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }
}
