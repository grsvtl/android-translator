package com.petproject.voicetranslator

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Экран настроек: звук, история, модели.
 * Кнопка "Назад" на телефоне (или жест) возвращает на главный экран.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    speech: SpeechRecognitionManager,
    translation: TranslationManager,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack) // системная кнопка "Назад"
    val context = LocalContext.current
    var confirmClearAll by remember { mutableStateOf(false) }

    if (confirmClearAll) {
        ConfirmDialog(
            title = "Удалить всю историю?",
            text = "Будут удалены все записи (${translation.phrases.size}). Вернуть их будет нельзя.",
            confirmText = "Удалить всё",
            onConfirm = { translation.clearHistory(); confirmClearAll = false },
            onDismiss = { confirmClearAll = false }
        )
    }

    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("← Назад") }
                Text("Настройки", style = MaterialTheme.typography.headlineSmall)
            }

            // ---------- Звук ----------
            SectionTitle("Звук")
            SwitchRow(
                title = "Без звука начала и конца записи",
                hint = "Во время записи на телефоне приглушаются звуки (в т.ч. музыка), после «Стоп» — возвращаются.",
                checked = settings.muteBeeps,
                onChange = { settings.updateMuteBeeps(it) }
            )
            HorizontalDivider()

            // ---------- История ----------
            SectionTitle("История")
            SwitchRow(
                title = "Сохранять историю на телефоне",
                hint = "Записи хранятся во внутренней памяти приложения и не пропадают, " +
                    "пока вы сами их не удалите. Если выключить — новые записи живут только до закрытия приложения.",
                checked = settings.saveHistory,
                onChange = {
                    settings.updateSaveHistory(it)
                    if (it) translation.persist(force = true) // сразу сохранить то, что есть
                }
            )
            Text("Записей сейчас: ${translation.phrases.size}")
            Text("Удалить старые записи:")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 30, 90).forEach { days ->
                    OutlinedButton(onClick = {
                        val removed = translation.deleteOlderThan(days)
                        Toast.makeText(context, "Удалено записей: $removed", Toast.LENGTH_SHORT).show()
                    }) { Text("старше $days дн.") }
                }
            }
            OutlinedButton(
                onClick = { confirmClearAll = true },
                enabled = translation.phrases.isNotEmpty()
            ) { Text("🗑 Удалить всю историю") }
            HorizontalDivider()

            // ---------- Модели ----------
            SectionTitle("Модели (для работы без интернета)")
            Button(
                enabled = !speech.isListening,
                onClick = {
                    translation.downloadAll()
                    speech.downloadAllSpeechPacks()
                }
            ) { Text("⬇️ Скачать все модели") }
            Text("Скачает модели перевода (~30 МБ каждая) и запросит у системы офлайн-пакеты " +
                "распознавания речи для всех языков. Нужен интернет (Wi-Fi или мобильный).",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray)

            ModelsCard(translation)
            translation.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            if (speech.speechPackStatus.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Пакеты распознавания речи", fontWeight = FontWeight.Bold)
                        SpeechLanguage.entries.forEach { lang ->
                            Text("${lang.title}: ${speech.speechPackStatus[lang] ?: "—"}")
                        }
                        Text("Пакеты речи качает система Google, иногда с задержкой (ждёт Wi-Fi/зарядку).",
                            style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

/** Строка с переключателем-ползунком. */
@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Список моделей перевода: статус и кнопки Скачать / Удалить. */
@Composable
fun ModelsCard(translation: TranslationManager) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Модели перевода (каждая ~30 МБ)", fontWeight = FontWeight.Bold)
            SpeechLanguage.entries.forEach { lang ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    val status = when {
                        lang == SpeechLanguage.EN -> "встроена"
                        lang in translation.downloading -> "скачивается…"
                        lang in translation.downloaded -> "скачана ✓"
                        else -> "не скачана"
                    }
                    Text("${lang.title}: $status")
                    when {
                        lang == SpeechLanguage.EN || lang in translation.downloading -> {}
                        lang in translation.downloaded ->
                            OutlinedButton(onClick = { translation.delete(lang) }) { Text("Удалить") }
                        else ->
                            Button(onClick = { translation.download(lang) }) { Text("Скачать") }
                    }
                }
            }
        }
    }
}
