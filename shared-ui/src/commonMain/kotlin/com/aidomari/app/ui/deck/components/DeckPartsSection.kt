package com.aidomari.app.ui.deck.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aidomari.app.ui.deck.DeckPartWithSession

/**
 * Selects active parts when expanded, or only the single most recently studied
 * resumable (`isInProgress`) part when collapsed.
 */
fun selectVisibleDeckParts(
    parts: List<DeckPartWithSession>,
    isExpanded: Boolean,
): List<DeckPartWithSession> {
    val activeParts = parts.filter { it.part.count == 0 || it.activeCount > 0 }
    if (isExpanded) return activeParts
    val mostRecentResumable = activeParts
        .filter { it.isInProgress }
        .maxWithOrNull(
            compareBy<DeckPartWithSession> { it.session?.lastStudiedAt ?: 0L }
                .thenBy { it.part.partIndex },
        )
    return listOfNotNull(mostRecentResumable)
}

/**
 * Shared part list section used by both regular decks and the bookmark deck.
 */
@Composable
fun DeckPartsSection(
    deckId: String,
    parts: List<DeckPartWithSession>,
    isExpanded: Boolean,
    showCompletionBadge: Boolean,
    onPartClick: (deckId: String, partIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    singlePartLabel: String? = null,
    topSpacing: Dp = 10.dp,
) {
    val activeParts = parts.filter { it.part.count == 0 || it.activeCount > 0 }
    val visibleParts = selectVisibleDeckParts(parts = parts, isExpanded = isExpanded)
    if (visibleParts.isEmpty()) return

    Column(modifier = modifier) {
        if (topSpacing > 0.dp) {
            Spacer(modifier = Modifier.height(topSpacing))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            visibleParts.forEach { partWithSession ->
                val part = partWithSession.part
                val session = partWithSession.session
                val title = if (singlePartLabel != null && activeParts.size <= 1) {
                    singlePartLabel
                } else {
                    part.displayName
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPartClick(deckId, part.partIndex) },
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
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
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF2E7D32).copy(alpha = 0.15f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = Color(0xFF2E7D32),
                                                modifier = Modifier.height(14.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "完了",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF2E7D32),
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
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
            }
        }
    }
}
