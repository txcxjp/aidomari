package com.aidomari.app.ui.deck.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.ui.deck.BookmarkDeckUiModel
import com.aidomari.app.ui.preview.PreviewSampleData
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.ThemePreviews

@Composable
fun BookmarkDeckCard(
    model: BookmarkDeckUiModel,
    onPartClick: (deckId: String, partIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    isExpanded: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
    onManageCardsClick: (() -> Unit)? = null,
    onEditDeck: ((Deck) -> Unit)? = null,
    onRandomStudyClick: (() -> Unit)? = null,
) {
    val deck = model.deck
    var localExpanded by remember(isExpanded) { mutableStateOf(isExpanded) }
    val resolvedExpanded = if (onToggleExpand != null) isExpanded else localExpanded
    val toggleExpand: () -> Unit = {
        if (onToggleExpand != null) {
            onToggleExpand()
        } else {
            localExpanded = !localExpanded
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (deck.autoSpeak) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Auto-Speak ON",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = toggleExpand)
                            .testTag("DeckExpandToggle_${deck.id}")
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Bookmark Study",
                            tint = Color(0xFFFFB300),
                            modifier = Modifier.size(24.dp),
                        )
                        Text(
                            text = "ブックマーク",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = if (resolvedExpanded) {
                                Icons.Default.KeyboardArrowUp
                            } else {
                                Icons.Default.KeyboardArrowDown
                            },
                            contentDescription = if (resolvedExpanded) "パートを閉じる" else "パートを開く",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                if (onManageCardsClick != null || onEditDeck != null || onRandomStudyClick != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (onManageCardsClick != null) {
                            DeckManageCardsButton(
                                deckId = deck.id,
                                onClick = onManageCardsClick,
                            )
                        }
                        if (onEditDeck != null || onRandomStudyClick != null) {
                            DeckOverflowMenu(
                                deckId = deck.id,
                                showRandomStudyItem = model.activeCount > 0,
                                onRandomStudyClick = onRandomStudyClick,
                                onEditDeck = { onEditDeck?.invoke(deck) },
                                onDeleteDeck = null,
                                contentDescription = "Bookmark More Options",
                            )
                        }
                    }
                }
            }

            DeckPartsSection(
                deckId = deck.id,
                parts = model.parts,
                isExpanded = resolvedExpanded,
                showCompletionBadge = false,
                onPartClick = onPartClick,
            )
        }
    }
}

@ThemePreviews
@Composable
private fun BookmarkDeckCardPreview() {
    AidomariTheme {
        BookmarkDeckCard(
            model = PreviewSampleData.sampleBookmarkDeck,
            onPartClick = { _, _ -> },
            modifier = Modifier.padding(16.dp),
            isExpanded = true,
            onManageCardsClick = {},
            onEditDeck = {},
            onRandomStudyClick = {},
        )
    }
}
