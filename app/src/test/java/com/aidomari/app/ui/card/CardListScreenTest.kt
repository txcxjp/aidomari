package com.aidomari.app.ui.card

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CardListScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var fakeRepository: FakeTestCardRepository
    private lateinit var viewModel: CardListViewModel

    private val deck = Deck(
        id = "deck-1",
        subjectId = "sub-1",
        name = "英検準1級",
        splitSize = 50,
    )

    private val initialCard = Card(
        id = "card-1",
        deckId = "deck-1",
        term = "Abundant",
        description = "豊富な",
        userQuestion = "同義語は？",
        userSupplement = "plentiful",
        isBookmarked = false,
    )

    @Before
    fun setup() {
        fakeRepository = FakeTestCardRepository(deck, mutableListOf(initialCard))
        viewModel = CardListViewModel("deck-1", fakeRepository)
    }

    @Test
    fun displaysDeckNameAndCardContent() {
        composeTestRule.setContent {
            CardListScreen(
                viewModel = viewModel,
                onBack = {},
            )
        }

        composeTestRule.onNodeWithText("カード管理").assertIsDisplayed()
        composeTestRule.onNodeWithText("英検準1級 (1枚)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Abundant").assertIsDisplayed()
        composeTestRule.onNodeWithText("豊富な").assertIsDisplayed()
        composeTestRule.onNodeWithText("Q: 同義語は？").assertIsDisplayed()
        composeTestRule.onNodeWithText("メモ: plentiful").assertIsDisplayed()
    }

    @Test
    fun addCard_dialogOpensAndSavesNewCard() {
        composeTestRule.setContent {
            CardListScreen(
                viewModel = viewModel,
                onBack = {},
            )
        }

        // Tap Add FAB
        composeTestRule.onNodeWithTag("AddCardFab").performClick()

        // Verify Dialog
        composeTestRule.onNodeWithTag("CardEditDialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("新規単語を追加").assertIsDisplayed()

        // Enter front and back
        composeTestRule.onNodeWithTag("CardEditFrontTextField").performTextInput("Diligent")
        composeTestRule.onNodeWithTag("CardEditBackTextField").performTextInput("勤勉な")
        composeTestRule.onNodeWithTag("CardEditQuestionTextField").performTextInput("反対語は？")
        composeTestRule.onNodeWithTag("CardEditSupplementTextField").performTextInput("lazy")

        // Save
        composeTestRule.onNodeWithTag("CardEditSaveButton").performClick()

        // Verify new card is displayed
        composeTestRule.onNodeWithText("Diligent").assertIsDisplayed()
        composeTestRule.onNodeWithText("勤勉な").assertIsDisplayed()
        assertEquals(2, fakeRepository.cards.size)
    }

    @Test
    fun editCard_dialogOpensAndUpdatesCard() {
        composeTestRule.setContent {
            CardListScreen(
                viewModel = viewModel,
                onBack = {},
            )
        }

        // Tap Edit button on card-1
        composeTestRule.onNodeWithTag("EditCardButton_card-1").performClick()

        // Verify Dialog is prefilled
        composeTestRule.onNodeWithText("単語カードを編集").assertIsDisplayed()

        // Update back text
        composeTestRule.onNodeWithTag("CardEditBackTextField").performTextClearance()
        composeTestRule.onNodeWithTag("CardEditBackTextField").performTextInput("ありあまるほどの")

        // Save
        composeTestRule.onNodeWithTag("CardEditSaveButton").performClick()

        // Verify updated text in list
        composeTestRule.onNodeWithText("ありあまるほどの").assertIsDisplayed()
        val updated = fakeRepository.cards.find { it.id == "card-1" }
        assertEquals("ありあまるほどの", updated?.description)
    }

    @Test
    fun cardRow_doesNotHaveDirectDeleteButton_andTapOpensKeywordBottomSheet() {
        composeTestRule.setContent {
            CardListScreen(
                viewModel = viewModel,
                onBack = {},
            )
        }

        // Direct delete button must NOT exist on card list row
        composeTestRule.onNodeWithTag("DeleteCardButton_card-1").assertDoesNotExist()

        // Tap card row to open KeywordBottomSheet
        composeTestRule.onNodeWithText("Abundant").performClick()
        composeTestRule.waitForIdle()

        // Verify KeywordBottomSheet is opened with card front and action controls
        composeTestRule.onNodeWithContentDescription("More Options").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close").assertIsDisplayed()
    }

    @Test
    fun toggleBookmark_updatesBookmarkState() {
        composeTestRule.setContent {
            CardListScreen(
                viewModel = viewModel,
                onBack = {},
            )
        }

        assertFalse(initialCard.isBookmarked)

        // Tap Bookmark button
        composeTestRule.onNodeWithTag("BookmarkButton_card-1").performClick()

        val updated = fakeRepository.cards.find { it.id == "card-1" }
        assertTrue(updated!!.isBookmarked)
    }

    @Test
    fun speakButton_invokesOnSpeakCallback() {
        var spokenText = ""
        composeTestRule.setContent {
            CardListScreen(
                viewModel = viewModel,
                onBack = {},
                onSpeakText = { spokenText = it },
            )
        }

        composeTestRule.onNodeWithContentDescription("発音").performClick()
        assertEquals("Abundant", spokenText)
    }

    @Test
    fun bookmarkDeck_hidesAddCardFab_andShowsBookmarkedCardsAcrossDecks() {
        val bookmarkDeck = Deck(id = "bookmark_sub-1", subjectId = "sub-1", name = "ブックマーク")
        val bookmarkRepo = FakeTestCardRepository(
            deck = bookmarkDeck,
            cards = mutableListOf(
                Card(
                    id = "bm-1",
                    deckId = "deck-other",
                    term = "Serendipity",
                    description = "幸運な偶然",
                    isBookmarked = true,
                ),
                Card(
                    id = "reg-1",
                    deckId = "deck-1",
                    term = "Abundant",
                    description = "豊富な",
                    isBookmarked = false,
                ),
            ),
        )
        val bookmarkViewModel = CardListViewModel(deckId = "bookmark_sub-1", repository = bookmarkRepo)

        composeTestRule.setContent {
            CardListScreen(
                viewModel = bookmarkViewModel,
                onBack = {},
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("ブックマーク (1枚)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("AddCardFab").assertDoesNotExist()
        composeTestRule.onNodeWithText("Serendipity").assertIsDisplayed()
        composeTestRule.onNodeWithText("Abundant").assertDoesNotExist()
    }

    @Test
    fun bookmarkDeck_whenEmpty_hidesAddCardFab_andShowsBookmarkEmptyMessage() {
        val bookmarkDeck = Deck(id = "bookmark_sub-1", subjectId = "sub-1", name = "ブックマーク")
        val bookmarkRepo = FakeTestCardRepository(deck = bookmarkDeck, cards = mutableListOf())
        val bookmarkViewModel = CardListViewModel(deckId = "bookmark_sub-1", repository = bookmarkRepo)

        composeTestRule.setContent {
            CardListScreen(
                viewModel = bookmarkViewModel,
                onBack = {},
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("AddCardFab").assertDoesNotExist()
        composeTestRule.onNodeWithText("ブックマークされたカードはありません").assertIsDisplayed()
        composeTestRule.onNodeWithText("単語詳細や演習画面の★からブックマークできます").assertIsDisplayed()
        composeTestRule.onNodeWithText("右下の「＋」ボタンから新しい単語を追加できます").assertDoesNotExist()
    }

    @Test
    fun searchIconClick_focusesSearchField_andShowsSoftwareKeyboard() {
        var keyboardShowCount = 0
        val spyKeyboardController = object : SoftwareKeyboardController {
            override fun show() {
                keyboardShowCount++
            }

            override fun hide() {
            }
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides spyKeyboardController) {
                CardListScreen(
                    viewModel = viewModel,
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("SearchCardsButton").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("CardSearchTextField").assertIsFocused()
        assertTrue("Expected software keyboard show() to be called", keyboardShowCount > 0)
    }

    @Test
    fun fastScrollbar_isHiddenWhenListFitsInViewport() {
        composeTestRule.setContent {
            CardListScreen(
                viewModel = viewModel,
                onBack = {},
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("CardListFastScrollBar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("CardListFastScrollThumb").assertDoesNotExist()
    }

    @Test
    fun fastScrollbar_isShownForLongList_showsDragBubble_andJumpsToBottomAndTop() {
        val manyCards = (1..60).map { index ->
            Card(
                id = "card-$index",
                deckId = "deck-1",
                term = "Word %02d".format(index),
                description = "意味 %02d".format(index),
            )
        }.toMutableList()
        val longRepository = FakeTestCardRepository(deck, manyCards)
        val longViewModel = CardListViewModel("deck-1", longRepository)

        composeTestRule.setContent {
            CardListScreen(
                viewModel = longViewModel,
                onBack = {},
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Word 01").assertIsDisplayed()
        composeTestRule.onNodeWithText("Word 60").assertDoesNotExist()
        composeTestRule.onNodeWithTag("CardListFastScrollBar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("CardListFastScrollThumb").assertIsDisplayed()

        // Drag thumb down from top to bottom
        val initialThumbBounds = composeTestRule
            .onNodeWithTag("CardListFastScrollThumb")
            .fetchSemanticsNode()
            .boundsInRoot
        val barBounds = composeTestRule
            .onNodeWithTag("CardListFastScrollBar")
            .fetchSemanticsNode()
            .boundsInRoot
        val initialThumbCenterY = initialThumbBounds.center.y - barBounds.top

        composeTestRule.onNodeWithTag("CardListFastScrollBar").performTouchInput {
            down(Offset(centerX, initialThumbCenterY))
            moveTo(Offset(centerX, bottom - 1f))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("CardListFastScrollBubble").assertIsDisplayed()

        composeTestRule.onNodeWithTag("CardListFastScrollBar").performTouchInput {
            up()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("CardListFastScrollBubble").assertDoesNotExist()
        composeTestRule.onNodeWithText("Word 60").assertIsDisplayed()

        // Drag back up to top of track
        val bottomThumbBounds = composeTestRule
            .onNodeWithTag("CardListFastScrollThumb")
            .fetchSemanticsNode()
            .boundsInRoot
        val bottomThumbCenterY = bottomThumbBounds.center.y - barBounds.top

        composeTestRule.onNodeWithTag("CardListFastScrollBar").performTouchInput {
            down(Offset(centerX, bottomThumbCenterY))
            moveTo(Offset(centerX, top + 1f))
            up()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Word 01").assertIsDisplayed()
    }

    @Test
    fun fastScrollbar_tapLowerTrack_jumpsTowardEnd() {
        val manyCards = (1..60).map { index ->
            Card(
                id = "card-$index",
                deckId = "deck-1",
                term = "Word %02d".format(index),
                description = "意味 %02d".format(index),
            )
        }.toMutableList()
        val longRepository = FakeTestCardRepository(deck, manyCards)
        val longViewModel = CardListViewModel("deck-1", longRepository)

        composeTestRule.setContent {
            CardListScreen(
                viewModel = longViewModel,
                onBack = {},
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Word 60").assertDoesNotExist()

        composeTestRule.onNodeWithTag("CardListFastScrollBar").performTouchInput {
            click(Offset(centerX, bottom - 2f))
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Word 60").assertIsDisplayed()
    }

    @Test
    fun cardListScreen_breaksLineBeforeFormalName_inCardRow() {
        val formalCard = Card(
            id = "card-formal",
            deckId = "deck-1",
            term = "URL<Uniform Resource Locator>",
            description = "識別子<Uniform Resource Identifier>",
        )
        val formalRepo = FakeTestCardRepository(deck, mutableListOf(formalCard))
        val formalVm = CardListViewModel("deck-1", formalRepo)

        composeTestRule.setContent {
            CardListScreen(
                viewModel = formalVm,
                onBack = {},
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("URL\n<Uniform Resource Locator>").assertIsDisplayed()
        composeTestRule.onNodeWithText("識別子\n<Uniform Resource Identifier>").assertIsDisplayed()
    }

    private class FakeTestCardRepository(
        private val deck: Deck,
        val cards: MutableList<Card> = mutableListOf(),
    ) : WordsRepository {
        override fun getAllSubjects(): Flow<List<Subject>> = flowOf(emptyList())
        override suspend fun getSubjectById(subjectId: String): Subject? = null
        override suspend fun saveSubject(subject: Subject) {
        }
        override suspend fun deleteSubject(subjectId: String) {
        }
        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> = flowOf(listOf(deck))
        override suspend fun getDeckById(deckId: String): Deck? = if (deckId == deck.id) deck else null
        override suspend fun saveDeck(deck: Deck) {
        }
        override suspend fun deleteDeck(deckId: String) {
        }
        override fun getCardsByDeck(deckId: String): Flow<List<Card>> = flowOf(cards)
        override suspend fun getCardsByDeckSync(deckId: String): List<Card> = cards.toList()
        override suspend fun getCardById(cardId: String): Card? = cards.find { it.id == cardId }
        override suspend fun saveCard(card: Card) {
            cards.removeIf { it.id == card.id }
            cards.add(card)
        }
        override suspend fun saveCards(cards: List<Card>) {
            this.cards.addAll(cards)
        }
        override suspend fun deleteCard(cardId: String) {
            cards.removeIf { it.id == cardId }
        }
        override suspend fun setBookmark(
            cardId: String,
            isBookmarked: Boolean,
            bookmarkedDirection: com.aidomari.app.domain.model.StudyDirection?,
        ) {
            val idx = cards.indexOfFirst { it.id == cardId }
            if (idx != -1) {
                cards[idx] = cards[idx].copy(
                    isBookmarked = isBookmarked,
                    bookmarkedDirection = if (isBookmarked) bookmarkedDirection else null,
                )
            }
        }
        override fun getBookmarkedCardsBySubject(subjectId: String): Flow<List<Card>> =
            flowOf(cards.filter { it.isBookmarked })
        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> =
            cards.filter { it.term.contains(query) }
        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cards.toList()
        override suspend fun getSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): StudySession? = null
        override suspend fun saveSession(session: StudySession) {
        }
        override suspend fun deleteSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection?,
        ) {
        }
        override suspend fun getOrCreateBookmarkDeck(subjectId: String): Deck = deck
        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? =
            cards.find { it.term.equals(frontWord, ignoreCase = true) }
        override fun getSessionFlow(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): Flow<StudySession?> = flowOf(null)
    }
}
