package com.aidomari.app.ui.deck.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aidomari.app.ui.deck.DeckPartWithSession
import kotlinx.coroutines.flow.first

private const val DECK_EXPAND_ANIM_MS = 220
private const val DECK_COLLAPSE_ANIM_MS = 180
private const val INITIAL_SYNC_EXPAND_PARTS = 16
private const val PROGRESSIVE_EXPAND_BATCH_SIZE = 16

private val PartCardShape = RoundedCornerShape(10.dp)
private val CompletedBadgeShape = RoundedCornerShape(6.dp)
private val CompletedGreen = Color(0xFF2E7D32)
private val CompletedBadgeBackground = Color(0x262E7D32)

private val DeckExpandEnterTransition =
    expandVertically(
        animationSpec = tween(durationMillis = DECK_EXPAND_ANIM_MS, easing = FastOutSlowInEasing),
        expandFrom = Alignment.Top,
    ) + fadeIn(
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
    )

private val DeckExpandExitTransition =
    shrinkVertically(
        animationSpec = tween(durationMillis = DECK_COLLAPSE_ANIM_MS, easing = FastOutSlowInEasing),
        shrinkTowards = Alignment.Top,
    ) + fadeOut(
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
    )

/**
 * Selects active parts when expanded, or only the single anchored part
 * (most recent in-progress part, or next uncompleted part after a completed one)
 * when collapsed.
 */
fun selectVisibleDeckParts(
    parts: List<DeckPartWithSession>,
    isExpanded: Boolean,
): List<DeckPartWithSession> {
    val partitioned = partitionDeckParts(parts)
    return if (isExpanded) {
        partitioned.partsBeforeResumable +
            listOfNotNull(partitioned.resumablePart) +
            partitioned.partsAfterResumable
    } else {
        listOfNotNull(partitioned.resumablePart)
    }
}

internal data class PartitionedDeckParts(
    val partsBeforeResumable: List<DeckPartWithSession>,
    val resumablePart: DeckPartWithSession?,
    val partsAfterResumable: List<DeckPartWithSession>,
) {
    val hasAnyParts: Boolean
        get() = partsBeforeResumable.isNotEmpty() || resumablePart != null || partsAfterResumable.isNotEmpty()

    val expandablePartsCount: Int
        get() = partsBeforeResumable.size + partsAfterResumable.size
}

internal fun partitionDeckParts(parts: List<DeckPartWithSession>): PartitionedDeckParts {
    val activeParts = parts.filter { it.part.count == 0 || it.activeCount > 0 }
    if (activeParts.isEmpty()) {
        return PartitionedDeckParts(emptyList(), null, emptyList())
    }
    val anchoredPart = findCollapsedAnchoredPart(
        activeParts = activeParts,
        hasAnyCompleted = parts.any { it.isCompleted },
    ) ?: return PartitionedDeckParts(emptyList(), null, activeParts)

    val anchoredIdx = activeParts.indexOfFirst { it.part.partIndex == anchoredPart.part.partIndex }
    return PartitionedDeckParts(
        partsBeforeResumable = activeParts.subList(0, anchoredIdx),
        resumablePart = anchoredPart,
        partsAfterResumable = activeParts.subList(anchoredIdx + 1, activeParts.size),
    )
}

private fun findCollapsedAnchoredPart(
    activeParts: List<DeckPartWithSession>,
    hasAnyCompleted: Boolean,
): DeckPartWithSession? {
    val mostRecentInProgress = activeParts
        .filter { it.isInProgress }
        .maxWithOrNull(
            compareBy<DeckPartWithSession> { it.session?.lastStudiedAt ?: 0L }
                .thenBy { it.part.partIndex },
        )
    if (mostRecentInProgress != null) return mostRecentInProgress
    if (!hasAnyCompleted) return null

    val lastCompletedIdx = activeParts.indexOfLast { it.isCompleted }
    val afterLastCompleted = if (lastCompletedIdx >= 0) {
        activeParts.drop(lastCompletedIdx + 1).firstOrNull { !it.isCompleted }
    } else {
        null
    }
    return afterLastCompleted ?: activeParts.firstOrNull { !it.isCompleted }
}

@Composable
internal fun rememberDeckExpandState(
    isExpanded: Boolean,
    onToggleExpand: (() -> Unit)?,
): Pair<Boolean, () -> Unit> {
    if (onToggleExpand != null) {
        return isExpanded to onToggleExpand
    }
    var localExpanded by remember(isExpanded) { mutableStateOf(isExpanded) }
    val toggle = remember { { localExpanded = !localExpanded } }
    return localExpanded to toggle
}

@Composable
internal fun DeckExpandChevron(
    isExpanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val rotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = DECK_EXPAND_ANIM_MS, easing = FastOutSlowInEasing),
        label = "DeckExpandChevronRotation",
    )
    Icon(
        imageVector = Icons.Default.KeyboardArrowDown,
        contentDescription = if (isExpanded) "パートを閉じる" else "パートを開く",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .size(22.dp)
            .graphicsLayer { rotationZ = rotation },
    )
}

