package com.aidomari.app.core.keyword

/**
 * Formats and extracts terms using `<正式名称>` suffix notation
 * (e.g., `URL<Uniform Resource Locator>`).
 */
object FormalNameFormatter {
    // Match `<...>` preceded on the same line by non-whitespace content,
    // absorbing horizontal spaces immediately before `<` so the wrapped formal name aligns cleanly.
    private val inlineFormalNameRegex = Regex("""(?<=[^\s\u3000])[ \t\u3000]*<([^<>\r\n]+)>""")

    /**
     * Inserts a line break immediately before any inline `<正式名称>` segment
     * so an abbreviation/term and its formal name appear on separate lines.
     */
    fun formatForDisplay(text: String): String {
        if (!text.contains('<')) return text
        return inlineFormalNameRegex.replace(text) { matchResult ->
            val formalName = matchResult.groupValues[1]
            if (formalName.isBlank()) {
                matchResult.value
            } else {
                "\n<$formalName>"
            }
        }
    }

    /**
     * Extracts the base term before `<正式名称>` for keyword extraction and related-card matching.
     */
    fun extractBaseTerm(term: String): String = term.substringBefore("<").trim()
}
