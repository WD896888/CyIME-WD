package com.kingzcheung.xime.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.twotone.AutoAwesome
import androidx.compose.material.icons.twotone.EmojiEmotions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import com.kingzcheung.xime.ui.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.sticker.StickerAutoSendService
import com.kingzcheung.xime.sticker.StickerCatalog
import com.kingzcheung.xime.sticker.StickerNet
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 「图片表情包」设置页：自动推荐 + 表情包管理维护。
 *
 * 列表页：顶部搜索框做「情景匹配」——输入聊天里会打的词，用和键盘同一套打分（[StickerCatalog.scenarioMatches]）
 * 列出这个情景命中的所有表情（按用户设的等级 + 强弱排序）；留空进浏览：网格缩略图 + 来源筛选 + 标签快筛 + 多选批量。
 * 点任意表情进入全屏「维护」页：逐词维护触发词，并给每个触发词一个排序等级（数字越大越靠前，命中该词时严格按它定序）。
 * 所有数据落在 [StickerCatalog]，与内置包解包目录分离，包升级重解包也不丢用户维护。
 */
@Composable
fun StickerSettingsContent(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ---- 列表数据 ----
    var entries by remember { mutableStateOf<List<StickerCatalog.Entry>>(emptyList()) }
    var scenarioResults by remember { mutableStateOf<List<StickerCatalog.Entry>>(emptyList()) }
    var refreshKey by remember { mutableStateOf(0) }
    LaunchedEffect(refreshKey) { entries = StickerCatalog.snapshot(context) }

    // 搜索框也联网：本地情景匹配之外，再拉一批网络表情（apihz→斗图/自建），点按存本地。
    val netEnabled = remember(refreshKey) { SettingsPreferences.isStickerNetworkEnabled(context) }
    val netBase = remember(refreshKey) { SettingsPreferences.getStickerNetworkBaseUrl(context) }
    val netAhId = remember(refreshKey) { SettingsPreferences.getStickerApihzId(context) }
    val netAhKey = remember(refreshKey) { SettingsPreferences.getStickerApihzKey(context) }
    val netSources = remember(refreshKey) { SettingsPreferences.stickerEnabledSources(context) }
    var netResults by remember { mutableStateOf<List<StickerNet.NetSticker>>(emptyList()) }
    var netLoading by remember { mutableStateOf(false) }
    var importingUrl by remember { mutableStateOf<String?>(null) }
    var netPage by remember { mutableStateOf(1) }
    var netLoadingMore by remember { mutableStateOf(false) }

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SourceFilter.ALL) }
    var activeTag by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var notice by remember { mutableStateOf<String?>(null) }
    var batchAddPrompt by remember { mutableStateOf(false) }
    // 网络导入（技术测试）：设备能访问的图片直链 / 随机表情接口都能拉。本机手机实测可达：dmoe、alcy、giphy 媒体直链。
    var netDialog by remember { mutableStateOf(false) }
    var netUrl by remember { mutableStateOf("") }
    var netText by remember { mutableStateOf("") }
    var netAliases by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }

    // ---- 编辑器状态（全屏）----
    // editingId = null 表示新建；editingUri 非空表示新建待存图。两者都 null = 不在编辑。
    var editingId by remember { mutableStateOf<String?>(null) }
    var editingUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    var editingHidden by remember { mutableStateOf(false) }
    var editText by remember { mutableStateOf("") }
    var editTextRank by remember { mutableStateOf("") }
    var aliasRows by remember { mutableStateOf<List<RankTerm>>(emptyList()) }
    var tagRows by remember { mutableStateOf<List<RankTerm>>(emptyList()) }
    var editingFile by remember { mutableStateOf<String?>(null) }
    val editing = editingId != null || editingUri != null

    fun openEditor(entry: StickerCatalog.Entry) {
        editingId = entry.id; editingUri = null; editingIsNew = false
        editingHidden = entry.hidden; editText = entry.text
        editTextRank = entry.termRanks[entry.text]?.toString().orEmpty()
        aliasRows = entry.aliases.map { RankTerm(it, entry.termRanks[it]?.toString().orEmpty()) }
        tagRows = entry.tags.filter { it != entry.text }.map { RankTerm(it, entry.termRanks[it]?.toString().orEmpty()) }
        editingFile = entry.file?.absolutePath
    }
    fun startNew(uri: android.net.Uri) {
        editingId = null; editingUri = uri; editingIsNew = true
        editingHidden = false; editText = ""; editTextRank = ""
        aliasRows = listOf(RankTerm("", "")); tagRows = emptyList(); editingFile = uri.toString()
    }
    fun closeEditor() {
        editingId = null; editingUri = null; editingIsNew = false
        editText = ""; editTextRank = ""; aliasRows = emptyList(); tagRows = emptyList(); editingFile = null
    }

    val stickerMode = remember { mutableStateOf(SettingsPreferences.getStickerSuggestionMode(context)) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) startNew(uri)
    }

    fun saveEditor() {
        val text = editText.trim()
        val aliases = aliasRows.map { it.term.trim() }.filter { it.isNotEmpty() }.distinct()
        val tags = tagRows.map { it.term.trim() }.filter { it.isNotEmpty() && it != text }.distinct()
        val ranks = buildMap<String, Int> {
            fun put(term: String, raw: String) {
                val value = raw.trim().toIntOrNull()
                if (value != null && term.isNotBlank()) put(term, value)
            }
            put(text, editTextRank)
            aliasRows.forEach { put(it.term.trim(), it.rank) }
            tagRows.forEach { put(it.term.trim(), it.rank) }
        }
        scope.launch {
            if (editingIsNew) {
                val uri = editingUri
                if (uri == null) { notice = "没能读取这张图片"; return@launch }
                val id = StickerCatalog.addCustom(context, uri, text, aliases, tags)
                if (id == null) { notice = "没能读取这张图片"; return@launch }
                if (ranks.isNotEmpty()) StickerCatalog.setTermRanks(context, id, ranks)
            } else {
                val id = editingId ?: return@launch
                StickerCatalog.setTerms(context, id, text, aliases, tags)
                StickerCatalog.setTermRanks(context, id, ranks)
                if (editingHidden) StickerCatalog.setHidden(context, id, true) else StickerCatalog.setHidden(context, id, false)
            }
            notice = if (editingIsNew) "已添加表情" else "已保存"
            refreshKey++; closeEditor()
        }
    }

    val scenarioMode = query.isNotBlank() && !editing
    LaunchedEffect(query, refreshKey) {
        if (query.isBlank()) { scenarioResults = emptyList(); netResults = emptyList(); netLoading = false; return@LaunchedEffect }
        delay(140)
        scenarioResults = StickerCatalog.scenarioMatches(context, query)
        if (netEnabled) {
            netLoading = true; netPage = 1
            netResults = StickerNet.search(netBase, query, 150, netAhId, netAhKey, 1, netSources)
            netLoading = false
        } else netResults = emptyList()
    }
    fun loadMoreNetwork() {
        if (query.isBlank() || !netEnabled || netLoadingMore) return
        netLoadingMore = true
        scope.launch {
            val more = StickerNet.search(netBase, query, 150, netAhId, netAhKey, netPage + 1, netSources)
            if (more.isNotEmpty()) {
                val existing = netResults.map { it.url }.toSet()
                netResults = netResults + more.filter { it.url !in existing }
                netPage++
            }
            netLoadingMore = false
        }
    }
    val displayed = if (scenarioMode) scenarioResults
    else entries.filter { matchesSource(it, filter) }
        .filter { activeTag == null || it.tags.contains(activeTag) || it.emotion == activeTag }
    val allTags = remember(entries) {
        (entries.flatMap { it.tags } + entries.map { it.emotion }.filter { it.isNotBlank() }).distinct().sorted()
    }

    KeyboardSettingsScaffold(
        title = if (editing) "维护表情" else "图片表情包",
        onBack = { if (editing) closeEditor() else onBack() },
        preview = false,
        actions = { if (editing) TextButton(onClick = ::saveEditor) { Text("保存") } },
    ) { modifier ->
        if (editing) {
            EditorScreen(
                modifier = modifier,
                isNew = editingIsNew,
                previewPath = editingFile,
                text = editText, onText = { editText = it },
                textRank = editTextRank, onTextRank = { editTextRank = digits(it) },
                aliasRows = aliasRows, onAliasRows = { aliasRows = it },
                tagRows = tagRows, onTagRows = { tagRows = it },
                hidden = editingHidden, onHidden = { editingHidden = it },
                onReset = {
                    val id = editingId ?: return@EditorScreen
                    scope.launch { StickerCatalog.reset(context, id); notice = "已恢复默认"; refreshKey++; closeEditor() }
                },
                onDelete = {
                    val id = editingId ?: return@EditorScreen
                    scope.launch {
                        val reallyDeleted = StickerCatalog.delete(context, id)
                        notice = if (reallyDeleted) "已删除该表情" else "内置表情已停用，可在「已停用」里重新启用"
                        refreshKey++; closeEditor()
                    }
                },
            )
            return@KeyboardSettingsScaffold
        }

        val listState = rememberSettingsSearchListState()
        LazyColumn(
            state = listState,
            modifier = modifier.settingsGutterScroll(listState).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = keyboardPreviewContentPadding(top = 8.dp, bottom = 16.dp),
        ) {
            item {
                SettingsSection(title = "自动推荐", searchKey = "表情包推荐") {
                    SettingsToggleItem(
                        icon = Icons.TwoTone.EmojiEmotions,
                        title = "打字时推荐表情包",
                        subtitle = "打到常见词时在键盘上方推荐图片，点一下发送；对方不收图片时自动复制",
                        checked = stickerMode.value != SettingsPreferences.STICKER_MODE_OFF,
                        onCheckedChange = { enabled ->
                            stickerMode.value = if (enabled) SettingsPreferences.STICKER_MODE_TYPING
                            else SettingsPreferences.STICKER_MODE_OFF
                            SettingsPreferences.setStickerSuggestionMode(context, stickerMode.value)
                        }
                    )
                    if (stickerMode.value != SettingsPreferences.STICKER_MODE_OFF) {
                        StickerRowDivider()
                        SettingsToggleItem(
                            icon = Icons.TwoTone.AutoAwesome,
                            title = "只在打完词后推荐",
                            subtitle = "编码过程中不出图，只在整词上屏后显示，不打扰打字",
                            checked = stickerMode.value == SettingsPreferences.STICKER_MODE_COMMITTED,
                            onCheckedChange = { onlyCommitted ->
                                stickerMode.value = if (onlyCommitted) SettingsPreferences.STICKER_MODE_COMMITTED
                                else SettingsPreferences.STICKER_MODE_TYPING
                                SettingsPreferences.setStickerSuggestionMode(context, stickerMode.value)
                            }
                        )
                        StickerRowDivider()
                        val oneTapOn = StickerAutoSendService.isEnabled(context)
                        SettingsToggleItem(
                            icon = Icons.Filled.Send,
                            title = "QQ/微信一键发送",
                            subtitle = "点图片表情自动选「当前聊天」，最后一步发送键由你手动点，不会误发。开启需在系统无障碍里允许 WDIME 表情一键发送",
                            checked = oneTapOn,
                            onCheckedChange = { on ->
                                if (on && !oneTapOn) runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                        )
                    }
                    StickerRowDivider()
                    val netOn = remember { mutableStateOf(SettingsPreferences.isStickerNetworkEnabled(context)) }
                    SettingsToggleItem(
                        icon = Icons.Filled.Search,
                        title = "打字时联网搜表情",
                        subtitle = "把你打的词发到网络源取对应表情，边打字边出图（技术测试）；关掉则只用本地表情库。点网络表情会现下现发，长按可存到本地",
                        checked = netOn.value,
                        onCheckedChange = { on ->
                            netOn.value = on
                            SettingsPreferences.setStickerNetworkEnabled(context, on)
                            refreshKey++
                        }
                    )
                    if (netOn.value) {
                        StickerRowDivider()
                        var baseUrl by remember { mutableStateOf(SettingsPreferences.getStickerNetworkBaseUrl(context)) }
                        var ahId by remember { mutableStateOf(SettingsPreferences.getStickerApihzId(context)) }
                        var ahKey by remember { mutableStateOf(SettingsPreferences.getStickerApihzKey(context)) }
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("网络源取用顺序：自建接口 → 国内现成源(apihz) → 斗图兜底。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("① 国内现成源 apihz（推荐，最省事）", style = MaterialTheme.typography.bodyMedium)
                            Text("去 www.apihz.cn 免费注册 → 个人资料里拿 开发者ID 和 KEY 填这里（几十万的关键词表情包）。留空则用公共演示额度，会被限流。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(ahId, { ahId = it }, singleLine = true, label = { Text("apihz 开发者ID") },
                                placeholder = { Text("如 10000000") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(ahKey, { ahKey = it }, singleLine = true, label = { Text("apihz KEY") },
                                placeholder = { Text("通讯秘钥") }, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = {
                                SettingsPreferences.setStickerApihzId(context, ahId.trim())
                                SettingsPreferences.setStickerApihzKey(context, ahKey.trim())
                                notice = "已保存 apihz 账号"; refreshKey++
                            }) { Text("保存 apihz 账号") }
                            StickerRowDivider()
                            Text("逐源调试（关掉某源后，联网搜只查其余开着的源；可一家一家看质量。以后在 StickerNet 注册新源，这里会自动出现它的开关）",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            StickerNet.KNOWN_SOURCES.forEach { spec ->
                                SourceRow(spec.label, spec.id in netSources) { on ->
                                    SettingsPreferences.setStickerSourceEnabled(context, spec.id, on)
                                    refreshKey++
                                }
                            }
                            StickerRowDivider()
                            Text("② 自建接口地址（可选，用你自己的域名）", style = MaterialTheme.typography.bodyMedium)
                            Text("部署 Cloudflare Worker 到 sticker.你的域名 后填根域名；填了就优先用它。留空则走上面的现成源。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(baseUrl, { baseUrl = it }, singleLine = true, label = { Text("自建接口根地址") },
                                placeholder = { Text("https://sticker.example.com") }, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = {
                                SettingsPreferences.setStickerNetworkBaseUrl(context, baseUrl.trim())
                                notice = "已保存接口地址"; refreshKey++
                            }) { Text("保存接口地址") }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("表情包管理", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("sticker-search"),
                        shape = RoundedCornerShape(12.dp),
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "清空") } },
                        placeholder = { Text("输入聊天里会打的词，看会出哪些表情") },
                    )
                    if (scenarioMode) {
                        Text(
                            if (scenarioResults.isEmpty()) "没有表情命中「$query」——可以找相近表情给它加触发词。"
                            else "「$query」当前会出 ${scenarioResults.size} 张（已按等级+强弱排序）；点一张可改词或等级。",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (scenarioResults.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FilterRow(SourceFilter.entries.toList(), filter) { filter = it }
                        if (allTags.isNotEmpty()) TagRow(allTags, activeTag) { activeTag = it }
                    }
                    Text(
                        text = if (scenarioMode) "命中 ${scenarioResults.size} 张"
                        else "可推荐 ${entries.count { !it.hidden }} · 内置 ${entries.count { !it.isCustom && !it.hidden }} · 自定义 ${entries.count { it.isCustom && !it.hidden }} · 已停用 ${entries.count { it.hidden }}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("添加表情") }
                        OutlinedButton(onClick = { netUrl = ""; netText = ""; netAliases = ""; netDialog = true }) { Text("网络导入") }
                        if (!scenarioMode && !inSet(selection)) OutlinedButton(onClick = {
                            selection = displayed.map { it.id }.toSet()
                        }) { Text("多选") }
                    }
                }
            }

            if (inSet(selection)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("已选 ${selection.size}", Modifier.padding(start = 8.dp))
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { selection.forEach { StickerCatalog.setHidden(context, it, true) }; selection = emptySet(); refreshKey++ } }) { Text("停用") }
                        TextButton(onClick = { scope.launch { selection.forEach { StickerCatalog.setHidden(context, it, false) }; selection = emptySet(); refreshKey++ } }) { Text("启用") }
                        TextButton(onClick = { batchAddPrompt = true }) { Text("加词") }
                        TextButton(onClick = { scope.launch { selection.forEach { StickerCatalog.delete(context, it) }; selection = emptySet(); refreshKey++ } }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { selection = emptySet() }) { Text("取消") }
                    }
                }
            }

            if (displayed.isEmpty()) {
                item { Text(if (scenarioMode) "无结果" else "这个筛选下没有表情。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp)) }
            } else {
                items(displayed.chunked(PER_ROW), key = { "row:" + it.joinToString(",") { e -> e.id } }) { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { entry ->
                            StickerTile(
                                entry = entry,
                                selected = entry.id in selection,
                                modifier = Modifier.weight(1f),
                                onOpen = { if (inSet(selection)) selection = toggle(selection, entry.id) else openEditor(entry) },
                                onLongPress = { selection = toggle(selection, entry.id) },
                            )
                        }
                        repeat(PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            // 搜索态：本地命中之下再列网络表情（apihz→斗图/自建），点一下保存到本地库，之后离线也能推荐。
            if (scenarioMode && netEnabled) {
                item {
                    HorizontalDivider(Modifier.padding(top = 4.dp))
                    Text(
                        when {
                            netLoading -> "正在联网搜索「$query」…"
                            netResults.isEmpty() -> "网络无结果：检查网络/账号额度，或换个词。"
                            else -> "网络结果（点按保存到本地）"
                        },
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(netResults.chunked(PER_ROW), key = { "netrow:" + it.joinToString(",") { n -> n.url } }) { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { n ->
                            NetImageTile(
                                url = n.url,
                                source = n.source,
                                busy = importingUrl == n.url,
                                modifier = Modifier.weight(1f),
                                onSave = {
                                    importingUrl = n.url
                                    scope.launch {
                                        val id = StickerCatalog.importFromUrl(context, n.url, query, listOf(query), emptyList())
                                        importingUrl = null
                                        notice = if (id != null) "已保存到本地" else "下载失败：该图在手机网络上取不到"
                                        if (id != null) refreshKey++
                                    }
                                },
                            )
                        }
                        repeat(PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (netResults.isNotEmpty()) {
                    item {
                        OutlinedButton(
                            onClick = { loadMoreNetwork() },
                            enabled = !netLoadingMore,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        ) { Text(if (netLoadingMore) "加载中…" else "加载更多（已显示 ${netResults.size} 张）") }
                    }
                }
            }
        }
    }

    if (batchAddPrompt && selection.isNotEmpty()) {
        var words by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { batchAddPrompt = false },
            title = { Text("给选中的 ${selection.size} 张加触发词") },
            text = { OutlinedTextField(value = words, onValueChange = { words = it }, label = { Text("词，空格/逗号分隔") }, placeholder = { Text("如：哈哈 好开心") }) },
            confirmButton = {
                Button(onClick = {
                    val add = parseTerms(words); batchAddPrompt = false
                    if (add.isEmpty()) return@Button
                    scope.launch {
                        val byId = entries.associateBy { it.id }
                        selection.forEach { id -> val e = byId[id] ?: return@forEach
                            StickerCatalog.setTerms(context, id, e.text, (e.aliases + add).distinct(), e.tags) }
                        notice = "已给 ${selection.size} 张加词"; selection = emptySet(); refreshKey++
                    }
                }) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { batchAddPrompt = false }) { Text("取消") } },
        )
    }

    if (netDialog) {
        fun doImport(url: String) {
            if (url.isBlank() || importing) return
            importing = true
            scope.launch {
                val id = StickerCatalog.importFromUrl(context, url, netText.trim(), parseTerms(netAliases), emptyList())
                importing = false
                if (id != null) { notice = "已导入，点该表情可补触发词/等级"; refreshKey++; netDialog = false }
                else notice = "下载失败：该地址在手机网络上不可达、非图片或太大"
            }
        }
        AlertDialog(
            onDismissRequest = { if (!importing) netDialog = false },
            title = { Text("从网络导入表情") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("粘贴设备能访问的图片直链（.gif/.webp/.png/.jpg）。Giphy 的 media/i 直链、随机表情接口都行。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(netUrl, { netUrl = it }, singleLine = true, label = { Text("图片 URL") },
                        placeholder = { Text("https://media.giphy.com/media/…/giphy.gif") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(netText, { netText = it }, singleLine = true, label = { Text("主词（可留空，导入后再补）") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(netAliases, { netAliases = it }, singleLine = true, label = { Text("别名（空格/逗号分隔）") }, modifier = Modifier.fillMaxWidth())
                    Text("或一键从国内可访问的随机表情接口拉一张：", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !importing, onClick = { doImport(NetChannel1) }) { Text("动漫随机") }
                        OutlinedButton(enabled = !importing, onClick = { doImport(NetChannel2) }) { Text("表情随机") }
                    }
                }
            },
            confirmButton = { Button(enabled = !importing && netUrl.isNotBlank(), onClick = { doImport(netUrl.trim()) }) { Text(if (importing) "下载中…" else "导入此链接") } },
            dismissButton = { TextButton(onClick = { netDialog = false }, enabled = !importing) { Text("关闭") } },
        )
    }

    notice?.let { message ->
        AlertDialog(onDismissRequest = { notice = null }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { notice = null }) { Text("好") } })
    }
}

private const val PER_ROW = 4

// 本机手机实测可达、直接返回图片的国内随机表情/图接口（会 302 到图片）。
private const val NetChannel1 = "https://www.dmoe.cc/random.php"
private const val NetChannel2 = "https://t.alcy.cc/moez"
private fun inSet(set: Set<String>) = set.isNotEmpty()
private fun digits(raw: String): String = raw.filter { it.isDigit() || it == '-' }.take(4)

/** 一行触发词：词文本 + 排序等级（可空 = 不设等级）。 */
private data class RankTerm(val term: String, val rank: String)

private enum class SourceFilter(val label: String) {
    ALL("全部"), BUILTIN("内置"), CUSTOM("自定义"), HIDDEN("已停用"), NO_INDEX("缺索引词")
}

private fun matchesSource(entry: StickerCatalog.Entry, filter: SourceFilter): Boolean = when (filter) {
    SourceFilter.ALL -> !entry.hidden
    SourceFilter.BUILTIN -> !entry.hidden && !entry.isCustom
    SourceFilter.CUSTOM -> !entry.hidden && entry.isCustom
    SourceFilter.HIDDEN -> entry.hidden
    SourceFilter.NO_INDEX -> !entry.hidden && entry.aliases.isEmpty() && entry.tags.isEmpty()
}

private fun toggle(set: Set<String>, id: String): Set<String> = if (id in set) set - id else set + id

@Composable
private fun StickerRowDivider() = HorizontalDivider(
    Modifier.padding(start = 16.dp), thickness = 0.5.dp,
    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

@Composable
private fun FilterRow(filters: List<SourceFilter>, current: SourceFilter, onChange: (SourceFilter) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        filters.forEach { Chip(it.label, it == current) { onChange(it) } }
    }
}

@Composable
private fun TagRow(tags: List<String>, active: String?, onChange: (String?) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TagChip("全部标签", active == null) { onChange(null) }
        tags.forEach { TagChip(it, it == active) { onChange(if (it == active) null else it) } }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerTile(
    entry: StickerCatalog.Entry,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
) {
    val file = entry.file
    Box(
        modifier.fillMaxWidth().padding(3.dp).aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (entry.hidden) 0.3f else 0.6f))
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier)
            .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
            .testTag("sticker-tile-${entry.id}"),
    ) {
        if (file != null) {
            AsyncImage(File(file.absolutePath), entry.caption.ifBlank { entry.text }, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (entry.hidden) Modifier.background(Color.Black.copy(alpha = 0.4f)) else Modifier))
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("缺图", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.42f)).padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text(entry.text.ifBlank { "（未命名）" }, style = MaterialTheme.typography.labelMedium,
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${entry.aliases.size + entry.tags.size} 词", style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.85f))
        }
        if (selected) {
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, "已选", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
            }
        } else if (entry.hidden) {
            Text("停用", Modifier.align(Alignment.TopEnd).padding(5.dp)
                .background(MaterialTheme.colorScheme.error, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, color = Color.White)
        } else if (entry.isCustom) {
            Text("自定义", Modifier.align(Alignment.TopStart).padding(5.dp)
                .background(MaterialTheme.colorScheme.tertiary, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}

@Composable
private fun NetImageTile(url: String, source: String, busy: Boolean, modifier: Modifier = Modifier, onSave: () -> Unit) {
    Box(
        modifier.fillMaxWidth().padding(3.dp).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .clickable(enabled = !busy, onClick = onSave)
            .testTag("net-tile"),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = url, contentDescription = "网络表情",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(if (busy) Modifier.background(Color.Black.copy(alpha = 0.4f)) else Modifier),
        )
        if (source.isNotBlank()) {
            Text(sourceLabel(source), Modifier.align(Alignment.TopStart).padding(3.dp)
                .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.9f), RoundedCornerShape(5.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
        if (busy) Text("保存中…", color = Color.White, style = MaterialTheme.typography.labelSmall)
        else Text("存本地", Modifier.align(Alignment.BottomCenter).padding(3.dp)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

private fun sourceLabel(source: String): String =
    StickerNet.KNOWN_SOURCES.firstOrNull { it.id == source }?.label
        ?: when (source) { "自建" -> "自建"; else -> source }

@Composable
private fun SourceRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(50))
        .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TagChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(CircleShape).background(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 全屏维护页：预览 + 主词(等级) + 别名(每行词+等级) + 标签(每行词+等级) + 启用 + 删除/恢复。 */
@Composable
private fun EditorScreen(
    modifier: Modifier,
    isNew: Boolean,
    previewPath: String?,
    text: String, onText: (String) -> Unit,
    textRank: String, onTextRank: (String) -> Unit,
    aliasRows: List<RankTerm>, onAliasRows: (List<RankTerm>) -> Unit,
    tagRows: List<RankTerm>, onTagRows: (List<RankTerm>) -> Unit,
    hidden: Boolean, onHidden: (Boolean) -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("提示：等级越大越靠前；同一张图的不同词各设各的。命中的词没设等级时排到最后。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center) {
                previewPath?.let {
                    AsyncImage(model = if (isNew) it else File(it), contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(text, onText, singleLine = true, label = { Text("主词") }, placeholder = { Text("如：无语") },
                    modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("主词等级", style = MaterialTheme.typography.bodyMedium)
                    RankField(textRank, onTextRank)
                }
            }
        }

        Section("别名（主力触发词）", aliasRows, onAliasRows, rankHint = true)
        Section("标签（分类 / 弱触发）", tagRows, onTagRows, rankHint = true)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("启用（参与推荐）", Modifier.weight(1f))
            Switch(checked = !hidden, onCheckedChange = { onHidden(!it) })
        }
        if (!isNew) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onReset) { Text("恢复默认") }
                OutlinedButton(onClick = onDelete) { Text(if (isNew) "删除" else "删除/停用", color = MaterialTheme.colorScheme.error) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Section(title: String, rows: List<RankTerm>, onChange: (List<RankTerm>) -> Unit, rankHint: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        rows.forEachIndexed { index, row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = row.term,
                    onValueChange = { new -> onChange(rows.toMutableList().also { it[index] = row.copy(term = new) }) },
                    singleLine = true, modifier = Modifier.weight(1f),
                )
                if (rankHint) RankField(row.rank) { new -> onChange(rows.toMutableList().also { it[index] = row.copy(rank = new) }) }
                IconButton(onClick = { onChange(rows.filterIndexed { i, _ -> i != index }) }) {
                    Icon(Icons.Filled.Close, "删除")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { onChange(rows + RankTerm("", "")) }) {
                Icon(Icons.Filled.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("添加")
            }
            if (rankHint) Text("等级：留空 = 不设", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun RankField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(digits(it)) }, singleLine = true,
        modifier = Modifier.width(72.dp).testTag("rank-field"),
        placeholder = { Text("级") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.bodyMedium,
    )
}

private fun parseTerms(raw: String): List<String> =
    raw.split('\n', '\r', '，', ',', '、', ' ', '\t').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
