package com.kingzcheung.xime.sticker

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.kingzcheung.xime.settings.SettingsPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 推荐条只依赖这几个字段。`remote=true` 时 `path` 是图片直链（Coil 直接加载，点击发送时再下载落地）。 */
internal data class StickerSuggestionUi(
    val id: String,
    val text: String,
    val caption: String,
    val path: String,
    val remote: Boolean = false,
)

internal interface StickerSuggestionSource {
    /** 未展开时横条上的推荐：只有本地命中，随输入框文本实时出现/消失。 */
    val suggestions: StateFlow<List<StickerSuggestionUi>>
    /** 是否处于整屏展开态。展开后冻结输入框文本、只读当前查询，网络搜索在此时才跑。 */
    val expanded: StateFlow<Boolean>
    /** 展开后联网搜到的表情（未展开时恒为空）。 */
    val networkSuggestions: StateFlow<List<StickerSuggestionUi>>
    /** 当前用于展开搜索的关键词（= 输入框文本 / 首选候选）。 */
    val currentQuery: StateFlow<String>
    /** 展开并开始网络搜索；收起见 [collapse]。 */
    fun expand()
    fun collapse()
    fun dismiss()
    fun block(id: String)
}

/**
 * 打字 / 上屏后的图片表情推荐。
 *
 * 输入变化只做一次短 debounce，命中后显示；没有命中时短暂保留再收起，避免每敲一个键键盘就
 * 抖一下。上屏后只有“整词精确命中”才推荐，减少打扰。无痕、密码框、设置里关掉时完全不触发。
 */
