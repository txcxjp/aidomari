package com.aidomari.app.ui.study.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aidomari.app.core.keyword.FormalNameFormatter
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.ui.preview.PreviewSampleData
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.ThemePreviews
import com.aidomari.app.domain.model.Card as DomainCard

@Composable
fun CardFaceFront(
    card: DomainCard,
    onSpeak: () -> Unit,
    modifier: Modifier = Modifier,
    studyDirection: StudyDirection = StudyDirection.TERM_TO_DESCRIPTION,
    onToggleBookmark: (() -> Unit)? = null,
    onEditNotes: (() -> Unit)? = null,
    onSnoozeCard: (() -> Unit)? = null,
    snoozeDurationLabel: String? = null,
    onDeleteCard: (() -> Unit)? = null,
) {
    val isDescriptionFirst = studyDirection == StudyDirection.DESCRIPTION_TO_TERM
    val promptText = FormalNameFormatter.formatForDisplay(
        if (isDescriptionFirst) card.description else card.term,
    )
    val (promptFontSize, promptLineHeight) = when {
        promptText.length <= 14 -> 32.sp to 40.sp
        promptText.length <= 28 -> 26.sp to 34.sp
        promptText.length <= 55 -> 21.sp to 30.sp
        else -> 18.sp to 27.sp
    }
    val promptTextAlign = if (promptText.length > 55) TextAlign.Start else TextAlign.Center
    val scrollState = rememberScrollState()

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        CardFaceHeader(
            isBookmarked = card.isBookmarked,
            onSpeak = onSpeak,
            modifier = Modifier.align(Alignment.TopCenter),
            onToggleBookmark = onToggleBookmark,
            onEditNotes = onEditNotes,
            onSnoozeCard = onSnoozeCard,
            snoozeDurationLabel = snoozeDurationLabel,
            onDeleteCard = onDeleteCard,
        )

        // Center content: prompt word/meaning and question
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 48.dp)
                .verticalScroll(scrollState, enabled = scrollState.maxValue > 0),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = promptText,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                ),
                textAlign = promptTextAlign,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = if (promptText.length > 55) Modifier.fillMaxWidth() else Modifier,
            )

            if (card.userQuestion.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Text(
                        text = card.userQuestion,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // Bottom hint
        Text(
            text = "左右スワイプまたは音量キーでめくる",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp),
        )
    }
}

@ThemePreviews
@Composable
private fun CardFaceFrontPreview() {
    AidomariTheme {
        CardFaceFront(
            card = PreviewSampleData.sampleCard,
            onSpeak = {},
            studyDirection = StudyDirection.TERM_TO_DESCRIPTION,
            onEditNotes = {},
        )
    }
}
