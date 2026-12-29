package dev.outofmilk.lists

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

private val ThumbHitWidth = 14.dp
private val ThumbWidth = 4.dp
private val ThumbInset = 8.dp
private const val ThumbHideDelayMillis = 1_000L

@Composable
internal fun ListWithScrollbar(
    state: LazyListState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    listModifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier) {
        Box(listModifier, content = content)
        ListScrollbar(state, enabled, Modifier.matchParentSize())
    }
}

private data class ScrollThumb(val progress: Float, val height: Float, val itemRange: Float) {
    fun top(trackHeight: Float) = (trackHeight - height) * progress
}

private fun LazyListState.thumb(trackHeight: Float, minHeight: Float): ScrollThumb? {
    if ((!canScrollBackward && !canScrollForward) || trackHeight <= 0f) return null
    val layout = layoutInfo
    val items = layout.visibleItemsInfo
    val first = items.firstOrNull { it.index == firstVisibleItemIndex } ?: return null
    val last = items.asSequence().filter { it.offset < layout.viewportEndOffset }
        .maxByOrNull { it.index } ?: return null
    // Work in item units, with the clipped portions measured using each actual row height.
    // LazyColumn has no pixel offsets for rows outside the viewport.
    val start = first.index + firstVisibleItemScrollOffset.toFloat() / first.size.coerceAtLeast(1)
    val end = last.index + ((layout.viewportEndOffset - last.offset).toFloat() /
        last.size.coerceAtLeast(1)).coerceAtMost(1f)
    val visible = (end - start).coerceIn(0f, layout.totalItemsCount.toFloat())
    val itemRange = (layout.totalItemsCount - visible).coerceAtLeast(0.001f)
    val progress = when {
        !canScrollBackward -> 0f
        !canScrollForward -> 1f
        else -> (start / itemRange).coerceIn(0f, 1f)
    }
    val maxHeight = trackHeight * 0.9f
    val height = (trackHeight * visible / layout.totalItemsCount)
        .coerceIn(minHeight.coerceAtMost(maxHeight), maxHeight)
    return ScrollThumb(progress, height, itemRange)
}

@Composable
private fun ListScrollbar(state: LazyListState, enabled: Boolean, modifier: Modifier) {
    var heldThumb by remember(state) { mutableStateOf<ScrollThumb?>(null) }
    var draggedProgress by remember(state) { mutableFloatStateOf(0f) }
    var thumbVisible by remember(state) { mutableStateOf(false) }
    val dark = LocalDarkTheme.current
    val color = if (dark) Color(0xffada29b) else Color(0xff716761)
    val thumbAlpha by animateFloatAsState(if (heldThumb == null) 0.64f else 0.85f, label = "Thumb opacity")
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress || heldThumb != null }.collectLatest { scrolling ->
            if (scrolling) {
                thumbVisible = true
            } else if (thumbVisible) {
                delay(ThumbHideDelayMillis)
                thumbVisible = false
            }
        }
    }
    val targets = remember(state, enabled) { Channel<Pair<Float, Float>>(Channel.CONFLATED) }
    LaunchedEffect(state, enabled) {
        if (!enabled) return@LaunchedEffect
        for ((progress, range) in targets) {
            val lastIndex = state.layoutInfo.totalItemsCount - 1
            if (lastIndex < 0) continue
            val atEnd = progress >= 1f
            val position = if (atEnd) lastIndex.toFloat() else
                (progress * range).coerceIn(0f, lastIndex.toFloat())
            val index = position.toInt()
            val fraction = if (atEnd) 1f else position - index
            fun measuredHeight() = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size
            val height = measuredHeight()
            if (height == null) {
                state.scrollToItem(index)
                if (fraction == 0f) continue
            }
            val offset = (fraction * (height ?: measuredHeight() ?: 0)).roundToInt()
            state.scrollToItem(index, offset)
        }
    }
    Layout(
        modifier = modifier.testTag("list-scrollbar"),
        content = {
            if (thumbVisible && (state.canScrollBackward || state.canScrollForward || heldThumb != null)) Box(
                Modifier.testTag("list-scrollbar-thumb")
                    .pointerInput(state, enabled) {
                        if (!enabled) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            if (down.position.x !in 0f..size.width.toFloat() ||
                                down.position.y !in 0f..size.height.toFloat()
                            ) return@awaitEachGesture
                            val trackHeight = state.layoutInfo.viewportSize.height.toFloat()
                            val thumb = state.thumb(trackHeight, 28.dp.toPx()) ?: return@awaitEachGesture
                            down.consume()
                            draggedProgress = thumb.progress
                            heldThumb = thumb
                            val travel = trackHeight - thumb.height
                            fun update(y: Float) {
                                draggedProgress = (thumb.progress + (y - down.position.y) / travel)
                                    .coerceIn(0f, 1f)
                                targets.trySend(draggedProgress to thumb.itemRange)
                            }

                            try {
                                val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ ->
                                    change.consume()
                                } ?: return@awaitEachGesture
                                update(start.position.y)
                                verticalDrag(start.id) { change ->
                                    update(change.position.y)
                                    change.consume()
                                }
                            } finally {
                                heldThumb = null
                            }
                        }
                    }
                    .drawBehind {
                        val width = ThumbWidth.toPx()
                        val left = (size.width - width) / 2f
                        val shift = heldThumb?.let {
                            val travel = state.layoutInfo.viewportSize.height - it.height
                            travel * (draggedProgress - it.progress)
                        } ?: 0f
                        drawRoundRect(
                            color.copy(alpha = thumbAlpha), Offset(left, shift), Size(width, size.height),
                            CornerRadius(width / 2)
                        )
                    }
            )
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        // Keep the touch target where the gesture began so pointer coordinates stay stable.
        val thumb = if (measurables.isEmpty()) null else
            heldThumb ?: state.thumb(height.toFloat(), 28.dp.toPx())
        if (thumb == null) {
            layout(width, height) {}
        } else {
            val hitWidth = ThumbHitWidth.roundToPx().coerceAtMost(width)
            val hitHeight = thumb.height.roundToInt().coerceAtMost(height)
            val handle = measurables.single().measure(Constraints.fixed(hitWidth, hitHeight))
            layout(width, height) {
                val hitInset = ThumbInset.toPx() - (hitWidth - ThumbWidth.toPx()) / 2f
                val x = (width - hitWidth - hitInset.roundToInt()).coerceAtLeast(0)
                handle.placeRelative(x, thumb.top(height.toFloat()).roundToInt())
            }
        }
    }
}
