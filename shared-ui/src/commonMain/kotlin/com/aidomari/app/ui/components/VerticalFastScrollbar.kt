package com.aidomari.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Interactive vertical fast-scrollbar with a draggable grab handle ("取っ手") for long [LazyColumn] lists.
 *
 * Appears only when [listState] has scrollable content beyond the viewport. Dragging or tapping along
 * the scrollbar jumps immediately across the list while preserving bidirectional sync with manual scroll.
 */
@Composable
fun VerticalFastScrollbar(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    trackTestTag: String = "VerticalFastScrollBar",
    thumbTestTag: String = "VerticalFastScrollThumb",
    bubbleTestTag: String = "VerticalFastScrollBubble",
    itemLabelFormatter: ((index: Int, totalCount: Int) -> String)? = { index, total ->
        "${index + 1} / $total"
    },
) {
    val totalItems by remember(listState) {
        derivedStateOf { listState.layoutInfo.totalItemsCount }
    }
    val canScroll by remember(listState) {
        derivedStateOf { listState.canScrollBackward || listState.canScrollForward }
    }
    if (totalItems <= 0 || !canScroll) return

    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val minThumbHeightPx = with(density) { 48.dp.toPx() }

    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var bubbleHeightPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var activeScrollJob by remember { mutableStateOf<Job?>(null) }

    val scrollFraction by remember(listState) {
        derivedStateOf {
            computeListScrollFraction(
                layoutInfo = listState.layoutInfo,
                canScrollBackward = listState.canScrollBackward,
                canScrollForward = listState.canScrollForward,
            )
        }
    }

    val displayFraction = if (isDragging) dragFraction else scrollFraction

    val thumbHeightPx = if (trackHeightPx <= 0f) {
        minThumbHeightPx
    } else {
        computeThumbHeightPx(
            layoutInfo = listState.layoutInfo,
            trackHeightPx = trackHeightPx,
            minThumbHeightPx = minThumbHeightPx,
        )
    }
    val maxThumbOffsetPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
    val thumbTopPx = (displayFraction * maxThumbOffsetPx).coerceIn(0f, maxThumbOffsetPx)

    val currentThumbTopPx by rememberUpdatedState(thumbTopPx)
    val currentThumbHeightPx by rememberUpdatedState(thumbHeightPx)
    val currentMaxOffsetPx by rememberUpdatedState(maxThumbOffsetPx)
    val currentDisplayFraction by rememberUpdatedState(displayFraction)

    Box(modifier = modifier) {
        if (isDragging && trackHeightPx > 0f && itemLabelFormatter != null) {
            val activeIndex = (dragFraction * (totalItems - 1)).roundToInt().coerceIn(0, totalItems - 1)
            val bubbleY = (thumbTopPx + thumbHeightPx / 2f - bubbleHeightPx / 2f)
                .roundToInt()
                .coerceIn(0, (trackHeightPx.roundToInt() - bubbleHeightPx).coerceAtLeast(0))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 42.dp)
                    .offset { IntOffset(0, bubbleY) }
                    .onSizeChanged { bubbleHeightPx = it.height }
                    .testTag(bubbleTestTag),
            ) {
                Text(
                    text = itemLabelFormatter(activeIndex, totalItems),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        // Generous 36.dp wide touch target strip flush along the right edge
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(36.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat() }
                .pointerInput(listState) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val maxOffset = currentMaxOffsetPx
                        if (maxOffset <= 0f) return@awaitEachGesture

                        val thumbTop = currentThumbTopPx
                        val thumbHeight = currentThumbHeightPx
                        val touchedInsideThumb = down.position.y in thumbTop..(thumbTop + thumbHeight)
                        val grabOffsetInThumb = if (touchedInsideThumb) {
                            down.position.y - thumbTop
                        } else {
                            thumbHeight / 2f
                        }

                        fun fractionForPointerY(y: Float): Float {
                            val newTop = (y - grabOffsetInThumb).coerceIn(0f, maxOffset)
                            return (newTop / maxOffset).coerceIn(0f, 1f)
                        }

                        down.consume()
                        isDragging = true
                        val initialFraction = if (touchedInsideThumb) {
                            currentDisplayFraction
                        } else {
                            fractionForPointerY(down.position.y)
                        }
                        dragFraction = initialFraction
                        if (!touchedInsideThumb) {
                            activeScrollJob?.cancel()
                            activeScrollJob = coroutineScope.launch {
                                scrollListToFraction(listState, initialFraction)
                            }
                        }

                        try {
                            drag(down.id) { change ->
                                change.consume()
                                val nextFraction = fractionForPointerY(change.position.y)
                                dragFraction = nextFraction
                                activeScrollJob?.cancel()
                                activeScrollJob = coroutineScope.launch {
                                    scrollListToFraction(listState, nextFraction)
                                }
                            }
                        } finally {
                            isDragging = false
                        }
                    }
                }
                .testTag(trackTestTag),
        ) {
            if (trackHeightPx > 0f) {
                // Subtle vertical track rail
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 9.dp)
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f),
                            shape = CircleShape,
                        ),
                )

                val thumbHeightDp = with(density) { thumbHeightPx.toDp() }
                val handleWidthDp = if (isDragging) 22.dp else 20.dp
                val gripColor = if (isDragging) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }

                // Grab handle ("取っ手")
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isDragging) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isDragging) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        },
                    ),
                    shadowElevation = if (isDragging) 6.dp else 2.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 2.dp)
                        .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                        .width(handleWidthDp)
                        .height(thumbHeightDp)
                        .testTag(thumbTestTag),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .width(10.dp)
                                    .height(2.dp)
                                    .background(
                                        color = gripColor.copy(alpha = if (isDragging) 0.95f else 0.75f),
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun estimateAverageItemStep(layoutInfo: LazyListLayoutInfo): Float {
    val visibleItems = layoutInfo.visibleItemsInfo
    if (visibleItems.isEmpty()) return 1f
    val first = visibleItems.first()
    val last = visibleItems.last()
    return if (last.index > first.index) {
        ((last.offset - first.offset).toFloat() / (last.index - first.index)).coerceAtLeast(1f)
    } else {
        (first.size + layoutInfo.mainAxisItemSpacing).toFloat().coerceAtLeast(1f)
    }
}

private fun computeThumbHeightPx(
    layoutInfo: LazyListLayoutInfo,
    trackHeightPx: Float,
    minThumbHeightPx: Float,
): Float {
    val totalItems = layoutInfo.totalItemsCount
    if (totalItems <= 0 || layoutInfo.visibleItemsInfo.isEmpty()) {
        return minThumbHeightPx.coerceAtMost(trackHeightPx)
    }
    val avgStep = estimateAverageItemStep(layoutInfo)
    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
    val estimatedTotalHeight = (avgStep * totalItems - layoutInfo.mainAxisItemSpacing)
        .coerceAtLeast(viewportHeight.toFloat())
    val proportional = (viewportHeight.toFloat() / estimatedTotalHeight) * trackHeightPx
    val maxThumbHeight = (trackHeightPx * 0.55f).coerceAtLeast(minThumbHeightPx.coerceAtMost(trackHeightPx))
    return proportional.coerceIn(minThumbHeightPx.coerceAtMost(trackHeightPx), maxThumbHeight)
}

internal fun computeListScrollFraction(
    layoutInfo: LazyListLayoutInfo,
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
): Float {
    val totalItems = layoutInfo.totalItemsCount
    val visibleItems = layoutInfo.visibleItemsInfo
    if (totalItems <= 0 || visibleItems.isEmpty()) return 0f
    if (!canScrollBackward) return 0f
    if (!canScrollForward) return 1f

    val avgStep = estimateAverageItemStep(layoutInfo)
    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
    val estimatedTotalHeight = (avgStep * totalItems - layoutInfo.mainAxisItemSpacing)
        .coerceAtLeast(viewportHeight.toFloat())
    val maxScrollPx = (estimatedTotalHeight - viewportHeight).coerceAtLeast(1f)
    val first = visibleItems.first()
    val scrolledPx = (first.index * avgStep - (first.offset - layoutInfo.viewportStartOffset))
        .coerceAtLeast(0f)
    return (scrolledPx / maxScrollPx).coerceIn(0f, 1f)
}

private suspend fun scrollListToFraction(
    listState: LazyListState,
    fraction: Float,
) {
    val clamped = fraction.coerceIn(0f, 1f)
    val layoutInfo = listState.layoutInfo
    val totalItems = layoutInfo.totalItemsCount
    val visibleItems = layoutInfo.visibleItemsInfo
    if (totalItems <= 0 || visibleItems.isEmpty()) return

    if (clamped <= 0.001f) {
        listState.scrollToItem(0, 0)
        return
    }
    val avgStep = estimateAverageItemStep(layoutInfo)
    if (clamped >= 0.995f) {
        listState.scrollToItem(totalItems - 1, avgStep.roundToInt())
        return
    }

    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
    val estimatedTotalHeight = (avgStep * totalItems - layoutInfo.mainAxisItemSpacing)
        .coerceAtLeast(viewportHeight.toFloat())
    val maxScrollPx = (estimatedTotalHeight - viewportHeight).coerceAtLeast(0f)
    val targetPx = clamped * maxScrollPx
    val targetIndex = (targetPx / avgStep).toInt().coerceIn(0, totalItems - 1)
    val targetOffset = (targetPx - targetIndex * avgStep).roundToInt().coerceAtLeast(0)
    listState.scrollToItem(targetIndex, targetOffset)
}
