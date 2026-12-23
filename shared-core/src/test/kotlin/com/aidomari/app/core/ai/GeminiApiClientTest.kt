package com.aidomari.app.core.ai

import com.aidomari.app.domain.model.ai.CardExtractionMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class GeminiApiClientTest {

    private class FakeHttpTransport(
        var postHandler: (url: String, jsonBody: String) -> HttpResponse = { _, _ -> HttpResponse(200, "{}") },
        var getHandler: (url: String) -> HttpResponse = { _ -> HttpResponse(200, "{}") },
    ) : HttpTransport {
        var lastUrl: String = ""
        var lastBody: String = ""
        var lastTimeoutMs: Int? = null

        constructor(responseHandler: (url: String, jsonBody: String) -> HttpResponse) : this(
            postHandler = responseHandler,
        )

        override suspend fun post(
            url: String,
            jsonBody: String,
            headers: Map<String, String>,
        ): HttpResponse {
            lastUrl = url
            lastBody = jsonBody
            return postHandler(url, jsonBody)
        }

        override suspend fun postWithTimeout(
            url: String,
            jsonBody: String,
            headers: Map<String, String>,
            timeoutMs: Int,
        ): HttpResponse {
            lastTimeoutMs = timeoutMs
            return post(url, jsonBody, headers)
        }

        override suspend fun get(
            url: String,
            headers: Map<String, String>,
        ): HttpResponse {
            lastUrl = url
            return getHandler(url)
        }
    }

    @Test
    fun testConnection_withSuccess200_returnsSuccessTrue() = runTest {
        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(
                statusCode = 200,
                body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": "pong" }
                        ]
                      }
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.testConnection("valid_key")
        assertTrue(result.isSuccess)
        assertEquals(true, result.getOrNull())
        assertTrue(fakeTransport.lastUrl.contains("key=valid_key"))
    }

    @Test
    fun testConnection_withBlankKey_failsFast() = runTest {
        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(statusCode = 200, body = "{}")
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.testConnection("   ")
        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun testConnection_with400Error_returnsMeaningfulMessage() = runTest {
        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(
                statusCode = 400,
                body = """
                {
                  "error": {
                    "code": 400,
                    "message": "API key not valid. Please pass a valid API key.",
                    "status": "INVALID_ARGUMENT"
                  }
                }
                """.trimIndent(),
            )
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.testConnection("invalid_key")
        assertFalse(result.isSuccess)
        val msg = result.exceptionOrNull()?.message ?: ""
        assertTrue(msg.contains("API key not valid"))
    }

    @Test
    fun testConnection_when503Occurs_failsFastWithoutRetrying() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            HttpResponse(
                statusCode = 503,
                body = """
                {
                  "error": {
                    "code": 503,
                    "message": "This model is currently experiencing high demand.",
                    "status": "UNAVAILABLE"
                  }
                }
                """.trimIndent(),
            )
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.testConnection("valid_key", model = "gemini-3.8-flash")
        assertTrue(result.isFailure)
        assertEquals(1, callCount)
        assertEquals(GeminiApiClientImpl.CONNECTION_TEST_TIMEOUT_MS, fakeTransport.lastTimeoutMs)
        val msg = result.exceptionOrNull()?.message ?: ""
        assertTrue(msg.contains("503"))
    }

    @Test
    fun testConnection_whenTimeoutOccurs_returnsClearTimeoutError() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            throw SocketTimeoutException("Read timed out")
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.testConnection("valid_key", model = "gemini-3.8-flash")
        assertTrue(result.isFailure)
        assertEquals(1, callCount)
        val msg = result.exceptionOrNull()?.message ?: ""
        assertTrue(msg.contains("タイムアウト"))
        assertTrue(msg.contains("gemini-3.8-flash"))
    }

    @Test
    fun generateCardsFromArticle_withValidJson_parsesCardsCorrectly() = runTest {
        val mockGeminiBody = """
        {
          "candidates": [
            {
              "content": {
                "parts": [
                  {
                    "text": "[{\"front\":\"Kotlin Coroutines\",\"back\":\"非同期処理を簡潔に書く軽量スレッド機構。\",\"userSupplement\":\"Jetpack ComposeやStateFlowと親和性が高い\"},{\"front\":\"StateFlow\",\"back\":\"最新の値を保持するホットなデータフロー。\",\"userSupplement\":\"LiveDataの代替として推奨される\"}]"
                  }
                ]
              }
            }
          ]
        }
        """.trimIndent()

        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(statusCode = 200, body = mockGeminiBody)
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.generateCardsFromArticle(
            title = "Kotlin入門",
            url = "https://example.com/kotlin",
            content = "Kotlin CoroutinesとStateFlowについての記事本文...",
            apiKey = "valid_key",
        )

        assertTrue(result.isSuccess)
        val cards = result.getOrNull() ?: emptyList()
        assertEquals(2, cards.size)
        assertEquals("Kotlin Coroutines", cards[0].term)
        assertEquals("非同期処理を簡潔に書く軽量スレッド機構。", cards[0].description)
        assertEquals("Jetpack ComposeやStateFlowと親和性が高い", cards[0].userSupplement)
        assertEquals("https://example.com/kotlin", cards[0].sourceUrl)
        assertEquals("Kotlin入門", cards[0].sourceTitle)

        assertEquals("StateFlow", cards[1].term)

        // Verify prompt specifies flashcard rules, fallback knowledge mode, systemInstruction, responseSchema, and few-shot examples
        assertTrue(fakeTransport.lastBody.contains("フラッシュカード"))
        assertTrue(fakeTransport.lastBody.contains("ナレッジ徹底網羅"))
        assertTrue(fakeTransport.lastBody.contains("systemInstruction"))
        assertTrue(fakeTransport.lastBody.contains("responseSchema"))
        assertTrue(fakeTransport.lastBody.contains("出力イメージ"))
        assertFalse(fakeTransport.lastBody.contains("3〜10"))
    }

    @Test
    fun generateCardsFromArticle_withCoreMode_includesCoreInstruction() = runTest {
        val mockGeminiBody = """
        {
          "candidates": [
            {
              "content": {
                "parts": [
                  { "text": "[{\"front\":\"要点語\",\"back\":\"要点解説。\",\"userSupplement\":\"補足\"}]" }
                ]
              }
            }
          ]
        }
        """.trimIndent()

        val fakeTransport = FakeHttpTransport { _, _ -> HttpResponse(200, mockGeminiBody) }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.generateCardsFromArticle(
            title = "テスト",
            url = "https://example.com",
            content = "本文",
            apiKey = "key",
            mode = CardExtractionMode.CORE,
        )

        assertTrue(result.isSuccess)
        assertTrue(fakeTransport.lastBody.contains("コア概念・要旨の凝縮"))
        assertTrue(fakeTransport.lastBody.contains("中心的な主張"))
        assertTrue(fakeTransport.lastBody.contains("systemInstruction"))
        assertTrue(fakeTransport.lastBody.contains("responseSchema"))
        assertTrue(fakeTransport.lastBody.contains("出力イメージ"))
    }

    @Test
    fun generateCardsFromArticle_withKnowledgeMode_includesKnowledgeInstruction() = runTest {
        val mockGeminiBody = """
        {
          "candidates": [
            {
              "content": {
                "parts": [
                  { "text": "[{\"front\":\"詳細語\",\"back\":\"詳細解説。\",\"userSupplement\":\"補足\"}]" }
                ]
              }
            }
          ]
        }
        """.trimIndent()

        val fakeTransport = FakeHttpTransport { _, _ -> HttpResponse(200, mockGeminiBody) }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.generateCardsFromArticle(
            title = "テスト",
            url = "https://example.com",
            content = "本文",
            apiKey = "key",
            mode = CardExtractionMode.KNOWLEDGE,
        )

        assertTrue(result.isSuccess)
        assertTrue(fakeTransport.lastBody.contains("ナレッジ徹底網羅"))
        assertTrue(fakeTransport.lastBody.contains("根幹となる基本概念"))
        assertTrue(fakeTransport.lastBody.contains("独立したカードとしても抽出"))
        assertTrue(fakeTransport.lastBody.contains("人物名"))
        assertTrue(fakeTransport.lastBody.contains("systemInstruction"))
        assertTrue(fakeTransport.lastBody.contains("responseSchema"))
        assertTrue(fakeTransport.lastBody.contains("出力イメージ"))
    }

    @Test
    fun generateCardsFromArticle_withMarkdownFences_cleansAndParses() = runTest {
        val mockFencedText = "```json\n[{\"front\":\"問1\",\"back\":\"答1\",\"userSupplement\":\"補足1\"}]\n```"
        val mockGeminiBody = """
        {
          "candidates": [
            {
              "content": {
                "parts": [
                  { "text": ${kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.serializer(), mockFencedText)} }
                ]
              }
            }
          ]
        }
        """.trimIndent()

        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(statusCode = 200, body = mockGeminiBody)
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.generateCardsFromArticle(
            title = "記事",
            url = "https://example.com",
            content = "本文",
            apiKey = "key",
        )

        assertTrue(result.isSuccess)
        val cards = result.getOrNull() ?: emptyList()
        assertEquals(1, cards.size)
        assertEquals("問1", cards[0].term)
        assertEquals("答1", cards[0].description)
    }

    @Test
    fun generateCardsForTheme_parsesTermAndDescriptionJsonFields() = runTest {
        val responseJson = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "[{\"term\": \"機会費用\", \"description\": \"断念した選択肢で得られたはずの最大利益\", \"userSupplement\": \"意思決定の解説。\"}]"
                  }]
                }
              }]
            }
        """.trimIndent()
        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(statusCode = 200, body = responseJson)
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.generateCardsForTheme(
            title = "経済学",
            url = "https://example.com/econ",
            content = "本文",
            theme = "基本概念",
            apiKey = "key",
        )

        assertTrue(result.isSuccess)
        val cards = result.getOrNull() ?: emptyList()
        assertEquals(1, cards.size)
        assertEquals("機会費用", cards[0].term)
        assertEquals("断念した選択肢で得られたはずの最大利益", cards[0].description)
        assertEquals("意思決定の解説。", cards[0].userSupplement)
    }

    @Test
    fun generateCardsFromArticle_withBlankContent_fails() = runTest {
        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(statusCode = 200, body = "{}")
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.generateCardsFromArticle(
            title = "タイトル",
            url = "https://example.com",
            content = "   ",
            apiKey = "key",
        )

        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun fetchAvailableModels_withValidResponse_parsesAndFiltersModels() = runTest {
        val fakeTransport = FakeHttpTransport(
            getHandler = { url ->
                assertEquals("https://generativelanguage.googleapis.com/v1beta/models?key=valid_key", url)
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "models": [
                        {
                          "name": "models/gemini-2.5-flash",
                          "supportedGenerationMethods": ["generateContent", "countTokens"]
                        },
                        {
                          "name": "models/gemini-2.5-pro",
                          "supportedGenerationMethods": ["generateContent"]
                        },
                        {
                          "name": "models/text-embedding-004",
                          "supportedGenerationMethods": ["embedContent"]
                        },
                        {
                          "name": "models/imagen-3.0",
                          "supportedGenerationMethods": ["imageGeneration"]
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            },
        )
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.fetchAvailableModels("valid_key")
        assertTrue(result.isSuccess)
        val models = result.getOrNull() ?: emptyList()
        assertEquals(2, models.size)
        assertTrue(models.contains("gemini-2.5-flash"))
        assertTrue(models.contains("gemini-2.5-pro"))
        assertFalse(models.contains("text-embedding-004"))
        assertFalse(models.contains("imagen-3.0"))
    }

    @Test
    fun fetchAvailableModels_withBlankKey_failsFast() = runTest {
        val fakeTransport = FakeHttpTransport()
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.fetchAvailableModels("   ")
        assertFalse(result.isSuccess)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun extractThemes_withValidJson_parsesThemesCorrectly() = runTest {
        val fakeTransport = FakeHttpTransport { _, _ ->
            HttpResponse(
                statusCode = 200,
                body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": "[\"地理・自然環境\", \"歴史とアイヌ文化\", \"産業と農業\"]" }
                        ]
                      }
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val result = client.extractThemes(
            title = "北海道",
            url = "https://example.com/hokkaido",
            content = "北海道の自然と歴史と産業の解説です。",
            apiKey = "valid_key",
        )

        assertTrue(result.isSuccess)
        val themes = result.getOrNull() ?: emptyList()
        assertEquals(3, themes.size)
        assertEquals("地理・自然環境", themes[0])
        assertEquals("歴史とアイヌ文化", themes[1])
        assertEquals("産業と農業", themes[2])
    }

    @Test
    fun deduplicateCardProposals_mergesDuplicateTerms_andCombinesSupplements() {
        val client = GeminiApiClientImpl(httpTransport = FakeHttpTransport())

        val card1 = com.aidomari.app.domain.model.ai.GeneratedCardProposal(
            term = "大雪山",
            description = "北海道の中央部にある山群",
            userSupplement = "最高峰は旭岳（標高2,291m）。",
            sourceUrl = "https://example.com",
            sourceTitle = "北海道",
        )
        val card2 = com.aidomari.app.domain.model.ai.GeneratedCardProposal(
            term = "「大雪山」",
            description = "北海道の屋根と呼ばれる山岳地帯",
            userSupplement = "日本最大の国立公園に指定されている。",
            sourceUrl = "https://example.com",
            sourceTitle = "北海道",
        )
        val card3 = com.aidomari.app.domain.model.ai.GeneratedCardProposal(
            term = "知床半島",
            description = "オホーツク海に面した世界自然遺産",
            userSupplement = "手付かずの原生自然が残る。",
            sourceUrl = "https://example.com",
            sourceTitle = "北海道",
        )

        val deduplicated = client.deduplicateCardProposals(listOf(card1, card2, card3))

        assertEquals(2, deduplicated.size)
        val daisetuzan = deduplicated.first { it.term == "大雪山" }
        assertTrue(daisetuzan.userSupplement.contains("旭岳"))
        assertTrue(daisetuzan.userSupplement.contains("国立公園"))
    }

    @Test
    fun generateCardsFromArticle_withMultiStage_orchestratesThemesAndDeduplicates() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, jsonBody ->
            callCount++
            when (callCount) {
                1 -> {
                    // Call 1: Theme extraction
                    HttpResponse(
                        statusCode = 200,
                        body = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  { "text": "[\"自然環境\", \"歴史文化\"]" }
                                ]
                              }
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
                2 -> {
                    // Call 2: Cards for "自然環境"
                    HttpResponse(
                        statusCode = 200,
                        body = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  { "text": "[{\"front\": \"大雪山\", \"back\": \"北海道中央の山群\", \"userSupplement\": \"旭岳がある\"}]" }
                                ]
                              }
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
                3 -> {
                    // Call 3: Cards for "歴史文化"
                    HttpResponse(
                        statusCode = 200,
                        body = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  { "text": "[{\"front\": \"大雪山\", \"back\": \"アイヌ語でヌタクカムシュペ\", \"userSupplement\": \"神々の遊ぶ庭と呼ばれる\"}, {\"front\": \"松前藩\", \"back\": \"蝦夷地を統治した藩\", \"userSupplement\": \"城下町が栄えた\"}]" }
                                ]
                              }
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
                else -> HttpResponse(statusCode = 200, body = "{}")
            }
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport)
        val progressEvents = mutableListOf<GenerationProgress>()

        val result = client.generateCardsFromArticle(
            title = "北海道",
            url = "https://example.com/hokkaido",
            content = "北海道の自然と歴史についての総合記事です。",
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
            onProgress = { progressEvents.add(it) },
        )

        assertTrue(result.isSuccess)
        val cards = result.getOrNull() ?: emptyList()
        assertEquals(2, cards.size) // "大雪山" (deduplicated) and "松前藩"
        assertEquals(3, callCount) // 1 theme call + 2 theme card calls

        // Verify progress sequence
        assertTrue(progressEvents.any { it is GenerationProgress.AnalyzingThemes })
        assertTrue(progressEvents.any { it is GenerationProgress.GeneratingThemeCards && it.currentThemeName == "自然環境" })
        assertTrue(progressEvents.any { it is GenerationProgress.GeneratingThemeCards && it.currentThemeName == "歴史文化" })
        assertTrue(progressEvents.any { it is GenerationProgress.Deduplicating })
    }

    @Test
    fun generateCardsFromArticle_whenThemeCardCallFails_failsFastWithoutContinuing() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            when (callCount) {
                1 -> {
                    // Call 1: Theme extraction succeeds with 2 themes
                    HttpResponse(
                        statusCode = 200,
                        body = """
                        {
                          "candidates": [
                            {
                              "content": {
                                "parts": [
                                  { "text": "[\"テーマ1\", \"テーマ2\"]" }
                                ]
                              }
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
                in 2..5 -> {
                    // Calls 2-5: First theme fails with 503 Overloaded across initial attempt + 3 retries
                    HttpResponse(
                        statusCode = 503,
                        body = """
                        {
                          "error": {
                            "code": 503,
                            "message": "The model is overloaded. Please try again later.",
                            "status": "UNAVAILABLE"
                          }
                        }
                        """.trimIndent(),
                    )
                }
                else -> HttpResponse(statusCode = 200, body = "{}")
            }
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport)
        val result = client.generateCardsFromArticle(
            title = "北海道",
            url = "https://example.com/hokkaido",
            content = "本文",
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
            onProgress = {},
        )

        assertTrue(result.isFailure)
        assertEquals(5, callCount) // 1 theme call + 1 initial attempt for theme 1 + 3 retries = 5 calls; theme 2 never called
        assertTrue(result.exceptionOrNull()?.message?.contains("503") == true)
    }

    @Test
    fun generateCardsForTheme_when503Occurs_retriesAndSucceeds() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            if (callCount == 1) {
                HttpResponse(
                    statusCode = 503,
                    body = """
                    {
                      "error": {
                        "code": 503,
                        "message": "The model is overloaded. Please try again later.",
                        "status": "UNAVAILABLE"
                      }
                    }
                    """.trimIndent(),
                )
            } else {
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"front\":\"復旧語\",\"back\":\"リトライ成功\",\"userSupplement\":\"補足\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport)
        val result = client.generateCardsForTheme(
            title = "テスト",
            url = "https://example.com",
            content = "本文",
            theme = "テーマ",
            apiKey = "key",
        )

        assertTrue(result.isSuccess)
        assertEquals(2, callCount)
        assertEquals("復旧語", result.getOrNull()?.first()?.term)
    }

    @Test
    fun fetchAvailableModels_when503Occurs_retriesAndSucceeds() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport(
            getHandler = { _ ->
                callCount++
                if (callCount == 1) {
                    HttpResponse(
                        statusCode = 503,
                        body = """
                        {
                          "error": {
                            "code": 503,
                            "message": "The model is overloaded. Please try again later.",
                            "status": "UNAVAILABLE"
                          }
                        }
                        """.trimIndent(),
                    )
                } else {
                    HttpResponse(
                        statusCode = 200,
                        body = """
                        {
                          "models": [
                            {
                              "name": "models/gemini-2.5-flash",
                              "supportedGenerationMethods": ["generateContent"]
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
            },
        )

        val client = GeminiApiClientImpl(httpTransport = fakeTransport)
        val result = client.fetchAvailableModels("key")

        assertTrue(result.isSuccess)
        assertEquals(2, callCount)
        assertEquals(listOf("gemini-2.5-flash"), result.getOrNull())
    }

    @Test
    fun generateCardsForTheme_when429Occurs_retriesAndSucceeds() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            if (callCount == 1) {
                HttpResponse(
                    statusCode = 429,
                    body = """
                    {
                      "error": {
                        "code": 429,
                        "message": "Resource has been exhausted (e.g. check quota).",
                        "status": "RESOURCE_EXHAUSTED"
                      }
                    }
                    """.trimIndent(),
                )
            } else {
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"front\":\"レート制限復旧\",\"back\":\"リトライ成功\",\"userSupplement\":\"補足\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport)
        val result = client.generateCardsForTheme(
            title = "テスト",
            url = "https://example.com",
            content = "本文",
            theme = "テーマ",
            apiKey = "key",
        )

        assertTrue(result.isSuccess)
        assertEquals(2, callCount)
        assertEquals("レート制限復旧", result.getOrNull()?.first()?.term)
    }

    @Test
    fun generateCardsFromArticle_withSmartMode_whenResolvedToCore_runsDirectCoreExtraction() = runTest {
        var callCount = 0
        val requestBodies = mutableListOf<String>()
        val fakeTransport = FakeHttpTransport { _, jsonBody ->
            callCount++
            requestBodies.add(jsonBody)
            when (callCount) {
                1 -> HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "{\"recommendedMode\":\"CORE\",\"themes\":[\"AIと創作性\"]}" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                2 -> HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"front\":\"メタ認知能力\",\"back\":\"思考を客観視する能力。\",\"userSupplement\":\"補足。\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                else -> HttpResponse(statusCode = 200, body = "{}")
            }
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport)
        val progressEvents = mutableListOf<GenerationProgress>()
        val result = client.generateCardsFromArticle(
            title = "さよならAI",
            url = "https://example.com/essay",
            content = "エッセイ本文",
            apiKey = "key",
            mode = CardExtractionMode.SMART,
            onProgress = { progressEvents.add(it) },
        )

        assertTrue(result.isSuccess)
        val cards = result.getOrNull() ?: emptyList()
        assertEquals(2, callCount)
        assertEquals(1, cards.size)
        assertEquals("メタ認知能力", cards.single().term)
        assertTrue(requestBodies[0].contains("recommendedMode"))
        assertTrue(requestBodies[1].contains("コア概念・要旨の凝縮"))
        assertFalse(requestBodies[1].contains("他テーマ一覧"))
        assertTrue(progressEvents.any { it is GenerationProgress.AnalyzingThemes })
        assertFalse(progressEvents.any { it is GenerationProgress.GeneratingThemeCards })
        assertFalse(progressEvents.any { it is GenerationProgress.Deduplicating })
    }

    @Test
    fun generateCardsFromArticle_withSmartMode_whenResolvedToKnowledge_runsMultiStageKnowledgeExtraction() = runTest {
        var callCount = 0
        val requestBodies = mutableListOf<String>()
        val fakeTransport = FakeHttpTransport { _, jsonBody ->
            callCount++
            requestBodies.add(jsonBody)
            when (callCount) {
                1 -> HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "{\"recommendedMode\":\"KNOWLEDGE\",\"themes\":[\"基本仕様\",\"セキュリティ\"]}" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                2 -> HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"front\":\"HTTPS\",\"back\":\"TLS上のHTTP。\",\"userSupplement\":\"補足。\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                3 -> HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"front\":\"TLSハンドシェイク\",\"back\":\"暗号鍵交換手順。\",\"userSupplement\":\"補足。\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                else -> HttpResponse(statusCode = 200, body = "{}")
            }
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport)
        val progressEvents = mutableListOf<GenerationProgress>()
        val result = client.generateCardsFromArticle(
            title = "HTTPS",
            url = "https://example.com/https",
            content = "技術解説本文",
            apiKey = "key",
            mode = CardExtractionMode.SMART,
            onProgress = { progressEvents.add(it) },
        )

        assertTrue(result.isSuccess)
        val cards = result.getOrNull() ?: emptyList()
        assertEquals(3, callCount)
        assertEquals(2, cards.size)
        assertTrue(requestBodies[1].contains("ナレッジ徹底網羅"))
        assertTrue(requestBodies[2].contains("ナレッジ徹底網羅"))
        assertTrue(requestBodies[2].contains("他テーマ一覧"))
        assertTrue(requestBodies[2].contains("基本仕様"))
        assertTrue(requestBodies[2].contains("抽出済みの用語"))
        assertTrue(requestBodies[2].contains("HTTPS"))
        assertTrue(progressEvents.any { it is GenerationProgress.GeneratingThemeCards && it.currentThemeName == "基本仕様" })
        assertTrue(progressEvents.any { it is GenerationProgress.GeneratingThemeCards && it.currentThemeName == "セキュリティ" })
        assertTrue(progressEvents.any { it is GenerationProgress.Deduplicating })
    }

    @Test
    fun prompts_containNoArticleSpecificOverfitting() {
        val client = GeminiApiClientImpl(httpTransport = FakeHttpTransport())
        val coreInstruction = client.buildCardExtractionSystemInstruction(CardExtractionMode.CORE, isThemeScoped = false)
        val knowledgeInstruction = client.buildCardExtractionSystemInstruction(CardExtractionMode.KNOWLEDGE, isThemeScoped = true)
        val targets = listOf(
            client.buildSmartAnalysisSystemInstruction(),
            client.buildThemeExtractionSystemInstruction(CardExtractionMode.KNOWLEDGE),
            coreInstruction,
            knowledgeInstruction,
        )
        val forbiddenTerms = listOf(
            "北海道",
            "松前藩",
            "箱館戦争",
            "根釧台地",
            "札幌都市圏",
            "アイヌ",
            "メタ認知",
            "スーパーカミオカンデ",
            "ガドリニウム",
            "予算成立年",
        )
        for (prompt in targets) {
            for (term in forbiddenTerms) {
                assertFalse("Prompt should not contain '$term'", prompt.contains(term))
            }
        }
        assertTrue(coreInstruction.contains("ソース厳格準拠"))
        assertTrue(knowledgeInstruction.contains("ソース厳格準拠"))
    }

    @Test
    fun prompts_containNoFixedThemeCountQuotas() {
        val client = GeminiApiClientImpl(httpTransport = FakeHttpTransport())
        val targets = listOf(
            client.buildSmartAnalysisSystemInstruction(),
            client.buildThemeExtractionSystemInstruction(CardExtractionMode.CORE),
            client.buildThemeExtractionSystemInstruction(CardExtractionMode.KNOWLEDGE),
            client.buildCardExtractionSystemInstruction(CardExtractionMode.CORE, isThemeScoped = false),
            client.buildCardExtractionSystemInstruction(CardExtractionMode.KNOWLEDGE, isThemeScoped = false),
            client.buildCardExtractionSystemInstruction(
                CardExtractionMode.KNOWLEDGE,
                GeminiApiClientImpl.ExtractionScope.ISOLATED_SECTION,
            ),
        )
        val forbiddenQuotasAndBlocklists = listOf(
            "2〜4個",
            "5〜8個",
            "1〜2個",
            "10〜20件",
            "1〜2例",
            "1〜3文",
            "過疎地域",
            "第一次産業",
            "農業",
            "法律",
        )
        for (prompt in targets) {
            for (token in forbiddenQuotasAndBlocklists) {
                assertFalse("Prompt should not contain anchoring token '$token'", prompt.contains(token))
            }
        }
    }

    @Test
    fun generateCardsFromArticle_withMultiSectionMarkdown_splitsLocallyAndSendsOnlySectionText() = runTest {
        val requestBodies = mutableListOf<String>()
        val fakeTransport = FakeHttpTransport { _, jsonBody ->
            requestBodies.add(jsonBody)
            val cardJson = if (requestBodies.size == 1) {
                "[{\"term\": \"パイデイア\", \"description\": \"古代ギリシャの人間形成理念\", \"userSupplement\": \"市民的教養の中核\"}]"
            } else {
                "[{\"term\": \"アルテス・リベラレス\", \"description\": \"自由人としての基礎教養\", \"userSupplement\": \"7科から構成される\"}]"
            }
            HttpResponse(
                statusCode = 200,
                body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": ${kotlinx.serialization.json.JsonPrimitive(cardJson)} }
                        ]
                      }
                    }
                  ]
                }
                """.trimIndent(),
            )
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport, interSectionDelayMs = 0L)
        val filler = "人文学に関する詳細な論述テキストです。".repeat(250)
        val content = """
            # 人文学概論

            ## 第01章 古代の教養
            CHAPTER_ONE_UNIQUE_MARKER: パイデイアについての本文。$filler

            ## 第02章 中世の学問
            CHAPTER_TWO_UNIQUE_MARKER: アルテス・リベラレスについての本文。$filler
        """.trimIndent()

        val result = client.generateCardsFromArticle(
            title = "人文学概論",
            url = "https://example.com/humanities",
            content = content,
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
        )

        assertTrue(result.isSuccess)
        val cards = result.getOrNull() ?: emptyList()
        assertEquals(2, cards.size)
        // Only 2 API calls (no full-text theme analysis call)
        assertEquals(2, requestBodies.size)
        assertTrue(requestBodies[0].contains("CHAPTER_ONE_UNIQUE_MARKER"))
        assertFalse(requestBodies[0].contains("CHAPTER_TWO_UNIQUE_MARKER"))
        assertTrue(requestBodies[0].contains("対象セクション: 第01章 古代の教養"))
        assertTrue(requestBodies[0].contains("対象セクション範囲と重複防止"))
        assertFalse(requestBodies[0].contains("他テーマ一覧"))
        assertTrue(requestBodies[1].contains("CHAPTER_TWO_UNIQUE_MARKER"))
        assertFalse(requestBodies[1].contains("CHAPTER_ONE_UNIQUE_MARKER"))
        assertFalse(requestBodies[1].contains("他テーマ一覧"))
    }

    @Test
    fun generateCardsFromArticle_withShortMultiHeadingArticle_runsUnifiedWithoutSplitting() = runTest {
        val requestBodies = mutableListOf<String>()
        val fakeTransport = FakeHttpTransport { _, jsonBody ->
            requestBodies.add(jsonBody)
            val responseText = if (requestBodies.size == 1) {
                "{\"recommendedMode\": \"CORE\", \"themes\": [\"主張\"]}"
            } else {
                "[{\"term\": \"意図的な摩擦\", \"description\": \"情報速度を人間の認知に合わせる工夫\", \"userSupplement\": \"非同期コミュニケーション等が例として挙げられる\"}]"
            }
            HttpResponse(
                statusCode = 200,
                body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": ${kotlinx.serialization.json.JsonPrimitive(responseText)} }
                        ]
                      }
                    }
                  ]
                }
                """.trimIndent(),
            )
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport, interSectionDelayMs = 0L)
        val shortEssay = """
            # 余白の再設計

            ## 第1節 導入
            SECTION_ONE_TEXT

            ## 第2節 解決策
            SECTION_TWO_TEXT
        """.trimIndent()

        val result = client.generateCardsFromArticle(
            title = "余白の再設計",
            url = "https://example.com/short-essay",
            content = shortEssay,
            apiKey = "valid_key",
            mode = CardExtractionMode.SMART,
        )

        assertTrue(result.isSuccess)
        // 1 smart analysis + 1 unified CORE call (must NOT split into per-heading calls)
        assertEquals(2, requestBodies.size)
        assertTrue(requestBodies[1].contains("SECTION_ONE_TEXT"))
        assertTrue(requestBodies[1].contains("SECTION_TWO_TEXT"))
    }

    @Test
    fun generateCardsFromSections_withSmartMode_resolvesCoreUsingCompactSample() = runTest {
        val requestBodies = mutableListOf<String>()
        val fakeTransport = FakeHttpTransport { _, jsonBody ->
            requestBodies.add(jsonBody)
            val responseText = when (requestBodies.size) {
                1 -> "{\"recommendedMode\": \"CORE\", \"themes\": [\"主張\"]}"
                2 -> "[{\"term\": \"熟議民主主義\", \"description\": \"討議を通じた合意形成\", \"userSupplement\": \"市民参加を重視する枠組み\"}]"
                else -> "[{\"term\": \"公共圏\", \"description\": \"市民が自由に対話する社会的空間\", \"userSupplement\": \"ハーバーマスによる定式化\"}]"
            }
            HttpResponse(
                statusCode = 200,
                body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": ${kotlinx.serialization.json.JsonPrimitive(responseText)} }
                        ]
                      }
                    }
                  ]
                }
                """.trimIndent(),
            )
        }

        val longSectionOne = "長大な論説の導入。".repeat(400) + "SECTION_ONE_TAIL_MARKER"
        val longSectionTwo = "第二部の議論。".repeat(400)
        val client = GeminiApiClientImpl(httpTransport = fakeTransport, interSectionDelayMs = 0L)

        val result = client.generateCardsFromSections(
            title = "民主主義再考",
            url = "https://example.com/essay",
            sections = listOf(
                ArticleSection(0, "第1部 問題の所在", longSectionOne),
                ArticleSection(1, "第2部 公共圏の役割", longSectionTwo),
            ),
            apiKey = "valid_key",
            mode = CardExtractionMode.SMART,
        )

        assertTrue(result.isSuccess)
        assertEquals(3, requestBodies.size)
        // Call 1: compact sample for SMART classification (must not dump full section tail)
        assertTrue(requestBodies[0].contains("セクション構成（全2件）"))
        assertFalse(requestBodies[0].contains("SECTION_ONE_TAIL_MARKER"))
        // Calls 2 & 3: resolved to CORE mode and section-scoped prompt
        assertTrue(requestBodies[1].contains("コア概念・要旨の凝縮"))
        assertTrue(requestBodies[1].contains("対象セクション: 第1部 問題の所在"))
        assertTrue(requestBodies[2].contains("コア概念・要旨の凝縮"))
        assertTrue(requestBodies[2].contains("熟議民主主義"))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun generateCardsFromSections_when429IncludesRetryInfo_waitsAndEmitsRateLimitProgress() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            if (callCount == 1) {
                HttpResponse(
                    statusCode = 429,
                    body = """
                    {
                      "error": {
                        "code": 429,
                        "message": "Quota exceeded for quota metric 'GenerateContentInputTokensPerModelPerMinute'.",
                        "status": "RESOURCE_EXHAUSTED",
                        "details": [
                          {
                            "@type": "type.googleapis.com/google.rpc.RetryInfo",
                            "retryDelay": "5s"
                          }
                        ]
                      }
                    }
                    """.trimIndent(),
                )
            } else {
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"term\": \"スコラ学\", \"description\": \"中世ヨーロッパの神学と哲学の体系\", \"userSupplement\": \"理性による信仰の論証を目指した\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport, interSectionDelayMs = 0L)
        val progressEvents = mutableListOf<GenerationProgress>()
        val result = client.generateCardsFromSections(
            title = "人文学概論",
            url = "https://example.com",
            sections = listOf(ArticleSection(0, "第02章", "スコラ学の本文")),
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
            onProgress = { progressEvents.add(it) },
        )

        assertTrue(result.isSuccess)
        assertEquals(2, callCount)
        val waitEvent = progressEvents.filterIsInstance<GenerationProgress.WaitingForRateLimit>().firstOrNull()
        assertTrue(waitEvent != null)
        assertEquals(6, waitEvent?.waitSeconds) // 5s retryDelay + 1s buffer
        assertTrue(testScheduler.currentTime >= 6_000L)
    }

    @Test
    fun generateCardsFromSections_when429IsDailyQuotaExhausted_failsFastWithoutRetrying() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            HttpResponse(
                statusCode = 429,
                body = """
                {
                  "error": {
                    "code": 429,
                    "message": "Quota exceeded for daily requests.",
                    "status": "RESOURCE_EXHAUSTED",
                    "details": [
                      {
                        "@type": "type.googleapis.com/google.rpc.QuotaFailure",
                        "violations": [
                          {
                            "quotaMetric": "generativelanguage.googleapis.com/generate_content_free_tier_requests",
                            "quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier"
                          }
                        ]
                      },
                      {
                        "@type": "type.googleapis.com/google.rpc.RetryInfo",
                        "retryDelay": "30s"
                      }
                    ]
                  }
                }
                """.trimIndent(),
            )
        }

        val client = GeminiApiClientImpl(httpTransport = fakeTransport, interSectionDelayMs = 0L)
        val result = client.generateCardsFromSections(
            title = "人文学概論",
            url = "https://example.com",
            sections = listOf(ArticleSection(0, "第01章", "本文")),
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
        )

        assertTrue(result.isFailure)
        assertEquals(1, callCount)
        assertTrue(result.exceptionOrNull()?.message?.contains("日次クォータ") == true)
    }

    @Test
    fun generateCardsFromSections_whenLaterSectionFails_throwsPartialCardGenerationExceptionWithCompletedCards() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            if (callCount == 1) {
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"term\": \"認識論\", \"description\": \"知識の成立根拠を問う哲学分野\", \"userSupplement\": \"デカルト以降に精緻化された\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            } else {
                HttpResponse(
                    statusCode = 503,
                    body = "{\"error\": {\"code\": 503, \"message\": \"Overloaded\", \"status\": \"UNAVAILABLE\"}}",
                )
            }
        }

        val client = GeminiApiClientImpl(
            httpTransport = fakeTransport,
            maxRetries = 1,
            initialRetryDelayMs = 1L,
            interSectionDelayMs = 0L,
        )
        val progressEvents = mutableListOf<GenerationProgress>()
        val result = client.generateCardsFromSections(
            title = "人文学概論",
            url = "https://example.com",
            sections = listOf(
                ArticleSection(0, "第01章", "認識論の本文"),
                ArticleSection(1, "第02章", "倫理学の本文"),
            ),
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
            onProgress = { progressEvents.add(it) },
        )

        assertTrue(result.isFailure)
        val partialEx = result.exceptionOrNull() as? PartialCardGenerationException
        assertTrue(partialEx != null)
        assertEquals(1, partialEx?.partialCards?.size)
        assertEquals("認識論", partialEx?.partialCards?.first()?.term)
        assertEquals(setOf(0), partialEx?.completedSectionIndices)
        val secondProgress = progressEvents
            .filterIsInstance<GenerationProgress.GeneratingThemeCards>()
            .lastOrNull()
        assertEquals(setOf(0), secondProgress?.completedSectionIndices)
    }

    @Test
    fun generateCardsFromSections_timeoutDoesNotRetryAndPreservesCompletedSections() = runTest {
        var callCount = 0
        val fakeTransport = FakeHttpTransport { _, _ ->
            callCount++
            if (callCount == 1) {
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"term\": \"認識論\", \"description\": \"知識の成立根拠を問う哲学分野\", \"userSupplement\": \"第1章\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            } else {
                throw SocketTimeoutException("timeout")
            }
        }

        val client = GeminiApiClientImpl(
            httpTransport = fakeTransport,
            maxRetries = 3,
            initialRetryDelayMs = 1L,
            interSectionDelayMs = 0L,
        )
        val result = client.generateCardsFromSections(
            title = "人文学概論",
            url = "https://example.com",
            sections = listOf(
                ArticleSection(0, "第01章", "認識論の本文"),
                ArticleSection(1, "第02章", "倫理学の本文"),
            ),
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
        )

        assertTrue(result.isFailure)
        // Must not retry after long read timeout: 1 call for ch1 + 1 call for ch2 = 2 total
        assertEquals(2, callCount)
        val partialEx = result.exceptionOrNull() as? PartialCardGenerationException
        assertTrue(partialEx != null)
        assertEquals(setOf(0), partialEx?.completedSectionIndices)
        assertEquals(1, partialEx?.partialCards?.size)
        assertTrue(partialEx?.message?.contains("タイムアウト") == true)
    }

    @Test
    fun generateCardsFromArticle_andFetchModels_handleJsonNullWithoutStringNull() = runTest {
        val fakeTransport = FakeHttpTransport(
            postHandler = { _, _ ->
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "candidates": [
                        {
                          "content": {
                            "parts": [
                              { "text": "[{\"term\":\"概念A\",\"description\":\"解説A\",\"userSupplement\":null},{\"term\":null,\"front\":\"概念B\",\"description\":\"解説B\",\"userSupplement\":\"補足B\"}]" }
                            ]
                          }
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            },
            getHandler = { _ ->
                HttpResponse(
                    statusCode = 200,
                    body = """
                    {
                      "models": [
                        { "name": null, "supportedGenerationMethods": ["generateContent"] },
                        { "name": "models/gemini-2.5-flash", "supportedGenerationMethods": [null, "generateContent"] }
                      ]
                    }
                    """.trimIndent(),
                )
            },
        )
        val client = GeminiApiClientImpl(httpTransport = fakeTransport)

        val cards = client.generateCardsFromArticle(
            title = "タイトル",
            url = "https://example.com",
            content = "本文",
            apiKey = "valid_key",
            mode = CardExtractionMode.KNOWLEDGE,
        ).getOrThrow()
        assertEquals(2, cards.size)
        assertEquals("", cards[0].userSupplement)
        assertEquals("概念B", cards[1].term)
        assertEquals("補足B", cards[1].userSupplement)

        val models = client.fetchAvailableModels("valid_key").getOrThrow()
        assertEquals(listOf("gemini-2.5-flash"), models)

        val errTransport = FakeHttpTransport(
            postHandler = { _, _ ->
                HttpResponse(
                    statusCode = 400,
                    body = """{"error":{"message":null,"status":null}}""",
                )
            },
        )
        val errClient = GeminiApiClientImpl(httpTransport = errTransport)
        val errResult = errClient.testConnection("valid_key")
        assertTrue(errResult.isFailure)
        assertEquals("HTTP 400 エラーが発生しました", errResult.exceptionOrNull()?.message)
    }
}
