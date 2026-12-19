package com.aidomari.app.core.ai

import com.aidomari.app.domain.model.ai.CardExtractionMode
import com.aidomari.app.domain.model.ai.GeneratedCardProposal
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.InterruptedIOException

sealed interface GenerationProgress {
    data class AnalyzingThemes(val message: String = "記事の構成と主要テーマを分析中...") : GenerationProgress
    data class GeneratingThemeCards(
        val currentThemeIndex: Int,
        val totalThemes: Int,
        val currentThemeName: String,
        val generatedCardsSoFar: Int,
        val partialCards: List<GeneratedCardProposal> = emptyList(),
        val completedSectionIndices: Set<Int> = emptySet(),
    ) : GenerationProgress {
        val fraction: Float get() = if (totalThemes > 0) currentThemeIndex.toFloat() / totalThemes.toFloat() else 0f
        val displayMessage: String get() = "($currentThemeIndex/$totalThemes) を作成中: $currentThemeName (${generatedCardsSoFar}問抽出済)"
    }
    data class WaitingForRateLimit(
        val waitSeconds: Int,
        val attempt: Int,
        val maxAttempts: Int,
    ) : GenerationProgress {
        val displayMessage: String get() = "利用制限のため${waitSeconds}秒待機中 ($attempt/$maxAttempts)..."
    }
    data class Deduplicating(val totalExtracted: Int) : GenerationProgress {
        val displayMessage: String get() = "重複チェック & 統合中... (計${totalExtracted}問)"
    }
}

/**
 * Thrown when card generation stops mid-way after one or more sections/themes have already produced cards,
 * allowing callers to offer partial recovery instead of discarding completed work.
 */
class PartialCardGenerationException(
    val partialCards: List<GeneratedCardProposal>,
    cause: Throwable,
    val completedSectionIndices: Set<Int> = emptySet(),
) : Exception(cause.message, cause)

internal data class SmartArticleAnalysis(
    val resolvedMode: CardExtractionMode,
    val themes: List<String>,
)

interface GeminiApiClient {
    suspend fun testConnection(apiKey: String, model: String = GeminiConfig.DEFAULT_MODEL): Result<Boolean>

    suspend fun fetchAvailableModels(apiKey: String): Result<List<String>>

    suspend fun extractThemes(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String = GeminiConfig.DEFAULT_MODEL,
        mode: CardExtractionMode = CardExtractionMode.SMART,
    ): Result<List<String>>

    suspend fun generateCardsForTheme(
        title: String,
        url: String,
        content: String,
        theme: String,
        apiKey: String,
        model: String = GeminiConfig.DEFAULT_MODEL,
        temperature: Float = GeminiConfig.DEFAULT_TEMPERATURE,
        mode: CardExtractionMode = CardExtractionMode.SMART,
        otherThemes: List<String> = emptyList(),
        alreadyExtractedTerms: List<String> = emptyList(),
    ): Result<List<GeneratedCardProposal>>

    suspend fun generateCardsFromArticle(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String = GeminiConfig.DEFAULT_MODEL,
        temperature: Float = GeminiConfig.DEFAULT_TEMPERATURE,
        mode: CardExtractionMode = CardExtractionMode.SMART,
        onProgress: (GenerationProgress) -> Unit = {},
    ): Result<List<GeneratedCardProposal>>

    suspend fun generateCardsFromSections(
        title: String,
        url: String,
        sections: List<ArticleSection>,
        apiKey: String,
        model: String = GeminiConfig.DEFAULT_MODEL,
        temperature: Float = GeminiConfig.DEFAULT_TEMPERATURE,
        mode: CardExtractionMode = CardExtractionMode.SMART,
        onProgress: (GenerationProgress) -> Unit = {},
    ): Result<List<GeneratedCardProposal>> = generateCardsFromArticle(
        title = title,
        url = url,
        content = sections.joinToString("\n\n") { it.content },
        apiKey = apiKey,
        model = model,
        temperature = temperature,
        mode = mode,
        onProgress = onProgress,
    )
}

