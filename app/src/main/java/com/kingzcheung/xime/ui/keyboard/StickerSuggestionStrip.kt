package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kingzcheung.xime.sticker.StickerSuggestionSource
import com.kingzcheung.xime.sticker.StickerSuggestionUi
import java.io.File

/**
 * 键盘条上的图片表情推荐。
 *
 * 由宿主在 KeyboardView 外层提供 [LocalStickerSuggestionSource]；没有提供（设置预览等）时整条不出现。
 * 推荐条只占已有底栏高度，或在底栏关闭时临时占一行，不改变 IME 窗口高度。
 */
internal val LocalStickerSuggestionSource = staticCompositionLocalOf<StickerSuggestionSource?> { null }

@Composable
internal fun StickerSuggestionStrip(
    suggestions: List<StickerSuggestionUi>,
    height: Dp,
    thumbSize: Dp,
    textColor: Color,
    dividerColor: Color,
    onSelect: (StickerSuggestionUi) -> Unit,
    onDismiss: () -> Unit,
    onBlock: (StickerSuggestionUi) -> Unit,
    onExpand: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    if (suggestions.isEmpty()) return
    Column(
        modifier.fillMaxWidth().height(height)
            .then(if (onExpand != null) Modifier.stickerPullToExpand(onExpand) else Modifier)
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor.copy(alpha = 0.45f))
        Row(
            modifier = Modifier.fillMaxSize()
                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp + bottomInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f).testTag("sticker-suggestion-strip"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(suggestions, key = { it.id }) { item ->
                    StickerThumb(item, thumbSize, onSelect, onBlock)
                }
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss)
                    .testTag("sticker-suggestion-close"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "关闭表情包推荐",
                    tint = textColor.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** 在推荐条上「往下拖超过阈值」= 展开整屏。放在独立函数里，避免加重 KeyboardView 大 lambda 的寄存器占用。 */
private fun Modifier.stickerPullToExpand(onExpand: () -> Unit): Modifier = pointerInput(Unit) {
    val threshold = 26.dp.toPx()
    var total = 0f
    detectVerticalDragGestures(
        onDragStart = { total = 0f },
        onVerticalDrag = { _, dy -> total += dy },
        onDragEnd = { if (total >= threshold) onExpand() },
    )
}

/**
 * 整屏表情包面板：把当前输入词的表情包（本地命中 + 展开后联网结果）铺成可上下滚动的网格，盖满键盘区域。
 * 收回：在面板上「下滑」（与展开同手势）或点右上角收起按钮。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickerExpandedPanel(
    items: List<StickerSuggestionUi>,
    query: String,
    thumbSize: Dp,
    bgColor: Color,
    textColor: Color,
    dividerColor: Color,
    accentColor: Color,
    onCollapse: () -> Unit,
    onSelect: (StickerSuggestionUi) -> Unit,
    onBlock: (StickerSuggestionUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().background(bgColor)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 6.dp)
                .pointerInput(Unit) {
                    val threshold = 26.dp.toPx()
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onVerticalDrag = { _, dy -> total += dy },
                        onDragEnd = { if (total >= threshold) onCollapse() },   // 下滑 = 收起
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("表情包", style = androidx.compose.material3.MaterialTheme.typography.titleSmall, color = textColor)
            androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
            Text(
                if (query.isBlank()) "先在输入框里输入要搜的词" else "搜「$query」· 下滑收回",
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = textColor.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onCollapse)
                    .testTag("sticker-panel-collapse"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.ExpandMore, "收起表情包面板", tint = textColor.copy(alpha = 0.7f), modifier = Modifier.size(22.dp))
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor.copy(alpha = 0.45f))
        if (items.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    if (query.isBlank()) "输入一些文字后再展开，可搜索表情包" else "没有找到匹配的表情包",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = textColor.copy(alpha = 0.55f),
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = thumbSize + 14.dp),
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        StickerThumb(item, thumbSize, onSelect, onBlock)
                    }
                }
            }
        }
    }
}

/**
 * 整屏面板宿主：读控制器的展开/网络数据流。独立函数，只在它自己这层重组，不牵动整块键盘
 * （见 KeyboardView 寄存器/每键重排约束）。合并「本地命中 + 展开后联网结果」按 id 去重展示。
 */
@Composable
internal fun StickerExpandedOverlay(
    source: StickerSuggestionSource?,
    thumbSize: Dp,
    keyboardBgColor: Color,
    textColor: Color,
    dividerColor: Color,
    accentColor: Color,
    onCommitImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (source == null || !source.expanded.collectAsStateWithLifecycle().value) return
    val localItems = source.suggestions.collectAsStateWithLifecycle().value
    val netItems = source.networkSuggestions.collectAsStateWithLifecycle().value
    val query = source.currentQuery.collectAsStateWithLifecycle().value
    val merged = LinkedHashMap<String, StickerSuggestionUi>()
    (localItems + netItems).forEach { merged.putIfAbsent(it.id, it) }
    StickerExpandedPanel(
        items = merged.values.toList(),
        query = query,
        thumbSize = thumbSize,
        bgColor = keyboardBgColor,
        textColor = textColor,
        dividerColor = dividerColor,
        accentColor = accentColor,
        onCollapse = source::collapse,
        onSelect = { item -> onCommitImage(item.path); source.dismiss() },
        onBlock = { source.block(it.id) },
        modifier = modifier,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerThumb(
    item: StickerSuggestionUi,
    size: Dp,
    onSelect: (StickerSuggestionUi) -> Unit,
    onBlock: (StickerSuggestionUi) -> Unit,
) {
    AsyncImage(
        model = if (item.remote) item.path else File(item.path),
        contentDescription = item.caption.ifBlank { item.text },
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(9.dp))
            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClickLabel = "发送表情",
                onLongClickLabel = "不感兴趣",
                onLongClick = { onBlock(item) },
                onClick = { onSelect(item) },
            )
            .testTag("sticker-suggestion-${item.id}"),
    )
}
