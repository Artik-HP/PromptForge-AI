package app.promptforge.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.promptforge.studio.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MasterPane(ui: DesktopState, model: DesktopModel) {
    val language = LocalLanguage.current
    val spec = ui.master
    val built = remember(spec, language) { runCatching { buildMasterPrompt(spec, language) } }
    val text = built.getOrNull().takeUnless { spec.blank }
    var clear by remember { mutableStateOf(false) }
    Page {
        Heading(Screen.MASTER.title.local(), l(
            "Многоразовая инструкция для повторяющихся задач. Собирается на компьютере без AI и без расходов.",
            "A reusable instruction for recurring tasks. Built on this computer, no AI and no cost.",
            "Багаторазова інструкція для повторюваних завдань. Збирається на комп’ютері без AI і без витрат."))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Panel {
                    Section(l("Поля мастер-промпта", "Master prompt fields", "Поля майстер-промпту"))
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
            }
            Column(Modifier.weight(1f)) {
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
                            SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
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
                        OutlinedButton(onClick = { text?.let { copyText(it); model.status("copied") } }, enabled = text != null) {
                            Text(l("Копировать", "Copy", "Копіювати"))
                        }
                    }
                }
            }
        }
    }
    if (clear) Confirm(l("Очистить поля?", "Clear fields?", "Очистити поля?"),
        l("Все поля мастер-промпта будут очищены.", "All master prompt fields will be cleared.", "Усі поля майстер-промпту буде очищено."),
        l("Очистить", "Clear", "Очистити"), { clear = false }) { model.master(MasterSpec()); clear = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantPane(ui: DesktopState, model: DesktopModel) {
    val provider = ui.archive.settings.provider
    val language = LocalLanguage.current
    Page {
        Heading(Screen.ASSISTANT.title.local(), l(
            "Модель OpenRouter или вашего API отвечает на вопросы о промптах и предлагает готовые тексты.",
            "An OpenRouter or custom API model answers prompt questions and proposes ready texts.",
            "Модель OpenRouter або вашого API відповідає на питання про промпти й пропонує готові тексти."))
        Panel {
            Section(l("Модель помощника", "Assistant model", "Модель помічника"))
            val current = provider.stageModels[Stage.ASSIST] ?: provider.model
            when {
                provider.openRouter && !ui.hasKey -> {
                    Text(l("Ключ OpenRouter не сохранён.", "No OpenRouter key saved.", "Ключ OpenRouter не збережено."))
                    Button(onClick = { model.show(Screen.SETTINGS) }) { Text(l("Подключить OpenRouter", "Connect OpenRouter", "Підключити OpenRouter")) }
                }
                ui.catalog.isEmpty() -> {
                    Text(l("Список моделей не загружен.", "The model list is not loaded.", "Перелік моделей не завантажено."))
                    OutlinedButton(onClick = { model.loadModels(false) }, enabled = !ui.busy && !ui.loadingModels) {
                        Text(l("Загрузить модели", "Load models", "Завантажити моделі"))
                    }
                    if (ui.loadingModels) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                else -> {
                    val chosen = ui.catalog.firstOrNull { it.id == current }
                    Text(current.ifBlank { l("Модель не выбрана.", "No model selected.", "Модель не вибрано.") } +
                        (chosen?.let { " · " + priceLabel(it) } ?: ""), style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { model.show(Screen.SETTINGS) }) { Text(l("Сменить модель", "Change model", "Змінити модель")) }
                }
            }
        }
        if (ui.chat.isEmpty()) Panel {
            Section(l("С чего начать", "Try asking", "З чого почати"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                quickQuestions.forEach { question ->
                    SuggestionChip(onClick = { model.assistInput(question[language]) }, enabled = !ui.busy, label = { Text(question[language]) })
                }
            }
        }
        ui.chat.forEach { turn ->
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                color = if (turn.user) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (turn.user) l("Вы", "You", "Ви") else Stage.ASSIST.title.local(),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    SelectionContainer { Text(turn.text, style = MaterialTheme.typography.bodyMedium) }
                    if (!turn.user) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val proposal = remember(turn.text) { proposedPrompt(turn.text) }
                        TextButton(onClick = { copyText(proposal ?: turn.text); model.status("copied") }) {
                            Text(if (proposal != null) l("Копировать промпт", "Copy prompt", "Копіювати промпт") else l("Копировать", "Copy", "Копіювати"))
                        }
                        TextButton(onClick = { model.replyToEditor(turn.text) }, enabled = !ui.busy) { Text(l("В редактор", "To editor", "До редактора")) }
                        TextButton(onClick = { model.replyToStudio(turn.text) }, enabled = !ui.busy) { Text(l("В студию", "To studio", "До студії")) }
                    }
                }
            }
        }
        if (ui.busy && ui.stage == Stage.ASSIST && ui.stream.isNotBlank()) Panel {
            Text(ui.stream.takeLast(2400), style = MaterialTheme.typography.bodySmall)
        }
        Panel {
            Choice(l("Что видит помощник", "What the assistant sees", "Що бачить помічник"), ui.assistContext.title.local(),
                AssistContext.entries, { it.title[language] }, enabled = !ui.busy) { model.assistContext(it) }
            Field(ui.assistInput, model::assistInput, l("Вопрос", "Question", "Питання"), lines = 3, maxLines = 8,
                limit = MAX_QUESTION, enabled = !ui.busy)
            Text(l("Получатель текста", "Text recipient", "Одержувач тексту") + " · ${provider.name} · " +
                l("вопрос, последние сообщения и выбранный текст", "question, recent messages and the selected text", "питання, останні повідомлення й вибраний текст"),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = model::askAssistant, enabled = !ui.busy && ui.assistInput.isNotBlank()) { Text(l("Спросить", "Ask", "Запитати")) }
                if (ui.chat.isNotEmpty()) TextButton(onClick = model::clearChat, enabled = !ui.busy) { Text(l("Очистить чат", "Clear chat", "Очистити чат")) }
            }
        }
    }
}
