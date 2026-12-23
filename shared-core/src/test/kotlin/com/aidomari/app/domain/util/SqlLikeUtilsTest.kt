package com.aidomari.app.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SqlLikeUtilsTest {

    @Test
    fun escapeSqlLikePattern_escapesPercentUnderscoreAndBackslash() {
        assertEquals("", escapeSqlLikePattern(""))
        assertEquals("""50\%""", escapeSqlLikePattern("50%"))
        assertEquals("""node\_1""", escapeSqlLikePattern("node_1"))
        assertEquals("""a\\b""", escapeSqlLikePattern("""a\b"""))
        assertEquals("""100\%\_\\テスト""", escapeSqlLikePattern("""100%_\テスト"""))
    }
}
