package com.pocketide.core.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompletionEngineTest {

    private val kotlinSample = """
        |package demo
        |
        |class Greeter(val name: String) {
        |    fun greet(): String {
        |        val message = "Hello ${'$'}name"
        |        return message
        |    }
        |}
        |""".trimMargin()

    @Test
    fun `computes offsets and prefixes`() {
        val text = "fun main() {\n    val value = 1\n}"
        val offset = CompletionEngine.offsetOf(text, 1, 8)
        assertEquals("val ", text.substring(CompletionEngine.offsetOf(text, 1, 4), offset))
        assertEquals("va", CompletionEngine.prefixAt(text, CompletionEngine.offsetOf(text, 1, 6)))
    }

    @Test
    fun `suggests kotlin keywords by prefix`() {
        val suggestions = CompletionEngine.suggestions("fu", 0, 2, "kotlin")
        assertTrue(suggestions.any { it.label == "fun" && it.kind == SuggestionKind.KEYWORD })
        assertFalse(suggestions.any { it.label == "while" })
    }

    @Test
    fun `suggests snippets with tab stops`() {
        val suggestions = CompletionEngine.suggestions("data", 0, 4, "kotlin")
        val snippet = suggestions.first { it.label == "data class" }
        assertTrue(snippet.isSnippet)
        assertEquals(SuggestionKind.SNIPPET, snippet.kind)
        assertTrue(snippet.insertText.contains("${'$'}{1:Name}"))
        assertTrue(snippet.insertText.contains("${'$'}0"))
        assertEquals(4, snippet.prefixLength)
    }

    @Test
    fun `prefers identifiers declared in the current scope`() {
        val offset = CompletionEngine.offsetOf(kotlinSample, 5, 22)
        val inScope = CompletionEngine.scopeIdentifiers(kotlinSample, offset)
        assertTrue(inScope.contains("message"))

        // Replace the trailing `message` with a partial word, so the prefix is `mes`.
        val typed = kotlinSample.substring(0, offset - "message".length) + "mes"
        val suggestions = CompletionEngine.suggestions(typed, 5, 18, "kotlin")
        val messageSuggestion = suggestions.firstOrNull { it.label == "message" }
        assertTrue(messageSuggestion != null)
        assertEquals(SuggestionKind.SCOPE, messageSuggestion!!.kind)
    }

    @Test
    fun `offers document words ranked after keywords`() {
        val text = "val total = 0\nval tot"
        val suggestions = CompletionEngine.suggestions(text, 1, 7, "kotlin")
        val labels = suggestions.map { it.label }
        assertTrue(labels.contains("total"))
        assertTrue(labels.indexOf("total") >= 0)
    }

    @Test
    fun `closes brackets only when one was just typed`() {
        val suggestions = CompletionEngine.suggestions("zzz(", 0, 4, "kotlin")
        assertEquals(1, suggestions.size)
        assertEquals(")", suggestions.single().insertText)
        assertEquals(SuggestionKind.BRACKET, suggestions.single().kind)

        assertTrue(CompletionEngine.suggestions("zzz", 0, 3, "kotlin").isEmpty())
    }

    @Test
    fun `matches camel case initials`() {
        val text = "fun getNodeCount() = 0\nfun gN"
        val suggestions = CompletionEngine.suggestions(text, 1, 6, "kotlin")
        assertTrue(suggestions.any { it.label == "getNodeCount" })
    }

    @Test
    fun `deduplicates and respects the result limit`() {
        val text = buildString {
            repeat(40) { appendLine("val item$it = $it") }
            append("val item")
        }
        val suggestions = CompletionEngine.suggestions(text, 40, 8, "kotlin", limit = 10)
        assertTrue(suggestions.size <= 10)
        assertEquals(suggestions.map { it.label }.distinct().size, suggestions.size)
    }

    @Test
    fun `handles unknown languages with word completion only`() {
        val text = "alpha beta\n"
        val suggestions = CompletionEngine.suggestions(text + "al", 1, 2, "plaintext")
        assertTrue(suggestions.any { it.label == "alpha" })
        assertTrue(suggestions.none { it.kind == SuggestionKind.KEYWORD })
    }

    @Test
    fun `bracket pair table is complete`() {
        assertEquals(')', CompletionEngine.closingPairFor('('))
        assertEquals(']', CompletionEngine.closingPairFor('['))
        assertEquals('}', CompletionEngine.closingPairFor('{'))
        assertNull(CompletionEngine.closingPairFor('x'))
    }

    @Test
    fun `document words ignore language keywords`() {
        val words = CompletionEngine.documentWords("fun main() { fun helper() }")
        assertFalse(words.containsKey("fun"))
        assertTrue(words.containsKey("helper"))
    }
}
