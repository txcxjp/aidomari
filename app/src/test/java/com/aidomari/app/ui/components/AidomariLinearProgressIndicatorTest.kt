package com.aidomari.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Color as AndroidColor

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class AidomariLinearProgressIndicatorTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun hidesTrailingStopIndicatorDot_whilePreservingProgressSemantics() {
        composeTestRule.setContent {
            Column(verticalArrangement = Arrangement.spacedBy(48.dp)) {
                LinearProgressIndicator(
                    progress = { 0.25f },
                    modifier = Modifier
                        .width(200.dp)
                        .height(8.dp)
                        .testTag("DefaultBar"),
                    color = Color.Red,
                    trackColor = Color.Blue,
                )
                AidomariLinearProgressIndicator(
                    progress = { 0.25f },
                    modifier = Modifier
                        .width(200.dp)
                        .height(8.dp)
                        .testTag("AidomariBar"),
                    color = Color.Red,
                    trackColor = Color.Blue,
                )
                AidomariLinearProgressIndicator(
                    progress = { 0f },
                    modifier = Modifier
                        .width(200.dp)
                        .height(8.dp)
                        .testTag("ZeroBar"),
                    color = Color.Red,
                    trackColor = Color.Blue,
                )
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("AidomariBar")
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.25f, 0f..1f))

        val fullBitmap = composeTestRule.runOnUiThread {
            val rootView = composeTestRule.activity.window.decorView
            Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888).also {
                rootView.draw(Canvas(it))
            }
        }

        val defaultRightHalfRedCount = countRedPixels(fullBitmap, "DefaultBar", startFromHalf = true)
        val aidomariRightHalfRedCount = countRedPixels(fullBitmap, "AidomariBar", startFromHalf = true)
        val zeroBarRedCount = countRedPixels(fullBitmap, "ZeroBar", startFromHalf = false)

        assertTrue(
            "Expected Material 3 default LinearProgressIndicator to render trailing stop dot",
            defaultRightHalfRedCount > 0,
        )
        assertEquals(
            "Expected AidomariLinearProgressIndicator to omit trailing stop dot",
            0,
            aidomariRightHalfRedCount,
        )
        assertEquals(
            "Expected AidomariLinearProgressIndicator at 0f to render zero indicator pixels",
            0,
            zeroBarRedCount,
        )
    }

    private fun countRedPixels(bitmap: Bitmap, tag: String, startFromHalf: Boolean): Int {
        val bounds = composeTestRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        val left = bounds.left.toInt().coerceIn(0, bitmap.width - 1)
        val right = bounds.right.toInt().coerceIn(left + 1, bitmap.width)
        val top = bounds.top.toInt().coerceIn(0, bitmap.height - 1)
        val bottom = bounds.bottom.toInt().coerceIn(top + 1, bitmap.height)
        val startX = if (startFromHalf) (left + right) / 2 else left

        var redCount = 0
        for (y in top until bottom) {
            for (x in startX until right) {
                val pixel = bitmap.getPixel(x, y)
                if (AndroidColor.red(pixel) > 180 && AndroidColor.blue(pixel) < 80) {
                    redCount++
                }
            }
        }
        return redCount
    }
}
