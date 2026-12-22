package com.aidomari.app.ui.notice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aidomari.app.core.notice.AppNotice
import com.aidomari.app.core.notice.AppNoticeStore
import com.aidomari.app.core.notice.NoticeAction
import com.aidomari.app.core.notice.NoticeCategory
import com.aidomari.app.core.notice.NoticeSeverity
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticeListScreen(
    noticeStore: AppNoticeStore,
    onBack: () -> Unit,
    onActionClick: (NoticeAction) -> Unit,
    modifier: Modifier = Modifier,
    isSugorokuAvailable: Boolean = true,
) {
    val notices by noticeStore.notices.collectAsState()
    val unreadCount by noticeStore.unreadCount.collectAsState()
    var selectedCategory by remember { mutableStateOf<NoticeCategory?>(null) }
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    val filteredNotices = remember(notices, selectedCategory) {
        if (selectedCategory == null) notices else notices.filter { it.category == selectedCategory }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("お知らせ", fontWeight = FontWeight.Bold)
                        if (unreadCount > 0) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.errorContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "${unreadCount}件未読",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("NoticeBackButton"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "戻る",
                        )
                    }
                },
                actions = {
                    if (unreadCount > 0) {
                        IconButton(
                            onClick = { noticeStore.markAllAsRead() },
                            modifier = Modifier.testTag("NoticeMarkAllReadButton"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = "すべて既読にする",
                            )
                        }
                    }
                    if (notices.isNotEmpty()) {
                        IconButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag("NoticeClearAllButton"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "すべて削除",
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            NoticeFilterChipRow(
                notices = notices,
                selectedCategory = selectedCategory,
                onSelectCategory = { selectedCategory = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            if (filteredNotices.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Notifications,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.outline,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (selectedCategory == null) {
                                "お知らせはまだありません"
                            } else {
                                "このカテゴリのお知らせはありません"
                            },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "カード作成の結果や中断理由などが、ここに記録されます。",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filteredNotices, key = { it.id }) { notice ->
                        val isExpanded = notice.id in expandedIds
                        NoticeItemCard(
                            notice = notice,
                            isExpanded = isExpanded,
                            isSugorokuAvailable = isSugorokuAvailable,
                            onToggleExpand = {
                                noticeStore.markAsRead(notice.id)
                                expandedIds = if (isExpanded) {
                                    expandedIds - notice.id
                                } else {
                                    expandedIds + notice.id
                                }
                            },
                            onCopyDetail = { detail ->
                                clipboardManager.setText(AnnotatedString(detail))
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("詳細をコピーしました")
                                }
                            },
                            onAction = { action ->
                                noticeStore.markAsRead(notice.id)
                                onActionClick(action)
                            },
                            onDelete = {
                                noticeStore.deleteNotice(notice.id)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("お知らせをすべて削除しますか？") },
            text = { Text("これまでに記録されたお知らせ履歴（${notices.size}件）がすべて削除されます。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        noticeStore.clearAll()
                        showClearConfirm = false
                    },
                ) {
                    Text("削除する", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("キャンセル")
                }
            },
        )
    }
}

@Composable
private fun NoticeFilterChipRow(
    notices: List<AppNotice>,
    selectedCategory: NoticeCategory?,
    onSelectCategory: (NoticeCategory?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selectedCategory == null,
            onClick = { onSelectCategory(null) },
            label = { Text("すべて (${notices.size})", fontSize = 12.sp) },
        )
        listOf(
            NoticeCategory.CARD_GENERATION to "カード作成",
            NoticeCategory.SUGOROKU to "すごろく",
            NoticeCategory.STUDY_GUIDE to "学習",
            NoticeCategory.SYSTEM to "お知らせ",
        ).forEach { (category, label) ->
            val count = notices.count { it.category == category }
            FilterChip(
                selected = selectedCategory == category,
                onClick = { onSelectCategory(category) },
                label = { Text("$label ($count)", fontSize = 12.sp) },
            )
        }
    }
}

@Composable
private fun NoticeItemCard(
    notice: AppNotice,
    isExpanded: Boolean,
    isSugorokuAvailable: Boolean,
    onToggleExpand: () -> Unit,
    onCopyDetail: (String) -> Unit,
    onAction: (NoticeAction) -> Unit,
    onDelete: () -> Unit,
) {
    val containerColor = when (notice.severity) {
        NoticeSeverity.ERROR -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
        NoticeSeverity.WARNING -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
        NoticeSeverity.SUCCESS -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        NoticeSeverity.INFO -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val iconColor = when (notice.severity) {
        NoticeSeverity.ERROR -> MaterialTheme.colorScheme.error
        NoticeSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
        NoticeSeverity.SUCCESS -> MaterialTheme.colorScheme.primary
        NoticeSeverity.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val severityIcon = when (notice.severity) {
        NoticeSeverity.ERROR -> Icons.Default.Error
        NoticeSeverity.WARNING -> Icons.Default.Warning
        NoticeSeverity.SUCCESS -> Icons.Default.CheckCircle
        NoticeSeverity.INFO -> Icons.Default.Info
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleExpand() }
            .testTag("NoticeCard_${notice.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    if (!notice.isRead) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Icon(
                        imageVector = severityIcon,
                        contentDescription = null,
                        tint = iconColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = categoryDisplayName(notice.category),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatTimestamp(notice.createdAt),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "このお知らせを削除",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = notice.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (notice.isRead) FontWeight.SemiBold else FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = notice.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val detail = notice.detailText
            AnimatedVisibility(visible = isExpanded && !detail.isNullOrBlank()) {
                if (!detail.isNullOrBlank()) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    lineHeight = 19.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(
                                        onClick = { onCopyDetail(detail) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("詳細をコピー", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val visibleAction = notice.action?.takeUnless {
                it is NoticeAction.OpenSugorokuMap && !isSugorokuAvailable
            }
            if (!detail.isNullOrBlank() || visibleAction != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!detail.isNullOrBlank()) {
                        TextButton(
                            onClick = onToggleExpand,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isExpanded) "詳細を閉じる" else "詳細を見る", fontSize = 12.sp)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    visibleAction?.let { action ->
                        OutlinedButton(
                            onClick = { onAction(action) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text(actionButtonLabel(action), fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun categoryDisplayName(category: NoticeCategory): String = when (category) {
    NoticeCategory.CARD_GENERATION -> "カード作成"
    NoticeCategory.SUGOROKU -> "すごろく"
    NoticeCategory.STUDY_GUIDE -> "学習"
    NoticeCategory.SYSTEM -> "お知らせ"
}

private fun actionButtonLabel(action: NoticeAction): String = when (action) {
    NoticeAction.OpenBrowsingDigest -> "自動デッキ作成を開く"
    NoticeAction.OpenSugorokuMap -> "すごろくを見る"
    is NoticeAction.OpenSubjectDecks -> "デッキ一覧を開く"
    is NoticeAction.OpenStudyDeck -> "学習を始める"
}

private val NOTICE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd HH:mm")

private fun formatTimestamp(epochMillis: Long): String = runCatching {
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(NOTICE_TIME_FORMATTER)
}.getOrDefault("")
