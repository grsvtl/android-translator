package com.petproject.voicetranslator

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/**
 * MainActivity — главный экран приложения.
 * Activity — это "окно" Android-приложения. Когда вы нажимаете на иконку,
 * система создаёт эту Activity и вызывает onCreate().
 */
class MainActivity : ComponentActivity() {

    // "by lazy" — объект создаётся при первом обращении.
    private val settings by lazy { AppSettings(this) }
    private val speech by lazy { SpeechRecognitionManager(this, muteBeeps = { settings.muteBeeps }) }
    private val translation by lazy {
        TranslationManager(HistoryStore(this), saveEnabled = { settings.saveHistory })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge() // рисуем на весь экран (под статус-баром)

        setContent {
            MaterialTheme {
                // Простая "навигация": либо главный экран, либо настройки.
                var showSettings by rememberSaveable { mutableStateOf(false) }
                if (showSettings) {
                    SettingsScreen(settings, speech, translation, onBack = { showSettings = false })
                } else {
                    TranslatorScreen(speech, translation, onOpenSettings = { showSettings = true })
                }
            }
        }
    }

    // Приложение ушло в фон — выключаем микрофон (в фоне Android его всё равно не даст).
    override fun onStop() {
        super.onStop()
        if (speech.isListening) speech.stop()
    }

    // Экран закрыт — освобождаем распознаватель и переводчик.
    override fun onDestroy() {
        super.onDestroy()
        speech.destroy()
        translation.close()
    }
}

/**
 * Главный экран: языки, кнопка "Слушать/Стоп", живой текст с переводом и история фраз.
 */
@Composable
fun TranslatorScreen(
    speech: SpeechRecognitionManager,
    translation: TranslationManager,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current

    // Языки. rememberSaveable — запомнятся даже при повороте экрана.
    var from by rememberSaveable { mutableStateOf(SpeechLanguage.RU) }
    var to by rememberSaveable { mutableStateOf(SpeechLanguage.EN) }
    var phraseToDelete by remember { mutableStateOf<Phrase?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }

    // Каждый законченный кусок речи — в текущий блок (и сразу на перевод).
    speech.onFinalPhrase = { text -> translation.addSegment(text, from, to) }
    // Нажали "Стоп" — весь блок уходит в историю одной записью.
    speech.onSessionEnd = { translation.finishSession(from, to) }

    // Запрос разрешения на микрофон. Android покажет окно "Разрешить запись звука?".
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionDenied = !granted
        if (granted) speech.start(from)
    }

    // Пока слушаем — не даём экрану погаснуть.
    val view = LocalView.current
    LaunchedEffect(speech.isListening) { view.keepScreenOn = speech.isListening }

    // Живой перевод того, что говорится сейчас. Ждём 400 мс тишины в изменениях текста,
    // чтобы не переводить каждую букву (если текст меняется — старый запрос отменяется сам).
    var livePartialTranslation by remember { mutableStateOf("") }
    LaunchedEffect(speech.partialText, from, to) {
        val text = speech.partialText
        if (text.isBlank() || !translation.isReady(from, to)) {
            livePartialTranslation = ""
            return@LaunchedEffect
        }
        delay(400)
        livePartialTranslation = try { translation.translate(text, from, to) } catch (e: Exception) { "" }
    }

    // Окно подтверждения удаления записи.
    phraseToDelete?.let { phrase ->
        ConfirmDialog(
            title = "Удалить запись?",
            text = phrase.original.take(120),
            confirmText = "Удалить",
            onConfirm = { translation.deletePhrase(phrase.id); phraseToDelete = null },
            onDismiss = { phraseToDelete = null }
        )
    }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // --- заголовок и кнопка "Модели" ---
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Переводчик", style = MaterialTheme.typography.headlineMedium)
                TextButton(onClick = onOpenSettings) { Text("⚙️ Настройки") }
            }

            // --- выбор языков ---
            LanguageRow("Я говорю на:", selected = from, enabled = !speech.isListening) { lang ->
                from = lang
                // Языки должны отличаться: если совпали — меняем язык перевода.
                if (to == lang) to = if (lang == SpeechLanguage.RU) SpeechLanguage.EN else SpeechLanguage.RU
            }
            LanguageRow("Перевести на:", selected = to, enabled = true, disabledLanguage = from) { lang ->
                to = lang
            }

            // --- большая кнопка Слушать / Стоп ---
            Button(
                onClick = {
                    if (speech.isListening) {
                        speech.stop()
                    } else {
                        val hasMic = ContextCompat.checkSelfPermission(
                            context, Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasMic) speech.start(from)
                        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                colors = if (speech.isListening)
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                else ButtonDefaults.buttonColors(),
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Text(if (speech.isListening) "⏹  Стоп" else "🎤  Слушать")
            }

            // --- статус распознавания ---
            val status = if (permissionDenied)
                "Без доступа к микрофону распознавание не работает. " +
                    "Разрешите его: Настройки → Приложения → Переводчик → Разрешения."
            else speech.statusMessage
            status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

            // --- нет офлайн-пакета распознавания речи ---
            speech.downloadOfferFor?.let { lang ->
                InfoCard("Офлайн-пакет распознавания речи «${lang.title}» не скачан. " +
                    "Это нужно сделать один раз, потом распознавание работает без интернета.") {
                    Button(onClick = { speech.downloadLanguagePack(lang) }) { Text("Скачать пакет речи") }
                }
            }

            // --- нет моделей перевода для выбранной пары ---
            if (!translation.isReady(from, to)) {
                val missing = listOf(from, to).filter { it !in translation.downloaded }
                val busy = missing.any { it in translation.downloading }
                InfoCard("Для перевода нужны модели: ${missing.joinToString { "«${it.title}»" }} " +
                    "(~30 МБ каждая, один раз, можно по мобильному интернету).") {
                    Button(enabled = !busy, onClick = { missing.forEach { translation.download(it) } }) {
                        Text(if (busy) "Скачивается…" else "Скачать модели")
                    }
                }
            }

            if (translation.downloading.isNotEmpty()) {
                translation.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }

            // --- текущий блок: всё, что сказано с нажатия "Слушать" ---
            if (speech.isListening || translation.sessionOriginals.isNotEmpty() ||
                speech.partialText.isNotEmpty()) {
                LiveSessionCard(speech, translation, livePartialTranslation)
            }

            // --- история (новые сверху) ---
            Text("История (${translation.phrases.size}):", style = MaterialTheme.typography.titleSmall)
            if (translation.phrases.isEmpty()) {
                Text("Нажмите «Слушать» и говорите. После «Стоп» весь текст с переводом появится здесь.",
                    color = Color.Gray)
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(translation.phrases, key = { it.id }) { phrase ->
                    PhraseCard(phrase, onCopy = { copyPhrase(context, phrase) },
                        onDelete = { phraseToDelete = phrase })
                }
            }
        }
    }
}

