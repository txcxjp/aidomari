package com.aidomari.app.ui.deck

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.DeckPart
import com.aidomari.app.domain.model.PastDayDeckType
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class DeckListContentOrderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setOrderSampleContent(isSubjectArchived: Boolean) {
        val part = DeckPart(partIndex = 0, partNumber = 1, startIndex = 0, endIndex = 5, count = 5)
        val deckModel = DeckWithPartsUiModel(
            deck = Deck(id = "deck-1", subjectId = "sub-1", name = "通常デッキA"),
            parts = listOf(DeckPartWithSession(part = part, session = null)),
            totalCardCount = 5,
        )
        val bookmarkModel = BookmarkDeckUiModel(
            deck = Deck(id = "bookmark_sub-1", subjectId = "sub-1", name = "ブックマーク"),
            parts = listOf(DeckPartWithSession(part = part, session = null)),
            totalCount = 5,
        )
        val pastDayModel = PastDayDeckUiModel(
            type = PastDayDeckType.YESTERDAY,
            deck = Deck(id = "past_yesterday_sub-1", subjectId = "sub-1", name = "昨日のカード"),
            parts = listOf(DeckPartWithSession(part = part, session = null)),
            totalCount = 5,
        )

        composeTestRule.setContent {
            DeckListContent(
                subjectName = "英単語",
                decksWithParts = listOf(deckModel),
                bookmarkModel = bookmarkModel,
                pastDayDecks = listOf(pastDayModel),
                randomQuestionCount = 10,
                totalCards = 5,
                isSubjectArchived = isSubjectArchived,
                isSearchActive = false,
                searchQuery = "",
                searchResults = emptyList(),
                isSearching = false,
                onBack = {},
                onSearchQueryChanged = {},
                onSearchActiveChanged = {},
                onClearSearch = {},
                onSearchCardClick = {},
                onToggleBookmark = {},
                onPartClick = { _, _ -> },
                onEditDeck = {},
                onDeleteDeck = {},
                onManageCardsClick = {},
                onAddDeckClick = {},
                onRandomQuestionsClick = {},
                onUnarchiveSubject = {},
                onSpeakText = {},
            )
        }
    }

    @Test
    fun deckListContent_ordersBookmarkThenRandomThenRegularDecksThenPastDayCards() {
        setOrderSampleContent(isSubjectArchived = false)

        val bookmarkTop = composeTestRule.onNodeWithText("ブックマーク").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val randomTop = composeTestRule.onNodeWithText("ランダム出題").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val regularTop = composeTestRule.onNodeWithText("通常デッキA").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val pastDayTop = composeTestRule.onNodeWithTag("PastDayDecksSection").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top

        assertTrue("Expected bookmark above random ($bookmarkTop vs $randomTop)", bookmarkTop < randomTop)
        assertTrue("Expected random above regular deck ($randomTop vs $regularTop)", randomTop < regularTop)
        assertTrue("Expected regular deck above past day cards ($regularTop vs $pastDayTop)", regularTop < pastDayTop)
    }

    @Test
    fun deckListContent_whenArchived_keepsBannerAboveRegularDecksAndHidesVirtualSections() {
        setOrderSampleContent(isSubjectArchived = true)

        val bannerTop = composeTestRule.onNodeWithTag("ArchivedSubjectBanner").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val regularTop = composeTestRule.onNodeWithText("通常デッキA").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue("Expected archived banner above regular deck", bannerTop < regularTop)
        composeTestRule.onNodeWithText("ブックマーク").assertDoesNotExist()
        composeTestRule.onNodeWithText("ランダム出題").assertDoesNotExist()
        composeTestRule.onNodeWithTag("PastDayDecksSection").assertDoesNotExist()
    }
}
