package com.aidomari.app.ui.study.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aidomari.app.ui.components.AidomariLinearProgressIndicator
import com.aidomari.app.ui.theme.AidomariTheme
import com.aidomari.app.ui.theme.ThemePreviews

@Composable
fun StudyProgressBar(
    completedCount: Int,
    totalInPart: Int,
    retryCount: Int,
    modifier: Modifier = Modifier,
) {
    val progress = if (totalInPart > 0) {
        (completedCount.toFloat() / totalInPart).coerceIn(0f, 1f)
    } else {
        0f
    }

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        label = "studyProgressBar",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$completedCount / $totalInPart",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (retryCount > 0) {
                Box(
                    modifier = Modifier
                        .background(
                            color = Color(0xFFC62828).copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "復習待ち: $retryCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFC62828),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        AidomariLinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}

@ThemePreviews
@Composable
private fun StudyProgressBarPreview() {
    AidomariTheme {
        StudyProgressBar(
            completedCount = 3,
            totalInPart = 10,
            retryCount = 2,
        )
    }
}
