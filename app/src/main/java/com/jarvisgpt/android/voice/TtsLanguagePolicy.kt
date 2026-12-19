package com.jarvisgpt.android.voice

import java.util.Locale

internal object TtsLanguagePolicy {
    fun candidates(systemLocale: Locale): List<Locale> = listOf(
        Locale.forLanguageTag("pt-PT"),
        Locale.forLanguageTag("pt-BR"),
        systemLocale
    ).distinctBy { it.toLanguageTag() }
}
