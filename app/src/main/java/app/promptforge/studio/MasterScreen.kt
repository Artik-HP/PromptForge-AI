package app.promptforge.studio

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MasterScreen(ui: UiState, model: StudioViewModel) {
    val language = LocalLanguage.current
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    val spec = ui.master
    val built = remember(spec, language) { runCatching { buildMasterPrompt(spec, language) } }
    val text = built.getOrNull().takeUnless { spec.blank }
    var clear by remember { mutableStateOf(false) }
    Page {
        Heading(Screen.MASTER.title.local(), l(
            "Многоразовая инструкция для повторяющихся задач. Собирается на устройстве без AI и без расходов.",
            "A reusable instruction for recurring tasks. Built on the device, no AI and no cost.",
            "Багаторазова інструкція для повторюваних завдань. Збирається на пристрої без AI і без витрат."))
        Panel {
            Section(l("Поля мастер-промпта", "Master prompt fields", "Поля майстер-промпту"), l(
                "Заполните только нужные поля: пустые разделы не попадут в текст. Переменные станут {{полями}}, которые можно заполнить в редакторе или шаблоне. «Улучшить с AI» отправит текст в студию в режиме «Мастер-промпт».",
                "Fill only what you need: empty sections are left out. Variables become {{fields}} you can fill in the editor or a template. “Improve with AI” sends the text to the studio in Master prompt mode.",
                "Заповніть лише потрібні поля: порожні розділи не потраплять у текст. Змінні стануть {{полями}}, які можна заповнити в редакторі чи шаблоні. «Поліпшити з AI» надішле текст у студію в режимі «Майстер-промпт»."))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { model.master(masterExample(language)) }, enabled = spec.blank) {
                    Text(l("Заполнить примером", "Fill with an example", "Заповнити прикладом"))
                }
                if (!spec.blank) TextButton(onClick = { clear = true }) { Text(l("Очистить поля", "Clear fields", "Очистити поля")) }
            }
            val values = spec.toList()
            masterFields.forEachIndexed { index, (title, hint) ->
                val multiline = index in setOf(2, 3, 4, 7)
                Field(values[index], { model.master(spec.edited(index, it)) }, title.local(),
                    lines = if (multiline) 3 else 1, maxLines = if (multiline) 8 else 3, limit = 4000)
                Text(hint.local(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Panel {
            Section(l("Результат", "Result", "Результат"))
            val error = built.exceptionOrNull()
            when {
                error != null -> Text((errorLabels[error.message] ?: errorLabels.getValue("operation_error")).local(),
                    color = MaterialTheme.colorScheme.error)
                text == null -> Text(l("Заполните хотя бы одно поле.", "Fill at least one field.", "Заповніть хоча б одне поле."))
                else -> {
                    Text("${text.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(text)} ${l("ток.", "tokens", "ток.")}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer {
                        Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { text?.let(model::openMaster) }, enabled = text != null && !ui.busy) {
                    Text(l("Открыть в редакторе", "Open in editor", "Відкрити в редакторі"))
                }
                OutlinedButton(onClick = { text?.let(model::refineMaster) }, enabled = text != null && !ui.busy) {
                    Text(l("Улучшить с AI", "Improve with AI", "Поліпшити з AI"))
                }
                OutlinedButton(onClick = { text?.let(model::masterTemplate) }, enabled = text != null) {
                    Text(l("Сохранить как шаблон", "Save as template", "Зберегти як шаблон"))
                }
                OutlinedButton(onClick = {
                    clipboard?.setPrimaryClip(ClipData.newPlainText("PromptForge", text))
                    model.status("copied")
                }, enabled = text != null) { Text(l("Копировать", "Copy", "Копіювати")) }
            }
        }
    }
    if (clear) Confirm(l("Очистить поля?", "Clear fields?", "Очистити поля?"),
        l("Все поля мастер-промпта будут очищены.", "All master prompt fields will be cleared.", "Усі поля майстер-промпту буде очищено."),
        l("Очистить", "Clear", "Очистити"), { clear = false }) { model.master(MasterSpec()); clear = false }
}
