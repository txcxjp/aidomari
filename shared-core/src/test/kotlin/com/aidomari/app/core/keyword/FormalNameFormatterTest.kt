package com.aidomari.app.core.keyword

import org.junit.Assert.assertEquals
import org.junit.Test

class FormalNameFormatterTest {

    @Test
    fun formatForDisplay_insertsLineBreakBeforeClosedFormalName() {
        assertEquals(
            "URL\n<Uniform Resource Locator>",
            FormalNameFormatter.formatForDisplay("URL<Uniform Resource Locator>"),
        )
        assertEquals(
            "URL\n<Uniform Resource Locator>",
            FormalNameFormatter.formatForDisplay("URL <Uniform Resource Locator>"),
        )
        assertEquals(
            "用語\n<正式名称>",
            FormalNameFormatter.formatForDisplay("用語　<正式名称>"),
        )
        assertEquals(
            "第1\n<第一>・第2\n<第二>",
            FormalNameFormatter.formatForDisplay("第1<第一>・第2<第二>"),
        )
        assertEquals(
            "A\n<B>\n<C>",
            FormalNameFormatter.formatForDisplay("A<B><C>"),
        )
        assertEquals(
            "[見出|みだし]\n<正式名称>",
            FormalNameFormatter.formatForDisplay("[見出|みだし]<正式名称>"),
        )
    }

    @Test
    fun formatForDisplay_preservesExistingLineBreaksAndNonFormalAngles() {
        assertEquals(
            "URL\n<Uniform Resource Locator>",
            FormalNameFormatter.formatForDisplay("URL\n<Uniform Resource Locator>"),
        )
        assertEquals(
            "<Formal Only>",
            FormalNameFormatter.formatForDisplay("<Formal Only>"),
        )
        assertEquals(
            "  <Indented Formal>",
            FormalNameFormatter.formatForDisplay("  <Indented Formal>"),
        )
        assertEquals(
            "Line 1\n  <Indented Formal>",
            FormalNameFormatter.formatForDisplay("Line 1\n  <Indented Formal>"),
        )
        assertEquals(
            "p < 0.05",
            FormalNameFormatter.formatForDisplay("p < 0.05"),
        )
        assertEquals(
            "empty <> brackets",
            FormalNameFormatter.formatForDisplay("empty <> brackets"),
        )
        assertEquals(
            "blank <   > brackets",
            FormalNameFormatter.formatForDisplay("blank <   > brackets"),
        )
        assertEquals(
            "plain text",
            FormalNameFormatter.formatForDisplay("plain text"),
        )
    }

    @Test
    fun extractBaseTerm_stripsFormalNameSuffixAndTrims() {
        assertEquals("URL", FormalNameFormatter.extractBaseTerm("URL<Uniform Resource Locator>"))
        assertEquals("URL", FormalNameFormatter.extractBaseTerm("URL <Uniform Resource Locator>"))
        assertEquals("HTTP", FormalNameFormatter.extractBaseTerm("HTTP"))
        assertEquals("", FormalNameFormatter.extractBaseTerm("<OnlyFormal>"))
    }
}
