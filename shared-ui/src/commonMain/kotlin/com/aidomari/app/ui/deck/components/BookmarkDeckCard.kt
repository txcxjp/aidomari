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
) {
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
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = toggleExpand)
                    .testTag("DeckExpandToggle_${model.deck.id}")
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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

            DeckPartsSection(
                deckId = model.deck.id,
                parts = model.parts,
                isExpanded = resolvedExpanded,
                showCompletionBadge = false,
                singlePartLabel = "集中学習をはじめる",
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
        )
    }
}
