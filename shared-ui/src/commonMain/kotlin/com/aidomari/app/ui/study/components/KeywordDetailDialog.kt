package com.aidomari.app.ui.study.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aidomari.app.core.keyword.FormalNameFormatter
import com.aidomari.app.core.keyword.KeywordEngine
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.util.CardSnoozeCalculator
import com.aidomari.app.ui.platform.PlatformBackHandler
import com.aidomari.app.ui.preview.PreviewSampleData
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.ThemePreviews

@Composable
fun KeywordDetailDialog(
    initialCard: Card?,
    allSubjectCards: List<Card>,
    onDismissRequest: () -> Unit,
    onSpeak: (String) -> Unit,
    modifier: Modifier = Modifier,
    onToggleBookmark: ((Card) -> Unit)? = null,
    onSaveNotes: ((cardId: String, userQuestion: String, userSupplement: String) -> Unit)? = null,
    onDeleteCard: ((cardId: String) -> Unit)? = null,
    onSnoozeCard: ((Card) -> Unit)? = null,
    onUnsnoozeCard: ((Card) -> Unit)? = null,
) {
    if (initialCard == null) return

    val cardStack = remember(initialCard) {
        mutableStateListOf(initialCard)
    }
    var editingCard by remember { mutableStateOf<Card?>(null) }
    var cardToDelete by remember { mutableStateOf<Card?>(null) }

    if (cardStack.isEmpty()) {
        LaunchedEffect(Unit) {
            onDismissRequest()
        }
        return
    }

    val currentCard = cardStack.last()

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // Bind inside Dialog so hardware/system Back intercepts the dialog window's dispatcher.
        PlatformBackHandler(enabled = cardStack.size > 1) {
            if (cardStack.size > 1) {
                cardStack.removeAt(cardStack.lastIndex)
            }
        }

        Surface(
            modifier = modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 560.dp)
                .heightIn(max = 640.dp)
                .testTag("KeywordDetailDialog"),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            KeywordDetailContent(
                currentCard = currentCard,
                cardStackSize = cardStack.size,
                allSubjectCards = allSubjectCards,
                onBackClick = {
                    if (cardStack.size > 1) {
                        cardStack.removeAt(cardStack.lastIndex)
                    }
                },
                onCloseClick = onDismissRequest,
                onKeywordClick = { nextCard -> cardStack.add(nextCard) },
                onSpeak = onSpeak,
                onToggleBookmark = onToggleBookmark?.let { callback ->
                    { card ->
                        val updated = card.copy(isBookmarked = !card.isBookmarked)
                        val idx = cardStack.indexOfFirst { it.id == card.id }
                        if (idx >= 0) {
                            cardStack[idx] = updated
                        }
                        callback(card)
                    }
                },
                onEditNotesClick = if (onSaveNotes != null) {
                    { editingCard = currentCard }
                } else {
                    null
                },
                onDeleteClick = if (onDeleteCard != null) {
                    { cardToDelete = currentCard }
                } else {
                    null
                },
                onSnoozeCard = onSnoozeCard?.let { callback ->
                    { card ->
                        val next = CardSnoozeCalculator.calculateNextSnooze(card.snoozeLevel)
                        val updated = card.copy(
                            snoozedUntil = next.snoozedUntil,
                            snoozeLevel = next.level,
                        )
                        val idx = cardStack.indexOfFirst { it.id == card.id }
                        if (idx >= 0) {
                            cardStack[idx] = updated
                        }
                        callback(card)
                    }
                },
                onUnsnoozeCard = onUnsnoozeCard?.let { callback ->
                    { card ->
                        val updated = card.copy(
                            snoozedUntil = null,
                            snoozeLevel = 0,
                        )
                        val idx = cardStack.indexOfFirst { it.id == card.id }
                        if (idx >= 0) {
                            cardStack[idx] = updated
                        }
                        callback(card)
                    }
                },
            )
        }

        if (editingCard != null) {
            val targetCard = editingCard!!
            CardEditNotesDialog(
                card = targetCard,
                onDismissRequest = { editingCard = null },
                onSave = { question, supplement ->
                    val updated = targetCard.copy(
                        userQuestion = question.trim(),
                        userSupplement = supplement.trim(),
                    )
                    val idx = cardStack.indexOfFirst { it.id == targetCard.id }
                    if (idx >= 0) {
                        cardStack[idx] = updated
                    }
                    editingCard = null
                    onSaveNotes?.invoke(targetCard.id, updated.userQuestion, updated.userSupplement)
                },
            )
        }

        if (cardToDelete != null) {
            val target = cardToDelete!!
            AlertDialog(
                onDismissRequest = { cardToDelete = null },
                title = { Text(text = "カードを削除") },
                text = { Text(text = "「${target.term}」を削除しますか？\nこの操作は取り消せません。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val idToDelete = target.id
                            cardToDelete = null
                            val isLast = cardStack.size <= 1
                            if (!isLast) {
                                cardStack.remove(target)
                            }
                            onDeleteCard?.invoke(idToDelete)
                            if (isLast) {
                                onDismissRequest()
                            }
                        },
                    ) {
                        Text(text = "削除", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { cardToDelete = null }) {
                        Text(text = "キャンセル")
                    }
                },
            )
        }
    }
}

