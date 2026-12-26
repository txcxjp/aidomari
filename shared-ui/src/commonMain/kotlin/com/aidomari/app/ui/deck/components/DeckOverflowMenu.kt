package com.aidomari.app.ui.deck.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Shared card-management icon button for regular decks and the bookmark deck.
 */
@Composable
fun DeckManageCardsButton(
    deckId: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(36.dp)
            .testTag("ManageCardsButton_$deckId"),
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.List,
            contentDescription = "Manage Cards",
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Shared 3-dot overflow menu for decks and the bookmark deck.
 */
@Composable
fun DeckOverflowMenu(
    deckId: String,
    showRandomStudyItem: Boolean,
    onEditDeck: () -> Unit,
    modifier: Modifier = Modifier,
    onRandomStudyClick: (() -> Unit)? = null,
    onDeleteDeck: (() -> Unit)? = null,
    contentDescription: String = "Deck More Options",
) {
    var showDeckMenu by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        IconButton(
            onClick = { showDeckMenu = true },
            modifier = Modifier
                .size(36.dp)
                .testTag("DeckMoreOptionsButton_$deckId")
                .semantics { this.contentDescription = contentDescription },
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DropdownMenu(
            expanded = showDeckMenu,
            onDismissRequest = { showDeckMenu = false },
        ) {
            if (showRandomStudyItem && onRandomStudyClick != null) {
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
            if (onDeleteDeck != null) {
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