internal class StickerSuggestionController(
    context: Context,
    private val scope: CoroutineScope,
    private val eligible: () -> Boolean,
) : StickerSuggestionSource {
    private val appContext = context.applicationContext
    // 有效表情 = 内置包 + 用户在设置里维护的覆盖层（改词/停用/自定义/排序），见 [StickerCatalog]。
    private val index = StickerLexicalIndex()
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    /** id -> 解禁时间；「不感兴趣」只压 7 天，不是永久拉黑。 */
    private val blocked: MutableMap<String, Long> = loadBlocked()
    /** 当前展示中的网络表情 id -> 图片直链，用于长按「保存到本地」。 */
    private val netUrls = HashMap<String, String>()

    private val _suggestions = MutableStateFlow<List<StickerSuggestionUi>>(emptyList())
    override val suggestions: StateFlow<List<StickerSuggestionUi>> = _suggestions.asStateFlow()

    private val _expanded = MutableStateFlow(false)
    override val expanded: StateFlow<Boolean> = _expanded.asStateFlow()
    private val _network = MutableStateFlow<List<StickerSuggestionUi>>(emptyList())
    override val networkSuggestions: StateFlow<List<StickerSuggestionUi>> = _network.asStateFlow()
    private val _currentQuery = MutableStateFlow("")
    override val currentQuery: StateFlow<String> = _currentQuery.asStateFlow()

    private var netJob: Job? = null

    private var searchJob: Job? = null
    private var hideJob: Job? = null
    private var mode = Mode.NONE
    private var activeQuery = ""
    private var lastRequestedQuery = ""
    private var dismissedQuery: String? = null

    fun resetSession() {
        scope.launch {
            searchJob?.cancel()
            hideJob?.cancel()
            netJob?.cancel()
            _expanded.value = false
            _network.value = emptyList()
            _currentQuery.value = ""
            mode = Mode.NONE
            activeQuery = ""
            lastRequestedQuery = ""
            dismissedQuery = null
            netUrls.clear()
            _suggestions.value = emptyList()
        }
    }

    fun onComposition(candidate: String, composing: Boolean) {
        scope.launch { handleComposition(candidate, composing) }
    }

    fun onCommitted(text: String) {
        scope.launch { handleCommitted(text) }
    }

    override fun dismiss() {
        scope.launch {
            if (_expanded.value) { _expanded.value = false; netJob?.cancel(); _network.value = emptyList(); return@launch }
            val q = activeQuery.ifBlank { lastRequestedQuery }
            if (q.isNotEmpty()) dismissedQuery = q
            lastRequestedQuery = q
            hideNow(cancelSearch = true)
        }
    }

    override fun block(id: String) {
        val url = netUrls[id]
        if (url != null) {
            // 长按网络表情 = 保存到本地表情库（复用同一入库/缩放管线），下次离线也能用。
            scope.launch {
                val seed = listOf(_currentQuery.value).filter { it.isNotBlank() }
                val saved = StickerCatalog.importFromUrl(appContext, url, "", seed, emptyList())
                _network.value = _network.value.filterNot { it.id == id }
                _suggestions.value = _suggestions.value.filterNot { it.id == id }
                netUrls.remove(id)
                Toast.makeText(appContext, if (saved != null) "已保存到本地表情库" else "保存失败：图片下载不下来",
                    Toast.LENGTH_SHORT).show()
            }
            return
        }
        scope.launch {
            blocked[id] = System.currentTimeMillis() + BLOCK_TTL_MS
            prefs.edit().putStringSet(KEY_BLOCKED, serializeBlocked()).apply()
            _suggestions.value = _suggestions.value.filterNot { it.id == id }
            _network.value = _network.value.filterNot { it.id == id }
            Toast.makeText(appContext, "7 天内减少这类表情包推荐", Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadBlocked(): MutableMap<String, Long> {
        val now = System.currentTimeMillis()
        val result = mutableMapOf<String, Long>()
        for (entry in prefs.getStringSet(KEY_BLOCKED, emptySet()).orEmpty()) {
            val separator = entry.lastIndexOf('|')
            if (separator <= 0) {
                // 兼容上一版只存 id 的数据，按新规则从现在起压 7 天。
                result[entry] = now + BLOCK_TTL_MS
                continue
            }
            val expiry = entry.substring(separator + 1).toLongOrNull() ?: continue
            if (expiry > now) result[entry.substring(0, separator)] = expiry
        }
        return result
    }

    private fun serializeBlocked(): Set<String> = blocked.map { (id, expiry) -> "$id|$expiry" }.toSet()

    private suspend fun handleComposition(candidate: String, composing: Boolean) {
        if (SettingsPreferences.getStickerSuggestionMode(appContext) == SettingsPreferences.STICKER_MODE_OFF) return
        val query = candidate.trim()
        if (query.isNotEmpty()) _currentQuery.value = query
        if (_expanded.value) return
        if (!eligible()) { hideNow(cancelSearch = true); return }
        if (!composing || query.isEmpty()) { scheduleHide(HIDE_MS); return }   // 编码结束：短暂保留，交给紧随的 onCommitted 接力
        if (query == dismissedQuery) { hideNow(cancelSearch = true); return }
        if (query == lastRequestedQuery && _suggestions.value.isNotEmpty()) return
        dismissedQuery = null
        lastRequestedQuery = query
        searchJob?.cancel()
        searchJob = scope.launch {
            delay(LOCAL_DEBOUNCE_MS)
            if (_expanded.value) return@launch
            if (!eligible()) { hideNow(cancelSearch = false); return@launch }
            // 未展开只显示本地命中；联网留到展开后才做。
            val local = index.rank(
                stickers = StickerCatalog.load(appContext),
                query = query, blocked = blocked.keys.toSet(), limit = MAX_ITEMS, minScore = LOCAL_MIN_SCORE,
            )
            val items = local.map { StickerSuggestionUi(it.id, it.text, it.caption, it.file.absolutePath, false) }
            Log.d(TAG, "compose '$query' local=${items.size}")
            if (items.isEmpty()) hideNow(cancelSearch = false)   // 输入框文本不再匹配 → 立刻取消，不常驻
            else { hideJob?.cancel(); mode = Mode.TYPING; activeQuery = query; publish(items) }
        }
    }

    private suspend fun handleCommitted(text: String) {
        // 提交后按「输入框文本」显示本地推荐：命中就出，不命中立刻收起；不联网、不定时常驻。
        if (SettingsPreferences.getStickerSuggestionMode(appContext) == SettingsPreferences.STICKER_MODE_OFF) return
        if (_expanded.value) return
        if (!eligible()) { hideNow(cancelSearch = true); return }
        val normalized = StickerTextNormalizer.normalize(text)
        if (normalized.isNotEmpty()) _currentQuery.value = normalized
        if (normalized.isEmpty() || normalized == dismissedQuery) { hideNow(cancelSearch = true); return }
        val local = index.rank(
            stickers = StickerCatalog.load(appContext),
            query = text, blocked = blocked.keys.toSet(), limit = MAX_ITEMS, minScore = LOCAL_MIN_SCORE,
        )
        val items = local.map { StickerSuggestionUi(it.id, it.text, it.caption, it.file.absolutePath, false) }
        Log.d(TAG, "commit '$normalized' local=${items.size}")
        if (items.isEmpty()) hideNow(cancelSearch = true)          // 不匹配 → 立刻取消
        else { hideJob?.cancel(); mode = Mode.COMMITTED; activeQuery = normalized; publish(items) }
    }

    /** 编码结束的短暂保留窗口：期间若 onCommitted 命中本地则取消本任务并展示，否则到点收起。 */
    private fun scheduleHide(delayMs: Long) {
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(delayMs)
            mode = Mode.NONE
            _suggestions.value = emptyList()
        }
    }

    override fun expand() {
        _expanded.value = true
        val q = _currentQuery.value
        activeQuery = q
        if (q.isBlank()) _network.value = emptyList() else startNetworkSearch(q)
    }

    override fun collapse() {
        scope.launch {
            _expanded.value = false
            netJob?.cancel()
            _network.value = emptyList()
        }
    }

    /** 展开后才联网搜当前输入词，结果并入 [networkSuggestions]（StickerNet 内部有缓存/节流）。 */
    private fun startNetworkSearch(q: String) {
        netJob?.cancel()
        netJob = scope.launch {
            if (!SettingsPreferences.isStickerNetworkEnabled(appContext)) { _network.value = emptyList(); return@launch }
            val base = SettingsPreferences.getStickerNetworkBaseUrl(appContext)
            val ahId = SettingsPreferences.getStickerApihzId(appContext)
            val ahKey = SettingsPreferences.getStickerApihzKey(appContext)
            val sources = SettingsPreferences.stickerEnabledSources(appContext)
            val nets = runCatching { StickerNet.search(base, q, NET_ITEMS, ahId, ahKey, page = 1, sources = sources) }
                .getOrNull().orEmpty()
            if (!_expanded.value || _currentQuery.value != q) return@launch   // 过期结果丢弃
            netUrls.clear()
            val items = nets.mapNotNull { n ->
                if (n.url.isBlank()) null else {
                    val nid = "net:" + n.url
                    netUrls[nid] = n.url
                    StickerSuggestionUi(nid, n.title.ifBlank { q }, "网络表情 · 长按存本地", n.url, true)
                }
            }
            _network.value = items
        }
    }

    private fun publish(items: List<StickerSuggestionUi>) {
        if (items == _suggestions.value) return
        _suggestions.value = items
    }

    private fun hideNow(cancelSearch: Boolean) {
        if (cancelSearch) searchJob?.cancel()
        hideJob?.cancel()
        mode = Mode.NONE
        _suggestions.value = emptyList()
    }

    private enum class Mode { NONE, TYPING, COMMITTED }

    private companion object {
        const val PREFS_NAME = "sticker_suggestions"
        const val KEY_BLOCKED = "blocked_ids"
        const val BLOCK_TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_ITEMS = 6
        const val NET_ITEMS = 150
        const val LOCAL_DEBOUNCE_MS = 120L
        const val LOCAL_MIN_SCORE = 0.55f
        const val HIDE_MS = 350L
        const val TAG = "StickerDbg"
    }
}
