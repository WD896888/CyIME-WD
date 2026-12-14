package com.kingzcheung.xime.sticker

import android.content.Context
import android.util.Log
import com.kingzcheung.xime.util.FileLogger
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 网络表情来源（技术测试）。取用顺序：自建接口 → apihz 三接口（资源库/百度/搜狗）→ 斗图兜底。
 *
 * apihz 注册账号只有 10 次/分钟限额，所以这里加了：关键词结果缓存 + 全局最小请求间隔节流 +
 * 命中限流(400)时不重试其它接口，避免连打带搜把额度瞬间耗尽导致“无结果”。
 */
internal object StickerNet {
    private const val TAG = "StickerNet"
    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
    private const val MAX_FETCH_BYTES = 12 * 1024 * 1024
    private const val APIHZ_PUBLIC_ID = "88888888"
    private const val APIHZ_PUBLIC_KEY = "88888888"

    private const val CACHE_TTL_MS = 6 * 60 * 1000L
    private const val EMPTY_TTL_MS = 15_000L  // 空/限流结果只短缓存，避免一次 400 让某词长时间“无结果”
    private const val MIN_INTERVAL_MS = 1500L  // 全局网络最小间隔，配合 10 次/分钟限额。

    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

    data class NetSticker(val url: String, val title: String, val source: String = "")

    /**
     * 网络表情源注册表。新增一个源只需在这里加一行，管理页会自动出现它的开关、结果也会标上来源。
     * 当前按用户要求只保留“百度版”一家（apihz 的 apihzbqbbaidu 通道）。
     * - [apihzPath]: apihz 接口文件名（*.php）；[needsType]: 是否需要 type=2 参数；[maxLimit]: 单次上限。
     */
    data class SourceSpec(val id: String, val label: String, val apihzPath: String, val needsType: Boolean, val maxLimit: Int)

    val KNOWN_SOURCES = listOf(
        SourceSpec("baidu", "百度版（img.baidu.com）", "apihzbqbbaidu", needsType = false, maxLimit = 100),
    )

    fun knownSourceIds(): List<String> = KNOWN_SOURCES.map { it.id }

