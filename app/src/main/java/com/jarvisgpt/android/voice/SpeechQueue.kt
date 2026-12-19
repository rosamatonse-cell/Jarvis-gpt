package com.jarvisgpt.android.voice

import java.util.ArrayDeque

/** Small bounded FIFO for speech requested before TTS is ready or while it is speaking. */
internal class SpeechQueue(private val capacity: Int = 8) {
    private val messages = ArrayDeque<String>()

    fun add(message: String): Boolean {
        if (message.isBlank() || messages.size >= capacity) return false
        messages.addLast(message)
        return true
    }

    fun poll(): String? = if (messages.isEmpty()) null else messages.removeFirst()

    fun clear() = messages.clear()

    fun size(): Int = messages.size
}
