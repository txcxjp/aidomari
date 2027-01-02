package com.aidomari.app.core.importer

import com.aidomari.app.core.ai.CardGenerationDraftStore
import com.aidomari.app.core.json.asNonNullPrimitive
import com.aidomari.app.core.json.asNonNullString
import com.aidomari.app.core.json.optArrayOrNull
import com.aidomari.app.core.json.optBooleanOrNull
import com.aidomari.app.core.json.optFloatOrNull
import com.aidomari.app.core.json.optIntOrNull
import com.aidomari.app.core.json.optLongOrNull
import com.aidomari.app.core.json.optNonBlankString
import com.aidomari.app.core.json.optObjectOrNull
import com.aidomari.app.core.json.optStringOrNull
import com.aidomari.app.domain.model.Card
import com.aidomari.app.domain.model.CardStudyLog
import com.aidomari.app.domain.model.DatabaseBackupSnapshot
import com.aidomari.app.domain.model.Deck
import com.aidomari.app.domain.model.StudyDirection
import com.aidomari.app.domain.model.StudySession
import com.aidomari.app.domain.model.Subject
import com.aidomari.app.domain.model.SugorokuProgress
import com.aidomari.app.domain.model.ai.CardExtractionMode
import com.aidomari.app.domain.model.article.ArticleStatus
import com.aidomari.app.domain.model.article.SourceArticle
import com.aidomari.app.domain.repository.SourceArticleRepository
import com.aidomari.app.domain.repository.WordsRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import java.util.UUID

data class ImportSummary(
    val subjectsCount: Int,
    val decksCount: Int,
    val cardsCount: Int,
    val isFullRestore: Boolean = false,
    val studySessionsCount: Int = 0,
    val studyLogsCount: Int = 0,
    val sourceArticlesCount: Int = 0,
)

