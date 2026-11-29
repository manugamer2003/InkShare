package com.manuelperez.inkshare
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.security.MessageDigest
class RulesKnowledgeTest {
    private fun bundle(url: String): String {
        val payload = """{"schema":1,"chunks":[{"id":"one","title":"Rules","version":"1","format":"GENERAL","url":"$url","text":"Official rules"}]}"""
        val hash = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        return JSONObject().put("version", hash).put("payload", payload).toString()
    }
    @Test fun acceptsOfficialVersionedBundle() {
        assertEquals(64, RulesKnowledge.validate(bundle("https://files.disneylorcana.com/rules.pdf")).first.length)
    }
    @Test fun rejectsExternalSourcesAndTampering() {
        for (raw in listOf(bundle("https://example.com/rules.pdf"), bundle("https://files.disneylorcana.com/rules.pdf").replace("Official rules", "Changed rules"))) {
            assertTrue(runCatching { RulesKnowledge.validate(raw) }.isFailure)
        }
    }
    @Test fun legacyAnswersAreReviewedByDefault() {
        val item = RulesAnswer("id", "Q", "A", "", "GENERAL", "Rules", "https://example.com", "1", 1, true)
        assertEquals("reviewed", item.reviewStatus)
    }
}