/**
 * Shared animated part list section used by both regular decks and the bookmark deck.
 * Keeps the most recent resumable part anchored when collapsed, animates remaining parts cleanly,
 * and defers mounting large off-screen part tails until after the expand animation settles.
 */
@Composable
fun DeckPartsSection(
    deckId: String,
    parts: List<DeckPartWithSession>,
    isExpanded: Boolean,
    showCompletionBadge: Boolean,
    onPartClick: (deckId: String, partIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    topSpacing: Dp = 10.dp,
) {
    val partitioned = remember(parts) { partitionDeckParts(parts) }
    if (!partitioned.hasAnyParts) return

    val expandTransitionState = remember(deckId) { MutableTransitionState(isExpanded) }
    expandTransitionState.targetState = isExpanded

    val totalExpandable = partitioned.expandablePartsCount
    var expandableRenderLimit by remember(deckId) {
        mutableIntStateOf(if (isExpanded) totalExpandable else INITIAL_SYNC_EXPAND_PARTS)
    }

    LaunchedEffect(deckId, isExpanded, totalExpandable) {
        if (isExpanded) {
            if (expandableRenderLimit < totalExpandable) {
                snapshotFlow { expandTransitionState.isIdle && expandTransitionState.currentState }
                    .first { it }
                while (expandableRenderLimit < totalExpandable) {
                    withFrameNanos { }
                    expandableRenderLimit = (expandableRenderLimit + PROGRESSIVE_EXPAND_BATCH_SIZE)
                        .coerceAtMost(totalExpandable)
                }
            }
        } else {
            snapshotFlow { expandTransitionState.isIdle && !expandTransitionState.currentState }
                .first { it }
            expandableRenderLimit = INITIAL_SYNC_EXPAND_PARTS
        }
    }

    val effectiveLimit = if (isExpanded) expandableRenderLimit else INITIAL_SYNC_EXPAND_PARTS
    val beforeCount = minOf(partitioned.partsBeforeResumable.size, effectiveLimit)
    val remainingBudget = (effectiveLimit - beforeCount).coerceAtLeast(0)
    val afterCount = minOf(partitioned.partsAfterResumable.size, remainingBudget)

    val hasResumable = partitioned.resumablePart != null

    Column(
        modifier = modifier.let { base ->
            if (hasResumable && topSpacing > 0.dp) base.padding(top = topSpacing) else base
        },
    ) {
        if (partitioned.partsBeforeResumable.isNotEmpty()) {
            AnimatedVisibility(
                visibleState = expandTransitionState,
                enter = DeckExpandEnterTransition,
                exit = DeckExpandExitTransition,
            ) {
                Column(
                    modifier = Modifier.padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (idx in 0 until beforeCount) {
                        val partWithSession = partitioned.partsBeforeResumable[idx]
                        key(partWithSession.part.partIndex) {
                            DeckPartRow(
                                deckId = deckId,
                                partWithSession = partWithSession,
                                showCompletionBadge = showCompletionBadge,
                                onPartClick = onPartClick,
                            )
                        }
                    }
                }
            }
        }

        if (partitioned.resumablePart != null) {
            key(partitioned.resumablePart.part.partIndex) {
                DeckPartRow(
                    deckId = deckId,
                    partWithSession = partitioned.resumablePart,
                    showCompletionBadge = showCompletionBadge,
                    onPartClick = onPartClick,
                )
            }
        }

        if (partitioned.partsAfterResumable.isNotEmpty()) {
            AnimatedVisibility(
                visibleState = expandTransitionState,
                enter = DeckExpandEnterTransition,
                exit = DeckExpandExitTransition,
            ) {
                val extraTopPadding = when {
                    hasResumable -> 6.dp
                    topSpacing > 0.dp -> topSpacing
                    else -> 0.dp
                }
                Column(
                    modifier = Modifier.padding(top = extraTopPadding),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (idx in 0 until afterCount) {
                        val partWithSession = partitioned.partsAfterResumable[idx]
                        key(partWithSession.part.partIndex) {
                            DeckPartRow(
                                deckId = deckId,
                                partWithSession = partWithSession,
                                showCompletionBadge = showCompletionBadge,
                                onPartClick = onPartClick,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckPartRow(
    deckId: String,
    partWithSession: DeckPartWithSession,
    showCompletionBadge: Boolean,
    onPartClick: (deckId: String, partIndex: Int) -> Unit,
) {
    val part = partWithSession.part
    val session = partWithSession.session

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("DeckPartRow_${deckId}_${part.partIndex}")
            .clip(PartCardShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onPartClick(deckId, part.partIndex) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = part.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${partWithSession.activeCount} 枚",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                showCompletionBadge && session?.isCompleted == true -> {
                    Row(
                        modifier = Modifier
                            .clip(CompletedBadgeShape)
                            .background(CompletedBadgeBackground)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = CompletedGreen,
                            modifier = Modifier.height(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "完了",
                            style = MaterialTheme.typography.labelSmall,
                            color = CompletedGreen,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                session != null && !session.isCompleted -> {
                    val displayCompleted = session.currentCardIndex.coerceAtMost(partWithSession.activeCount)
                    DeckResumeBadge(
                        completedCount = displayCompleted,
                        totalCount = partWithSession.activeCount,
                    )
                }
                else -> {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}