@Composable
fun KeywordDetailContent(
    currentCard: Card,
    cardStackSize: Int,
    allSubjectCards: List<Card>,
    onBackClick: () -> Unit,
    onCloseClick: () -> Unit,
    onKeywordClick: (Card) -> Unit,
    onSpeak: (String) -> Unit,
    modifier: Modifier = Modifier,
    onToggleBookmark: ((Card) -> Unit)? = null,
    onEditNotesClick: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null,
    onSnoozeCard: ((Card) -> Unit)? = null,
    onUnsnoozeCard: ((Card) -> Unit)? = null,
) {
    val scrollState = rememberScrollState()
    val keywordEngine = remember { KeywordEngine() }
    val relatedCards = remember(currentCard, allSubjectCards) {
        keywordEngine.findRelatedCards(currentCard, allSubjectCards)
    }

    // Reset scroll to top when current card in stack changes
    LaunchedEffect(currentCard.id) {
        scrollState.scrollTo(0)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Fixed Dialog Header: Back navigation & Close button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cardStackSize > 1) {
                TextButton(onClick = onBackClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.padding(start = 4.dp))
                    Text(text = "戻る (${cardStackSize - 1})")
                }
            } else {
                Text(
                    text = "関連キーワード詳細",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }

            IconButton(
                onClick = onCloseClick,
                modifier = Modifier.semantics { contentDescription = "Close" },
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                )
            }
        }

        HorizontalDivider()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            // Front word + speaker icon + bookmark + edit notes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = FormalNameFormatter.formatForDisplay(currentCard.term),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onToggleBookmark != null) {
                        IconButton(
                            onClick = { onToggleBookmark(currentCard) },
                            modifier = Modifier.semantics { contentDescription = "Toggle Bookmark" },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = if (currentCard.isBookmarked) "Bookmarked" else "Bookmark",
                                tint = if (currentCard.isBookmarked) {
                                    Color(0xFFFFB300)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                                },
                            )
                        }
                    }

                    IconButton(onClick = { onSpeak(currentCard.term) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Speak",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }

                    if (onEditNotesClick != null || onDeleteClick != null || onSnoozeCard != null || onUnsnoozeCard != null) {
                        var showMoreMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier.semantics { contentDescription = "More Options" },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More Options",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                            ) {
                                if (currentCard.isSnoozed && onUnsnoozeCard != null) {
                                    DropdownMenuItem(
                                        text = { Text("スヌーズを解除") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Snooze,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onUnsnoozeCard(currentCard)
                                        },
                                    )
                                } else if (!currentCard.isSnoozed && onSnoozeCard != null) {
                                    val nextOption = CardSnoozeCalculator.calculateNextSnooze(currentCard.snoozeLevel)
                                    DropdownMenuItem(
                                        text = { Text("しばらく表示しない (${nextOption.durationLabel})") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Snooze,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onSnoozeCard(currentCard)
                                        },
                                    )
                                }
                                if (onEditNotesClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("メモ・疑問点を編集") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            onEditNotesClick()
                                        },
                                    )
                                }
                                if (onDeleteClick != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "カードを削除",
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
                                            showMoreMenu = false
                                            onDeleteClick()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (currentCard.isSnoozed) {
                Spacer(modifier = Modifier.height(6.dp))
                val untilLabel = CardSnoozeCalculator.formatSnoozeUntil(currentCard.snoozedUntil ?: 0L)
                SuggestionChip(
                    onClick = { onUnsnoozeCard?.invoke(currentCard) },
                    label = {
                        Text(
                            text = "スヌーズ中 ($untilLabel) - タップで解除",
                            fontSize = 12.sp,
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Snooze,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    colors = SuggestionChipDefaults.suggestionChipColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        labelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Meaning / Back text with hyperlinked recursive keywords
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            ) {
                KeywordText(
                    text = FormalNameFormatter.formatForDisplay(currentCard.description),
                    candidateCards = allSubjectCards,
                    currentCardId = currentCard.id,
                    onKeywordClick = onKeywordClick,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp),
                    textAlign = TextAlign.Start,
                )
            }

            // User question if present
            if (currentCard.userQuestion.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (onEditNotesClick != null) Modifier.clickable { onEditNotesClick() } else Modifier),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "疑問点・質問",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = currentCard.userQuestion,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // User supplement if present
            if (currentCard.userSupplement.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (onEditNotesClick != null) Modifier.clickable { onEditNotesClick() } else Modifier),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "補足メモ",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = currentCard.userSupplement,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (relatedCards.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                key(currentCard.id) {
                    RelatedItemsSection(
                        relatedCards = relatedCards,
                        onCardClick = onKeywordClick,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@ThemePreviews
@Composable
private fun KeywordDetailContentPreview() {
    AidomariTheme {
        Surface {
            KeywordDetailContent(
                currentCard = PreviewSampleData.sampleCard,
                cardStackSize = 1,
                allSubjectCards = PreviewSampleData.sampleCards,
                onBackClick = {},
                onCloseClick = {},
                onKeywordClick = {},
                onSpeak = {},
                onToggleBookmark = {},
                onEditNotesClick = {},
                onDeleteClick = {},
            )
        }
    }
}
