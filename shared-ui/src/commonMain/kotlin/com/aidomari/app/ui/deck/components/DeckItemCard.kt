package com.aidomari.app.ui.deck.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aidomari.app.ui.components.AidomariLinearProgressIndicator
import com.aidomari.app.ui.deck.DeckWithPartsUiModel
import com.aidomari.app.ui.preview.PreviewSampleData
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.ThemePreviews

@Composable
fun DeckItemCard(
    item: DeckWithPartsUiModel,
    onPartClick: (deckId: String, partIndex: Int) -> Unit,
    onManageCardsClick: () -> Unit,
    onEditDeck: () -> Unit,
    onDeleteDeck: () -> Unit,
    modifier: Modifier = Modifier,
    onRandomStudyClick: (() -> Unit)? = null,
    isExpanded: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
) {
    val deck = item.deck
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
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            // Deck Header: Title, Expand Toggle and Action Buttons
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
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = deck.name,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        onClick = onManageCardsClick,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("ManageCardsButton_${deck.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.List,
                            contentDescription = "Manage Cards",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    var showDeckMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { showDeckMenu = true },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("DeckMoreOptionsButton_${deck.id}")
                                .semantics { contentDescription = "Deck More Options" },
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Deck More Options",
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DropdownMenu(
                            expanded = showDeckMenu,
                            onDismissRequest = { showDeckMenu = false },
                        ) {
                            if (onRandomStudyClick != null && item.activeCardCount > 0) {
                                DropdownMenuItem(
                                    text = { Text("デッキ全体からランダム出題") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Shuffle,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showDeckMenu = false
                                        onRandomStudyClick()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("デッキを編集") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showDeckMenu = false
                                    onEditDeck()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "デッキを削除",
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    showDeckMenu = false
                                    onDeleteDeck()
                                },
                            )
                        }
                    }
                }
            }

            if (item.activeCardCount > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "進捗率: ${(item.masteryRate * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (item.isAllCompleted) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "${item.activeLearnedCardCount} / ${item.activeCardCount} 単語",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    AidomariLinearProgressIndicator(
                        progress = { item.masteryRate },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (item.isAllCompleted) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }

            DeckPartsSection(
                deckId = deck.id,
                parts = item.parts,
                isExpanded = resolvedExpanded,
                showCompletionBadge = true,
                onPartClick = onPartClick,
            )
        }
    }
}

@ThemePreviews
@Composable
private fun DeckItemCardPreview() {
    AidomariTheme {
        DeckItemCard(
            item = PreviewSampleData.sampleDeckWithParts,
            onPartClick = { _, _ -> },
            onManageCardsClick = {},
            onEditDeck = {},
            onDeleteDeck = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}
