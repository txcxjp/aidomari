package com.aidomari.app.core.importer

import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WordsDataImporterTest {

    private lateinit var fakeRepository: FakeWordsRepository
    private lateinit var importer: WordsDataImporter

    @Before
    fun setup() {
        fakeRepository = FakeWordsRepository()
        importer = WordsDataImporter(fakeRepository)
    }

    @Test
    fun importCsvToJson_success() = runBlocking {
        val json = """
            [
              {
                "title": "英単語ブック1",
                "content": [
                  { "front": "apple", "back": "りんご" },
                  { "front": "banana", "back": "バナナ" }
                ]
              }
            ]
        """.trimIndent()

        val result = importer.importJson(json)
        assertTrue(result.isSuccess)

        val summary = result.getOrThrow()
        assertEquals(1, summary.subjectsCount)
        assertEquals(1, summary.decksCount)
        assertEquals(2, summary.cardsCount)

        assertEquals("英単語ブック1", fakeRepository.decks.first().name)
        assertEquals(2, fakeRepository.cards.size)
        assertEquals("apple", fakeRepository.cards[0].term)
        assertEquals("りんご", fakeRepository.cards[0].description)
    }

    @Test
    fun importElmModel_success() = runBlocking {
        val json = """
            {
              "modelState": "Menu",
              "menuModel": {
                "books": [
                  {
                    "bookHead": { "title": "ターゲット1900", "part": 1 },
                    "preference": {
                      "reverseMode": false,
                      "shuffleMode": true,
                      "autoContinue": true,
                      "numOfPreference": 50
                    },
                    "content": [
                      {
                        "word": "concern",
                        "meaning": "関係・関心",
                        "user_question": "メモ問題",
                        "user_supplement": "補足メモ",
                        "bookmark_id": 1
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val result = importer.importJson(json)
        assertTrue(result.isSuccess)

        val summary = result.getOrThrow()
        assertEquals(1, summary.decksCount)
        assertEquals(1, summary.cardsCount)

        val subject = fakeRepository.subjects.first()
        assertEquals("ターゲット1900", subject.name)

        val deck = fakeRepository.decks.first()
        assertEquals(subject.id, deck.subjectId)
        assertEquals("ターゲット1900", deck.name)
        assertEquals(StudyDirection.TERM_TO_DESCRIPTION, deck.studyDirection)
        assertTrue(deck.shuffleMode)
        assertTrue(deck.autoContinue)

        val card = fakeRepository.cards.first()
        assertEquals("concern", card.term)
        assertEquals("関係・関心", card.description)
        assertEquals("メモ問題", card.userQuestion)
        assertEquals("補足メモ", card.userSupplement)
        assertTrue(card.isBookmarked) // bookmark_id > 0
    }

    @Test
    fun importElmModel_multipleBooks_mergedIntoSingleDeck() = runBlocking {
        val json = """
            {
              "modelState": "Menu",
              "menuModel": {
                "books": [
                  {
                    "bookHead": { "title": "ターゲット1900", "part": 1 },
                    "preference": {
                      "numOfPreference": 10,
                      "shuffleMode": true,
                      "autoContinue": true
                    },
                    "content": [
                      { "word": "concern", "meaning": "関係・関心" },
                      { "word": "deliver", "meaning": "配達する" }
                    ]
                  },
                  {
                    "bookHead": { "title": "ターゲット1900", "part": 2 },
                    "content": [
                      { "word": "establish", "meaning": "設立する" },
                      { "word": "feature", "meaning": "特徴" }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val result = importer.importJson(json)
        assertTrue(result.isSuccess)

        val summary = result.getOrThrow()
        // 2 books must be merged into 1 single deck
        assertEquals(1, summary.decksCount)
        assertEquals(4, summary.cardsCount)

        assertEquals(1, fakeRepository.decks.size)
        val deck = fakeRepository.decks.first()
        assertEquals("ターゲット1900", deck.name)
        assertEquals(10, deck.splitSize)
        assertTrue(deck.shuffleMode)
        assertTrue(deck.autoContinue)

        // All 4 cards must belong to the same deck with contiguous orderIndex
        assertEquals(4, fakeRepository.cards.size)
        assertTrue(fakeRepository.cards.all { it.deckId == deck.id })
        assertEquals(
            listOf("concern", "deliver", "establish", "feature"),
            fakeRepository.cards.map { it.term },
        )
        assertEquals(
            listOf("関係・関心", "配達する", "設立する", "特徴"),
            fakeRepository.cards.map { it.description },
        )
        assertEquals(listOf(0, 1, 2, 3), fakeRepository.cards.map { it.orderIndex })
    }

    @Test
    fun importElmModel_withTargetSubject_importsIntoExistingSubject() = runBlocking {
        val existingSubject = com.aidomari.app.domain.model.Subject(
            id = "target-sub-123",
            name = "英語",
        )
        fakeRepository.saveSubject(existingSubject)

        val json = """
            {
              "modelState": "Menu",
              "menuModel": {
                "books": [
                  {
                    "bookHead": { "title": "ターゲット1900", "part": 1 },
                    "content": [
                      { "word": "concern", "meaning": "関係・関心" }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val result = importer.importJson(json, targetSubjectId = "target-sub-123")
        assertTrue(result.isSuccess)

        val summary = result.getOrThrow()
        assertEquals(0, summary.subjectsCount) // 既存教科を使用
        assertEquals(1, summary.decksCount)
        assertEquals(1, summary.cardsCount)

        // No new subjects created
        assertEquals(1, fakeRepository.subjects.size)
        assertEquals("英語", fakeRepository.subjects.first().name)

        val deck = fakeRepository.decks.first()
        assertEquals("target-sub-123", deck.subjectId)
        assertEquals("ターゲット1900", deck.name)
    }

    @Test
    fun importCsvToJson_multipleChunks_mergedIntoSingleDeck() = runBlocking {
        val json = """
            [
              {
                "title": "基本英単語 (1)",
                "content": [
                  { "front": "apple", "back": "りんご" },
                  { "front": "banana", "back": "バナナ" }
                ]
              },
              {
                "title": "基本英単語 (2)",
                "content": [
                  { "front": "cherry", "back": "さくらんぼ" },
                  { "front": "date", "back": "デーツ" }
                ]
              }
            ]
        """.trimIndent()

        val result = importer.importJson(json)
        assertTrue(result.isSuccess)

        val summary = result.getOrThrow()
        assertEquals(1, summary.decksCount)
        assertEquals(4, summary.cardsCount)

        assertEquals(1, fakeRepository.subjects.size)
        val subject = fakeRepository.subjects.first()
        assertEquals("基本英単語", subject.name)

        assertEquals(1, fakeRepository.decks.size)
        val deck = fakeRepository.decks.first()
        assertEquals(subject.id, deck.subjectId)
        assertEquals("基本英単語", deck.name)
        assertEquals(10, deck.splitSize)

        assertEquals(4, fakeRepository.cards.size)
        assertTrue(fakeRepository.cards.all { it.deckId == deck.id })
        assertEquals(
            listOf("apple", "banana", "cherry", "date"),
            fakeRepository.cards.map { it.term },
        )
        assertEquals(listOf(0, 1, 2, 3), fakeRepository.cards.map { it.orderIndex })
    }

    @Test
    fun importModernFormat_success() = runBlocking {
        val json = """
            {
              "subjects": [
                {
                  "name": "世界史",
                  "ttsLanguage": "ja-JP",
                  "decks": [
                    {
                      "name": "古代オリエント",
                      "splitSize": 40,
                      "cards": [
                        { "front": "ハンムラビ法典", "back": "目には目を" }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = importer.importJson(json)
        assertTrue(result.isSuccess)

        val summary = result.getOrThrow()
        assertEquals(1, summary.subjectsCount)
        assertEquals(1, summary.decksCount)
        assertEquals(1, summary.cardsCount)

        assertEquals("世界史", fakeRepository.subjects.first().name)
        assertEquals("ja-JP", fakeRepository.subjects.first().ttsLanguage)
        assertEquals("古代オリエント", fakeRepository.decks.first().name)
        assertEquals("ハンムラビ法典", fakeRepository.cards.first().term)
    }

    @Test
    fun importModernFormat_supportsStudyDirectionTermDescriptionAndLegacyReverseMode() = runBlocking {
        val json = """
            {
              "subjects": [
                {
                  "name": "歴史",
                  "decks": [
                    {
                      "name": "新形式",
                      "studyDirection": "DESCRIPTION_TO_TERM",
                      "cards": [
                        { "term": "墾田永年私財法", "description": "743年の法令" }
                      ]
                    },
                    {
                      "name": "旧形式",
                      "reverseMode": true,
                      "cards": [
                        { "front": "大化の改新", "back": "645年の改革" }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = importer.importJson(json)
        assertTrue(result.isSuccess)
        assertEquals(2, fakeRepository.decks.size)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, fakeRepository.decks[0].studyDirection)
        assertEquals(StudyDirection.DESCRIPTION_TO_TERM, fakeRepository.decks[1].studyDirection)
        assertEquals("墾田永年私財法", fakeRepository.cards[0].term)
        assertEquals("743年の法令", fakeRepository.cards[0].description)
        assertEquals("大化の改新", fakeRepository.cards[1].term)
        assertEquals("645年の改革", fakeRepository.cards[1].description)
    }

    @Test
    fun importModernFormat_withTargetSubjectId_addsDecksIntoExistingSubject() = runBlocking {
        val existingSubject = Subject(id = "existing-target", name = "既存教科", ttsLanguage = "en-US")
        fakeRepository.saveSubject(existingSubject)
        fakeRepository.saveDeck(Deck(id = "existing-deck", subjectId = existingSubject.id, name = "既存デッキ", sortOrder = 0))

        val v1Json = """
            {
              "version": 1,
              "subjects": [
                {
                  "name": "別名教科",
                  "decks": [
                    {
                      "name": "追加デッキ",
                      "cards": [
                        { "term": "ubiquitous", "description": "至る所にある" }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val summary = importer.importJson(v1Json, targetSubjectId = existingSubject.id).getOrThrow()
        assertEquals(0, summary.subjectsCount)
        assertEquals(1, summary.decksCount)
        assertEquals(1, summary.cardsCount)
        assertEquals(1, fakeRepository.subjects.size)
        val addedDeck = fakeRepository.decks.find { it.name == "追加デッキ" }!!
        assertEquals(existingSubject.id, addedDeck.subjectId)
        assertEquals(1, addedDeck.sortOrder)
        assertEquals(10, addedDeck.splitSize)
        assertTrue(addedDeck.autoContinue)
    }

    @Test
    fun importModernAndElm_withJsonNullFields_treatsNullAsEmptyWithoutStringNull() = runBlocking {
        val v1WithNulls = """
            {
              "version": 1,
              "subjects": [
                {
                  "name": null,
                  "ttsLanguage": null,
                  "decks": [
                    {
                      "name": null,
                      "cards": [
                        {
                          "term": "alpha",
                          "description": "first",
                          "userQuestion": null,
                          "userSupplement": null,
                          "isBookmarked": null
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val v1Summary = importer.importJson(v1WithNulls).getOrThrow()
        assertEquals(1, v1Summary.subjectsCount)
        assertEquals("新規教科", fakeRepository.subjects.last().name)
        assertEquals("auto", fakeRepository.subjects.last().ttsLanguage)
        assertEquals("新規デッキ", fakeRepository.decks.last().name)
        assertEquals(10, fakeRepository.decks.last().splitSize)
        assertTrue(fakeRepository.decks.last().autoContinue)
        val v1Card = fakeRepository.cards.last()
        assertEquals("", v1Card.userQuestion)
        assertEquals("", v1Card.userSupplement)

        val elmWithNulls = """
            {
              "books": [
                {
                  "bookHead": null,
                  "content": [
                    {
                      "word": null,
                      "term": "beta",
                      "meaning": "second",
                      "user_question": null,
                      "user_supplement": null
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val elmSummary = importer.importJson(elmWithNulls).getOrThrow()
        assertEquals(1, elmSummary.cardsCount)
        assertEquals("単語帳", fakeRepository.decks.last().name)
        val elmCard = fakeRepository.cards.last()
        assertEquals("beta", elmCard.term)
        assertEquals("", elmCard.userQuestion)
        assertEquals("", elmCard.userSupplement)
    }

    // In-memory fake repository for testing
    private class FakeWordsRepository : WordsRepository {
        val subjects = mutableListOf<Subject>()
        val decks = mutableListOf<Deck>()
        val cards = mutableListOf<Card>()

        override fun getAllSubjects(): Flow<List<Subject>> = flowOf(subjects)

        override suspend fun getSubjectById(id: String): Subject? = subjects.find { it.id == id }

        override suspend fun saveSubject(subject: Subject) {
            subjects.add(subject)
        }

        override suspend fun deleteSubject(id: String) {
            subjects.removeIf { it.id == id }
        }

        override fun getDecksBySubject(subjectId: String): Flow<List<Deck>> =
            flowOf(decks.filter { it.subjectId == subjectId })

        override suspend fun getDeckById(deckId: String): Deck? = decks.find { it.id == deckId }

        override suspend fun saveDeck(deck: Deck) {
            decks.add(deck)
        }

        override suspend fun deleteDeck(deckId: String) {
            decks.removeIf { it.id == deckId }
        }

        override fun getCardsByDeck(deckId: String): Flow<List<Card>> =
            flowOf(cards.filter { it.deckId == deckId })

        override suspend fun getCardsByDeckSync(deckId: String): List<Card> =
            cards.filter { it.deckId == deckId }

        override suspend fun getCardById(cardId: String): Card? = cards.find { it.id == cardId }

        override suspend fun saveCard(card: Card) {
            cards.add(card)
        }

        override suspend fun saveCards(newCards: List<Card>) {
            cards.addAll(newCards)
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

        override suspend fun searchCardsInSubject(subjectId: String, query: String): List<Card> = emptyList()

        override suspend fun findCardByFrontInSubject(subjectId: String, frontWord: String): Card? = null

        override suspend fun getAllCardsInSubject(subjectId: String): List<Card> = cards

        override suspend fun getSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): StudySession? = null

        override fun getSessionFlow(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection,
        ): Flow<StudySession?> = flowOf(null)

        override suspend fun saveSession(session: StudySession) = Unit

        override suspend fun deleteSession(
            deckId: String,
            studyDirection: com.aidomari.app.domain.model.StudyDirection?,
        ) = Unit
    }
}
