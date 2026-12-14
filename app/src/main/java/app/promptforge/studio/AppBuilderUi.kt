package app.promptforge.studio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** The offline builder that matches a studio mode, if there is one. */
fun builderScreen(mode: Mode): Screen? = when (mode) {
    Mode.MASTER, Mode.META -> Screen.MASTER
    Mode.BLUEPRINT -> Screen.APP
    Mode.REPO -> Screen.REPO
    else -> null
}

@Composable
fun modeHelp() = l(
    "Создание — из черновой идеи. Мастер-промпт — многоразовая инструкция с переменными {{…}}. Мета-промпт — инструкция, по которой нейросеть пишет промпты сама. Программа с нуля — промпт для AI-агента, который создаст приложение до нормальной версии. Цепочка — несколько промптов по шагам. Улучшение и оптимизация сохраняют требования. Аудит выдаёт ориентировочные оценки. Интервью задаёт вопросы перед генерацией.",
    "Create starts from a rough idea. Master prompt builds a reusable instruction with {{…}} variables. Meta prompt makes a model write prompts itself. App from scratch writes a prompt for an AI agent that builds an app to a solid release. Chain splits work into step-by-step prompts. Improve and Optimize keep requirements. Audit returns heuristic scores. Interview asks before drafting.",
    "Створення — з чернетки ідеї. Майстер-промпт — багаторазова інструкція зі змінними {{…}}. Мета-промпт — інструкція, за якою нейромережа пише промпти сама. Програма з нуля — промпт для AI-агента, що створить застосунок до нормальної версії. Ланцюжок — кілька промптів за кроками. Поліпшення й оптимізація зберігають вимоги. Аудит дає орієнтовні оцінки. Інтерв’ю ставить запитання перед створенням.")

/** The local score with its basis, shown in the editor's offline check. */
@Composable
fun ScoreSummary(score: PromptScore) {
    Text(l("Оценка без AI", "Local score", "Оцінка без AI") + ": ${score.total}/100", style = MaterialTheme.typography.titleMedium)
    LinearProgressIndicator(progress = { score.total / 100f }, modifier = Modifier.fillMaxWidth())
    Text(l("Слов", "Words", "Слів") + " ${score.words} · " + l("разделов", "sections", "розділів") + " ${score.sections} · " +
        l("переменных", "variables", "змінних") + " ${score.variables}", style = MaterialTheme.typography.labelMedium)
    Text(l("Считается по простым признакам без AI и расходов: это ориентир, а не оценка смысла.",
        "Computed from simple signals with no AI and no cost: a guide, not a judgement of meaning.",
        "Рахується за простими ознаками без AI та витрат: це орієнтир, а не оцінка змісту."),
        style = MaterialTheme.typography.bodySmall)
}

/** Prompt kind and the two optional techniques; hidden for modes that return a report. */
@Composable
fun PromptShape(options: GenerationOptions, enabled: Boolean, change: (GenerationOptions) -> Unit) {
    if (!options.mode.writesPrompt) return
    val language = LocalLanguage.current
    Choice(l("Вид промпта", "Prompt kind", "Вид промпту"), options.kind.title.local(), PromptKind.entries, { it.title[language] },
        enabled = enabled) { change(options.copy(kind = it)) }
    Toggle(l("Добавить примеры входа и ответа", "Add input and answer examples", "Додати приклади входу й відповіді"), options.examples, enabled) {
        change(options.copy(examples = it))
    }
    Toggle(l("Добавить самопроверку перед ответом", "Add a self-check before answering", "Додати самоперевірку перед відповіддю"), options.selfCheck, enabled) {
        change(options.copy(selfCheck = it))
    }
}

