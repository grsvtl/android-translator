package com.petproject.voicetranslator

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Обёртка над встроенным распознавателем речи Android.
 *
 * Что делает:
 *  - слушает микрофон ОФЛАЙН (createOnDeviceSpeechRecognizer — работает без интернета);
 *  - пока человек говорит, отдаёт "промежуточный" текст (partialText) — он меняется на лету;
 *  - когда фраза закончена, добавляет её в итоговый текст (finalText);
 *  - сразу снова начинает слушать — так получается непрерывный режим;
 *  - проверяет, скачан ли на телефон языковой пакет, и предлагает скачать его.
 *
 * Поля с "by mutableStateOf" — это состояние для Compose: когда они меняются,
 * экран перерисовывается сам.
 *
 * Все методы нужно вызывать из главного (UI) потока — так требует SpeechRecognizer.
 */
class SpeechRecognitionManager(
    private val context: Context,
    /** Настройка "без звука": если true — глушим сигналы начала/конца записи. */
    private val muteBeeps: () -> Boolean = { false },
) {

    /** true — сейчас идёт прослушивание (кнопка показывает "Стоп"). */
    var isListening by mutableStateOf(false)
        private set

    /** Текст фразы, которую человек говорит прямо сейчас (ещё может измениться). */
    var partialText by mutableStateOf("")
        private set

    /** Все законченные фразы, склеенные вместе. */
    var finalText by mutableStateOf("")
        private set

    /** Сообщение для пользователя: "Говорите…", ошибки и т.п. */
    var statusMessage by mutableStateOf<String?>(null)
        private set

    /** Если не null — для этого языка нужно скачать офлайн-пакет (показываем кнопку). */
    var downloadOfferFor by mutableStateOf<SpeechLanguage?>(null)
        private set

    /** Сюда отдаём каждый законченный кусок речи (экран добавит его в текущий блок и переведёт). */
    var onFinalPhrase: ((String) -> Unit)? = null

    /**
     * Вызывается один раз, когда сессия прослушивания полностью закончилась
     * (нажали "Стоп" и распознаватель отдал последний кусок, или случилась ошибка).
     * Экран в этот момент сохраняет весь текст одной записью в историю.
     */
    var onSessionEnd: (() -> Unit)? = null

    /** true — идёт "сессия": от нажатия "Слушать" до окончательной остановки. */
    private var sessionOpen = false

    /** Статус офлайн-пакетов распознавания речи по языкам (для экрана настроек). */
    var speechPackStatus by mutableStateOf<Map<SpeechLanguage, String>>(emptyMap())
        private set

    private val audioManager = context.getSystemService(AudioManager::class.java)

    /** Какие потоки звука мы приглушили — чтобы потом вернуть именно их. */
    private val mutedStreams = mutableListOf<Int>()

    /** Страховка: если после "Стоп" распознаватель молчит, закрываем сессию сами через 2 сек. */
    private val endSessionTimeout = Runnable { endSession() }

    private var recognizer: SpeechRecognizer? = null
    private var currentLanguage: SpeechLanguage = SpeechLanguage.RU

    /** Хотим ли мы слушать дальше (false после нажатия "Стоп"). */
    private var keepListening = false

    /** Сколько ошибок подряд — чтобы не перезапускаться бесконечно, если что-то сломалось. */
    private var errorsInRow = 0

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Есть ли на телефоне офлайн-распознавание вообще. */
    fun isOnDeviceAvailable(): Boolean = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /**
     * Начать слушать на выбранном языке.
     * Сначала спрашиваем систему, скачан ли языковой пакет, и только потом включаем микрофон.
     */
    fun start(language: SpeechLanguage) {
        if (!isOnDeviceAvailable()) {
            statusMessage = "На этом телефоне нет офлайн-распознавания речи. " +
                "Установите или обновите приложение «Google» и «Распознавание речи» в Play Маркете."
            return
        }
        currentLanguage = language
        downloadOfferFor = null
        errorsInRow = 0
        statusMessage = "Проверяю языковой пакет…"

        val r = obtainRecognizer()
        r.checkRecognitionSupport(buildIntent(language), context.mainExecutor,
            object : RecognitionSupportCallback {
                override fun onSupportResult(support: RecognitionSupport) {
                    when {
                        // Пакет уже на телефоне — можно слушать.
                        support.installedOnDeviceLanguages.containsLanguage(language) ->
                            beginListening()

                        // Пакет сейчас скачивается.
                        support.pendingOnDeviceLanguages.containsLanguage(language) ->
                            statusMessage = "Языковой пакет «${language.title}» ещё скачивается. " +
                                "Подождите немного и нажмите «Слушать» снова."

                        // Язык поддерживается, но пакет не скачан — предлагаем скачать.
                        support.supportedOnDeviceLanguages.containsLanguage(language) -> {
                            downloadOfferFor = language
                            statusMessage = "Для офлайн-распознавания нужен языковой пакет " +
                                "«${language.title}». Скачайте его один раз (нужен интернет)."
                        }

                        else -> statusMessage = "Офлайн-распознавание языка «${language.title}» " +
                            "на этом телефоне не поддерживается."
                    }
                }

                override fun onError(error: Int) {
                    // Система не смогла ответить — просто пробуем слушать.
                    // Если пакета нет, распознаватель сам вернёт ошибку, и мы предложим скачать.
                    beginListening()
                }
            })
    }

    /** Остановить прослушивание. Последняя фраза всё равно допишется в итоговый текст. */
    fun stop() {
        keepListening = false
        isListening = false
        mainHandler.removeCallbacksAndMessages(null)
        recognizer?.stopListening() // распознаватель ещё пришлёт последний кусок в onResults
        mainHandler.postDelayed(endSessionTimeout, 2000)
        statusMessage = "Остановлено"
    }

    /** Попросить систему скачать офлайн-пакет для языка (откроется системное окно загрузки). */
    fun downloadLanguagePack(language: SpeechLanguage) {
        obtainRecognizer().triggerModelDownload(buildIntent(language))
        downloadOfferFor = null
        statusMessage = "Загрузка пакета «${language.title}» запущена. " +
            "Когда она закончится, нажмите «Слушать»."
    }

    /** Стереть весь распознанный текст. */
    fun clearText() {
        finalText = ""
        partialText = ""
    }

    /** Освободить микрофон и распознаватель (вызываем, когда экран закрывается). */
    fun destroy() {
        keepListening = false
        endSession()
        unmuteSounds()
        mainHandler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
    }

    /**
     * Проверить офлайн-пакеты речи для всех языков и запустить загрузку недостающих.
     * Проверяем по очереди (по одному языку), чтобы не перегружать системный сервис.
     */
    fun downloadAllSpeechPacks() {
        if (!isOnDeviceAvailable()) {
            speechPackStatus = SpeechLanguage.entries.associateWith { "офлайн-распознавание недоступно" }
            return
        }
        speechPackStatus = SpeechLanguage.entries.associateWith { "проверяю…" }
        checkPackAt(0)
    }

    private fun checkPackAt(index: Int) {
        val lang = SpeechLanguage.entries.getOrNull(index) ?: return
        fun setStatus(text: String) { speechPackStatus = speechPackStatus + (lang to text) }
        fun next() = mainHandler.post { checkPackAt(index + 1) }
        obtainRecognizer().checkRecognitionSupport(buildIntent(lang), context.mainExecutor,
            object : RecognitionSupportCallback {
                override fun onSupportResult(support: RecognitionSupport) {
                    when {
                        support.installedOnDeviceLanguages.containsLanguage(lang) -> setStatus("скачан ✓")
                        support.pendingOnDeviceLanguages.containsLanguage(lang) -> setStatus("скачивается системой…")
                        support.supportedOnDeviceLanguages.containsLanguage(lang) -> {
                            obtainRecognizer().triggerModelDownload(buildIntent(lang))
                            setStatus("загрузка запрошена")
                        }
                        else -> setStatus("не поддерживается офлайн")
                    }
                    next()
                }

                override fun onError(error: Int) {
                    setStatus("не удалось проверить (код $error)")
                    next()
                }
            })
    }

    // ---------- внутренняя кухня ----------

    /**
     * Приглушить звуки, которыми распознаватель пищит в начале/конце записи.
     * Разные телефоны используют разные "потоки" звука, поэтому глушим несколько.
     * Глушим только те, что сейчас не приглушены, и потом возвращаем именно их.
     */
    private fun muteSounds() {
        val streams = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM,
            AudioManager.STREAM_NOTIFICATION)
        for (stream in streams) {
            try {
                if (!audioManager.isStreamMute(stream)) {
                    audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                    mutedStreams.add(stream)
                }
            } catch (e: SecurityException) {
                // Некоторые телефоны не дают менять этот поток (режим "Не беспокоить") — пропускаем.
            }
        }
    }

    /** Вернуть звук, который мы приглушили. */
    private fun unmuteSounds() {
        for (stream in mutedStreams) {
            try {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            } catch (e: SecurityException) { }
        }
        mutedStreams.clear()
    }

    private fun beginListening() {
        if (!sessionOpen && muteBeeps()) muteSounds()
        sessionOpen = true
        keepListening = true
        isListening = true
        statusMessage = "Слушаю…"
        obtainRecognizer().startListening(buildIntent(currentLanguage))
    }

    /** Перезапуск через короткую паузу — распознавателю нужно мгновение, чтобы "отпустить" микрофон. */
    private fun restartSoon(delayMs: Long = 150) {
        mainHandler.postDelayed({
            if (keepListening) obtainRecognizer().startListening(buildIntent(currentLanguage))
        }, delayMs)
    }

    /** Берём существующий распознаватель или создаём новый офлайн-распознаватель. */
    private fun obtainRecognizer(): SpeechRecognizer =
        recognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }

    /** Пересоздать распознаватель (помогает, если он "завис" с ошибкой BUSY). */
    private fun recreateRecognizer() {
        recognizer?.destroy()
        recognizer = null
    }

    /** "Задание" для распознавателя: какой язык, свободная речь, присылать промежуточный текст. */
    private fun buildIntent(language: SpeechLanguage) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

    /** Ищем язык в списке, сравнивая "ru-RU" и "ru_RU", а также просто "ru". */
    private fun List<String>.containsLanguage(language: SpeechLanguage): Boolean {
        val wanted = language.tag.replace('_', '-')
        val wantedBase = wanted.substringBefore('-')
        return any { tag ->
            val t = tag.replace('_', '-')
            t.equals(wanted, ignoreCase = true) || t.equals(wantedBase, ignoreCase = true)
        }
    }

    /** Сюда распознаватель присылает события: "готов", "кусочек текста", "фраза готова", "ошибка". */
    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (keepListening) statusMessage = "Говорите…"
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.firstResult()
            if (!text.isNullOrBlank()) partialText = text
        }

        override fun onResults(results: Bundle?) {
            errorsInRow = 0
            val text = results?.firstResult()
            if (!text.isNullOrBlank() && sessionOpen) {
                finalText = if (finalText.isEmpty()) text else "$finalText $text"
                onFinalPhrase?.invoke(text)
            }
            partialText = ""
            if (keepListening) restartSoon() // непрерывный режим: слушаем следующий кусок
            else endSession()                // это был последний кусок после "Стоп"
        }

        override fun onError(error: Int) {
            partialText = ""
            if (!keepListening) {            // ошибка уже после "Стоп" — просто закрываем сессию
                endSession()
                return
            }
            when (error) {
                // Тишина или ничего не разобрали — это нормально, просто слушаем дальше.
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> if (keepListening) restartSoon()

                // Нет языкового пакета на телефоне.
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> {
                    stopWithMessage("Нет офлайн-пакета для языка «${currentLanguage.title}».")
                    downloadOfferFor = currentLanguage
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    stopWithMessage("Нет доступа к микрофону. Разрешите его в настройках приложения.")

                // Распознаватель занят/завис — пересоздаём и пробуем снова.
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> retryOrGiveUp(error, recreate = true)

                // ERROR_CLIENT обычно приходит после нашей же остановки — тогда игнорируем.
                SpeechRecognizer.ERROR_CLIENT -> if (keepListening) retryOrGiveUp(error, recreate = true)

                else -> retryOrGiveUp(error, recreate = false)
            }
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun retryOrGiveUp(error: Int, recreate: Boolean) {
        if (!keepListening) return
        errorsInRow++
        if (errorsInRow > 5) {
            stopWithMessage("Распознавание остановилось из-за ошибки (код $error). Нажмите «Слушать» ещё раз.")
            return
        }
        if (recreate) recreateRecognizer()
        restartSoon(delayMs = 500)
    }

    private fun stopWithMessage(message: String) {
        keepListening = false
        isListening = false
        mainHandler.removeCallbacksAndMessages(null)
        statusMessage = message
        endSession()
    }

    /** Закрыть сессию ровно один раз и сообщить об этом экрану. */
    private fun endSession() {
        mainHandler.removeCallbacks(endSessionTimeout)
        if (!sessionOpen) return
        sessionOpen = false
        partialText = ""
        // Звук возвращаем чуть позже — чтобы "бип" окончания тоже не прозвучал.
        mainHandler.postDelayed({ if (!sessionOpen) unmuteSounds() }, 600)
        onSessionEnd?.invoke()
    }

    private fun Bundle.firstResult(): String? =
        getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
}
