package com.aidomari.app.ui.study.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Shared top bar for study cards: audio + bookmark indicator on the left,
 * and an optional card-scoped pencil menu on the right.
 */
@Composable
internal fun CardFaceHeader(
    isBookmarked: Boolean,
    onSpeak: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onToggleBookmark: (() -> Unit)? = null,
    onEditNotes: (() -> Unit)? = null,
    onSnoozeCard: (() -> Unit)? = null,
    snoozeDurationLabel: String? = null,
    onDeleteCard: (() -> Unit)? = null,
) {
    val hasMenu = onEditNotes != null ||
        (onSnoozeCard != null && snoozeDurationLabel != null) ||
        onDeleteCard != null

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (onToggleBookmark != null) 0.dp else 4.dp),
        ) {
            if (onSpeak != null) {
                IconButton(onClick = onSpeak) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Speak",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (onToggleBookmark != null) {
                IconButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (isBookmarked) {
                            Icons.Default.Star
                        } else {
                            Icons.Outlined.StarBorder
                        },
                        contentDescription = "Bookmark",
                        tint = if (isBookmarked) {
                            Color(0xFFFFB300)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            } else if (isBookmarked) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "Bookmarked",
                    tint = Color(0xFFFFB300),
                    modifier = Modifier.padding(4.dp),
                )
            }
        }

        if (hasMenu) {
            var showMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.testTag("CardMenuButton"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Card Options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                ) {
                    if (onEditNotes != null) {
                        DropdownMenuItem(
                            text = { Text("メモ・疑問点を編集") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showMenu = false
                                onEditNotes()
                            },
                        )
                    }

                    if (onSnoozeCard != null && snoozeDurationLabel != null) {
                        DropdownMenuItem(
                            text = { Text("しばらく表示しない ($snoozeDurationLabel)") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Snooze,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                showMenu = false
                                onSnoozeCard()
                            },
                        )
                    }

                    if (onDeleteCard != null) {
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
                                showMenu = false
                                onDeleteCard()
                            },
                        )
                    }
                }
            }
        }
    }
}
