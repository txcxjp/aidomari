package com.aidomari.app.domain.model.article

data class SourceArticle(
    val id: String,
    val url: String,
    val title: String,
    val domain: String,
    val extractedText: String,
    val status: ArticleStatus = ArticleStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val generatedCardCount: Int = 0,
    val completedSectionIndices: Set<Int> = emptySet(),
    val targetDeckId: String? = null,
) {
    companion object {
        fun encodeCompletedSectionIndices(indices: Set<Int>): String =
            indices.filter { it >= 0 }.sorted().joinToString(",")

        fun decodeCompletedSectionIndices(raw: String?): Set<Int> {
            if (raw.isNullOrBlank()) return emptySet()
            return raw.split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it >= 0 }
                .toSet()
        }
    }
}
