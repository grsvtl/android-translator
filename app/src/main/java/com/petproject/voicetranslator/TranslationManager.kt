package com.petproject.voicetranslator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Одна запись в истории: что сказали, когда и как это перевелось. */
data class Phrase(
    val id: Long,
    val original: String,
    val from: SpeechLanguage,
    val to: SpeechLanguage,
    val createdAt: Long = System.currentTimeMillis(), // время в миллисекундах
    val translation: String? = null, // null — ещё переводится
    val error: String? = null,       // текст ошибки, если перевести не удалось
)

/**
 * Всё про перевод через Google ML Kit и про историю.
 *
 * Как работает ML Kit:
 *  - для каждого языка на телефон один раз скачивается "модель" (~30 МБ);
 *  - после этого перевод идёт полностью ОФЛАЙН, прямо на телефоне;
 *  - английская модель встроена всегда (ML Kit переводит "через английский").
 *
 * Корутины (scope.launch, await) — способ делать долгие операции (скачивание, перевод,
 * запись в файл) без "зависания" экрана.
 *
 * @param store где хранится история на телефоне
 * @param saveEnabled включено ли сохранение истории (настройка)
 */
class TranslationManager(
    private val store: HistoryStore,
    private val saveEnabled: () -> Boolean,
) {

    /** Языки, модели которых уже лежат на телефоне. */
    var downloaded by mutableStateOf<Set<SpeechLanguage>>(emptySet())
        private set

    /** Языки, модели которых сейчас скачиваются. */
    var downloading by mutableStateOf<Set<SpeechLanguage>>(emptySet())
        private set

    /** Сообщение для пользователя о моделях (успех/ошибка). */
    var message by mutableStateOf<String?>(null)
        private set

    /** История. Одна запись = всё, что сказали от "Слушать" до "Стоп". Новые — сверху. */
    val phrases = mutableStateListOf<Phrase>()

    // ----- Текущая сессия (то, что говорится сейчас, до нажатия "Стоп") -----
    // Распознаватель отдаёт речь кусками. Каждый кусок переводим ОДИН раз и дописываем,
    // поэтому даже длинный текст не переводится заново целиком на каждое слово.

    /** Законченные куски оригинала в текущей сессии. */
    val sessionOriginals = mutableStateListOf<String>()

    /** Перевод каждого куска (null — ещё переводится). Индексы совпадают с sessionOriginals. */
    val sessionTranslations = mutableStateListOf<String?>()

    /** Номер сессии — чтобы запоздавший перевод из старой сессии не попал в новую. */
    private var sessionNumber = 0

    private val modelManager = RemoteModelManager.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val translators = mutableMapOf<Pair<SpeechLanguage, SpeechLanguage>, Translator>()
    private val fileLock = Mutex() // чтобы две записи в файл не шли одновременно
    private var nextId = System.currentTimeMillis()

    init {
        refreshDownloaded()
        // Загружаем сохранённую историю из файла (в фоновом потоке).
        scope.launch {
            val saved = withContext(Dispatchers.IO) { fileLock.withLock { store.load() } }
            phrases.addAll(saved.sortedByDescending { it.createdAt })
        }
    }

    /** Скачаны ли модели обоих языков — значит можно переводить. */
    fun isReady(from: SpeechLanguage, to: SpeechLanguage) = from in downloaded && to in downloaded

    /** Спросить ML Kit, какие модели уже на телефоне. */
    fun refreshDownloaded() {
        scope.launch {
            try {
                val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
                downloaded = SpeechLanguage.entries
                    .filter { lang -> models.any { it.language == lang.mlKitCode } }
                    .toSet()
            } catch (e: Exception) {
                message = "Не удалось проверить модели перевода: ${e.localizedMessage}"
            }
        }
    }

    /** Скачать модель языка. Работает и по Wi-Fi, и по мобильному интернету. */
    fun download(lang: SpeechLanguage) {
        if (lang in downloaded || lang in downloading) return
        downloading = downloading + lang
        message = "Скачиваю модель «${lang.title}» (~30 МБ)…"
        scope.launch {
            try {
                val model = TranslateRemoteModel.Builder(lang.mlKitCode).build()
                // Пустые условия = можно качать по любой сети (не только Wi-Fi).
                val conditions = DownloadConditions.Builder().build()
                modelManager.download(model, conditions).await()
                message = "Модель «${lang.title}» скачана. Перевод работает офлайн."
            } catch (e: Exception) {
                message = "Не удалось скачать модель «${lang.title}». " +
                    "Проверьте интернет и попробуйте ещё раз. (${e.localizedMessage})"
            } finally {
                downloading = downloading - lang
                refreshDownloaded()
            }
        }
    }

    /** Скачать модели перевода для всех языков приложения. */
    fun downloadAll() {
        val missing = SpeechLanguage.entries.filter { it !in downloaded }
        if (missing.isEmpty()) message = "Все модели перевода уже скачаны ✓"
        missing.forEach { download(it) }
    }

    /** Удалить модель языка, чтобы освободить место. Английскую удалить нельзя — она встроена. */
    fun delete(lang: SpeechLanguage) {
        if (lang == SpeechLanguage.EN) return
        scope.launch {
            try {
                // Сначала закрываем переводчики, которые используют этот язык.
                translators.keys.filter { it.first == lang || it.second == lang }.forEach { key ->
                    translators.remove(key)?.close()
                }
                val model = TranslateRemoteModel.Builder(lang.mlKitCode).build()
                modelManager.deleteDownloadedModel(model).await()
                message = "Модель «${lang.title}» удалена."
            } catch (e: Exception) {
                message = "Не удалось удалить модель «${lang.title}»: ${e.localizedMessage}"
            } finally {
                refreshDownloaded()
            }
        }
    }

    /** Перевести текст. Вызывать из корутины. Бросает исключение, если что-то пошло не так. */
    suspend fun translate(text: String, from: SpeechLanguage, to: SpeechLanguage): String {
        if (from == to) return text
        val translator = translators.getOrPut(from to to) {
            Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(from.mlKitCode)
                    .setTargetLanguage(to.mlKitCode)
                    .build()
            )
        }
        return translator.translate(text).await()
    }

    /** Добавить законченный кусок речи в текущую сессию и перевести только его. */
    fun addSegment(text: String, from: SpeechLanguage, to: SpeechLanguage) {
        val index = sessionOriginals.size
        val session = sessionNumber
        sessionOriginals.add(text)
        sessionTranslations.add(null)
        scope.launch {
            val result = if (!isReady(from, to)) "" else try {
                translate(text, from, to)
            } catch (e: Exception) {
                ""
            }
            if (session == sessionNumber && index < sessionTranslations.size) {
                sessionTranslations[index] = result
            }
        }
    }

    /**
     * Сессия закончилась ("Стоп"): весь текст сохраняем ОДНОЙ записью в историю
     * и переводим его целиком ещё раз — с полным контекстом перевод получается точнее.
     */
    fun finishSession(from: SpeechLanguage, to: SpeechLanguage) {
        val fullText = sessionOriginals.joinToString(" ").trim()
        sessionNumber++
        sessionOriginals.clear()
        sessionTranslations.clear()
        if (fullText.isNotEmpty()) addPhrase(fullText, from, to)
    }

    /** Добавить запись в историю, перевести её и сохранить. */
    fun addPhrase(text: String, from: SpeechLanguage, to: SpeechLanguage) {
        val phrase = Phrase(id = nextId++, original = text, from = from, to = to)
        phrases.add(0, phrase)
        scope.launch {
            val result = if (!isReady(from, to)) {
                phrase.copy(error = "Не переведено: скачайте модели «${from.title}» и «${to.title}».")
            } else try {
                phrase.copy(translation = translate(text, from, to))
            } catch (e: Exception) {
                phrase.copy(error = "Ошибка перевода: ${e.localizedMessage}")
            }
            val index = phrases.indexOfFirst { it.id == phrase.id }
            if (index >= 0) phrases[index] = result
            persist()
        }
    }

    // ----- Удаление истории -----

    /** Удалить одну запись. */
    fun deletePhrase(id: Long) {
        phrases.removeAll { it.id == id }
        persist(force = true)
    }

    /** Удалить всю историю. */
    fun clearHistory() {
        phrases.clear()
        persist(force = true)
    }

    /** Удалить записи старше указанного числа дней. Возвращает, сколько удалено. */
    fun deleteOlderThan(days: Int): Int {
        val border = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        val before = phrases.size
        phrases.removeAll { it.createdAt < border }
        persist(force = true)
        return before - phrases.size
    }

    /**
     * Записать историю в файл (в фоне).
     * force = true — записать даже если сохранение выключено (чтобы удаление тоже применилось к файлу).
     */
    fun persist(force: Boolean = false) {
        if (!force && !saveEnabled()) return
        // Сохраняем только готовые записи (не те, что ещё переводятся).
        val snapshot = phrases.filter { it.translation != null || it.error != null }
        scope.launch(Dispatchers.IO) {
            fileLock.withLock {
                try { store.save(snapshot) } catch (e: Exception) { /* не удалось записать — не страшно */ }
            }
        }
    }

    /** Закрыть переводчики (освободить память), когда экран закрывается. */
    fun close() {
        translators.values.forEach { it.close() }
        translators.clear()
        scope.cancel()
    }
}
