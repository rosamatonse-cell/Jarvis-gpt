package com.jarvisgpt.android.voice

/** Limpeza e divisao de texto antes de o enviar ao motor de voz (logica pura, testavel). */
object SpeechText {
    private val url = Regex("https?://\\S+")
    private val markdown = Regex("[*_`#>~|]+")
    private val bullet = Regex("^\\s*[-•]\\s+", RegexOption.MULTILINE)
    private val symbols = Regex("[\\p{So}\\p{Cn}]")
    private val spaces = Regex("\\s+")
    private val sentenceEnd = Regex("(?<=[.!?…])\\s+")

    fun clean(raw: String): String {
        var text = raw
        text = url.replace(text, " link ")
        text = bullet.replace(text, "")
        text = markdown.replace(text, " ")
        text = symbols.replace(text, " ")
        return spaces.replace(text, " ").trim()
    }

    fun chunks(text: String, max: Int = 3000): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= max) return listOf(clean)
        val out = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in clean.split(sentenceEnd)) {
            var part = sentence
            while (part.length > max) {
                if (current.isNotEmpty()) {
                    out.add(current.toString())
                    current.setLength(0)
                }
                out.add(part.substring(0, max))
                part = part.substring(max)
            }
            if (part.isEmpty()) continue
            if (current.isNotEmpty() && current.length + part.length + 1 > max) {
                out.add(current.toString())
                current.setLength(0)
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(part)
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }
}