class GeminiApiClientImpl(
    private val httpTransport: HttpTransport = DefaultHttpsUrlConnectionTransport(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    },
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val initialRetryDelayMs: Long = DEFAULT_INITIAL_RETRY_DELAY_MS,
    private val rateLimitFallbackDelayMs: Long = DEFAULT_RATE_LIMIT_FALLBACK_DELAY_MS,
    private val interSectionDelayMs: Long = DEFAULT_INTER_SECTION_DELAY_MS,
) : GeminiApiClient {

    private suspend fun executeWithRetry(
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
        block: suspend () -> HttpResponse,
    ): HttpResponse {
        var currentDelay = initialRetryDelayMs
        var lastResponse: HttpResponse? = null
        for (attempt in 0..maxRetries) {
            try {
                val response = block()
                if (response.statusCode != 503 && response.statusCode != 429) {
                    return response
                }
                lastResponse = response

                if (response.statusCode == 429 && isDailyQuotaExhausted(response.body)) {
                    return response
                }

                if (attempt < maxRetries) {
                    val delayMs = if (response.statusCode == 429) {
                        val serverDelayMs = parseRetryDelayMs(response)
                        val waitMs = if (serverDelayMs != null) {
                            (serverDelayMs + 1_000L).coerceIn(1_000L, MAX_RETRY_WAIT_MS)
                        } else {
                            (rateLimitFallbackDelayMs * (attempt + 1)).coerceAtMost(MAX_RETRY_WAIT_MS)
                        }
                        val waitSeconds = ((waitMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                        onWaitProgress?.invoke(
                            GenerationProgress.WaitingForRateLimit(
                                waitSeconds = waitSeconds,
                                attempt = attempt + 1,
                                maxAttempts = maxRetries,
                            ),
                        )
                        waitMs
                    } else {
                        currentDelay.also { currentDelay *= 2 }
                    }
                    kotlinx.coroutines.delay(delayMs)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: InterruptedIOException) {
                // Do not retry long read timeouts: the server may have already accepted the request,
                // and retrying wastes both wait time and daily free-tier quota.
                throw IllegalStateException(
                    "応答がタイムアウトしました（処理に時間がかかっているか、モデル側が混雑しています。時間をおくか別のモデルをお試しください）",
                    e,
                )
            } catch (e: Exception) {
                if (attempt >= maxRetries) throw e
                if (attempt < maxRetries) {
                    kotlinx.coroutines.delay(currentDelay)
                    currentDelay *= 2
                }
            }
        }
        return lastResponse ?: block()
    }

    private suspend fun postWithRetry(
        endpoint: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
    ): HttpResponse = executeWithRetry(onWaitProgress) {
        httpTransport.post(endpoint, jsonBody, headers)
    }

    private suspend fun getWithRetry(
        endpoint: String,
        headers: Map<String, String> = emptyMap(),
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
    ): HttpResponse = executeWithRetry(onWaitProgress) {
        httpTransport.get(endpoint, headers)
    }

    override suspend fun testConnection(apiKey: String, model: String): Result<Boolean> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが入力されていません" }

        val endpoint = "$BASE_URL/$model:generateContent?key=$apiKey"
        val requestBody = buildJsonObject {
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        putJsonArray("parts") {
                            add(
                                buildJsonObject {
                                    put("text", "ping")
                                },
                            )
                        }
                    },
                )
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", 10)
            }
        }.toString()

        // Fail fast without retrying (maxRetries = 0) and with a short timeout so slow or
        // overloaded models do not leave the settings dialog stuck on "検証中...".
        val response = try {
            httpTransport.postWithTimeout(
                url = endpoint,
                jsonBody = requestBody,
                timeoutMs = CONNECTION_TEST_TIMEOUT_MS,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: InterruptedIOException) { // Covers SocketTimeoutException as well
            throw IllegalStateException(
                "接続がタイムアウトしました（選択中のモデル「$model」が応答していません。別のモデルをお試しください）",
                e,
            )
        }
        if (response.isSuccessful) {
            true
        } else {
            val errorMsg = parseErrorMessage(response.body, response.statusCode)
            throw IllegalArgumentException(errorMsg)
        }
    }.onFailure { if (it is CancellationException) throw it }

    override suspend fun fetchAvailableModels(apiKey: String): Result<List<String>> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが入力されていません" }

        val endpoint = "$BASE_URL?key=$apiKey"
        val response = getWithRetry(endpoint)
        if (!response.isSuccessful) {
            val errorMsg = parseErrorMessage(response.body, response.statusCode)
            throw IllegalArgumentException(errorMsg)
        }

        val root = json.parseToJsonElement(response.body).jsonObject
        val modelsArray = root["models"]?.jsonArray ?: emptyList()

        val extracted = modelsArray.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.content?.removePrefix("models/") ?: return@mapNotNull null
            val methods = obj["supportedGenerationMethods"]?.jsonArray?.mapNotNull {
                it.jsonPrimitive.content
            } ?: emptyList()

            if ("generateContent" in methods && name.startsWith("gemini-")) {
                name
            } else {
                null
            }
        }

        if (extracted.isEmpty()) {
            GeminiConfig.AVAILABLE_MODELS
        } else {
            extracted.distinct().sortedWith(
                Comparator { a, b ->
                    when {
                        a == GeminiConfig.DEFAULT_MODEL -> -1
                        b == GeminiConfig.DEFAULT_MODEL -> 1
                        a.contains("flash") && !b.contains("flash") -> -1
                        !a.contains("flash") && b.contains("flash") -> 1
                        else -> b.compareTo(a)
                    }
                },
            )
        }
    }

    override suspend fun extractThemes(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String,
        mode: CardExtractionMode,
    ): Result<List<String>> = extractThemesInternal(title, url, content, apiKey, model, mode, onWaitProgress = null)

    private suspend fun extractThemesInternal(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String,
        mode: CardExtractionMode,
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
    ): Result<List<String>> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが設定されていません" }
        require(content.isNotBlank()) { "解析対象の記事本文が空です" }

        val endpoint = "$BASE_URL/$model:generateContent?key=$apiKey"
        val systemInstruction = buildThemeExtractionSystemInstruction(mode = mode)
        val prompt = buildThemeExtractionPrompt(title = title, url = url, content = content, mode = mode)

        val requestBody = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", systemInstruction) })
                }
            }
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", prompt) })
                        }
                    },
                )
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.2f)
                put("responseMimeType", "application/json")
                put("responseSchema", buildThemeResponseSchema())
            }
        }.toString()

        val response = postWithRetry(endpoint, requestBody, onWaitProgress = onWaitProgress)
        if (!response.isSuccessful) {
            val errorMsg = parseErrorMessage(response.body, response.statusCode)
            throw IllegalStateException(errorMsg)
        }

        parseThemesFromGeminiResponse(response.body)
    }

    internal suspend fun analyzeArticleForSmartMode(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String = GeminiConfig.DEFAULT_MODEL,
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
    ): Result<SmartArticleAnalysis> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが設定されていません" }
        require(content.isNotBlank()) { "解析対象の記事本文が空です" }

        val endpoint = "$BASE_URL/$model:generateContent?key=$apiKey"
        val systemInstruction = buildSmartAnalysisSystemInstruction()
        val prompt = buildThemeExtractionPrompt(
            title = title,
            url = url,
            content = content,
            mode = CardExtractionMode.SMART,
        )

        val requestBody = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", systemInstruction) })
                }
            }
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", prompt) })
                        }
                    },
                )
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.2f)
                put("responseMimeType", "application/json")
                put("responseSchema", buildSmartAnalysisResponseSchema())
            }
        }.toString()

        val response = postWithRetry(endpoint, requestBody, onWaitProgress = onWaitProgress)
        if (!response.isSuccessful) {
            val errorMsg = parseErrorMessage(response.body, response.statusCode)
            throw IllegalStateException(errorMsg)
        }

        parseSmartAnalysisFromGeminiResponse(response.body)
    }

    override suspend fun generateCardsForTheme(
        title: String,
        url: String,
        content: String,
        theme: String,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        otherThemes: List<String>,
        alreadyExtractedTerms: List<String>,
    ): Result<List<GeneratedCardProposal>> = generateCardsForThemeInternal(
        title = title,
        url = url,
        content = content,
        theme = theme,
        apiKey = apiKey,
        model = model,
        temperature = temperature,
        mode = mode,
        otherThemes = otherThemes,
        alreadyExtractedTerms = alreadyExtractedTerms,
        onWaitProgress = null,
    )

    private suspend fun generateCardsForThemeInternal(
        title: String,
        url: String,
        content: String,
        theme: String,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        otherThemes: List<String> = emptyList(),
        alreadyExtractedTerms: List<String> = emptyList(),
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
    ): Result<List<GeneratedCardProposal>> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが設定されていません" }
        require(content.isNotBlank()) { "解析対象の記事本文が空です" }
        require(theme.isNotBlank()) { "対象テーマが空です" }

        val endpoint = "$BASE_URL/$model:generateContent?key=$apiKey"
        val systemInstruction = buildCardExtractionSystemInstruction(mode = mode, isThemeScoped = true)
        val prompt = buildThemeCardExtractionPrompt(
            title = title,
            url = url,
            content = content,
            theme = theme,
            mode = mode,
            otherThemes = otherThemes,
            alreadyExtractedTerms = alreadyExtractedTerms,
        )

        val requestBody = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", systemInstruction) })
                }
            }
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", prompt) })
                        }
                    },
                )
            }
            putJsonObject("generationConfig") {
                put("temperature", temperature)
                put("responseMimeType", "application/json")
                put("responseSchema", buildCardResponseSchema())
            }
        }.toString()

        val response = postWithRetry(endpoint, requestBody, onWaitProgress = onWaitProgress)
        if (!response.isSuccessful) {
            val errorMsg = parseErrorMessage(response.body, response.statusCode)
            throw IllegalStateException(errorMsg)
        }

        parseCardsFromGeminiResponse(response.body, sourceUrl = url, sourceTitle = title)
    }

    private suspend fun generateCardsForSectionInternal(
        title: String,
        url: String,
        sectionTitle: String,
        content: String,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        alreadyExtractedTerms: List<String> = emptyList(),
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
    ): Result<List<GeneratedCardProposal>> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが設定されていません" }
        require(content.isNotBlank()) { "解析対象の記事本文が空です" }
        require(sectionTitle.isNotBlank()) { "対象セクションが空です" }

        val endpoint = "$BASE_URL/$model:generateContent?key=$apiKey"
        val systemInstruction = buildCardExtractionSystemInstruction(
            mode = mode,
            scope = ExtractionScope.ISOLATED_SECTION,
        )
        val prompt = buildSectionCardExtractionPrompt(
            title = title,
            url = url,
            sectionTitle = sectionTitle,
            content = content,
            mode = mode,
            alreadyExtractedTerms = alreadyExtractedTerms,
        )

        val requestBody = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", systemInstruction) })
                }
            }
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", prompt) })
                        }
                    },
                )
            }
            putJsonObject("generationConfig") {
                put("temperature", temperature)
                put("responseMimeType", "application/json")
                put("responseSchema", buildCardResponseSchema())
            }
        }.toString()

        val response = postWithRetry(endpoint, requestBody, onWaitProgress = onWaitProgress)
        if (!response.isSuccessful) {
            val errorMsg = parseErrorMessage(response.body, response.statusCode)
            throw IllegalStateException(errorMsg)
        }

        parseCardsFromGeminiResponse(response.body, sourceUrl = url, sourceTitle = title)
    }

    override suspend fun generateCardsFromSections(
        title: String,
        url: String,
        sections: List<ArticleSection>,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        onProgress: (GenerationProgress) -> Unit,
    ): Result<List<GeneratedCardProposal>> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが設定されていません" }
        require(sections.isNotEmpty()) { "解析対象のセクションがありません" }

        val waitHandler: (GenerationProgress.WaitingForRateLimit) -> Unit = { wait ->
            onProgress(wait)
        }
        val effectiveMode = when (mode) {
            CardExtractionMode.CORE -> CardExtractionMode.CORE
            CardExtractionMode.KNOWLEDGE -> CardExtractionMode.KNOWLEDGE
            CardExtractionMode.SMART -> {
                onProgress(GenerationProgress.AnalyzingThemes("記事のタイプを判定中..."))
                val sample = buildSmartClassificationSample(sections)
                val analysis = analyzeArticleForSmartMode(
                    title = title,
                    url = url,
                    content = sample,
                    apiKey = apiKey,
                    model = model,
                    onWaitProgress = waitHandler,
                ).getOrThrow()
                val modeMsg = if (analysis.resolvedMode == CardExtractionMode.CORE) {
                    "要旨重視の記事と判定（コアモードで抽出中...）"
                } else {
                    "体系知識の記事と判定（網羅モードで抽出中...）"
                }
                onProgress(GenerationProgress.AnalyzingThemes(modeMsg))
                analysis.resolvedMode
            }
        }

        val allProposals = mutableListOf<GeneratedCardProposal>()
        val completedSectionIndices = linkedSetOf<Int>()

        try {
            for ((index, section) in sections.withIndex()) {
                onProgress(
                    GenerationProgress.GeneratingThemeCards(
                        currentThemeIndex = index + 1,
                        totalThemes = sections.size,
                        currentThemeName = section.title,
                        generatedCardsSoFar = allProposals.size,
                        partialCards = deduplicateCardProposals(allProposals),
                        completedSectionIndices = completedSectionIndices.toSet(),
                    ),
                )
                val shouldDelay = (index > 0 || mode == CardExtractionMode.SMART) && interSectionDelayMs > 0L
                if (shouldDelay) {
                    kotlinx.coroutines.delay(interSectionDelayMs)
                }

                val cards = generateCardsForSectionInternal(
                    title = title,
                    url = url,
                    sectionTitle = section.title,
                    content = section.content,
                    apiKey = apiKey,
                    model = model,
                    temperature = temperature,
                    mode = effectiveMode,
                    alreadyExtractedTerms = allProposals.map { it.term }.distinct().takeLast(MAX_HINT_TERMS),
                    onWaitProgress = waitHandler,
                ).getOrThrow()
                allProposals.addAll(cards)
                completedSectionIndices.add(section.index)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            val partial = deduplicateCardProposals(allProposals)
            if (partial.isNotEmpty()) {
                throw PartialCardGenerationException(
                    partialCards = partial,
                    cause = e,
                    completedSectionIndices = completedSectionIndices.toSet(),
                )
            }
            throw e
        }

        onProgress(GenerationProgress.Deduplicating(allProposals.size))
        deduplicateCardProposals(allProposals)
    }

    internal fun buildSmartClassificationSample(sections: List<ArticleSection>): String {
        val outline = sections.take(MAX_SMART_OUTLINE_SECTIONS).joinToString("\n") { "- ${it.title}" }
        val nonFootnote = sections.filterNot { it.isReferenceOrFootnote }.ifEmpty { sections }
        val bodySample = StringBuilder()
        for (section in nonFootnote) {
            if (bodySample.length >= MAX_SMART_SAMPLE_CHARS) break
            val remaining = MAX_SMART_SAMPLE_CHARS - bodySample.length
            if (bodySample.isNotEmpty()) bodySample.append("\n\n")
            bodySample.append(section.content.take(remaining))
        }
        return buildString {
            if (sections.size >= 2) {
                append("【セクション構成（全").append(sections.size).append("件）】\n")
                append(outline)
                append("\n\n")
            }
            append("【本文サンプル】\n")
            append(bodySample.toString().trim())
        }
    }

    override suspend fun generateCardsFromArticle(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        onProgress: (GenerationProgress) -> Unit,
    ): Result<List<GeneratedCardProposal>> = runCatching {
        require(apiKey.isNotBlank()) { "APIキーが設定されていません" }
        require(content.isNotBlank()) { "解析対象の記事本文が空です" }

        val sections = ArticleSectionParser.parse(title, content)
        if (sections.size >= 2) {
            return@runCatching generateCardsFromSections(
                title = title,
                url = url,
                sections = sections,
                apiKey = apiKey,
                model = model,
                temperature = temperature,
                mode = mode,
                onProgress = onProgress,
            ).getOrThrow()
        }

        val waitHandler: (GenerationProgress.WaitingForRateLimit) -> Unit = { wait ->
            onProgress(wait)
        }

        val (effectiveMode, rawThemes) = when (mode) {
            CardExtractionMode.CORE -> {
                onProgress(GenerationProgress.AnalyzingThemes("コア概念を抽出中..."))
                return@runCatching generateCardsDirectly(
                    title,
                    url,
                    content,
                    apiKey,
                    model,
                    temperature,
                    CardExtractionMode.CORE,
                    onWaitProgress = waitHandler,
                )
            }
            CardExtractionMode.SMART -> {
                onProgress(GenerationProgress.AnalyzingThemes("記事のタイプと主要テーマを分析中..."))
                val analysis = analyzeArticleForSmartMode(
                    title,
                    url,
                    content,
                    apiKey,
                    model,
                    onWaitProgress = waitHandler,
                ).getOrThrow()
                if (analysis.resolvedMode == CardExtractionMode.CORE) {
                    onProgress(GenerationProgress.AnalyzingThemes("要旨重視の記事と判定（コアモードで抽出中...）"))
                    return@runCatching generateCardsDirectly(
                        title,
                        url,
                        content,
                        apiKey,
                        model,
                        temperature,
                        CardExtractionMode.CORE,
                        themeHints = analysis.themes,
                        onWaitProgress = waitHandler,
                    )
                }
                CardExtractionMode.KNOWLEDGE to analysis.themes
            }
            CardExtractionMode.KNOWLEDGE -> {
                onProgress(GenerationProgress.AnalyzingThemes())
                CardExtractionMode.KNOWLEDGE to extractThemesInternal(
                    title,
                    url,
                    content,
                    apiKey,
                    model,
                    CardExtractionMode.KNOWLEDGE,
                    onWaitProgress = waitHandler,
                ).getOrThrow()
            }
        }

        val themes = if (rawThemes.isNotEmpty()) {
            rawThemes
        } else {
            listOf(title.ifBlank { "主要論点" })
        }

        val allProposals = mutableListOf<GeneratedCardProposal>()
        try {
            for ((index, theme) in themes.withIndex()) {
                if (index > 0) {
                    kotlinx.coroutines.delay(interSectionDelayMs)
                }
                onProgress(
                    GenerationProgress.GeneratingThemeCards(
                        currentThemeIndex = index + 1,
                        totalThemes = themes.size,
                        currentThemeName = theme,
                        generatedCardsSoFar = allProposals.size,
                        partialCards = deduplicateCardProposals(allProposals),
                    ),
                )

                val themeCardsResult = generateCardsForThemeInternal(
                    title = title,
                    url = url,
                    content = content,
                    theme = theme,
                    apiKey = apiKey,
                    model = model,
                    temperature = temperature,
                    mode = effectiveMode,
                    otherThemes = themes.filter { it != theme },
                    alreadyExtractedTerms = allProposals.map { it.term }.distinct().takeLast(MAX_HINT_TERMS),
                    onWaitProgress = waitHandler,
                )

                val cards = themeCardsResult.getOrThrow()
                allProposals.addAll(cards)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            val partial = deduplicateCardProposals(allProposals)
            if (partial.isNotEmpty()) {
                throw PartialCardGenerationException(partialCards = partial, cause = e)
            }
            throw e
        }

        // Deduplicate across themes
        onProgress(GenerationProgress.Deduplicating(allProposals.size))
        val deduplicated = deduplicateCardProposals(allProposals)

        if (deduplicated.isEmpty()) {
            generateCardsDirectly(
                title,
                url,
                content,
                apiKey,
                model,
                temperature,
                effectiveMode,
                onWaitProgress = waitHandler,
            )
        } else {
            deduplicated
        }
    }

    private suspend fun generateCardsDirectly(
        title: String,
        url: String,
        content: String,
        apiKey: String,
        model: String,
        temperature: Float,
        mode: CardExtractionMode,
        themeHints: List<String> = emptyList(),
        onWaitProgress: ((GenerationProgress.WaitingForRateLimit) -> Unit)? = null,
    ): List<GeneratedCardProposal> {
        val endpoint = "$BASE_URL/$model:generateContent?key=$apiKey"
        val systemInstruction = buildCardExtractionSystemInstruction(mode = mode, isThemeScoped = false)
        val prompt = buildKnowledgeExtractionPrompt(
            title = title,
            url = url,
            content = content,
            mode = mode,
            themeHints = themeHints,
        )

        val requestBody = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", systemInstruction) })
                }
            }
            putJsonArray("contents") {
                add(
                    buildJsonObject {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", prompt) })
                        }
                    },
                )
            }
            putJsonObject("generationConfig") {
                put("temperature", temperature)
                put("responseMimeType", "application/json")
                put("responseSchema", buildCardResponseSchema())
            }
        }.toString()

        val response = postWithRetry(endpoint, requestBody, onWaitProgress = onWaitProgress)
        if (!response.isSuccessful) {
            val errorMsg = parseErrorMessage(response.body, response.statusCode)
            throw IllegalStateException(errorMsg)
        }

        return parseCardsFromGeminiResponse(response.body, sourceUrl = url, sourceTitle = title)
    }

    private fun buildSmartAnalysisResponseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put("description", "記事のタイプ判定結果と、主要テーマ（章・トピック）のリスト")
        putJsonObject("properties") {
            putJsonObject("recommendedMode") {
                put("type", "STRING")
                putJsonArray("enum") {
                    add(kotlinx.serialization.json.JsonPrimitive("CORE"))
                    add(kotlinx.serialization.json.JsonPrimitive("KNOWLEDGE"))
                }
                put(
                    "description",
                    "記事のジャンルに最適な抽出モード。論説・エッセイ・コラム・意見記事・ニュース解説などはCORE、事典・技術ドキュメント・学習教材・用語解説・体系的リファレンスはKNOWLEDGEとする",
                )
            }
            putJsonObject("themes") {
                put("type", "ARRAY")
                put(
                    "description",
                    "記事の構成に応じて特定された主要テーマ（章・トピック）のリスト。文章自体の規模と論点構成に従って自然な単位に分ける",
                )
                putJsonObject("items") {
                    put("type", "STRING")
                }
            }
        }
        putJsonArray("required") {
            add(kotlinx.serialization.json.JsonPrimitive("recommendedMode"))
            add(kotlinx.serialization.json.JsonPrimitive("themes"))
        }
    }

    private fun buildThemeResponseSchema(): JsonObject = buildJsonObject {
        put("type", "ARRAY")
        put("description", "記事から特定された主要テーマ（章・トピック）のリスト")
        putJsonObject("items") {
            put("type", "STRING")
        }
    }

    private fun buildCardResponseSchema(): JsonObject = buildJsonObject {
        put("type", "ARRAY")
        put("description", "抽出された単語帳カードのリスト")
        putJsonObject("items") {
            put("type", "OBJECT")
            putJsonObject("properties") {
                putJsonObject("term") {
                    put("type", "STRING")
                    put(
                        "description",
                        "想起の対象となる用語・固有名詞・人物名・制度名・概念・キーワード（簡潔な名詞句。見出しラベルや疑問文は不可）",
                    )
                }
                putJsonObject("description") {
                    put("type", "STRING")
                    put("description", "term自体の核となる意味・定義または要点（本文の記述に基づく体言止め、または簡潔な常体）")
                }
                putJsonObject("userSupplement") {
                    put("type", "STRING")
                    put("description", "本文中でその用語が登場した文脈・背景・根拠・主張との関わり（本文の記述のみに基づく常体の補足メモ）")
                }
            }
            putJsonArray("required") {
                add(kotlinx.serialization.json.JsonPrimitive("term"))
                add(kotlinx.serialization.json.JsonPrimitive("description"))
                add(kotlinx.serialization.json.JsonPrimitive("userSupplement"))
            }
        }
    }

    internal fun buildSmartAnalysisSystemInstruction(): String = """
        提供されたテキストの性質と構成を分析し、フラッシュカード作成に適した抽出モード（CORE または KNOWLEDGE）と、主要なテーマ（章・トピック）のリストを決定する。

        【抽出モードの判定基準（recommendedMode）】
        - CORE（要旨・論点）:
          エッセイ、コラム、論説、書評、対談、ニュース解説など、「筆者の主張・問題提起・思考の枠組み」を押さえることが主目的の文章。固有名詞の多くが主張を補う例え話や引用にとどまる文章。
        - KNOWLEDGE（体系・知識）:
          百科事典、技術ドキュメント、学習教材、用語解説、歴史・科学・制度などの体系的な解説など、「文中に登場する専門用語・固有名詞・仕組み・事実」を幅広く定着させることが主目的の文章。

        【テーマ特定の基準（themes）】
        - テーマ数に固定の上限・下限は設けない。文章自体の構成（章立て・論点のまとまり・規模）に従って自然な単位に分ける。
        - 1つのまとまりとして扱える短い文章なら1つとし、複数の章や領域に分かれている文章なら互いに範囲が重ならないよう分担する。
        - 各テーマ名は担当範囲が明確に分かる簡潔な名詞句とする。
    """.trimIndent()

    internal fun buildThemeExtractionSystemInstruction(mode: CardExtractionMode): String {
        val scaleCriteria = when (mode) {
            CardExtractionMode.CORE ->
                "文章全体の主旨・議論の柱に沿って、中心テーマを自然な単位で特定する。"
            CardExtractionMode.SMART,
            CardExtractionMode.KNOWLEDGE,
            ->
                "文章全体の知識を漏れなく体系化できるよう、章立てやトピック構成に沿って、互いに領域が重ならない自然な単位で分割する（テーマ数の固定的な上限・下限は設けない）。"
        }
        return """
            提供されたテキストの構成を分析し、知識を単語帳カードとして抽出するための主要テーマ（章・トピック）のリストを特定する。

            【テーマ特定の基準】
            - $scaleCriteria
            - 各テーマ名は担当範囲が明確に分かる簡潔な名詞句とする。
        """.trimIndent()
    }

    internal fun buildThemeExtractionPrompt(
        title: String,
        url: String,
        content: String,
        mode: CardExtractionMode,
    ): String = """
        タイトル: $title
        URL: $url
        抽出モード: ${mode.label}

        本文:
        $content
    """.trimIndent()

    internal enum class ExtractionScope {
        FULL_ARTICLE,
        THEME_IN_FULL_ARTICLE,
        ISOLATED_SECTION,
    }

    internal fun buildCardExtractionSystemInstruction(
        mode: CardExtractionMode,
        isThemeScoped: Boolean,
    ): String = buildCardExtractionSystemInstruction(
        mode = mode,
        scope = if (isThemeScoped) ExtractionScope.THEME_IN_FULL_ARTICLE else ExtractionScope.FULL_ARTICLE,
    )

    internal fun buildCardExtractionSystemInstruction(
        mode: CardExtractionMode,
        scope: ExtractionScope,
    ): String {
        val modeCriteria = when (mode) {
            CardExtractionMode.CORE -> """
                【抽出基準：コア概念・要旨の凝縮】
                - 筆者の中心的な主張、問題提起、思考の枠組み、議論の骨格をなす重要概念・キーワードを抽出する（固有名詞に限らず、筆者が議論の軸として意味づけ・対比している概念語や表現を含む）。
                - 主張を補強するためだけに引かれた一過性の具体例、例え話、引用作品、付随的な人物や出来事は除外する。
            """.trimIndent()
            CardExtractionMode.KNOWLEDGE,
            CardExtractionMode.SMART,
            -> """
                【抽出基準：ナレッジ徹底網羅】
                - その領域の根幹となる基本概念・中心的な固有名詞を確実に押さえた上で、本文中で解説されている専門用語・制度・人物・歴史的事項・地名・仕組みなどの知識を幅広く抽出する。
                - 冒頭や特定の箇所だけに偏らず、提供された範囲の最初から最後まで満遍なく目を通して抽出する。
                - 概念や学説だけでなく、本文中で役割・立場・業績・主張・批判などが語られている人物は、概念の説明に吸収せず独立したカードとしても抽出する（人物の description は事前知識を足さず、本文中に記された立場・役割・業績・主張で簡潔に記す）。
            """.trimIndent()
        }
        val scopeRule = when (scope) {
            ExtractionScope.FULL_ARTICLE -> ""
            ExtractionScope.THEME_IN_FULL_ARTICLE -> """
                【テーマ分担と重複防止の厳守】
                - 記事全体のうち、指定された「対象テーマ」に属する項目のみを抽出する。「他テーマ一覧」に属する領域には踏み込まない。
                - 「抽出済みの用語」に含まれる言葉（およびその表記ゆれ・同義語）は出力しない。
            """.trimIndent().let { "\n\n$it" }
            ExtractionScope.ISOLATED_SECTION -> """
                【対象セクション範囲と重複防止】
                - 提供された本文は、記事全体から切り出された「対象セクション」の本文である。この本文内の記述に基づいて抽出する。
                - 「抽出済みの用語」に含まれる言葉（およびその表記ゆれ・同義語）は出力しない。
            """.trimIndent().let { "\n\n$it" }
        }

        return """
            提供されたテキストから学習用のフラッシュカード（ことば・説明・補足メモの組）を作成する。
            抽出件数に固定の目安や上限は設けない。テキスト自体の情報密度と構成に従い、対象となる項目を過不足なく抽出すること。

            【ソース厳格準拠の原則】
            - すべての記述は、提供された本文に書かれている事実・定義・文脈のみを根拠とする。
            - 本文に書かれていない事実・背景・年号・因果関係を、事前知識や推測で補ってはならない。

            【カードとして成立する条件】
            - 本文中で意味・役割・筆者の位置づけが説明されている言葉を対象とする。名前が列挙されているだけで本文中に個別の説明がない項目（単なる一覧の一要素、関連リンク、参考文献リストの書誌情報のみなど）はカードにしない。
            - 双方向で一意に定まる組にする。term（ことば）を見て description（説明）を想起できるだけでなく、description を読んだときに term が定まる関係にすること。「〜の概要」「〜の課題」「近年の動向」のような見出しラベルや、疑問文は term にしない。
            - description はその言葉自体の意味・定義（または筆者が与えた概念上の定義）として成り立つ内容にする。その記事内の統計値・構成比だけをもって世間一般の区分語や普通名詞の説明文に仕立てたカードは作らない。

            【各フィールドの書き方】
            - term（ことば）: 想起の対象となる用語・固有名詞・人物名・制度名・概念・キーワード（簡潔な名詞句）。
            - description（説明）: term が何であるかを一目で思い出せる核となる定義または要点。記事固有の細かなエピソードや統計値は入れず、体言止めまたは簡潔な常体（〜である・〜した）で書く。
            - userSupplement（補足メモ）: 本文中でその言葉がどのような文脈・背景・根拠データ・主張とともに登場したかを補うメモ。常体で統一し、敬体（です・ます調）は使わない。

            $modeCriteria$scopeRule

            【出力イメージ】
            - term: "手段の目的化"
              description: "本来の目的を達成するための手続きや指標自体が、いつの間にか最終目標に置き換わってしまう現象。"
              userSupplement: "数値目標の管理を厳格にするほど現場の創意工夫が失われる原因として、筆者が議論の軸に据えている。"
            - term: "墾田永年私財法"
              description: "743年に発布された、開墾した土地の永代私有を認める法令。"
              userSupplement: "班田収授法の維持が難しくなる中、貴族や寺社による大規模な開墾と荘園の発達を促す契機となった。"
            - term: "杉田玄白"
              description: "オランダ語の解剖書を翻訳し、『解体新書』の刊行を主導した蘭学者。"
              userSupplement: "西洋の近代医学が日本へ本格的に導入され、実証的な観察を重んじる蘭学が広まる転機となった人物として本文中で紹介されている。"
        """.trimIndent()
    }

    internal fun buildThemeCardExtractionPrompt(
        title: String,
        url: String,
        content: String,
        theme: String,
        mode: CardExtractionMode,
        otherThemes: List<String> = emptyList(),
        alreadyExtractedTerms: List<String> = emptyList(),
    ): String {
        val othersText = if (otherThemes.isNotEmpty()) otherThemes.joinToString(", ") else "なし"
        val alreadyText = if (alreadyExtractedTerms.isNotEmpty()) alreadyExtractedTerms.joinToString(", ") else "なし"
        return """
            対象テーマ: $theme
            他テーマ一覧（これらに属する用語は今回の抽出対象外）: $othersText
            抽出済みの用語（重複・同義出力禁止）: $alreadyText
            抽出モード: ${mode.label}
            タイトル: $title
            URL: $url

            本文:
            $content
        """.trimIndent()
    }

    internal fun buildSectionCardExtractionPrompt(
        title: String,
        url: String,
        sectionTitle: String,
        content: String,
        mode: CardExtractionMode,
        alreadyExtractedTerms: List<String> = emptyList(),
    ): String {
        val alreadyText = if (alreadyExtractedTerms.isNotEmpty()) alreadyExtractedTerms.joinToString(", ") else "なし"
        return """
            タイトル: $title
            対象セクション: $sectionTitle
            抽出済みの用語（重複・同義出力禁止）: $alreadyText
            抽出モード: ${mode.label}
            URL: $url

            対象セクションの本文:
            $content
        """.trimIndent()
    }

    private fun buildKnowledgeExtractionPrompt(
        title: String,
        url: String,
        content: String,
        mode: CardExtractionMode,
        themeHints: List<String> = emptyList(),
    ): String = buildString {
        append("抽出モード: ").append(mode.label).append('\n')
        if (themeHints.isNotEmpty()) {
            append("記事の主要な論点: ").append(themeHints.joinToString(", ")).append('\n')
        }
        append("タイトル: ").append(title).append('\n')
        append("URL: ").append(url).append("\n\n")
        append("本文:\n").append(content)
    }

    internal fun parseSmartAnalysisFromGeminiResponse(responseJson: String): SmartArticleAnalysis {
        val fallback = SmartArticleAnalysis(
            resolvedMode = CardExtractionMode.KNOWLEDGE,
            themes = emptyList(),
        )
        val root = runCatching { json.parseToJsonElement(responseJson).jsonObject }.getOrNull() ?: return fallback
        val candidates = root["candidates"]?.jsonArray ?: return fallback
        if (candidates.isEmpty()) return fallback

        val firstCandidate = candidates[0].jsonObject
        val contentObj = firstCandidate["content"]?.jsonObject ?: return fallback
        val parts = contentObj["parts"]?.jsonArray ?: return fallback
        if (parts.isEmpty()) return fallback

        val rawText = parts[0].jsonObject["text"]?.jsonPrimitive?.content ?: ""
        val cleaned = cleanJsonCodeFence(rawText)
        val parsed = runCatching { json.parseToJsonElement(cleaned) }.getOrNull() ?: return fallback

        return when (parsed) {
            is JsonObject -> {
                val modeStr = runCatching { parsed["recommendedMode"]?.jsonPrimitive?.content?.trim()?.uppercase() }.getOrNull()
                val resolvedMode = when (modeStr) {
                    "CORE" -> CardExtractionMode.CORE
                    "KNOWLEDGE" -> CardExtractionMode.KNOWLEDGE
                    else -> CardExtractionMode.KNOWLEDGE
                }
                val themes = parsed["themes"]?.jsonArray?.mapNotNull {
                    val str = runCatching { it.jsonPrimitive.content.trim() }.getOrNull()
                    if (!str.isNullOrBlank()) str else null
                }.orEmpty()
                SmartArticleAnalysis(resolvedMode = resolvedMode, themes = themes)
            }
            is JsonArray -> {
                val themes = parsed.mapNotNull {
                    val str = runCatching { it.jsonPrimitive.content.trim() }.getOrNull()
                    if (!str.isNullOrBlank()) str else null
                }
                SmartArticleAnalysis(resolvedMode = CardExtractionMode.KNOWLEDGE, themes = themes)
            }
            else -> fallback
        }
    }

    internal fun parseThemesFromGeminiResponse(responseJson: String): List<String> {
        val root = json.parseToJsonElement(responseJson).jsonObject
        val candidates = root["candidates"]?.jsonArray ?: return emptyList()
        if (candidates.isEmpty()) return emptyList()

        val firstCandidate = candidates[0].jsonObject
        val contentObj = firstCandidate["content"]?.jsonObject ?: return emptyList()
        val parts = contentObj["parts"]?.jsonArray ?: return emptyList()
        if (parts.isEmpty()) return emptyList()

        val rawText = parts[0].jsonObject["text"]?.jsonPrimitive?.content ?: ""
        val cleaned = cleanJsonCodeFence(rawText)

        val arrayElement = runCatching { json.parseToJsonElement(cleaned) }.getOrNull()
        if (arrayElement !is JsonArray) return emptyList()

        return arrayElement.mapNotNull {
            val str = runCatching { it.jsonPrimitive.content.trim() }.getOrNull()
            if (!str.isNullOrBlank()) str else null
        }
    }

    internal fun deduplicateCardProposals(cards: List<GeneratedCardProposal>): List<GeneratedCardProposal> {
        val seenNormalized = mutableMapOf<String, GeneratedCardProposal>()
        val result = mutableListOf<GeneratedCardProposal>()

        for (card in cards) {
            val normalized = normalizeTerm(card.term)
            if (normalized.isBlank()) continue

            val existing = seenNormalized[normalized]
            if (existing == null) {
                seenNormalized[normalized] = card
                result.add(card)
            } else {
                val index = result.indexOf(existing)
                if (index >= 0) {
                    val merged = mergeDuplicateCards(existing, card)
                    result[index] = merged
                    seenNormalized[normalized] = merged
                }
            }
        }
        return result
    }

    internal fun normalizeTerm(term: String): String = term.trim()
        .removePrefix("「").removeSuffix("」")
        .removePrefix("『").removeSuffix("』")
        .removePrefix("\"").removeSuffix("\"")
        .lowercase()
        .trim()

    internal fun mergeDuplicateCards(a: GeneratedCardProposal, b: GeneratedCardProposal): GeneratedCardProposal {
        val bestDescription = if (b.description.length > a.description.length) b.description else a.description
        val combinedSupplement = when {
            a.userSupplement.isBlank() -> b.userSupplement
            b.userSupplement.isBlank() -> a.userSupplement
            a.userSupplement.contains(b.userSupplement) -> a.userSupplement
            b.userSupplement.contains(a.userSupplement) -> b.userSupplement
            a.userSupplement.length >= 45 && b.userSupplement.length >= 45 ->
                if (b.userSupplement.length > a.userSupplement.length) b.userSupplement else a.userSupplement
            else -> "${a.userSupplement}\n${b.userSupplement}"
        }
        return a.copy(description = bestDescription, userSupplement = combinedSupplement)
    }

    private fun parseCardsFromGeminiResponse(
        responseJson: String,
        sourceUrl: String,
        sourceTitle: String,
    ): List<GeneratedCardProposal> {
        val root = json.parseToJsonElement(responseJson).jsonObject
        val candidates = root["candidates"]?.jsonArray
            ?: throw IllegalStateException("Gemini応答に候補(candidates)が含まれていません")

        if (candidates.isEmpty()) {
            return emptyList()
        }

        val firstCandidate = candidates[0].jsonObject
        val contentObj = firstCandidate["content"]?.jsonObject
            ?: throw IllegalStateException("Gemini応答にcontentが含まれていません")
        val parts = contentObj["parts"]?.jsonArray
            ?: throw IllegalStateException("Gemini応答にpartsが含まれていません")

        if (parts.isEmpty()) {
            return emptyList()
        }

        val rawText = parts[0].jsonObject["text"]?.jsonPrimitive?.content ?: ""
        val cleanedJsonText = cleanJsonCodeFence(rawText)

        val arrayElement = json.parseToJsonElement(cleanedJsonText)
        if (arrayElement !is JsonArray) {
            throw IllegalStateException("期待されるJSON配列ではありませんでした")
        }

        val cards = mutableListOf<GeneratedCardProposal>()
        for (item in arrayElement) {
            if (item !is JsonObject) continue
            val term = (item["term"] ?: item["front"])?.jsonPrimitive?.content?.trim() ?: ""
            val description = (item["description"] ?: item["back"])?.jsonPrimitive?.content?.trim() ?: ""
            val supplement = item["userSupplement"]?.jsonPrimitive?.content?.trim() ?: ""

            if (term.isNotBlank() && description.isNotBlank()) {
                cards.add(
                    GeneratedCardProposal(
                        term = term,
                        description = description,
                        userSupplement = supplement,
                        sourceUrl = sourceUrl,
                        sourceTitle = sourceTitle,
                    ),
                )
            }
        }
        return cards
    }

    private fun cleanJsonCodeFence(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```json")) {
            text = text.removePrefix("```json").trim()
        } else if (text.startsWith("```")) {
            text = text.removePrefix("```").trim()
        }
        if (text.endsWith("```")) {
            text = text.removeSuffix("```").trim()
        }
        return text
    }

    internal fun parseRetryDelayMs(response: HttpResponse): Long? {
        val retryAfterHeader = response.headers["retry-after"]?.trim()
        if (!retryAfterHeader.isNullOrBlank()) {
            retryAfterHeader.toDoubleOrNull()?.let { seconds ->
                if (seconds > 0) return (seconds * 1000.0).toLong()
            }
        }
        return try {
            val root = json.parseToJsonElement(response.body).jsonObject
            val details = root["error"]?.jsonObject?.get("details")?.jsonArray ?: return null
            for (detail in details) {
                val obj = detail as? JsonObject ?: continue
                val rawDelay = obj["retryDelay"]?.jsonPrimitive?.content ?: continue
                parseDurationToMs(rawDelay)?.let { return it }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseDurationToMs(raw: String): Long? {
        val trimmed = raw.trim().lowercase()
        if (trimmed.isBlank()) return null
        val match = DURATION_REGEX.matchEntire(trimmed) ?: return null
        val minutes = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val seconds = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val totalMs = ((minutes * 60.0 + seconds) * 1000.0).toLong()
        return totalMs.takeIf { it > 0L }
    }

    internal fun isDailyQuotaExhausted(errorBody: String): Boolean {
        if (errorBody.isBlank()) return false
        return try {
            val root = json.parseToJsonElement(errorBody).jsonObject
            val errorObj = root["error"]?.jsonObject ?: return false
            val details = errorObj["details"]?.jsonArray
            if (details != null) {
                for (detail in details) {
                    val detailObj = detail as? JsonObject ?: continue
                    val violations = detailObj["violations"]?.jsonArray ?: continue
                    for (violation in violations) {
                        val vObj = violation as? JsonObject ?: continue
                        val quotaId = vObj["quotaId"]?.jsonPrimitive?.content.orEmpty()
                        val quotaMetric = vObj["quotaMetric"]?.jsonPrimitive?.content.orEmpty()
                        val combined = "$quotaId $quotaMetric"
                        if (DAILY_QUOTA_REGEX.containsMatchIn(combined)) {
                            return true
                        }
                    }
                }
            }
            val message = errorObj["message"]?.jsonPrimitive?.content.orEmpty()
            DAILY_QUOTA_MESSAGE_REGEX.containsMatchIn(message)
        } catch (_: Exception) {
            false
        }
    }

    private fun parseErrorMessage(errorBody: String, statusCode: Int): String = try {
        val root = json.parseToJsonElement(errorBody).jsonObject
        val errorObj = root["error"]?.jsonObject
        val message = errorObj?.get("message")?.jsonPrimitive?.content
        val status = errorObj?.get("status")?.jsonPrimitive?.content
        if (statusCode == 429 && isDailyQuotaExhausted(errorBody)) {
            "本日のGemini API利用上限（日次クォータ）に達しました。時間をおくか、別のモデルをご検討ください (429)"
        } else if (!message.isNullOrBlank()) {
            "Gemini APIエラー ($statusCode / $status): $message"
        } else {
            "HTTP $statusCode エラーが発生しました"
        }
    } catch (_: Exception) {
        when (statusCode) {
            400 -> "APIキーが無効、またはリクエスト形式が不正です (400)"
            403 -> "APIキーの権限がないか、許可されていない操作です (403)"
            429 -> "APIの利用上限（レート制限）に達しました。少し待ってから再試行してください (429)"
            503 -> "Geminiサーバーが一時的に過負荷です。少し時間をおいて再試行してください (503)"
            else -> "通信エラーが発生しました (HTTP $statusCode)"
        }
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        internal const val CONNECTION_TEST_TIMEOUT_MS = 12_000
        internal const val DEFAULT_MAX_RETRIES = 3
        internal const val DEFAULT_INITIAL_RETRY_DELAY_MS = 1000L
        internal const val DEFAULT_RATE_LIMIT_FALLBACK_DELAY_MS = 15_000L
        internal const val DEFAULT_INTER_SECTION_DELAY_MS = 1_500L
        private const val MAX_RETRY_WAIT_MS = 120_000L
        private const val MAX_HINT_TERMS = 40
        internal const val MAX_SMART_SAMPLE_CHARS = 3_000
        private const val MAX_SMART_OUTLINE_SECTIONS = 30
        private val DURATION_REGEX = Regex("""^(?:(\d+(?:\.\d+)?)m)?\s*(?:(\d+(?:\.\d+)?)s)?$""")
        private val DAILY_QUOTA_REGEX = Regex("""(PerDay|RequestsPerDay|Daily)""", RegexOption.IGNORE_CASE)
        private val DAILY_QUOTA_MESSAGE_REGEX = Regex("""(requests per day|daily quota|per day limit)""", RegexOption.IGNORE_CASE)
    }
}
