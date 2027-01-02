package com.aidomari.app.core.keyword

import com.aidomari.app.domain.model.Card
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KeywordEngineTest {

    private lateinit var keywordEngine: KeywordEngine

    private val cardApple = Card(id = "c1", deckId = "d1", term = "apple", description = "りんご")
    private val cardPineapple = Card(id = "c2", deckId = "d1", term = "pineapple", description = "パイナップル")
    private val cardRome = Card(id = "c3", deckId = "d2", term = "ローマ", description = "イタリアの首都")
    private val cardRomanEmpire = Card(id = "c4", deckId = "d2", term = "ローマ帝国", description = "古代の大帝国")

    @Before
    fun setup() {
        keywordEngine = KeywordEngine()
    }

    @Test
    fun parseKeywords_greedyMatching_matchesLongerTermFirst() {
        val candidates = listOf(cardApple, cardPineapple)
        val text = "I like pineapple and apple."

        val segments = keywordEngine.parseKeywords(text, candidates)

        // Expected: "I like ", [pineapple], " and ", [apple], "."
        assertEquals(5, segments.size)
        assertTrue(segments[0] is TextSegment.Plain)
        assertEquals("I like ", segments[0].text)

        assertTrue(segments[1] is TextSegment.Keyword)
        assertEquals("pineapple", segments[1].text)
        assertEquals("c2", (segments[1] as TextSegment.Keyword).matchedCard.id)

        assertTrue(segments[2] is TextSegment.Plain)
        assertEquals(" and ", segments[2].text)

        assertTrue(segments[3] is TextSegment.Keyword)
        assertEquals("apple", segments[3].text)
        assertEquals("c1", (segments[3] as TextSegment.Keyword).matchedCard.id)

        assertTrue(segments[4] is TextSegment.Plain)
        assertEquals(".", segments[4].text)
    }

    @Test
    fun parseKeywords_japaneseLongestMatch() {
        val candidates = listOf(cardRome, cardRomanEmpire)
        val text = "古代のローマ帝国の首都はローマです。"

        val segments = keywordEngine.parseKeywords(text, candidates)

        // "古代の", [ローマ帝国], "の首都は", [ローマ], "です。"
        assertEquals(5, segments.size)
        assertEquals("ローマ帝国", segments[1].text)
        assertEquals("c4", (segments[1] as TextSegment.Keyword).matchedCard.id)

        assertEquals("ローマ", segments[3].text)
        assertEquals("c3", (segments[3] as TextSegment.Keyword).matchedCard.id)
    }

    @Test
    fun parseKeywords_excludesCurrentCardId() {
        val candidates = listOf(cardApple, cardPineapple)
        val text = "An apple is not a pineapple."

        // Exclude cardApple (id: c1)
        val segments = keywordEngine.parseKeywords(text, candidates, currentCardId = "c1")

        // apple is ignored, only pineapple is matched
        val keywordSegments = segments.filterIsInstance<TextSegment.Keyword>()
        assertEquals(1, keywordSegments.size)
        assertEquals("pineapple", keywordSegments[0].text)
    }

    @Test
    fun extractRelatedCards_returnsUniqueCardsInAppearanceOrder() {
        val candidates = listOf(cardApple, cardPineapple)
        val text = "apple pie with pineapple and another apple."

        val related = keywordEngine.extractRelatedCards(text, candidates)

        // apple appears first, then pineapple, duplicate apple ignored
        assertEquals(2, related.size)
        assertEquals("c1", related[0].id)
        assertEquals("c2", related[1].id)
    }

    @Test
    fun parseKeywords_emptyTextOrCandidates_returnsSafeResult() {
        val emptyResult = keywordEngine.parseKeywords("", listOf(cardApple))
        assertTrue(emptyResult.isEmpty())

        val plainResult = keywordEngine.parseKeywords("Hello world", emptyList())
        assertEquals(1, plainResult.size)
        assertTrue(plainResult[0] is TextSegment.Plain)
        assertEquals("Hello world", plainResult[0].text)
    }

    @Test
    fun findRelatedCards_findsCardsByStemAndContent_excludingSelfAndDirectKeywords() {
        val cardFruit = Card(id = "c0", deckId = "d1", term = "fruit", description = "Seed-bearing structure including apple")
        val cardApple = Card(id = "c1", deckId = "d1", term = "apple", description = "A red sweet fruit")
        val cardPie = Card(id = "c2", deckId = "d1", term = "apple pie", description = "A pastry with fruit filling")
        val cardOrchard = Card(id = "c3", deckId = "d1", term = "orchard", description = "A piece of land planted with fruit trees")
        val cardOrange = Card(id = "c4", deckId = "d1", term = "orange", description = "A citrus crop")

        val allCards = listOf(cardFruit, cardApple, cardPie, cardOrchard, cardOrange)

        val relatedToFruit = keywordEngine.findRelatedCards(cardFruit, allCards)
        val relatedIds = relatedToFruit.map { it.id }.toSet()

        assertTrue(relatedIds.contains("c2"))
        assertTrue(relatedIds.contains("c3"))
        assertTrue(!relatedIds.contains("c0"))
        assertTrue(!relatedIds.contains("c1"))
        assertTrue(!relatedIds.contains("c4"))

        val relatedToApple = keywordEngine.findRelatedCards(cardApple, allCards)
        val appleRelatedIds = relatedToApple.map { it.id }.toSet()
        assertTrue(appleRelatedIds.contains("c2"))
    }

    @Test
    fun findRelatedCards_shortTargetLength_returnsEmptyList() {
        val shortCard = Card(id = "s1", deckId = "d1", term = "in", description = "inside")
        val otherCard = Card(id = "s2", deckId = "d1", term = "inn", description = "hotel")
        val related = keywordEngine.findRelatedCards(shortCard, listOf(shortCard, otherCard))
        assertTrue(related.isEmpty())
    }

    @Test
    fun parseKeywords_ignoresFormalNameSuffixAfterAngleBracket() {
        val urlCard = Card(
            id = "c-url",
            deckId = "d1",
            term = "URL<Uniform Resource Locator>",
            description = "Web address",
        )
        val httpCard = Card(
            id = "c-http",
            deckId = "d1",
            term = "HTTP <Hypertext Transfer Protocol>",
            description = "Web protocol",
        )
        val segments = keywordEngine.parseKeywords(
            text = "Web browsers use url over HTTP.",
            candidateCards = listOf(urlCard, httpCard),
        )

        val keywordSegments = segments.filterIsInstance<TextSegment.Keyword>()
        assertEquals(2, keywordSegments.size)
        assertEquals("url", keywordSegments[0].text)
        assertEquals("c-url", keywordSegments[0].matchedCard.id)
        assertEquals("HTTP", keywordSegments[1].text)
        assertEquals("c-http", keywordSegments[1].matchedCard.id)
    }

    @Test
    fun parseKeywords_sortsByBaseTermLengthRatherThanFullTermWithFormalName() {
        val shortTermLongFormal = Card(
            id = "c-ai",
            deckId = "d1",
            term = "AI<Artificial General Intelligence and Very Long Formal Name>",
            description = "Artificial Intelligence",
        )
        val longTermShortFormal = Card(
            id = "c-ai-ethics",
            deckId = "d1",
            term = "AI Ethics<倫理>",
            description = "Moral principles",
        )

        val segments = keywordEngine.parseKeywords(
            text = "Study AI Ethics carefully.",
            candidateCards = listOf(shortTermLongFormal, longTermShortFormal),
        )

        val keywordSegments = segments.filterIsInstance<TextSegment.Keyword>()
        assertEquals(1, keywordSegments.size)
        assertEquals("AI Ethics", keywordSegments[0].text)
        assertEquals("c-ai-ethics", keywordSegments[0].matchedCard.id)
    }

    @Test
    fun extractRelatedCards_and_findRelatedCards_respectFormalNameBaseTerms() {
        val formalCard = Card(
            id = "c-oecd",
            deckId = "d1",
            term = "OECD<経済協力開発機構>",
            description = "国際機関",
        )
        val referencingCard = Card(
            id = "c-gdp",
            deckId = "d1",
            term = "GDP<国内総生産>",
            description = "OECDの統計でも使われる指標",
        )
        val noteReferencingCard = Card(
            id = "c-tax",
            deckId = "d1",
            term = "BEPS<税源浸食と利益移転>",
            description = "多国籍企業の課税問題",
            userSupplement = "OECDの議論が中心",
        )

        val direct = keywordEngine.extractRelatedCards(
            text = referencingCard.description,
            candidateCards = listOf(formalCard, referencingCard, noteReferencingCard),
            currentCardId = referencingCard.id,
        )
        assertEquals(listOf("c-oecd"), direct.map { it.id })

        val related = keywordEngine.findRelatedCards(
            card = formalCard,
            allSubjectCards = listOf(formalCard, referencingCard, noteReferencingCard),
        )
        assertEquals(setOf("c-gdp", "c-tax"), related.map { it.id }.toSet())
    }
}
