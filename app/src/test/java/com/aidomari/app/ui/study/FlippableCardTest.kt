package com.aidomari.app.ui.study

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.aidomari.app.ui.study.components.CardSwipeDirection
import com.aidomari.app.ui.study.components.FlippableCard
import com.aidomari.app.ui.study.components.FlippableCardState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlippableCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun flippableCard_tapOnFront_doesNotFlip() {
        var flipped = false
        composeTestRule.setContent {
            FlippableCard(
                isFlipped = false,
                onFlip = { flipped = true },
                onDone = {},
                onRetry = {},
                modifier = Modifier
                    .size(300.dp)
                    .testTag("FlippableCardNode"),
                frontContent = { Text("Front Content") },
                backContent = { Text("Back Content") },
            )
        }

        composeTestRule.onNodeWithTag("FlippableCardNode").performClick()
        composeTestRule.waitForIdle()

        assertFalse(flipped)
    }

    @Test
    fun flippableCard_tapOnBack_doesNotFlipBackToFront() {
        var flipped = false
        composeTestRule.setContent {
            FlippableCard(
                isFlipped = true,
                onFlip = { flipped = true },
                onDone = {},
                onRetry = {},
                modifier = Modifier
                    .size(300.dp)
                    .testTag("FlippableCardNode"),
                frontContent = { Text("Front Content") },
                backContent = { Text("Back Content") },
            )
        }

        composeTestRule.onNodeWithTag("FlippableCardNode").performClick()
        composeTestRule.waitForIdle()

        assertFalse(flipped)
    }

    @Test
    fun flippableCard_horizontalSwipeOnFront_flipsCard() {
        var flipped = false
        composeTestRule.setContent {
            FlippableCard(
                isFlipped = false,
                onFlip = { flipped = true },
                onDone = {},
                onRetry = {},
                modifier = Modifier
                    .size(300.dp)
                    .testTag("FlippableCardNode"),
                frontContent = { Text("Front Content") },
                backContent = { Text("Back Content") },
            )
        }

        composeTestRule.onNodeWithTag("FlippableCardNode").performTouchInput {
            swipeRight()
        }
        composeTestRule.waitForIdle()

        assertTrue(flipped)
    }

    @Test
    fun flippableCard_programmaticDismissDone_animatesBeforeCallback_andGuardsDuplicates() {
        val state = FlippableCardState()
        var doneCount = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            FlippableCard(
                isFlipped = true,
                onFlip = {},
                onDone = { doneCount++ },
                onRetry = {},
                state = state,
                modifier = Modifier
                    .size(300.dp)
                    .testTag("FlippableCardNode"),
                frontContent = { Text("Front Content") },
                backContent = { Text("Back Content") },
            )
        }
        composeTestRule.mainClock.advanceTimeBy(350L)

        composeTestRule.runOnUiThread {
            Snapshot.withMutableSnapshot {
                state.dismiss(CardSwipeDirection.DONE)
                state.dismiss(CardSwipeDirection.DONE)
                state.dismiss(CardSwipeDirection.RETRY)
            }
        }
        // Mid-animation: Done overlay badge appears and callback hasn't fired yet
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(96L)
        assertEquals(0, doneCount)
        composeTestRule.onNodeWithText("覚えた").assertExists()

        // Complete animation -> callback fires exactly once
        composeTestRule.mainClock.advanceTimeBy(200L)
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        assertEquals(1, doneCount)
    }

    @Test
    fun flippableCard_programmaticDismissRetry_animatesBeforeCallback() {
        val state = FlippableCardState()
        var retryCount = 0

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            FlippableCard(
                isFlipped = true,
                onFlip = {},
                onDone = {},
                onRetry = { retryCount++ },
                state = state,
                modifier = Modifier
                    .size(300.dp)
                    .testTag("FlippableCardNode"),
                frontContent = { Text("Front Content") },
                backContent = { Text("Back Content") },
            )
        }
        composeTestRule.mainClock.advanceTimeBy(350L)

        composeTestRule.runOnUiThread {
            Snapshot.withMutableSnapshot {
                state.dismiss(CardSwipeDirection.RETRY)
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(96L)
        assertEquals(0, retryCount)
        composeTestRule.onNodeWithText("もう一度").assertExists()

        composeTestRule.mainClock.advanceTimeBy(200L)
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        assertEquals(1, retryCount)
    }
}
