package com.jarvisgpt.android.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    @Test
    fun cleanRemovesMarkdownAndUrls() {
        val result = SpeechText.clean("**Olá** _mundo_ veja https://exemplo.com/a?b=1 agora")
        assertEquals("Olá mundo veja link agora", result)
    }

    @Test
    fun cleanCollapsesWhitespaceAndBullets() {
        val result = SpeechText.clean("- primeiro\n\n- segundo   item")
        assertEquals("primeiro segundo item", result)
    }

    @Test
    fun cleanOfBlankIsEmpty() {
        assertEquals("", SpeechText.clean("  ** ## \n "))
    }

    @Test
    fun shortTextIsOneChunk() {
        assertEquals(listOf("Olá."), SpeechText.chunks("Olá."))
    }

    @Test
    fun emptyTextHasNoChunks() {
        assertTrue(SpeechText.chunks("   ").isEmpty())
    }

    @Test
    fun longTextIsSplitWithinLimitAndKeepsAllWords() {
        val sentence = "Esta é uma frase de teste para o JARVIS."
        val text = (1..400).joinToString(" ") { sentence }
        val chunks = SpeechText.chunks(text, 500)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 500 })
        assertEquals(text.split(" ").size, chunks.joinToString(" ").split(" ").size)
    }

    @Test
    fun hugeSingleWordIsHardSplit() {
        val chunks = SpeechText.chunks("a".repeat(1200), 500)
        assertEquals(listOf(500, 500, 200), chunks.map { it.length })
    }
}
