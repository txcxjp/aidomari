package com.aidomari.app.domain.util

/**
 * Escapes SQL `LIKE` wildcards (`%`, `_`) and the escape character itself so literal
 * characters in search terms or prefixes match accurately when paired with `ESCAPE`.
 */
fun escapeSqlLikePattern(
    input: String,
    escapeChar: Char = '\\',
): String = buildString(input.length) {
    for (ch in input) {
        if (ch == escapeChar || ch == '%' || ch == '_') {
            append(escapeChar)
        }
        append(ch)
    }
}
