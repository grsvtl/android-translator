package com.petproject.voicetranslator

import com.google.mlkit.nl.translate.TranslateLanguage

/**
 * Языки приложения.
 * tag — код для распознавателя речи Android (язык-СТРАНА).
 * mlKitCode — код того же языка для переводчика ML Kit.
 * title — как язык показывается на кнопке.
 */
enum class SpeechLanguage(val tag: String, val mlKitCode: String, val title: String) {
    RU("ru-RU", TranslateLanguage.RUSSIAN, "Русский"),
    EN("en-US", TranslateLanguage.ENGLISH, "English"),
    RO("ro-RO", TranslateLanguage.ROMANIAN, "Română"),
    DE("de-DE", TranslateLanguage.GERMAN, "Deutsch"),
}
