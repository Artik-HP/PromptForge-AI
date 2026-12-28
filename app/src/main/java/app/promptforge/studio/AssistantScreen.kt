package app.promptforge.studio

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantScreen(ui: UiState, model: StudioViewModel) {
    val provider = ui.archive.settings.provider
    val language = LocalLanguage.current
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var clear by remember { mutableStateOf(false) }
    Page {
        Heading(Screen.ASSISTANT.title.local(), l(
            "Модель OpenRouter или вашего API отвечает на вопросы о промптах и предлагает готовые тексты.",
            "An OpenRouter or custom API model answers prompt questions and proposes ready texts.",
            "Модель OpenRouter або вашого API відповідає на питання про промпти й пропонує готові тексти."), help = HelpTopic.ASSISTANT)
        AssistantModel(ui, model)
        if (ui.chat.isEmpty()) Panel {
            Section(l("С чего начать", "Try asking", "З чого почати"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                quickQuestions.forEach { question ->
                    SuggestionChip(onClick = { model.assistInput(question[language]) }, enabled = !ui.busy,
                        label = { Text(question[language]) })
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
                        TextButton(onClick = {
                            clipboard?.setPrimaryClip(ClipData.newPlainText("PromptForge", proposal ?: turn.text))
                            model.status("copied")
                        }) { Text(if (proposal != null) l("Копировать промпт", "Copy prompt", "Копіювати промпт") else l("Копировать", "Copy", "Копіювати")) }
                        TextButton(onClick = { model.replyToEditor(turn.text) }, enabled = !ui.busy) {
                            Text(l("В редактор", "To editor", "До редактора"))
                        }
                        TextButton(onClick = { model.replyToStudio(turn.text) }, enabled = !ui.busy) {
                            Text(l("В студию", "To studio", "До студії"))
                        }
                    }
                }
            }
        }
        if (ui.busy && ui.stage == Stage.ASSIST) RunProgress(ui)
        Panel {
            val contexts = AssistContext.entries
            Choice(l("Что видит помощник", "What the assistant sees", "Що бачить помічник"), ui.assistContext.title.local(),
                contexts, { it.title[language] }, enabled = !ui.busy) { model.assistContext(it) }
            Field(ui.assistInput, model::assistInput, l("Вопрос", "Question", "Питання"), lines = 3, maxLines = 8,
                limit = MAX_QUESTION, enabled = !ui.busy)
            Text(l("Получатель текста", "Text recipient", "Одержувач тексту") + " · ${provider.name} · " +
                l("вопрос, последние сообщения и выбранный текст", "question, recent messages and the selected text", "питання, останні повідомлення й вибраний текст"),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = model::ask, enabled = !ui.busy && ui.assistInput.isNotBlank()) {
                    Text(l("Спросить", "Ask", "Запитати"))
                }
                if (ui.chat.isNotEmpty()) TextButton(onClick = { clear = true }, enabled = !ui.busy) {
                    Text(l("Очистить чат", "Clear chat", "Очистити чат"))
                }
            }
        }
    }
    if (clear) Confirm(l("Очистить чат?", "Clear chat?", "Очистити чат?"),
        l("Сообщения помощника будут удалены с устройства.", "Assistant messages will be deleted from this device.", "Повідомлення помічника буде видалено з пристрою."),
        l("Очистить", "Clear", "Очистити"), { clear = false }) { model.clearChat(); clear = false }
}

/** Connection steps in order: key, catalog, model. Each step offers the action that completes it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantModel(ui: UiState, model: StudioViewModel) {
    val provider = ui.archive.settings.provider
    Panel {
        Section(l("Модель помощника", "Assistant model", "Модель помічника"), l(
            "Подключите OpenRouter: сохраните ключ в настройках и загрузите список моделей. Бесплатные модели работают при бюджете $0. Платная модель спросит разрешение перед каждым вопросом с оценкой стоимости. Бюджет берётся из параметров студии.",
            "Connect OpenRouter: save a key in Settings and load the model list. Free models work with a $0 budget. A paid model asks for approval with a cost estimate before every question. The budget comes from the studio options.",
            "Підключіть OpenRouter: збережіть ключ у налаштуваннях і завантажте перелік моделей. Безплатні моделі працюють за бюджету $0. Платна модель питає дозвіл з оцінкою вартості перед кожним питанням. Бюджет береться з параметрів студії."))
        when {
            provider.openRouter && !ui.hasKey -> {
                Text(l("Ключ OpenRouter не сохранён.", "No OpenRouter key saved.", "Ключ OpenRouter не збережено."))
                Button(onClick = { model.show(Screen.SETTINGS) }) { Text(l("Подключить OpenRouter", "Connect OpenRouter", "Підключити OpenRouter")) }
            }
            ui.catalog.isEmpty() -> {
                Text(l("Список моделей не загружен.", "The model list is not loaded.", "Перелік моделей не завантажено."))
                OutlinedButton(onClick = { model.connection(false) }, enabled = !ui.busy && !ui.loadingModels) {
                    Text(l("Загрузить модели", "Load models", "Завантажити моделі"))
                }
                if (ui.loadingModels) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> {
                var freeOnly by remember(provider.id) { mutableStateOf(provider.openRouter) }
                val shown = ui.catalog.filter { !freeOnly || it.free }
                val own = provider.stageModels[Stage.ASSIST]
                val current = own ?: provider.model
                val sameAsGeneration = l("Как модель генерации", "Same as generation", "Як модель генерації")
                FilterChip(freeOnly, { freeOnly = !freeOnly }, { Text(l("Только бесплатные", "Free only", "Лише безплатні")) })
                Choice(l("Модель", "Model", "Модель"), current.ifBlank { l("Выберите модель", "Choose a model", "Виберіть модель") },
                    listOf(null) + shown, { it?.id ?: sameAsGeneration }, enabled = !ui.busy,
                    itemNote = { it?.let(::priceLabel).orEmpty() }) { item ->
                    model.configure { settings ->
                        val selected = settings.provider
                        val map = if (item != null) selected.stageModels + (Stage.ASSIST to item.id) else selected.stageModels - Stage.ASSIST
                        settings.replaceProvider(selected.copy(stageModels = map))
                    }
                }
                val chosen = ui.catalog.firstOrNull { it.id == current }
                Text(when {
                    current.isBlank() -> l("Модель не выбрана.", "No model selected.", "Модель не вибрано.")
                    chosen == null -> l("Модели нет в загруженном списке.", "The model is not in the loaded list.", "Моделі немає в завантаженому переліку.")
                    else -> priceLabel(chosen) + (if (own == null) " · " + sameAsGeneration.lowercase() else "")
                }, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
