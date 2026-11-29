package com.manuelperez.inkshare

import org.junit.Assert.*
import org.junit.Test

class RulesAnswerTest {
    @Test fun normalizesSpanishQueriesAndCardNames() {
        assertEquals(listOf("mulan", "desafiar", "cancion"), RulesAnswer.tokens("¿Puede Mulán desafiar? CANCIÓN, canción"))
        assertTrue(RulesAnswer.tokens("¿Y el o la?").isEmpty())
    }
    @Test fun onlyWebSourcesWithHttpsAreAccepted() {
        assertTrue(RulesAnswer.validSource("https://files.disneylorcana.com/rules.pdf#page=3"))
        for (url in listOf("file:///sdcard/card", "javascript:alert(1)", "http://example.com", "https://user@example.com"))
            assertFalse(RulesAnswer.validSource(url))
    }
}