/** Form and result of the "App from scratch" builder, shared by the Android and Windows screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppForm(spec: AppSpec, change: (AppSpec) -> Unit) {
    val language = LocalLanguage.current
    var clear by remember { mutableStateOf(false) }
    Panel {
        Section(l("Описание программы", "App description", "Опис програми"), l(
            "Заполните то, что знаете: пустые поля станут пометками [PLACEHOLDER: …] или агент предложит решение сам. Промпт собирается на устройстве без AI и без расходов.",
            "Fill in what you know: empty fields become [PLACEHOLDER: …] markers or the agent proposes a solution. The prompt is built locally, no AI and no cost.",
            "Заповніть те, що знаєте: порожні поля стануть позначками [PLACEHOLDER: …] або агент запропонує рішення сам. Промпт збирається локально без AI і без витрат."))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { change(appExample(language).copy(agent = spec.agent, level = spec.level, layout = spec.layout)) }, enabled = spec.blank) {
                Text(l("Заполнить примером", "Fill with an example", "Заповнити прикладом"))
            }
            if (!spec.blank) TextButton(onClick = { clear = true }) { Text(l("Очистить поля", "Clear fields", "Очистити поля")) }
        }
        val values = spec.texts()
        appFields.forEachIndexed { index, (title, hint) ->
            if (index == 3) {
                Text(l("Платформы", "Platforms", "Платформи"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppPlatform.entries.forEach { platform ->
                        val on = platform in spec.platforms
                        FilterChip(selected = on, onClick = { change(spec.copy(platforms = if (on) spec.platforms - platform else spec.platforms + platform)) },
                            label = { Text(platform.title.local()) })
                    }
                }
            }
            val multiline = index in setOf(1, 4, 5, 7, 8)
            Field(values[index], { change(spec.edited(index, it)) }, title.local(),
                lines = if (multiline) 3 else 1, maxLines = if (multiline) 10 else 2, limit = 6000)
            Text(hint.local(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Panel {
        Section(l("Как работать агенту", "How the agent works", "Як працювати агенту"))
        Choice(l("Кто будет писать код", "Who writes the code", "Хто писатиме код"), spec.agent.title.local(), AppAgent.entries,
            { it.title[language] }) { change(spec.copy(agent = it)) }
        Text(l("Уровень готовности", "Target level", "Рівень готовності"), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppLevel.entries.forEach { level ->
                FilterChip(selected = level == spec.level, onClick = { change(spec.copy(level = level)) }, label = { Text(level.title.local()) })
            }
        }
        Text(spec.level.hint.local(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(l("Вид результата", "Result layout", "Вигляд результату"), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppLayout.entries.forEach { layout ->
                FilterChip(selected = layout == spec.layout, onClick = { change(spec.copy(layout = layout)) }, label = { Text(layout.title.local()) })
            }
        }
        Text(spec.layout.hint.local(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (clear) Confirm(l("Очистить поля?", "Clear fields?", "Очистити поля?"),
        l("Описание программы будет очищено.", "The app description will be cleared.", "Опис програми буде очищено."),
        l("Очистить", "Clear", "Очистити"), { clear = false }) {
        change(AppSpec(agent = spec.agent, level = spec.level, layout = spec.layout)); clear = false
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppResult(spec: AppSpec, busy: Boolean, open: (String) -> Unit, refine: (String) -> Unit, savePhases: () -> Unit, copy: (String) -> Unit) {
    val language = LocalLanguage.current
    val built = remember(spec, language) { runCatching { buildAppPrompt(spec, language) } }
    val text = built.getOrNull()
    val parts = remember(text) { text?.let(::splitVariants).orEmpty() }
    Panel {
        Section(l("Результат", "Result", "Результат"), l(
            "«Улучшить с AI» отправит промпт в студию в режиме «Программа с нуля»: модель заполнит пробелы и уточнит требования. «Сохранить этапы» создаст проект и запишет каждый промпт в историю.",
            "“Improve with AI” sends the prompt to the studio in App from scratch mode, where a model fills gaps and sharpens requirements. “Save phases” creates a project and stores each prompt in history.",
            "«Поліпшити з AI» надішле промпт у студію в режимі «Програма з нуля»: модель заповнить прогалини й уточнить вимоги. «Зберегти етапи» створить проєкт і запише кожен промпт в історію."))
        val error = built.exceptionOrNull()
        when {
            error != null -> Text((errorLabels[error.message] ?: errorLabels.getValue("operation_error")).local(),
                color = MaterialTheme.colorScheme.error)
            text != null -> {
                val markers = openMarkers(text).size
                Text("${text.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(text)} ${l("ток.", "tokens", "ток.")} · " +
                    l("промптов", "prompts", "промптів") + " ${parts.size}" +
                    (if (markers > 0) " · " + l("пометок [PLACEHOLDER]", "[PLACEHOLDER] markers", "позначок [PLACEHOLDER]") + " $markers" else ""),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { text?.let(open) }, enabled = text != null && !busy) {
                Text(l("Открыть в редакторе", "Open in editor", "Відкрити в редакторі"))
            }
            OutlinedButton(onClick = { text?.let(refine) }, enabled = text != null && !busy) {
                Text(l("Улучшить с AI", "Improve with AI", "Поліпшити з AI"))
            }
            OutlinedButton(onClick = savePhases, enabled = text != null && !busy) {
                Text(if (parts.size > 1) l("Сохранить этапы", "Save phases", "Зберегти етапи") else l("Сохранить в проект", "Save to a project", "Зберегти в проєкт"))
            }
            OutlinedButton(onClick = { text?.let(copy) }, enabled = text != null) { Text(l("Копировать", "Copy", "Копіювати")) }
        }
    }
}
