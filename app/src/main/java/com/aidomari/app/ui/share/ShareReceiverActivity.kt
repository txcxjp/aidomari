package com.aidomari.app.ui.share

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aidomari.app.AidomariApp
import com.aidomari.app.MainActivity
import com.aidomari.app.core.privacy.PrivacyFilter
import com.aidomari.app.core.share.DefaultShareArticleFetcher
import com.aidomari.app.core.share.ParsedShareContent
import com.aidomari.app.core.share.ShareArticleFetcher
import com.aidomari.app.core.share.ShareFileContentParser
import com.aidomari.app.core.share.ShareIntentParser
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.ui.theme.AidomariTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ShareReceiverActivity : ComponentActivity() {

    internal var articleFetcher: ShareArticleFetcher = DefaultShareArticleFetcher()
    internal var repositoryOverride: SourceArticleRepository? = null
    private var saveInProgress: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
        val extraSubject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)
        val incomingUri = ShareUriReader.extractUriFromIntent(intent)
        val uriLoader: (suspend () -> Result<ParsedShareContent>)? = if (incomingUri != null) {
            val mimeType = intent.type
            val subject = extraSubject?.toString()
            suspend {
                withContext(Dispatchers.IO) {
                    ShareUriReader.readAndParseUri(
                        contentResolver = contentResolver,
                        uri = incomingUri,
                        fallbackMimeType = mimeType,
                        explicitSubject = subject,
                    )
                }
            }
        } else {
            null
        }
        val textParsed = if (!extraText.isNullOrBlank()) {
            ShareIntentParser.parse(extraText, extraSubject)
        } else {
            null
        }
        val parsed = if (incomingUri != null) {
            ParsedShareContent(
                url = textParsed?.url,
                title = extraSubject?.toString()?.trim().orEmpty()
                    .ifBlank { textParsed?.title.orEmpty() },
                content = textParsed?.content.orEmpty(),
                isUrlOnly = false,
                sourceLabel = ShareUriReader.resolveDisplayName(contentResolver, incomingUri),
            )
        } else {
            textParsed ?: ShareIntentParser.parse(extraText, extraSubject)
        }

        val repository = repositoryOverride ?: (application as AidomariApp).sourceArticleRepository

        setContent {
            AidomariTheme {
                ShareReceiverScreen(
                    parsed = parsed,
                    fetcher = articleFetcher,
                    uriLoader = uriLoader,
                    onSave = { url, title, content, navigateToDigest ->
                        lifecycleScopeLaunchSave(repository, url, title, content, navigateToDigest)
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    private fun lifecycleScopeLaunchSave(
        repository: SourceArticleRepository,
        url: String,
        title: String,
        content: String,
        navigateToDigest: Boolean,
    ) {
        if (saveInProgress) return
        saveInProgress = true

        val app = application as? AidomariApp
        val scope = app?.let { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main) }
            ?: kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)

        scope.launch {
            try {
                val result = repository.ingestArticle(url, title, content)
                if (result.isSuccess) {
                    Toast.makeText(this@ShareReceiverActivity, "愛泊に保存しました", Toast.LENGTH_SHORT).show()
                    if (navigateToDigest) {
                        val mainIntent = Intent(this@ShareReceiverActivity, MainActivity::class.java).apply {
                            putExtra("navigate_to", "browsing_digest")
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(mainIntent)
                    }
                } else {
                    val error = result.exceptionOrNull()?.message ?: "保存に失敗しました"
                    Toast.makeText(this@ShareReceiverActivity, error, Toast.LENGTH_LONG).show()
                }
                finish()
            } finally {
                saveInProgress = false
            }
        }
    }
}

@Composable
fun ShareReceiverScreen(
    parsed: ParsedShareContent,
    fetcher: ShareArticleFetcher,
    onSave: (url: String, title: String, content: String, navigateToDigest: Boolean) -> Unit,
    onDismiss: () -> Unit,
    uriLoader: (suspend () -> Result<ParsedShareContent>)? = null,
) {
    var title by remember(parsed) { mutableStateOf(parsed.title) }
    var content by remember(parsed) { mutableStateOf(parsed.content) }
    var sourceLabel by remember(parsed) { mutableStateOf(parsed.sourceLabel) }
    var isLoading by remember(parsed, uriLoader) { mutableStateOf(parsed.isUrlOnly || uriLoader != null) }
    var isSubmitting by remember(parsed) { mutableStateOf(false) }
    var fetchError by remember(parsed, uriLoader) { mutableStateOf<String?>(null) }

    val parsedUrl = parsed.url
    val fallbackTextUrl = remember(parsed) { "text://share/${System.currentTimeMillis()}" }
    val targetUrl = parsedUrl ?: if (!sourceLabel.isNullOrBlank()) {
        ShareFileContentParser.buildLocalImportUrl(sourceLabel)
    } else {
        fallbackTextUrl
    }
    val domain = if (parsedUrl != null) {
        parsedUrl.substringAfter("://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .let { host ->
                if (host.startsWith("[")) {
                    host.substringAfter("[").substringBefore("]")
                } else {
                    host.substringBefore(":")
                }
            }
            .removePrefix("www.")
    } else {
        "text.share"
    }
    val isExcluded = remember(targetUrl, domain) {
        parsedUrl != null && PrivacyFilter.isExcluded(targetUrl, domain)
    }

    LaunchedEffect(parsed, uriLoader) {
        if (uriLoader != null) {
            isLoading = true
            fetchError = null
            val result = uriLoader()
            if (result.isSuccess) {
                val loaded = result.getOrNull()
                if (loaded != null) {
                    if (loaded.title.isNotBlank()) {
                        title = loaded.title
                    }
                    if (loaded.content.isNotBlank()) {
                        content = loaded.content
                    }
                    sourceLabel = loaded.sourceLabel ?: sourceLabel
                }
            } else {
                fetchError = result.exceptionOrNull()?.message ?: "ファイルの読み込みに失敗しました"
            }
            isLoading = false
        } else if (parsed.isUrlOnly && parsedUrl != null) {
            isLoading = true
            val result = fetcher.fetchArticle(parsedUrl)
            if (result.isSuccess) {
                val fetched = result.getOrNull()
                if (fetched != null) {
                    val fetchedTitle = fetched.title
                    if (!fetchedTitle.isNullOrBlank() && (title.isBlank() || title == "共有記事" || title == domain)) {
                        title = fetchedTitle
                    }
                    content = fetched.content
                }
            } else {
                fetchError = result.exceptionOrNull()?.message ?: "本文の取得に失敗しました"
            }
            isLoading = false
        }
    }

    // Semi-transparent background scrim
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* stop propagation */ },
                )
                .testTag("ShareReceiverCard"),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.BookmarkAdd,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "愛泊に保存",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("ShareCancelButton"),
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "閉じる")
                    }
                }

                // Privacy Warning if excluded
                if (isExcluded) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "プライバシー保護のため、除外対象のドメイン/ページです（保存されません）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                // Fetch Error Banner
                if (fetchError != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ShareFetchErrorBanner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = if (uriLoader != null) "ファイルの読み込みに失敗しました" else "本文の自動取得に失敗しました",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = fetchError ?: "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                // Domain / Source Info
                val activeSourceLabel = sourceLabel
                if (parsed.url != null || !activeSourceLabel.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (parsed.url != null) Icons.Default.Language else Icons.Default.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (parsed.url != null) domain else (activeSourceLabel ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Title Input
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("記事タイトル") },
                    singleLine = true,
                    enabled = !isLoading && !isExcluded,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ShareTitleInput"),
                )

                // Content Preview / Loading State / Manual Input
                if (isLoading) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (uriLoader != null) "ファイルを読み込み中..." else "記事本文を取得中...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (content.isBlank() || fetchError != null) {
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("記事本文 (手動入力またはペースト)") },
                        placeholder = { Text("URLのみ保存する場合は空のままで構いません") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 90.dp, max = 150.dp)
                            .testTag("ShareContentInput"),
                        maxLines = 5,
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ShareContentPreview"),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "本文プレビュー (${content.length} 文字)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = content.take(300) + if (content.length > 300) "..." else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .heightIn(max = 100.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                }

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            if (!isSubmitting && !isExcluded && (content.isNotBlank() || parsed.url != null)) {
                                isSubmitting = true
                                val finalTitle = title.trim().ifBlank { parsed.url ?: sourceLabel ?: "共有記事" }
                                val finalContent = content.trim().ifBlank { "(URL: $targetUrl)" }
                                onSave(targetUrl, finalTitle, finalContent, false)
                            }
                        },
                        enabled = !isLoading && !isSubmitting && !isExcluded && (content.isNotBlank() || parsed.url != null),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ShareSaveButton"),
                    ) {
                        Text(if (content.isBlank() && parsed.url != null) "URLのみ保存" else "保存（後で）")
                    }

                    Button(
                        onClick = {
                            if (!isSubmitting && content.isNotBlank() && !isExcluded) {
                                isSubmitting = true
                                val finalTitle = title.trim().ifBlank { parsed.url ?: sourceLabel ?: "共有記事" }
                                onSave(targetUrl, finalTitle, content.trim(), true)
                            }
                        },
                        enabled = !isLoading && !isSubmitting && !isExcluded && content.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ShareDeckifyButton"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Style,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("今すぐデッキ作成")
                    }
                }
            }
        }
    }
}