/**
 * Живой блок: оригинал и перевод всего, что сказано в текущей сессии.
 * Чёрным — законченные куски, серым — то, что говорится прямо сейчас.
 * Блок сам прокручивается вниз, когда появляется новый текст.
 */
@Composable
fun LiveSessionCard(
    speech: SpeechRecognitionManager,
    translation: TranslationManager,
    livePartialTranslation: String,
) {
    val original = buildAnnotatedString {
        append(translation.sessionOriginals.joinToString(" "))
        if (speech.partialText.isNotEmpty()) {
            if (length > 0) append(" ")
            withStyle(SpanStyle(color = Color.Gray)) { append(speech.partialText) }
        }
    }
    val translated = buildAnnotatedString {
        append(translation.sessionTranslations.joinToString(" ") { it ?: "…" })
        if (livePartialTranslation.isNotEmpty()) {
            if (length > 0) append(" ")
            withStyle(SpanStyle(color = Color.Gray)) { append(livePartialTranslation) }
        }
    }

    val scroll = rememberScrollState()
    // Новый текст → прокручиваем в самый низ.
    LaunchedEffect(original.length, translated.length) { scroll.animateScrollTo(scroll.maxValue) }

    Card(
        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            Modifier.verticalScroll(scroll).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Сейчас (сохранится в историю после «Стоп»)",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            Text(if (original.isEmpty()) AnnotatedString("…") else original,
                style = MaterialTheme.typography.bodyMedium)
            if (translated.isNotEmpty()) {
                Text(translated, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Строка выбора языка: подпись и кнопки-"чипы" с языками. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageRow(
    label: String,
    selected: SpeechLanguage,
    enabled: Boolean,
    disabledLanguage: SpeechLanguage? = null,
    onSelect: (SpeechLanguage) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SpeechLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = lang == selected,
                    onClick = { onSelect(lang) },
                    enabled = enabled && lang != disabledLanguage,
                    label = { Text(lang.title) }
                )
            }
        }
    }
}

/** Карточка-подсказка с текстом и кнопкой. */
@Composable
fun InfoCard(text: String, action: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text)
            action()
        }
    }
}

/** Карточка записи истории: дата, оригинал, перевод и кнопки "Копировать" / "Удалить". */
@Composable
fun PhraseCard(phrase: Phrase, onCopy: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${formatDate(phrase.createdAt)} · ${phrase.from.title} → ${phrase.to.title}",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            Text(phrase.original, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 8.dp))
            when {
                phrase.error != null -> Text(phrase.error, color = MaterialTheme.colorScheme.error)
                phrase.translation == null -> Text("перевожу…", color = Color.Gray)
                else -> Text(phrase.translation, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCopy) { Text("📋 Копировать") }
                TextButton(onClick = onDelete) { Text("🗑 Удалить") }
            }
        }
    }
}

/** Дата и время записи, например "10.12.2026 14:30". */
fun formatDate(millis: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(millis))

/** Скопировать оригинал и перевод в буфер обмена. */
fun copyPhrase(context: Context, phrase: Phrase) {
    val text = buildString {
        append(phrase.original)
        phrase.translation?.let { append("\n\n").append(it) }
    }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("Перевод", text))
    Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
}

/** Универсальное окно "Вы уверены?". */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}
