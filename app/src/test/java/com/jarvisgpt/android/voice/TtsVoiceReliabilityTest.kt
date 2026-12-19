package com.jarvisgpt.android.voice

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class TtsVoiceReliabilityTest {
    @Test fun portugueseVoicePreferenceFallsBackToSystemLocale() {
        val candidates = TtsLanguagePolicy.candidates(Locale.US)
        assertEquals("pt-PT", candidates[0].toLanguageTag())
        assertEquals("pt-BR", candidates[1].toLanguageTag())
        assertEquals("en-US", candidates[2].toLanguageTag())
    }

    @Test fun duplicateSystemPortugueseLocaleIsNotRepeated() {
        val candidates = TtsLanguagePolicy.candidates(Locale.forLanguageTag("pt-PT"))
        assertEquals(listOf("pt-PT", "pt-BR"), candidates.map { it.toLanguageTag() })
    }

    @Test fun pendingSpeechIsDeliveredInFifoOrder() {
        val queue = SpeechQueue()
        assertTrue(queue.add("Primeira"))
        assertTrue(queue.add("Segunda"))
        assertEquals("Primeira", queue.poll())
        assertEquals("Segunda", queue.poll())
        assertNull(queue.poll())
    }

    @Test fun speechQueueIsBoundedAndCanBeCleared() {
        val queue = SpeechQueue(2)
        assertTrue(queue.add("A"))
        assertTrue(queue.add("B"))
        assertFalse(queue.add("C"))
        queue.clear()
        assertEquals(0, queue.size())
        assertNull(queue.poll())
    }
}