    private val cache = object : LinkedHashMap<String, Pair<Long, List<NetSticker>>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<NetSticker>>>?) = size > 80
    }
    @Volatile private var lastCallAt = 0L

    /** 关键词 → 网络表情。缓存命中直接返回；未命中且未到最小间隔则跳过（不新发请求）。全程 IO 线程、整体兜底。 */
    suspend fun search(
        baseUrl: String, keyword: String, limit: Int = 150, apihzId: String = "", apihzKey: String = "",
        page: Int = 1, sources: List<String> = knownSourceIds(),
    ): List<NetSticker> = withContext(Dispatchers.IO) {
        val q = keyword.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val cacheKey = "$q|$baseUrl|$apihzId|$page|${sources.joinToString(",")}"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.let { (t, items) ->
            val ttl = if (items.isEmpty()) EMPTY_TTL_MS else CACHE_TTL_MS
            if (now - t < ttl) { Log.d(TAG, "cache hit: $q -> ${items.size}"); return@withContext items }
        }
        if (now - lastCallAt < MIN_INTERVAL_MS && cache.containsKey(cacheKey)) {
            return@withContext cache[cacheKey]!!.second
        }
        lastCallAt = now
        val items = try { doSearch(baseUrl, q, limit, apihzId, apihzKey, page, sources) } catch (e: Exception) {
            Log.w(TAG, "search failed: $q", e); emptyList()
        }
        cache[cacheKey] = now to items
        Log.i(TAG, "search '$q' #$page -> ${items.size}")
        items
    }

    private fun doSearch(baseUrl: String, q: String, limit: Int, apihzId: String, apihzKey: String, page: Int, sources: List<String>): List<NetSticker> {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isNotEmpty()) {
            val body = httpGet("$base/api/stickers?q=" + enc(q) + "&limit=$limit&page=$page", "application/json")
            if (body != null) {
                val items = parseEndpointJson(body)
                if (items.isNotEmpty()) return items
            }
        }
        val id = apihzId.ifBlank { APIHZ_PUBLIC_ID }
        val key = apihzKey.ifBlank { APIHZ_PUBLIC_KEY }
        // 只查用户开着的源（默认=注册表全部），结果按来源标记并去重；框架通用，以后加新源即可复用。
        val merged = LinkedHashMap<String, NetSticker>()
        for (spec in KNOWN_SOURCES) {
            if (spec.id !in sources) continue
            when (val r = apihz(spec, id, key, q, limit, page)) {
                is ApihzResult.Ok -> r.items.forEach { merged.putIfAbsent(it.url, it) }
                ApihzResult.RateLimited -> { Log.w(TAG, "apihz rate limited"); break }
                is ApihzResult.Err -> Log.w(TAG, "apihz ${spec.id} err: ${r.msg}")
                ApihzResult.Empty -> Unit
            }
        }
        return merged.values.toList()
    }

    private sealed class ApihzResult {
        class Ok(val items: List<NetSticker>) : ApihzResult()
        object Empty : ApihzResult()
        object RateLimited : ApihzResult()
        class Err(val msg: String) : ApihzResult()
    }

    /** 调一个 apihz 表情包接口，参数按 [SourceSpec] 适配（type/limit 各家不同）。返回 {code,res:[url…]}。 */
    private fun apihz(spec: SourceSpec, id: String, key: String, q: String, limit: Int, page: Int): ApihzResult {
        val sb = StringBuilder("https://cn.apihz.cn/api/img/${spec.apihzPath}.php?id=")
            .append(enc(id)).append("&key=").append(enc(key))
        if (spec.needsType) sb.append("&type=2")
        sb.append("&words=").append(enc(q))
        sb.append("&limit=").append(limit.coerceIn(1, spec.maxLimit))
        sb.append("&page=").append(page.coerceAtLeast(1))
        val body = httpGet(sb.toString(), "application/json") ?: return ApihzResult.Err("no body")
        return try {
            val root = jsonParser.parseToJsonElement(body).jsonObject
            val code = root["code"]?.jsonPrimitive?.contentOrNull
            if (code == "200") {
                val res = root["res"]?.jsonArray ?: return ApihzResult.Empty
                val items = res.mapNotNull { el ->
                    val u = el.jsonPrimitive.contentOrNull
                    if (u.isNullOrBlank()) null else NetSticker(u, "", spec.id)
                }
                if (items.isEmpty()) ApihzResult.Empty else ApihzResult.Ok(items)
            } else {
                val msg = root["msg"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (msg.contains("频次") || msg.contains("分钟") || code == "429") ApihzResult.RateLimited
                else ApihzResult.Err("code=$code msg=$msg")
            }
        } catch (e: Exception) {
            FileLogger.w(TAG, "parse apihz ${spec.id} failed", e)
            ApihzResult.Err(e.message ?: "parse")
        }
    }

    /** 下载一张网络图到缓存目录，返回本地文件；失败 null。发送时用它把 URL 变成本地文件再走 commitContent。 */
    fun downloadToCache(context: Context, url: String): File? {
        val bytes = httpGetBytes(url) ?: return null
        if (bytes.isEmpty()) return null
        return try {
            val dir = File(context.cacheDir, "emoji_cache")
            dir.mkdirs()
            val ext = guessExt(url, bytes)
            val out = File(dir, "net_" + url.hashCode().toString(16) + "." + ext)
            out.writeBytes(bytes)
            out
        } catch (e: Exception) {
            FileLogger.w(TAG, "downloadToCache failed: $url", e)
            null
        }
    }

    fun isRemote(path: String): Boolean =
        path.startsWith("http://", true) || path.startsWith("https://", true)

    private fun parseEndpointJson(text: String): List<NetSticker> {
        return try {
            val items = jsonParser.parseToJsonElement(text).jsonObject["items"]?.jsonArray ?: return emptyList()
            items.mapNotNull { el ->
                val o = el.jsonObject
                val u = o["url"]?.jsonPrimitive?.contentOrNull
                if (u.isNullOrBlank()) null else NetSticker(u, o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), "自建")
            }
        } catch (e: Exception) {
            FileLogger.w(TAG, "parse endpoint json failed", e)
            emptyList()
        }
    }

    private fun guessExt(url: String, bytes: ByteArray): String {
        val u = url.lowercase()
        if (u.contains(".gif") || bytes.size > 3 && bytes[0] == 'G'.code.toByte()) return "gif"
        if (u.contains(".webp") || bytes.size > 12 && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte()) return "webp"
        if (u.contains(".png") || bytes.size > 1 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) return "png"
        return "jpg"
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String, accept: String): String? {
        val bytes = httpGetBytes(url, accept) ?: return null
        return try { String(bytes, Charsets.UTF_8) } catch (e: Exception) { null }
    }

    private fun httpGetBytes(url: String, accept: String = "*/*"): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 12000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", accept)
            val code = conn.responseCode
            if (code < 200 || code > 299) return null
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
        } catch (e: Exception) {
            FileLogger.w(TAG, "http GET failed: $url", e)
            null
        } finally {
            conn?.disconnect()
        }
    }
}