class WordsDataImporter(
    private val repository: WordsRepository,
    private val sourceArticleRepository: SourceArticleRepository? = null,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
    private val draftStore: CardGenerationDraftStore? = null,
) {

    companion object {
        private val inspectJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun detectSchemaVersion(jsonString: String): Int? = runCatching {
            val root = inspectJson.parseToJsonElement(jsonString) as? JsonObject ?: return null
            if (!root.containsKey("subjects")) return null
            root.optIntOrNull("version")
        }.getOrNull()

        fun isFullBackupJson(jsonString: String): Boolean =
            (detectSchemaVersion(jsonString) ?: 0) >= ExportRoot.CURRENT_SCHEMA_VERSION
    }

    suspend fun importJson(
        jsonString: String,
        targetSubjectId: String? = null,
    ): Result<ImportSummary> = runCatching {
        val rootElement = json.parseToJsonElement(jsonString)

        when {
            // 1. Array format: words-csv-to-json ([ { "title": "...", "content": [ ... ] } ])
            rootElement is JsonArray -> {
                importCsvToJsonArray(rootElement, targetSubjectId)
            }

            // 2. Aidomari v2 full database backup: { "version": 2, "subjects": [ ... ], ... }
            rootElement is JsonObject &&
                rootElement.containsKey("subjects") &&
                (rootElement.optIntOrNull("version") ?: 1) >= ExportRoot.CURRENT_SCHEMA_VERSION -> {
                importFullBackupV2(rootElement)
            }

            // 3. Aidomari v1 format: { "version": 1, "subjects": [ ... ] }
            rootElement is JsonObject && rootElement.containsKey("subjects") -> {
                importModernFormat(rootElement, targetSubjectId)
            }

            // 4. Elm V1 / V2 Model format: { "modelState": "...", "menuModel": { ... } } or { "books": [ ... ] }
            rootElement is JsonObject -> {
                importElmModelFormat(rootElement, targetSubjectId)
            }

            else -> {
                throw IllegalArgumentException("認識できないデータフォーマットです")
            }
        }
    }

    private suspend fun importCsvToJsonArray(
        array: JsonArray,
        targetSubjectId: String?,
    ): ImportSummary {
        if (array.isEmpty()) return ImportSummary(0, 0, 0)

        val firstBook = array.firstOrNull() as? JsonObject ?: return ImportSummary(0, 0, 0)
        val rawTitle = firstBook.optNonBlankString("title") ?: "名称未設定デッキ"
        val deckName = cleanDeckTitle(rawTitle)
        val subject = getOrCreateSubject(targetSubjectId, deckName)

        val deckId = UUID.randomUUID().toString()
        val deck = Deck(
            id = deckId,
            subjectId = subject.id,
            name = deckName,
            splitSize = Deck.DEFAULT_SPLIT_SIZE,
            autoContinue = Deck.DEFAULT_AUTO_CONTINUE,
            sortOrder = 0,
        )
        repository.saveDeck(deck)

        val allCards = mutableListOf<Card>()
        for (item in array) {
            val bookObj = item as? JsonObject ?: continue
            val contentArray = bookObj.optArrayOrNull("content") ?: continue
            contentArray.forEach { cardElem ->
                val cardObj = cardElem as? JsonObject ?: return@forEach
                val term = extractCardField(cardObj, "term", "front")
                val description = extractCardField(cardObj, "description", "back")
                if (term.isNotBlank() || description.isNotBlank()) {
                    allCards.add(
                        Card(
                            id = UUID.randomUUID().toString(),
                            deckId = deckId,
                            term = term,
                            description = description,
                            orderIndex = allCards.size,
                        ),
                    )
                }
            }
        }
        if (allCards.isNotEmpty()) {
            repository.saveCards(allCards)
        }

        return ImportSummary(
            subjectsCount = if (targetSubjectId == null) 1 else 0,
            decksCount = 1,
            cardsCount = allCards.size,
        )
    }

    private suspend fun importElmModelFormat(
        rootObj: JsonObject,
        targetSubjectId: String?,
    ): ImportSummary {
        val booksArray = rootObj.optArrayOrNull("books")
            ?: rootObj.optObjectOrNull("menuModel")?.optArrayOrNull("books")
            ?: rootObj.optObjectOrNull("preferenceModel")?.optObjectOrNull("menuModel")?.optArrayOrNull("books")
            ?: rootObj.optObjectOrNull("playingModel")?.optObjectOrNull("menuModel")?.optArrayOrNull("books")
            ?: JsonArray(emptyList())

        if (booksArray.isEmpty()) return ImportSummary(0, 0, 0)

        val firstBook = booksArray.firstOrNull() as? JsonObject ?: return ImportSummary(0, 0, 0)
        val title = extractElmBookTitle(firstBook["bookHead"])
        val subject = getOrCreateSubject(targetSubjectId, title)

        val prefObj = booksArray.mapNotNull { (it as? JsonObject)?.optObjectOrNull("preference") }.firstOrNull()
        val studyDirection = parseStudyDirection(prefObj)
        val shuffleMode = prefObj.optBooleanOrNull("shuffleMode") ?: false
        val autoContinue = prefObj.optBooleanOrNull("autoContinue") ?: Deck.DEFAULT_AUTO_CONTINUE
        val autoSpeak = prefObj.optBooleanOrNull("autoSpeak") ?: false
        val speechRate = prefObj.optFloatOrNull("speechRate") ?: 1.0f
        val splitSize = prefObj.optIntOrNull("numOfPreference") ?: Deck.DEFAULT_SPLIT_SIZE

        val deckId = UUID.randomUUID().toString()
        val deck = Deck(
            id = deckId,
            subjectId = subject.id,
            name = title,
            splitSize = splitSize,
            autoContinue = autoContinue,
            shuffleMode = shuffleMode,
            studyDirection = studyDirection,
            autoSpeak = autoSpeak,
            speechRate = speechRate,
            sortOrder = 0,
        )
        repository.saveDeck(deck)

        val allCards = mutableListOf<Card>()
        for (bookElem in booksArray) {
            val bookObj = bookElem as? JsonObject ?: continue
            val contentArray = bookObj.optArrayOrNull("content") ?: continue
            contentArray.forEach { cardElem ->
                val cardObj = cardElem as? JsonObject ?: return@forEach
                // Elm uses "word" and "meaning"
                val term = extractCardField(cardObj, "word", "term", "front")
                val description = extractCardField(cardObj, "meaning", "description", "back")
                val userQuestion = cardObj.optStringOrNull("user_question") ?: ""
                val userSupplement = cardObj.optStringOrNull("user_supplement") ?: ""
                val bookmarkId = cardObj.optIntOrNull("bookmark_id") ?: 0

                if (term.isNotBlank() || description.isNotBlank()) {
                    allCards.add(
                        Card(
                            id = UUID.randomUUID().toString(),
                            deckId = deckId,
                            term = term,
                            description = description,
                            userQuestion = userQuestion,
                            userSupplement = userSupplement,
                            isBookmarked = bookmarkId > 0,
                            orderIndex = allCards.size,
                        ),
                    )
                }
            }
        }

        if (allCards.isNotEmpty()) {
            repository.saveCards(allCards)
        }

        return ImportSummary(
            subjectsCount = if (targetSubjectId == null) 1 else 0,
            decksCount = 1,
            cardsCount = allCards.size,
        )
    }

    private suspend fun importModernFormat(
        rootObj: JsonObject,
        targetSubjectId: String?,
    ): ImportSummary {
        val subjectsArray = rootObj.optArrayOrNull("subjects") ?: JsonArray(emptyList())
        val existingTargetSubject = targetSubjectId?.let { repository.getSubjectById(it) }
        val existingTargetDeckCount = if (existingTargetSubject != null) {
            repository.getDecksBySubject(existingTargetSubject.id).first().size
        } else {
            0
        }
        var subjectsImported = 0
        var decksImported = 0
        var cardsImported = 0

        for (subElem in subjectsArray) {
            val subObj = subElem as? JsonObject ?: continue
            val subjectId = if (existingTargetSubject != null) {
                existingTargetSubject.id
            } else {
                val subjectName = subObj.optNonBlankString("name") ?: "新規教科"
                val ttsLanguage = subObj.optNonBlankString("ttsLanguage") ?: "auto"
                val newSubjectId = UUID.randomUUID().toString()
                val subject = Subject(
                    id = newSubjectId,
                    name = subjectName,
                    ttsLanguage = ttsLanguage,
                    sortOrder = subjectsImported,
                )
                repository.saveSubject(subject)
                subjectsImported++
                newSubjectId
            }

            val decksArray = subObj.optArrayOrNull("decks") ?: JsonArray(emptyList())
            for (deckElem in decksArray) {
                val deckObj = deckElem as? JsonObject ?: continue
                val deckName = deckObj.optNonBlankString("name") ?: "新規デッキ"
                val splitSize = deckObj.optIntOrNull("splitSize") ?: Deck.DEFAULT_SPLIT_SIZE
                val autoContinue = deckObj.optBooleanOrNull("autoContinue") ?: Deck.DEFAULT_AUTO_CONTINUE
                val shuffleMode = deckObj.optBooleanOrNull("shuffleMode") ?: false
                val studyDirection = parseStudyDirection(deckObj)
                val autoSpeak = deckObj.optBooleanOrNull("autoSpeak") ?: false
                val speechRate = deckObj.optFloatOrNull("speechRate") ?: 1.0f

                val deckId = UUID.randomUUID().toString()
                val deck = Deck(
                    id = deckId,
                    subjectId = subjectId,
                    name = deckName,
                    splitSize = splitSize,
                    autoContinue = autoContinue,
                    shuffleMode = shuffleMode,
                    studyDirection = studyDirection,
                    autoSpeak = autoSpeak,
                    speechRate = speechRate,
                    sortOrder = existingTargetDeckCount + decksImported,
                )
                repository.saveDeck(deck)
                decksImported++

                val cardsArray = deckObj.optArrayOrNull("cards") ?: JsonArray(emptyList())
                val cards = mutableListOf<Card>()
                cardsArray.forEachIndexed { index, cardElem ->
                    val cardObj = cardElem as? JsonObject ?: return@forEachIndexed
                    val term = extractCardField(cardObj, "term", "front")
                    val description = extractCardField(cardObj, "description", "back")
                    val userQuestion = cardObj.optStringOrNull("userQuestion") ?: ""
                    val userSupplement = cardObj.optStringOrNull("userSupplement") ?: ""
                    val isBookmarked = cardObj.optBooleanOrNull("isBookmarked") ?: false

                    if (term.isNotBlank() || description.isNotBlank()) {
                        cards.add(
                            Card(
                                id = UUID.randomUUID().toString(),
                                deckId = deckId,
                                term = term,
                                description = description,
                                userQuestion = userQuestion,
                                userSupplement = userSupplement,
                                isBookmarked = isBookmarked,
                                orderIndex = index,
                                bookmarkedDirection = parseBookmarkedDirection(
                                    cardObj = cardObj,
                                    isBookmarked = isBookmarked,
                                    fallbackDirection = studyDirection,
                                ),
                            ),
                        )
                    }
                }
                if (cards.isNotEmpty()) {
                    repository.saveCards(cards)
                    cardsImported += cards.size
                }
            }
        }

        return ImportSummary(
            subjectsCount = subjectsImported,
            decksCount = decksImported,
            cardsCount = cardsImported,
        )
    }

    private suspend fun importFullBackupV2(rootObj: JsonObject): ImportSummary {
        val now = System.currentTimeMillis()
        val subjectsArray = rootObj.optArrayOrNull("subjects") ?: JsonArray(emptyList())

        val subjects = mutableListOf<Subject>()
        val decks = mutableListOf<Deck>()
        val cards = mutableListOf<Card>()
        val seenSubjectIds = mutableSetOf<String>()
        val seenDeckIds = mutableSetOf<String>()
        val seenCardIds = mutableSetOf<String>()

        subjectsArray.forEachIndexed { subIndex, subElem ->
            val subObj = subElem as? JsonObject ?: return@forEachIndexed
            val rawSubId = subObj.optNonBlankString("id") ?: UUID.randomUUID().toString()
            if (!seenSubjectIds.add(rawSubId)) return@forEachIndexed
            val subject = Subject(
                id = rawSubId,
                name = subObj.optNonBlankString("name") ?: "新規教科",
                ttsLanguage = subObj.optNonBlankString("ttsLanguage") ?: "auto",
                sortOrder = subObj.optIntOrNull("sortOrder") ?: subIndex,
                createdAt = subObj.optLongOrNull("createdAt")?.takeIf { it > 0L } ?: now,
                isArchived = subObj.optBooleanOrNull("isArchived") ?: false,
                colorTheme = subObj.optNonBlankString("colorTheme"),
            )
            subjects.add(subject)

            val decksArray = subObj.optArrayOrNull("decks") ?: JsonArray(emptyList())
            decksArray.forEachIndexed { deckIndex, deckElem ->
                val deckObj = deckElem as? JsonObject ?: return@forEachIndexed
                val rawDeckId = deckObj.optNonBlankString("id") ?: UUID.randomUUID().toString()
                if (!seenDeckIds.add(rawDeckId)) return@forEachIndexed
                val deck = Deck(
                    id = rawDeckId,
                    subjectId = subject.id,
                    name = deckObj.optNonBlankString("name") ?: "新規デッキ",
                    splitSize = deckObj.optIntOrNull("splitSize") ?: Deck.DEFAULT_SPLIT_SIZE,
                    autoContinue = deckObj.optBooleanOrNull("autoContinue") ?: Deck.DEFAULT_AUTO_CONTINUE,
                    shuffleMode = deckObj.optBooleanOrNull("shuffleMode") ?: false,
                    studyDirection = parseStudyDirection(deckObj),
                    autoSpeak = deckObj.optBooleanOrNull("autoSpeak") ?: false,
                    speechRate = deckObj.optFloatOrNull("speechRate") ?: 1.0f,
                    sortOrder = deckObj.optIntOrNull("sortOrder") ?: deckIndex,
                    createdAt = deckObj.optLongOrNull("createdAt")?.takeIf { it > 0L } ?: now,
                )
                decks.add(deck)

                val cardsArray = deckObj.optArrayOrNull("cards") ?: JsonArray(emptyList())
                val rawCardsForDeck = mutableListOf<Pair<Int?, Card>>()
                cardsArray.forEach { cardElem ->
                    val cardObj = cardElem as? JsonObject ?: return@forEach
                    val term = extractCardField(cardObj, "term", "front")
                    val description = extractCardField(cardObj, "description", "back")
                    if (term.isBlank() && description.isBlank()) return@forEach
                    val rawCardId = cardObj.optNonBlankString("id") ?: UUID.randomUUID().toString()
                    if (!seenCardIds.add(rawCardId)) return@forEach
                    val explicitOrder = cardObj.optIntOrNull("orderIndex")
                    val isBookmarked = cardObj.optBooleanOrNull("isBookmarked") ?: false
                    val card = Card(
                        id = rawCardId,
                        deckId = deck.id,
                        term = term,
                        description = description,
                        userQuestion = cardObj.optNonBlankString("userQuestion") ?: "",
                        userSupplement = cardObj.optNonBlankString("userSupplement") ?: "",
                        isBookmarked = isBookmarked,
                        orderIndex = explicitOrder ?: rawCardsForDeck.size,
                        createdAt = cardObj.optLongOrNull("createdAt")?.takeIf { it > 0L } ?: now,
                        snoozedUntil = cardObj.optLongOrNull("snoozedUntil"),
                        snoozeLevel = cardObj.optIntOrNull("snoozeLevel") ?: 0,
                        bookmarkedDirection = parseBookmarkedDirection(
                            cardObj = cardObj,
                            isBookmarked = isBookmarked,
                            fallbackDirection = deck.studyDirection,
                        ),
                    )
                    rawCardsForDeck.add(explicitOrder to card)
                }
                val explicitOrders = rawCardsForDeck.mapNotNull { it.first }
                val hasUniqueExplicitOrders = explicitOrders.size == rawCardsForDeck.size &&
                    explicitOrders.toSet().size == rawCardsForDeck.size
                rawCardsForDeck.forEachIndexed { idx, (_, card) ->
                    cards.add(if (hasUniqueExplicitOrders) card else card.copy(orderIndex = idx))
                }
            }
        }

        val decksById = decks.associateBy { it.id }
        val cardParentDirectionById = cards.associate { card ->
            card.id to (decksById[card.deckId]?.studyDirection ?: StudyDirection.TERM_TO_DESCRIPTION)
        }
        val validDeckIds = decksById.keys
        val validCardIds = cardParentDirectionById.keys

        val sessionsArray = rootObj.optArrayOrNull("studySessions") ?: JsonArray(emptyList())
        val sessions = sessionsArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val deckId = obj.optNonBlankString("deckId") ?: return@mapNotNull null
            if (deckId !in validDeckIds) return@mapNotNull null
            val queueIds = obj.optArrayOrNull("queueCardIds")?.mapNotNull {
                it.asNonNullString()
            }?.filter { StudySession.extractCardId(it) in validCardIds }.orEmpty()
            val retryIds = obj.optArrayOrNull("retryCardIds")?.mapNotNull {
                it.asNonNullString()
            }?.filter { StudySession.extractCardId(it) in validCardIds }.orEmpty()
            val completedParts = obj.optArrayOrNull("completedPartIndices")?.mapNotNull {
                it.asNonNullPrimitive()?.intOrNull
            }?.toSet().orEmpty()
            val explicitDirection = StudyDirection.fromStorageOrNull(obj.optNonBlankString("studyDirection"))
            val resolvedDirection = StudyDirection.canonicalSessionDirection(
                deckId = deckId,
                studyDirection = explicitDirection
                    ?: decksById[deckId]?.studyDirection
                    ?: StudyDirection.TERM_TO_DESCRIPTION,
            )
            val carriedIds = obj.optArrayOrNull("carriedOverCardIds")?.mapNotNull {
                it.asNonNullString()
            }?.filter { StudySession.extractCardId(it) in validCardIds }.orEmpty()
            StudySession(
                deckId = deckId,
                partIndex = obj.optIntOrNull("partIndex") ?: 0,
                currentCardIndex = obj.optIntOrNull("currentCardIndex") ?: 0,
                queueCardIds = queueIds,
                retryCardIds = retryIds,
                isCompleted = obj.optBooleanOrNull("isCompleted") ?: false,
                lastStudiedAt = obj.optLongOrNull("lastStudiedAt")?.takeIf { it > 0L } ?: now,
                completedPartIndices = completedParts,
                studyDirection = resolvedDirection,
                isRetryRound = obj.optBooleanOrNull("isRetryRound") ?: false,
                carriedOverCardIds = carriedIds,
                roundTotalCount = obj.optIntOrNull("roundTotalCount")?.takeIf { it > 0 },
                roundCompletedCount = obj.optIntOrNull("roundCompletedCount")?.takeIf { it >= 0 },
            )
        }.distinctBy { it.deckId to it.studyDirection }

        val logsArray = rootObj.optArrayOrNull("cardStudyLogs") ?: JsonArray(emptyList())
        val seenLogIds = mutableSetOf<String>()
        val logs = logsArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val cardId = obj.optNonBlankString("cardId") ?: return@mapNotNull null
            if (cardId !in validCardIds) return@mapNotNull null
            val logId = obj.optNonBlankString("id") ?: UUID.randomUUID().toString()
            if (!seenLogIds.add(logId)) return@mapNotNull null
            val logDirection = StudyDirection.fromStorageOrNull(obj.optNonBlankString("studyDirection"))
                ?: cardParentDirectionById[cardId]
                ?: StudyDirection.TERM_TO_DESCRIPTION
            CardStudyLog(
                id = logId,
                cardId = cardId,
                isCorrect = obj.optBooleanOrNull("isCorrect") ?: false,
                studiedAt = obj.optLongOrNull("studiedAt")?.takeIf { it > 0L } ?: now,
                studyDirection = logDirection,
            )
        }

        val sugorokuProgress = rootObj.optObjectOrNull("sugorokuProgress")?.let { obj ->
            val visited = obj.optArrayOrNull("visitedNodeIds")?.mapNotNull {
                it.asNonNullString()?.takeIf { id -> id.isNotBlank() }
            }?.toSet().orEmpty()
            val currentStepIndex = obj.optIntOrNull("currentStepIndex") ?: 0
            val lastCelebratedStepIndex = (obj.optIntOrNull("lastCelebratedStepIndex") ?: currentStepIndex)
                .coerceAtLeast(0)
            SugorokuProgress(
                id = obj.optNonBlankString("id") ?: "default_progress",
                currentStepIndex = currentStepIndex,
                currentProgressInStep = obj.optIntOrNull("currentProgressInStep") ?: 0,
                targetQuestionsPerStep = (obj.optIntOrNull("targetQuestionsPerStep") ?: 1).coerceAtLeast(1),
                totalQuestionsAnswered = obj.optIntOrNull("totalQuestionsAnswered") ?: 0,
                totalDistanceMeters = obj.optFloatOrNull("totalDistanceMeters") ?: 0.0f,
                visitedNodeIds = visited.ifEmpty { setOf("hakodateyama") },
                updatedAt = obj.optLongOrNull("updatedAt")?.takeIf { it > 0L } ?: now,
                lastCelebratedStepIndex = lastCelebratedStepIndex,
            )
        }

        val articlesArray = rootObj.optArrayOrNull("sourceArticles") ?: JsonArray(emptyList())
        val seenArticleIds = mutableSetOf<String>()
        val articles = articlesArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val articleId = obj.optNonBlankString("id") ?: UUID.randomUUID().toString()
            if (!seenArticleIds.add(articleId)) return@mapNotNull null
            val statusStr = obj.optNonBlankString("status") ?: ""
            val status = runCatching { ArticleStatus.valueOf(statusStr) }.getOrDefault(ArticleStatus.PENDING)
            val completedSections = obj.optArrayOrNull("completedSectionIndices")?.mapNotNull {
                it.asNonNullPrimitive()?.intOrNull
            }?.filter { it >= 0 }?.toSet().orEmpty()
            val rawTargetDeckId = obj.optNonBlankString("targetDeckId")
            val rawExtractionMode = obj.optNonBlankString("extractionMode")
            SourceArticle(
                id = articleId,
                url = obj.optNonBlankString("url") ?: "",
                title = obj.optNonBlankString("title") ?: "",
                domain = obj.optNonBlankString("domain") ?: "",
                extractedText = obj.optNonBlankString("extractedText") ?: "",
                status = status,
                createdAt = obj.optLongOrNull("createdAt")?.takeIf { it > 0L } ?: now,
                generatedCardCount = obj.optIntOrNull("generatedCardCount") ?: 0,
                completedSectionIndices = completedSections,
                targetDeckId = rawTargetDeckId?.takeIf { it in validDeckIds },
                extractionMode = rawExtractionMode?.let { modeName ->
                    runCatching { CardExtractionMode.valueOf(modeName) }.getOrNull()
                },
            )
        }

        val snapshot = DatabaseBackupSnapshot(
            subjects = subjects,
            decks = decks,
            cards = cards,
            studySessions = sessions,
            cardStudyLogs = logs,
            sugorokuProgress = sugorokuProgress,
            sourceArticles = articles,
        )
        repository.restoreSnapshot(snapshot)
        if (!repository.restoresSourceArticlesAtomically) {
            sourceArticleRepository?.replaceAllArticles(articles)
        }
        draftStore?.clearDraft()

        val regularDecksCount = decks.count { deck ->
            !deck.id.startsWith("bookmark_") &&
                !deck.id.startsWith("random_") &&
                !deck.id.startsWith("past_")
        }
        return ImportSummary(
            subjectsCount = subjects.size,
            decksCount = regularDecksCount,
            cardsCount = cards.size,
            isFullRestore = true,
            studySessionsCount = sessions.size,
            studyLogsCount = logs.size,
            sourceArticlesCount = articles.size,
        )
    }

    private fun extractCardField(cardObj: JsonObject, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            cardObj.optStringOrNull(key)?.takeIf { it.isNotEmpty() }
        } ?: ""

    private fun parseBookmarkedDirection(
        cardObj: JsonObject,
        isBookmarked: Boolean,
        fallbackDirection: StudyDirection,
    ): StudyDirection? {
        if (!isBookmarked) return null
        return StudyDirection.fromStorageOrNull(cardObj.optNonBlankString("bookmarkedDirection"))
            ?: fallbackDirection
    }

    private fun parseStudyDirection(obj: JsonObject?): StudyDirection {
        val raw = obj?.optNonBlankString("studyDirection")?.trim()
        if (!raw.isNullOrBlank()) {
            StudyDirection.entries.find { it.name.equals(raw, ignoreCase = true) }?.let { return it }
        }
        val reverseMode = obj?.optBooleanOrNull("reverseMode") ?: false
        return if (reverseMode) StudyDirection.DESCRIPTION_TO_TERM else StudyDirection.TERM_TO_DESCRIPTION
    }

    private suspend fun getOrCreateSubject(targetSubjectId: String?, defaultName: String): Subject {
        if (targetSubjectId != null) {
            val existing = repository.getSubjectById(targetSubjectId)
            if (existing != null) return existing
        }
        val newSubject = Subject(
            id = UUID.randomUUID().toString(),
            name = defaultName,
        )
        repository.saveSubject(newSubject)
        return newSubject
    }

    private fun extractElmBookTitle(bookHeadElem: JsonElement?): String = when (bookHeadElem) {
        null, is JsonNull -> "単語帳"
        is JsonObject -> {
            val title = bookHeadElem.optNonBlankString("title")
            cleanDeckTitle(title ?: "単語帳")
        }
        else -> {
            val text = bookHeadElem.asNonNullString()?.takeIf { it.isNotBlank() } ?: return "単語帳"
            if (text == "Bookmark") "ブックマーク帳" else cleanDeckTitle(text)
        }
    }

    private fun cleanDeckTitle(title: String): String = title
        .replace(Regex("""\s*[\(\[（]\s*(?:Part\s*)?\d+\s*[\)\]）]\s*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+Part\s*\d+\s*$""", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { title }
}
