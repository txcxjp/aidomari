package com.aidomari.app.core.importer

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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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
) {

    companion object {
        private val inspectJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun detectSchemaVersion(jsonString: String): Int? = runCatching {
            val root = inspectJson.parseToJsonElement(jsonString) as? JsonObject ?: return null
            if (!root.containsKey("subjects")) return null
            root["version"]?.jsonPrimitive?.intOrNull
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
                (rootElement["version"]?.jsonPrimitive?.intOrNull ?: 1) >= ExportRoot.CURRENT_SCHEMA_VERSION -> {
                importFullBackupV2(rootElement)
            }

            // 3. Aidomari v1 format: { "version": 1, "subjects": [ ... ] }
            rootElement is JsonObject && rootElement.containsKey("subjects") -> {
                importModernFormat(rootElement)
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

        val firstBook = array.first().jsonObject
        val rawTitle = firstBook["title"]?.jsonPrimitive?.content ?: "名称未設定デッキ"
        val deckName = cleanDeckTitle(rawTitle)
        val subject = getOrCreateSubject(targetSubjectId, deckName)

        val deckId = UUID.randomUUID().toString()
        val deck = Deck(
            id = deckId,
            subjectId = subject.id,
            name = deckName,
            splitSize = 10,
            autoContinue = false,
            sortOrder = 0,
        )
        repository.saveDeck(deck)

        val allCards = mutableListOf<Card>()
        for (item in array) {
            val bookObj = item.jsonObject
            val contentArray = bookObj["content"]?.jsonArray ?: continue
            contentArray.forEach { cardElem ->
                val cardObj = cardElem.jsonObject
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
        val booksArray = rootObj["books"]?.jsonArray
            ?: rootObj["menuModel"]?.jsonObject?.get("books")?.jsonArray
            ?: rootObj["preferenceModel"]?.jsonObject?.get("menuModel")?.jsonObject?.get("books")?.jsonArray
            ?: rootObj["playingModel"]?.jsonObject?.get("menuModel")?.jsonObject?.get("books")?.jsonArray
            ?: JsonArray(emptyList())

        if (booksArray.isEmpty()) return ImportSummary(0, 0, 0)

        val firstBook = booksArray.first().jsonObject
        val title = extractElmBookTitle(firstBook["bookHead"])
        val subject = getOrCreateSubject(targetSubjectId, title)

        val prefObj = booksArray.mapNotNull { it.jsonObject["preference"]?.jsonObject }.firstOrNull()
        val studyDirection = parseStudyDirection(prefObj)
        val shuffleMode = prefObj?.get("shuffleMode")?.jsonPrimitive?.booleanOrNull ?: false
        val autoContinue = prefObj?.get("autoContinue")?.jsonPrimitive?.booleanOrNull ?: false
        val autoSpeak = prefObj?.get("autoSpeak")?.jsonPrimitive?.booleanOrNull ?: false
        val speechRate = prefObj?.get("speechRate")?.jsonPrimitive?.content?.toFloatOrNull() ?: 1.0f
        val splitSize = prefObj?.get("numOfPreference")?.jsonPrimitive?.intOrNull ?: 10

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
            val bookObj = bookElem.jsonObject
            val contentArray = bookObj["content"]?.jsonArray ?: continue
            contentArray.forEach { cardElem ->
                val cardObj = cardElem.jsonObject
                // Elm uses "word" and "meaning"
                val term = extractCardField(cardObj, "word", "term", "front")
                val description = extractCardField(cardObj, "meaning", "description", "back")
                val userQuestion = cardObj["user_question"]?.jsonPrimitive?.content ?: ""
                val userSupplement = cardObj["user_supplement"]?.jsonPrimitive?.content ?: ""
                val bookmarkId = cardObj["bookmark_id"]?.jsonPrimitive?.intOrNull ?: 0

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

    private suspend fun importModernFormat(rootObj: JsonObject): ImportSummary {
        val subjectsArray = rootObj["subjects"]?.jsonArray ?: JsonArray(emptyList())
        var subjectsImported = 0
        var decksImported = 0
        var cardsImported = 0

        for (subElem in subjectsArray) {
            val subObj = subElem.jsonObject
            val subjectName = subObj["name"]?.jsonPrimitive?.content ?: "新規教科"
            val ttsLanguage = subObj["ttsLanguage"]?.jsonPrimitive?.content ?: "auto"

            val subjectId = UUID.randomUUID().toString()
            val subject = Subject(
                id = subjectId,
                name = subjectName,
                ttsLanguage = ttsLanguage,
                sortOrder = subjectsImported,
            )
            repository.saveSubject(subject)
            subjectsImported++

            val decksArray = subObj["decks"]?.jsonArray ?: JsonArray(emptyList())
            for (deckElem in decksArray) {
                val deckObj = deckElem.jsonObject
                val deckName = deckObj["name"]?.jsonPrimitive?.content ?: "新規デッキ"
                val splitSize = deckObj["splitSize"]?.jsonPrimitive?.intOrNull ?: 50
                val autoContinue = deckObj["autoContinue"]?.jsonPrimitive?.booleanOrNull ?: false
                val shuffleMode = deckObj["shuffleMode"]?.jsonPrimitive?.booleanOrNull ?: false
                val studyDirection = parseStudyDirection(deckObj)
                val autoSpeak = deckObj["autoSpeak"]?.jsonPrimitive?.booleanOrNull ?: false
                val speechRate = deckObj["speechRate"]?.jsonPrimitive?.content?.toFloatOrNull() ?: 1.0f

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
                    sortOrder = decksImported,
                )
                repository.saveDeck(deck)
                decksImported++

                val cardsArray = deckObj["cards"]?.jsonArray ?: JsonArray(emptyList())
                val cards = mutableListOf<Card>()
                cardsArray.forEachIndexed { index, cardElem ->
                    val cardObj = cardElem.jsonObject
                    val term = extractCardField(cardObj, "term", "front")
                    val description = extractCardField(cardObj, "description", "back")
                    val userQuestion = cardObj["userQuestion"]?.jsonPrimitive?.content ?: ""
                    val userSupplement = cardObj["userSupplement"]?.jsonPrimitive?.content ?: ""
                    val isBookmarked = cardObj["isBookmarked"]?.jsonPrimitive?.booleanOrNull ?: false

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
        val subjectsArray = rootObj["subjects"]?.jsonArray ?: JsonArray(emptyList())

        val subjects = mutableListOf<Subject>()
        val decks = mutableListOf<Deck>()
        val cards = mutableListOf<Card>()
        val seenSubjectIds = mutableSetOf<String>()
        val seenDeckIds = mutableSetOf<String>()
        val seenCardIds = mutableSetOf<String>()

        subjectsArray.forEachIndexed { subIndex, subElem ->
            val subObj = subElem.jsonObject
            val rawSubId = optString(subObj, "id").ifBlank { UUID.randomUUID().toString() }
            if (!seenSubjectIds.add(rawSubId)) return@forEachIndexed
            val subject = Subject(
                id = rawSubId,
                name = optString(subObj, "name").ifBlank { "新規教科" },
                ttsLanguage = optString(subObj, "ttsLanguage").ifBlank { "auto" },
                sortOrder = optInt(subObj, "sortOrder") ?: subIndex,
                createdAt = optLong(subObj, "createdAt")?.takeIf { it > 0L } ?: now,
                isArchived = optBoolean(subObj, "isArchived") ?: false,
                colorTheme = optNullableString(subObj, "colorTheme"),
            )
            subjects.add(subject)

            val decksArray = subObj["decks"]?.jsonArray ?: JsonArray(emptyList())
            decksArray.forEachIndexed { deckIndex, deckElem ->
                val deckObj = deckElem.jsonObject
                val rawDeckId = optString(deckObj, "id").ifBlank { UUID.randomUUID().toString() }
                if (!seenDeckIds.add(rawDeckId)) return@forEachIndexed
                val deck = Deck(
                    id = rawDeckId,
                    subjectId = subject.id,
                    name = optString(deckObj, "name").ifBlank { "新規デッキ" },
                    splitSize = optInt(deckObj, "splitSize") ?: 50,
                    autoContinue = optBoolean(deckObj, "autoContinue") ?: false,
                    shuffleMode = optBoolean(deckObj, "shuffleMode") ?: false,
                    studyDirection = parseStudyDirection(deckObj),
                    autoSpeak = optBoolean(deckObj, "autoSpeak") ?: false,
                    speechRate = optFloat(deckObj, "speechRate") ?: 1.0f,
                    sortOrder = optInt(deckObj, "sortOrder") ?: deckIndex,
                    createdAt = optLong(deckObj, "createdAt")?.takeIf { it > 0L } ?: now,
                )
                decks.add(deck)

                val cardsArray = deckObj["cards"]?.jsonArray ?: JsonArray(emptyList())
                val rawCardsForDeck = mutableListOf<Pair<Int?, Card>>()
                cardsArray.forEach { cardElem ->
                    val cardObj = cardElem.jsonObject
                    val term = extractCardField(cardObj, "term", "front")
                    val description = extractCardField(cardObj, "description", "back")
                    if (term.isBlank() && description.isBlank()) return@forEach
                    val rawCardId = optString(cardObj, "id").ifBlank { UUID.randomUUID().toString() }
                    if (!seenCardIds.add(rawCardId)) return@forEach
                    val explicitOrder = optInt(cardObj, "orderIndex")
                    val card = Card(
                        id = rawCardId,
                        deckId = deck.id,
                        term = term,
                        description = description,
                        userQuestion = optString(cardObj, "userQuestion"),
                        userSupplement = optString(cardObj, "userSupplement"),
                        isBookmarked = optBoolean(cardObj, "isBookmarked") ?: false,
                        orderIndex = explicitOrder ?: rawCardsForDeck.size,
                        createdAt = optLong(cardObj, "createdAt")?.takeIf { it > 0L } ?: now,
                        snoozedUntil = optNullableLong(cardObj, "snoozedUntil"),
                        snoozeLevel = optInt(cardObj, "snoozeLevel") ?: 0,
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

        val validDeckIds = decks.map { it.id }.toSet()
        val validCardIds = cards.map { it.id }.toSet()

        val sessionsArray = rootObj["studySessions"]?.jsonArray ?: JsonArray(emptyList())
        val sessions = sessionsArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val deckId = optString(obj, "deckId")
            if (deckId !in validDeckIds) return@mapNotNull null
            val queueIds = obj["queueCardIds"]?.jsonArray?.mapNotNull {
                runCatching { it.jsonPrimitive.content }.getOrNull()
            }?.filter { it in validCardIds }.orEmpty()
            val retryIds = obj["retryCardIds"]?.jsonArray?.mapNotNull {
                runCatching { it.jsonPrimitive.content }.getOrNull()
            }?.filter { it in validCardIds }.orEmpty()
            val completedParts = obj["completedPartIndices"]?.jsonArray?.mapNotNull {
                runCatching { it.jsonPrimitive.intOrNull }.getOrNull()
            }?.toSet().orEmpty()
            StudySession(
                deckId = deckId,
                partIndex = optInt(obj, "partIndex") ?: 0,
                currentCardIndex = optInt(obj, "currentCardIndex") ?: 0,
                queueCardIds = queueIds,
                retryCardIds = retryIds,
                isCompleted = optBoolean(obj, "isCompleted") ?: false,
                lastStudiedAt = optLong(obj, "lastStudiedAt")?.takeIf { it > 0L } ?: now,
                completedPartIndices = completedParts,
            )
        }.distinctBy { it.deckId }

        val logsArray = rootObj["cardStudyLogs"]?.jsonArray ?: JsonArray(emptyList())
        val seenLogIds = mutableSetOf<String>()
        val logs = logsArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val cardId = optString(obj, "cardId")
            if (cardId !in validCardIds) return@mapNotNull null
            val logId = optString(obj, "id").ifBlank { UUID.randomUUID().toString() }
            if (!seenLogIds.add(logId)) return@mapNotNull null
            CardStudyLog(
                id = logId,
                cardId = cardId,
                isCorrect = optBoolean(obj, "isCorrect") ?: false,
                studiedAt = optLong(obj, "studiedAt")?.takeIf { it > 0L } ?: now,
            )
        }

        val sugorokuProgress = (rootObj["sugorokuProgress"] as? JsonObject)?.let { obj ->
            val visited = obj["visitedNodeIds"]?.jsonArray?.mapNotNull {
                runCatching { it.jsonPrimitive.content }.getOrNull()?.takeIf { id -> id.isNotBlank() }
            }?.toSet().orEmpty()
            val currentStepIndex = optInt(obj, "currentStepIndex") ?: 0
            val lastCelebratedStepIndex = (optInt(obj, "lastCelebratedStepIndex") ?: currentStepIndex)
                .coerceAtLeast(0)
            SugorokuProgress(
                id = optString(obj, "id").ifBlank { "default_progress" },
                currentStepIndex = currentStepIndex,
                currentProgressInStep = optInt(obj, "currentProgressInStep") ?: 0,
                targetQuestionsPerStep = (optInt(obj, "targetQuestionsPerStep") ?: 1).coerceAtLeast(1),
                totalQuestionsAnswered = optInt(obj, "totalQuestionsAnswered") ?: 0,
                totalDistanceMeters = optFloat(obj, "totalDistanceMeters") ?: 0.0f,
                visitedNodeIds = visited.ifEmpty { setOf("hakodateyama") },
                updatedAt = optLong(obj, "updatedAt")?.takeIf { it > 0L } ?: now,
                lastCelebratedStepIndex = lastCelebratedStepIndex,
            )
        }

        val hasArticlesField = rootObj.containsKey("sourceArticles")
        val articlesArray = rootObj["sourceArticles"]?.jsonArray ?: JsonArray(emptyList())
        val seenArticleIds = mutableSetOf<String>()
        val articles = articlesArray.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val articleId = optString(obj, "id").ifBlank { UUID.randomUUID().toString() }
            if (!seenArticleIds.add(articleId)) return@mapNotNull null
            val statusStr = optString(obj, "status")
            val status = runCatching { ArticleStatus.valueOf(statusStr) }.getOrDefault(ArticleStatus.PENDING)
            val completedSections = obj["completedSectionIndices"]?.jsonArray?.mapNotNull {
                runCatching { it.jsonPrimitive.intOrNull }.getOrNull()
            }?.filter { it >= 0 }?.toSet().orEmpty()
            val rawTargetDeckId = optNullableString(obj, "targetDeckId")
            val rawExtractionMode = optNullableString(obj, "extractionMode")
            SourceArticle(
                id = articleId,
                url = optString(obj, "url"),
                title = optString(obj, "title"),
                domain = optString(obj, "domain"),
                extractedText = optString(obj, "extractedText"),
                status = status,
                createdAt = optLong(obj, "createdAt")?.takeIf { it > 0L } ?: now,
                generatedCardCount = optInt(obj, "generatedCardCount") ?: 0,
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
        if (hasArticlesField && sourceArticleRepository != null) {
            sourceArticleRepository.replaceAllArticles(articles)
        }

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
            sourceArticlesCount = if (hasArticlesField) articles.size else 0,
        )
    }

    private fun optString(obj: JsonObject, key: String): String =
        optNullableString(obj, key) ?: ""

    private fun optNullableString(obj: JsonObject, key: String): String? {
        val elem = obj[key] ?: return null
        if (elem is JsonNull) return null
        return runCatching { elem.jsonPrimitive.content }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun optInt(obj: JsonObject, key: String): Int? {
        val elem = obj[key] ?: return null
        if (elem is JsonNull) return null
        return runCatching { elem.jsonPrimitive.intOrNull }.getOrNull()
    }

    private fun optLong(obj: JsonObject, key: String): Long? {
        val elem = obj[key] ?: return null
        if (elem is JsonNull) return null
        return runCatching { elem.jsonPrimitive.longOrNull }.getOrNull()
    }

    private fun optNullableLong(obj: JsonObject, key: String): Long? = optLong(obj, key)

    private fun optFloat(obj: JsonObject, key: String): Float? {
        val elem = obj[key] ?: return null
        if (elem is JsonNull) return null
        return runCatching { elem.jsonPrimitive.floatOrNull }.getOrNull()
    }

    private fun optBoolean(obj: JsonObject, key: String): Boolean? {
        val elem = obj[key] ?: return null
        if (elem is JsonNull) return null
        return runCatching { elem.jsonPrimitive.booleanOrNull }.getOrNull()
    }

    private fun extractCardField(cardObj: JsonObject, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            runCatching { cardObj[key]?.jsonPrimitive?.content }.getOrNull()
        } ?: ""

    private fun parseStudyDirection(obj: JsonObject?): StudyDirection {
        val raw = runCatching { obj?.get("studyDirection")?.jsonPrimitive?.content?.trim() }.getOrNull()
        if (!raw.isNullOrBlank()) {
            StudyDirection.entries.find { it.name.equals(raw, ignoreCase = true) }?.let { return it }
        }
        val reverseMode = runCatching { obj?.get("reverseMode")?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false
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

    private fun extractElmBookTitle(bookHeadElem: JsonElement?): String {
        if (bookHeadElem == null) return "単語帳"
        return when (bookHeadElem) {
            is JsonObject -> {
                val title = bookHeadElem["title"]?.jsonPrimitive?.content
                cleanDeckTitle(title ?: "単語帳")
            }
            else -> {
                val text = bookHeadElem.jsonPrimitive.content
                if (text == "Bookmark") "ブックマーク帳" else cleanDeckTitle(text)
            }
        }
    }

    private fun cleanDeckTitle(title: String): String = title
        .replace(Regex("""\s*[\(\[（]\s*(?:Part\s*)?\d+\s*[\)\]）]\s*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+Part\s*\d+\s*$""", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { title }
}
