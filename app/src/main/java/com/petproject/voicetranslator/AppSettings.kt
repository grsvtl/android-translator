package com.petproject.voicetranslator

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * Настройки приложения. Хранятся в SharedPreferences — маленьком файле
 * во внутренней памяти приложения, поэтому сохраняются после перезапуска.
 */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Убирать звуковой сигнал в начале и в конце записи. */
    var muteBeeps by mutableStateOf(prefs.getBoolean(KEY_MUTE, false))
        private set

    /** Сохранять историю на телефоне (после перезапуска она останется). */
    var saveHistory by mutableStateOf(prefs.getBoolean(KEY_SAVE, true))
        private set

    fun updateMuteBeeps(value: Boolean) {
        muteBeeps = value
        prefs.edit { putBoolean(KEY_MUTE, value) }
    }

    fun updateSaveHistory(value: Boolean) {
        saveHistory = value
        prefs.edit { putBoolean(KEY_SAVE, value) }
    }

    private companion object {
        const val KEY_MUTE = "mute_beeps"
        const val KEY_SAVE = "save_history"
    }
}
