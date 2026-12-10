package com.petproject.voicetranslator

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Хранит историю в файле history.json во ВНУТРЕННЕЙ памяти приложения (не в кеше).
 * Android сам такие файлы не удаляет — только если пользователь удалит запись,
 * нажмёт "Очистить данные" или удалит приложение.
 */
class HistoryStore(context: Context) {
    private val file = File(context.filesDir, "history.json")

    /** Прочитать историю из файла. Если файла нет или он повреждён — пустой список. */
    fun load(): List<Phrase> = try {
        if (!file.exists()) emptyList() else {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { i -> array.getJSONObject(i).toPhrase() }
        }
    } catch (e: Exception) {
        emptyList()
    }

    /** Записать всю историю. Сначала во временный файл, потом подмена — чтобы файл не испортился. */
    fun save(phrases: List<Phrase>) {
        val array = JSONArray()
        phrases.forEach { array.put(it.toJson()) }
        val tmp = File(file.parentFile, "history.json.tmp")
        tmp.writeText(array.toString())
        tmp.renameTo(file)
    }

    private fun Phrase.toJson() = JSONObject().apply {
        put("id", id)
        put("createdAt", createdAt)
        put("original", original)
        put("from", from.name)
        put("to", to.name)
        translation?.let { put("translation", it) }
        error?.let { put("error", it) }
    }

    private fun JSONObject.toPhrase(): Phrase? = try {
        Phrase(
            id = getLong("id"),
            createdAt = getLong("createdAt"),
            original = getString("original"),
            from = SpeechLanguage.valueOf(getString("from")),
            to = SpeechLanguage.valueOf(getString("to")),
            translation = optString("translation").takeIf { has("translation") },
            error = optString("error").takeIf { has("error") },
        )
    } catch (e: Exception) {
        null
    }
}
