package app.promptforge.studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Help with examples, the studio's "what I understood" card and the editor tools, shared by Android and Windows. */

@Composable
fun TopicHelp(topic: HelpTopic, insert: ((String) -> Unit)? = null) {
    var show by remember { mutableStateOf(false) }
    val description = l("Справка", "Help", "Довідка") + ": " + topic.title.local()
    TextButton(onClick = { show = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = description },
        contentPadding = PaddingValues(0.dp)) { Text("?", fontWeight = FontWeight.Bold) }
    if (show) {
        val example = topic.example?.local()
        AlertDialog(onDismissRequest = { show = false }, title = { Text(topic.title.local()) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TopicText(topic)
                }
            },
            confirmButton = { TextButton(onClick = { show = false }) { Text(l("Понятно", "Got it", "Зрозуміло")) } },
            dismissButton = if (insert != null && example != null) {
                { TextButton(onClick = { insert(example); show = false }) { Text(l("Вставить пример", "Insert the example", "Вставити приклад")) } }
            } else null)
    }
}

@Composable
internal fun TopicText(topic: HelpTopic) {
    @Composable fun part(title: String, text: String) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
    part(l("Для чего", "What it is for", "Для чого"), topic.why.local())
    part(l("Как заполнить", "How to use it", "Як заповнити"), topic.how.local())
    topic.example?.let { example ->
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(12.dp)) { SelectionContainer { part(l("Пример", "Example", "Приклад"), example.local()) } }
        }
    }
}

/** Side by side when there is room, one under another on a phone. */
@Composable
private fun Twin(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 620.dp) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { first() }
            Box(Modifier.weight(1f)) { second() }
        } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { first(); second() }
    }
}

// Studio

/** Ready ideas for an empty field: the quickest way to see what the app does. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdeaChips(enabled: Boolean, use: (String) -> Unit) {
    val language = LocalLanguage.current
    Text(l("Не знаете, что написать? Возьмите пример:", "Not sure what to write? Take an example:", "Не знаєте, що написати? Візьміть приклад:"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ideaExamples.forEach { idea -> SuggestionChip(onClick = { use(idea.text[language]) }, enabled = enabled, label = { Text(idea.title[language]) }) }
    }
}

private class Insight(val analysis: TaskAnalysis, val score: Assessment?)

/** What the offline analysis found in the text: kind of work, details it will keep and what is missing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskInsight(concept: String, options: GenerationOptions, interview: Interview?, enabled: Boolean, clarify: () -> Unit) {
    if (concept.length !in 8..20_000 || options.mode !in setOf(Mode.CREATE, Mode.IMPROVE, Mode.OPTIMIZE, Mode.INTERVIEW, Mode.VARIANTS, Mode.DEVELOP, Mode.AUDIT)) return
    val language = LocalLanguage.current
    val ready = options.mode in setOf(Mode.IMPROVE, Mode.OPTIMIZE, Mode.AUDIT)
    // The analysis reads the whole text, so it waits for a pause in typing and never runs on the UI thread.
    val insight by produceState<Insight?>(null, concept, options.kind, options.target, options.outputLanguage, ready) {
        delay(300)
        value = withContext(Dispatchers.Default) {
            runCatching { Insight(analyzeFor(concept, options), if (ready) assessPrompt(concept) else null) }.getOrNull()
        }
    }
    val found = insight ?: return
    Panel {
        Section(l("Что я понял", "What I understood", "Що я зрозумів"), help = HelpTopic.QUESTIONS)
        Text(l("Вид работы", "Kind of work", "Вид роботи") + ": " + found.analysis.intent.title[language], style = MaterialTheme.typography.bodyMedium)
        val facts = found.analysis.facts
        if (facts.isNotEmpty()) Text(l("Сохраню точно", "Will keep exactly", "Збережу точно") + ": " +
            facts.take(6).joinToString(", ") { it.text.take(40) } + (if (facts.size > 6) " +${facts.size - 6}" else ""), style = MaterialTheme.typography.bodyMedium)
        found.score?.let { score ->
            Text(l("Оценка сейчас", "Score now", "Оцінка зараз") + ": ${score.total}/100" +
                (if (score.findings.isEmpty()) "" else " · " + score.findings.take(2).joinToString("; ") { it.issue.title[language].replaceFirstChar(Char::lowercase) }),
                style = MaterialTheme.typography.bodyMedium)
        }
        val missing = found.analysis.missing.take(4)
        if (missing.isNotEmpty() && !ready) {
            Text(l("Не сказано", "Not stated", "Не сказано") + ": " + missing.joinToString(", ") { it.title[language].replaceFirstChar(Char::lowercase) },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            if (interview == null) OutlinedButton(onClick = clarify, enabled = enabled) { Text(l("Уточнить", "Clarify", "Уточнити") + " (${missing.size})") }
        } else if (!ready) Text(l("Данных хватает.", "There is enough detail.", "Даних досить."), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary)
    }
}

/** The one main action of the studio and where the text goes. Without a connected AI it works offline. */
@Composable
fun CreateBar(options: GenerationOptions, provider: ProviderProfile, ai: Boolean, enabled: Boolean, create: (Boolean) -> Unit, connect: () -> Unit) {
    val audit = options.mode == Mode.AUDIT
    Text(if (ai) l("Текст получит", "Text goes to", "Текст отримає") + ": ${provider.name}" + (if (provider.model.isBlank()) "" else " · ${provider.model}")
        else l("Без AI: текст остаётся на устройстве", "Without AI: the text stays on this device", "Без AI: текст лишається на пристрої"),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { create(ai) }, modifier = Modifier.weight(1f).heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(16.dp)) {
            Glyph("spark", LocalContentColor.current, Modifier.size(17.dp))
            Spacer(Modifier.width(9.dp))
            Text(if (audit) l("Провести аудит", "Run audit", "Провести аудит") else l("Создать промпт", "Create prompt", "Створити промпт"))
        }
        if (ai) OutlinedButton(onClick = { create(false) }, modifier = Modifier.heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(16.dp)) {
            Text(l("Без AI", "Without AI", "Без AI"))
        } else TextButton(onClick = connect) { Text(l("Подключить AI", "Connect AI", "Підключити AI")) }
    }
}

/** Shown when the provider failed: the work continues offline instead of ending with an error. */
@Composable
fun FailureCard(code: String, enabled: Boolean, local: () -> Unit, retry: () -> Unit, dismiss: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(l("AI не ответил", "AI did not answer", "AI не відповів"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text((errorLabels[code] ?: errorLabels.getValue("operation_error")).local(), style = MaterialTheme.typography.bodyMedium)
            Text(l("Текст на месте. Промпт можно собрать без AI прямо сейчас.", "Your text is safe. The prompt can be built without AI right now.", "Текст на місці. Промпт можна зібрати без AI просто зараз."),
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = local, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(l("Собрать без AI", "Build without AI", "Зібрати без AI")) }
            Row {
                TextButton(onClick = retry, enabled = enabled) { Text(l("Повторить", "Retry", "Повторити")) }
                TextButton(onClick = dismiss) { Text(l("Скрыть", "Hide", "Сховати")) }
            }
        }
    }
}

/** Errors after which an offline result is a sensible way on. */
val offlineWayOut = setOf("key_missing", "key_invalid", "auth", "credit", "rate", "network", "server", "endpoint", "api_rejected", "api_invalid",
    "empty_response", "output_limit", "timeout", "model_missing", "catalog_required", "budget_exceeded", "budget_zero", "pricing_unknown", "chain_invalid", "variants_invalid")

@Composable
private fun Group(title: String, note: String, expert: Boolean, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Panel {
        Row(Modifier.fillMaxWidth().then(if (expert) Modifier else Modifier.clickable { open = !open }), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!expert) Text(if (open) "−" else "+", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (expert || open) content()
    }
}

/** Every option of a run in two groups; each has its own "?" with an example. */
@Composable
fun StudioOptions(options: GenerationOptions, archive: Archive, catalog: List<Model>, ai: Boolean, enabled: Boolean, change: (GenerationOptions) -> Unit,
                  chooseModel: (Model) -> Unit, connect: () -> Unit, save: () -> Unit, runStage: (Stage) -> Unit) {
    val language = LocalLanguage.current
    val expert = archive.settings.expert
    Group(l("Каким будет промпт", "What the prompt will be like", "Яким буде промпт"),
        l("вид, язык, формат, длина", "kind, language, format, length", "вид, мова, формат, довжина"), expert) {
        val names = mapOf(Language.RU to "Русский", Language.EN to "English", Language.UK to "Українська")
        Twin({
            Choice(l("Вид промпта", "Prompt kind", "Вид промпту"), options.kind.title.local(), PromptKind.entries, { it.title[language] },
                enabled = enabled && options.mode.writesPrompt, help = HelpTopic.KIND) { change(options.copy(kind = it)) }
        }, {
            Choice(l("Язык результата", "Output language", "Мова результату"), names.getValue(options.outputLanguage), Language.entries,
                { names.getValue(it) }, enabled = enabled, help = HelpTopic.LANGUAGE) { change(options.copy(outputLanguage = it)) }
        })
        Twin({
            Choice(l("Формат", "Format", "Формат"), options.format.name, Format.entries, { it.name }, enabled = enabled, help = HelpTopic.FORMAT) {
                change(options.copy(format = it))
            }
        }, {
            val keys = (categories.map { it.key } + archive.categories.map { it.id }).associateWith { categoryName(archive, it, language) }
            Choice(l("Категория", "Category", "Категорія"), categoryName(archive, options.category, language), keys.keys.toList(),
                { keys.getValue(it) }, enabled = enabled, help = HelpTopic.CATEGORY) { change(options.copy(category = it)) }
        })
        if (options.format == Format.CUSTOM) Field(options.customFormat, { change(options.copy(customFormat = it)) },
            l("Правила формата", "Format rules", "Правила формату"), lines = 2, limit = 2000, enabled = enabled, help = HelpTopic.CUSTOM_FORMAT)
        val details = listOf(l("Кратко", "Brief", "Стисло"), l("Умеренно", "Moderate", "Помірно"), l("Подробно", "Detailed", "Докладно"))
        Twin({
            Choice(l("Техническая детализация", "Technical detail", "Технічна деталізація"), details[(options.detail - 1).coerceIn(0, 2)],
                listOf(1, 2, 3), { details[it - 1] }, enabled = enabled, help = HelpTopic.DETAIL) { change(options.copy(detail = it)) }
        }, {
            Field(options.style, { change(options.copy(style = it)) }, l("Стиль изложения", "Writing style", "Стиль викладу"),
                limit = 300, enabled = enabled, help = HelpTopic.STYLE)
        })
        if (options.mode == Mode.VARIANTS) Choice(l("Число вариантов", "Number of variants", "Кількість варіантів"), options.variants.toString(),
            (2..6).toList(), { it.toString() }, enabled = enabled, help = HelpTopic.VARIANTS) { change(options.copy(variants = it)) }
        if (options.mode.writesPrompt) {
            Toggle(l("Добавить примеры входа и ответа", "Add input and answer examples", "Додати приклади входу й відповіді"), options.examples, enabled,
                HelpTopic.EXAMPLES) { change(options.copy(examples = it)) }
            Toggle(l("Добавить самопроверку перед ответом", "Add a self-check before answering", "Додати самоперевірку перед відповіддю"), options.selfCheck, enabled,
                HelpTopic.SELF_CHECK) { change(options.copy(selfCheck = it)) }
        }
        Toggle(l("Убирать лишние слова", "Remove needless words", "Прибирати зайві слова"), options.tokenEfficient || options.mode == Mode.OPTIMIZE,
            enabled && options.mode != Mode.OPTIMIZE, HelpTopic.EFFICIENT) { change(options.copy(tokenEfficient = it)) }
        NumberOption(options.maxChars, 100..MAX_TEXT, l("Лимит символов", "Character limit", "Ліміт символів"), enabled, HelpTopic.LIMIT) { change(options.copy(maxChars = it)) }
        Toggle(l("Строгий лимит символов", "Enforce character limit", "Суворий ліміт символів"), options.strict, enabled) { change(options.copy(strict = it)) }
    }
    Group(l("Как работает AI", "How AI works", "Як працює AI"),
        l("модель, глубина, бюджет, проверка", "model, depth, budget, checks", "модель, глибина, бюджет, перевірка"), expert) {
        val provider = archive.settings.provider
        val none = l("Выбрать модель", "Choose a model", "Вибрати модель")
        if (!ai) {
            Text(l("AI не подключён. Эти настройки понадобятся после подключения, а промпты уже можно создавать без AI.",
                "AI is not connected. These settings apply once it is; prompts can already be created without AI.",
                "AI не підключено. Ці налаштування знадобляться після підключення, а промпти вже можна створювати без AI."), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = connect) { Text(l("Подключить AI", "Connect AI", "Підключити AI")) }
        } else if (catalog.isNotEmpty()) Choice(l("Модель генерации", "Generation model", "Модель генерації"), provider.model.ifBlank { none }, catalog, { it.id },
            enabled = enabled, itemNote = ::priceLabel, help = HelpTopic.MODEL, select = chooseModel)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = connect, modifier = Modifier.weight(1f)) { Text(provider.model.ifBlank { none }) }
            TopicHelp(HelpTopic.MODEL)
        }
        val requests = l("запросов", "requests", "запитів")
        val depth = Depth.entries.associateWith { it.title[language] }
        Twin({
            Choice(l("Глубина", "Depth", "Глибина"), depth.getValue(options.depth), Depth.entries, { depth.getValue(it) }, enabled = enabled,
                itemNote = { "$requests: ${it.requests}" }, help = HelpTopic.DEPTH) { change(options.copy(depth = it)) }
        }, {
            Field(options.budget, { change(options.copy(budget = it)) }, l("Бюджет запуска, USD", "Run budget, USD", "Бюджет запуску, USD"),
                limit = 18, type = androidx.compose.ui.text.input.KeyboardType.Decimal, enabled = enabled, help = HelpTopic.BUDGET)
        })
        Toggle(l("Проверять ответ и исправлять потери", "Check the answer and repair losses", "Перевіряти відповідь і виправляти втрати"), options.autoRepair, enabled,
            HelpTopic.REPAIR) { change(options.copy(autoRepair = it)) }
        if (provider.openRouter) Toggle(l("Запасная бесплатная модель", "Spare free model", "Запасна безплатна модель"), options.spareModel, enabled,
            HelpTopic.SPARE) { change(options.copy(spareModel = it)) }
        Toggle(l("Задавать вопросы с помощью AI", "Let AI ask questions first", "Ставити питання за допомогою AI"), options.questions, enabled,
            HelpTopic.QUESTIONS) { change(options.copy(questions = it)) }
        Toggle(l("Разрешить развитие идеи", "Allow concept development", "Дозволити розвиток ідеї"), options.develop, enabled, HelpTopic.DEVELOP) {
            change(options.copy(develop = it))
        }
        NumberOption(options.outputTokens, 64..12_000, l("Токены на ответ этапа", "Output tokens per stage", "Токени відповіді етапу"), enabled, HelpTopic.TOKENS) {
            change(options.copy(outputTokens = it))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(l("Творческая свобода", "Creative freedom", "Творча свобода") + " · " + (options.creativity * 100).toInt() + "%", Modifier.weight(1f))
            TopicHelp(HelpTopic.CREATIVITY)
        }
        Slider(options.creativity, { change(options.copy(creativity = it)) }, enabled = enabled)
        if (expert && ai && options.depth.requests > 1) Choice(l("Отдельный этап", "Run a single stage", "Окремий етап"),
            l("Выберите этап для запуска", "Choose a stage to run", "Виберіть етап для запуску"),
            listOf(Stage.ANALYZE, Stage.DRAFT, Stage.REVIEW, Stage.FINAL), { it.title[language] }, enabled = enabled, select = runStage)
    }
    TextButton(onClick = save, enabled = enabled) { Text(l("Сохранить параметры как обычные", "Save as my defaults", "Зберегти параметри як звичайні")) }
}

@Composable
private fun NumberOption(value: Int, range: IntRange, title: String, enabled: Boolean, help: HelpTopic, change: (Int) -> Unit) {
    var raw by remember(value) { mutableStateOf(value.toString()) }
    val invalid = raw.toIntOrNull()?.let { it !in range } ?: true
    OutlinedTextField(raw, { next ->
        if (next.length <= 6 && next.all(Char::isDigit)) {
            raw = next
            next.toIntOrNull()?.takeIf { it in range }?.let(change)
        }
    }, Modifier.fillMaxWidth(), label = { Text(title) }, singleLine = true, isError = invalid, trailingIcon = { TopicHelp(help) },
        supportingText = if (invalid) ({ Text("${range.first}–${range.last} · " + l("действует $value", "using $value", "діє $value")) }) else null,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        enabled = enabled, shape = RoundedCornerShape(14.dp))
}

// Editor

/** An action with an explanation: the "More" list replaces a wall of buttons. */
class MenuEntry(val title: Label, val note: Label, val enabled: Boolean = true, val run: () -> Unit)

@Composable
fun MoreMenu(entries: List<MenuEntry>, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(l("Ещё", "More", "Ще")) }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(l("Действия с промптом", "Prompt actions", "Дії з промптом")) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                entries.filter { it.enabled }.forEach { entry ->
                    Column(Modifier.fillMaxWidth().clickable { open = false; entry.run() }.padding(vertical = 10.dp)) {
                        Text(entry.title.local(), style = MaterialTheme.typography.titleSmall)
                        Text(entry.note.local(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text(l("Закрыть", "Close", "Закрити")) } })
}

private class Preview(val title: Label, val note: Label, val text: String)
private val textFormats = setOf(Format.TEXT, Format.MARKDOWN, Format.SYSTEM, Format.CUSTOM)

/**
 * The editor's actions. [change] replaces the text in the editor, nothing is saved by itself.
 * [extra] holds what only one platform can do, such as sharing or picking a file.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorTools(base: Prompt, title: String, body: String, format: Format, enabled: Boolean, target: String, save: () -> Unit, copy: (String) -> Unit,
                change: (String) -> Unit, addTemplate: (String) -> Unit, extra: List<MenuEntry>) {
    var checking by remember { mutableStateOf(false) }
    var filling by remember { mutableStateOf(false) }
    var gapsOpen by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var template by remember { mutableStateOf<Pair<String, Map<String, String>>?>(null) }
    var nothing by remember { mutableStateOf(false) }
    // One step back after an automatic change; it disappears once the text is edited by hand.
    var undo by remember(base.id) { mutableStateOf<Pair<String, String>?>(null) }
    val replace: (String) -> Unit = { undo = body to it; change(it) }
    val variables = remember(body) { runCatching { templateVariables(body) }.getOrDefault(emptyList()) }
    val gaps = remember(body) { gapsIn(body) }
    val plain = format in textFormats
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = save, enabled = enabled && title.isNotBlank() && body.isNotBlank()) { Text(l("Сохранить", "Save", "Зберегти")) }
        OutlinedButton(onClick = { copy(body) }, enabled = body.isNotBlank()) { Text(l("Копировать", "Copy", "Копіювати")) }
        if (gaps.isNotEmpty()) FilledTonalButton(onClick = { gapsOpen = true }, enabled = enabled) {
            Text(l("Заполнить пробелы", "Fill the gaps", "Заповнити прогалини") + " (${gaps.size})")
        }
        if (variables.isNotEmpty()) FilledTonalButton(onClick = { filling = true }) { Text(l("Заполнить и копировать", "Fill and copy", "Заповнити й копіювати")) }
        OutlinedButton(onClick = { checking = true }, enabled = enabled && body.isNotBlank()) { Text(l("Проверить и исправить", "Check and fix", "Перевірити й виправити")) }
        undo?.takeIf { it.second == body }?.let { (before, _) ->
            OutlinedButton(onClick = { change(before); undo = null }, enabled = enabled) { Text(l("Вернуть как было", "Undo the change", "Повернути як було")) }
        }
        MoreMenu(listOf(
            MenuEntry(label("Сделать короче", "Make it shorter", "Зробити коротшим"),
                label("Убрать повторы и лишние слова без AI. Требования и данные останутся.", "Remove repetition and filler without AI. Requirements and data stay.", "Прибрати повтори й зайві слова без AI. Вимоги й дані залишаться."),
                enabled && plain && body.isNotBlank()) {
                val short = compressPrompt(body)
                if (short == body) nothing = true
                else preview = Preview(label("Короткая версия", "Shorter version", "Коротка версія"), label("Требования и данные сохранены.", "Requirements and data are kept.", "Вимоги й дані збережено."), short)
            },
            MenuEntry(label("Сделать шаблон с переменными", "Make a template with variables", "Зробити шаблон зі змінними"),
                label("Даты, суммы, ссылки и названия станут полями {{…}}, чтобы подставлять новые.", "Dates, amounts, links and names become {{…}} fields you can fill again.", "Дати, суми, посилання й назви стануть полями {{…}}, щоб підставляти нові."),
                plain && body.isNotBlank()) {
                val made = templateFrom(body)
                if (made.second.isEmpty()) nothing = true else template = made
            },
            MenuEntry(label("Сохранить как шаблон", "Save as template", "Зберегти як шаблон"),
                label("Положить текст в «Шаблоны» без изменений.", "Put the text into Templates as it is.", "Покласти текст у «Шаблони» без змін."), body.isNotBlank()) { addTemplate(body) }
        ) + extra)
        TopicHelp(HelpTopic.EDITOR)
    }
    if (checking) CheckDialog(body, base.original, plain, target, { checking = false }) { replace(it); checking = false }
    if (gapsOpen) GapsDialog(gaps, body, format, { gapsOpen = false }) { replace(it); gapsOpen = false }
    if (filling) VariablesDialog(title, body, variables, l("Копировать результат", "Copy result", "Копіювати результат"), { filling = false }) { copy(it); filling = false }
    if (nothing) AlertDialog(onDismissRequest = { nothing = false }, text = {
        Text(l("Менять нечего: лишнего или подходящего для замены в тексте нет.", "Nothing to change: the text has no filler or replaceable data.", "Змінювати нічого: зайвого або придатного для заміни в тексті немає."))
    }, confirmButton = { TextButton(onClick = { nothing = false }) { Text(l("Понятно", "Got it", "Зрозуміло")) } })
    preview?.let { item ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text(item.title.local()) }, text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("~${tokenEstimate(body)} → ~${tokenEstimate(item.text)} " + l("ток.", "tokens", "ток.") + " · " + item.note.local(), style = MaterialTheme.typography.labelMedium)
                Text(item.text, style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { replace(item.text); preview = null }) { Text(l("Применить", "Apply", "Застосувати")) } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(l("Отмена", "Cancel", "Скасувати")) } })
    }
    template?.let { (text, values) ->
        AlertDialog(onDismissRequest = { template = null }, title = { Text(l("Шаблон с переменными", "Template with variables", "Шаблон зі змінними")) }, text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                values.forEach { (name, value) -> Text("$value → {{$name}}", style = MaterialTheme.typography.bodyMedium) }
                HorizontalDivider()
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { addTemplate(text); template = null }) { Text(l("Сохранить шаблон", "Save template", "Зберегти шаблон")) } },
            dismissButton = { TextButton(onClick = { template = null }) { Text(l("Отмена", "Cancel", "Скасувати")) } })
    }
}

/** Findings with one-tap fixes. Fixes are applied to a copy, so the editor changes only after "Apply". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CheckDialog(body: String, original: String, fixable: Boolean, target: String, dismiss: () -> Unit, apply: (String) -> Unit) {
    var text by remember { mutableStateOf(body) }
    var fixing by remember { mutableStateOf<List<Issue>>(emptyList()) }
    val result by produceState<Assessment?>(null, text) { value = withContext(Dispatchers.Default) { assessPrompt(text, original) } }
    LaunchedEffect(fixing) {
        if (fixing.isNotEmpty()) {
            text = withContext(Dispatchers.Default) { fixPrompt(text, fixing, original, target) }
            fixing = emptyList()
        }
    }
    AlertDialog(onDismissRequest = dismiss, properties = DialogProperties(dismissOnClickOutside = text == body),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l("Проверка и исправление", "Check and fix", "Перевірка й виправлення"), Modifier.weight(1f))
                TopicHelp(HelpTopic.CHECK)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val found = result
                if (found == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else {
                    Text(l("Оценка без AI", "Local score", "Оцінка без AI") + ": ${found.total}/100", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { found.total / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(qualityLine(found),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (found.findings.isEmpty()) Text(l("Слабых мест не найдено.", "No weak spots found.", "Слабких місць не знайдено."))
                    if (fixable && found.fixable.size > 1) Button(onClick = { fixing = found.fixable }, enabled = fixing.isEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Text(l("Исправить всё", "Fix all", "Виправити все") + " (${found.fixable.size})")
                    }
                    found.findings.forEach { finding ->
                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(finding.issue.severity.title.local(), style = MaterialTheme.typography.labelSmall,
                                    color = if (finding.issue.severity == Severity.HIGH) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                Text(finding.issue.title.local(), fontWeight = FontWeight.SemiBold)
                                if (finding.details.isNotEmpty()) Text(finding.details.joinToString("; "), style = MaterialTheme.typography.bodySmall)
                                Text(finding.issue.advice.local(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (fixable && finding.issue.fixable) TextButton(onClick = { fixing = listOf(finding.issue) }, enabled = fixing.isEmpty(),
                                    contentPadding = PaddingValues(0.dp)) { Text(l("Исправить", "Fix", "Виправити")) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { if (text != body) TextButton(onClick = { apply(text) }) { Text(l("Применить", "Apply", "Застосувати")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(if (text != body) l("Отмена", "Cancel", "Скасувати") else l("Закрыть", "Close", "Закрити")) } })
}

@Composable
private fun qualityLine(assessment: Assessment): String {
    val language = LocalLanguage.current
    return assessment.scores.entries.joinToString(" · ") { "${it.key.title[language]} ${it.value}" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GapsDialog(gaps: List<Gap>, body: String, format: Format, dismiss: () -> Unit, apply: (String) -> Unit) {
    var values by remember { mutableStateOf(gaps.associate { it.marker to "" }) }
    val filled = remember(values) { fillGaps(body, values, format) }
    AlertDialog(onDismissRequest = dismiss, properties = DialogProperties(dismissOnClickOutside = false),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l("Заполните пробелы", "Fill the gaps", "Заповніть прогалини"), Modifier.weight(1f))
                TopicHelp(HelpTopic.GAPS)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                gaps.forEach { gap ->
                    val value = values[gap.marker].orEmpty()
                    if (gap.options.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        gap.options.forEach { option -> FilterChip(value == option, { values = values + (gap.marker to if (value == option) "" else option) }, { Text(option) }) }
                    }
                    Field(value, { values = values + (gap.marker to it) }, if (gap.options.isEmpty()) gap.question else l("Свой ответ", "Your own answer", "Своя відповідь"),
                        lines = 1, maxLines = 5, limit = MAX_TEMPLATE_VALUE)
                }
                if (filled == null) Text(l("С такими значениями текст нарушит формат документа.", "These values would break the document format.", "З такими значеннями текст порушить формат документа."),
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { filled?.let(apply) }, enabled = filled != null && values.values.any { it.isNotBlank() }) { Text(l("Вставить в промпт", "Put into the prompt", "Вставити в промпт")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })
}

/** Values for {{variables}}; [apply] receives the filled text. */
@Composable
fun VariablesDialog(title: String, body: String, variables: List<String>, action: String, dismiss: () -> Unit, apply: (String) -> Unit) {
    var values by rememberSaveable(body) { mutableStateOf<List<String>>(ArrayList(List(variables.size) { "" })) }
    val complete = values.all { it.isNotBlank() }
    val filled = remember(body, values) { if (complete) runCatching { fillTemplate(body, variables.zip(values).toMap()) }.getOrNull() else null }
    AlertDialog(onDismissRequest = dismiss, properties = DialogProperties(dismissOnClickOutside = false),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l("Переменные шаблона", "Template variables", "Змінні шаблону"), Modifier.weight(1f))
                TopicHelp(HelpTopic.TEMPLATE)
            }
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (title.isNotBlank()) Text(title)
                variables.forEachIndexed { index, name ->
                    Field(values[index], { next -> values = ArrayList(values).apply { this[index] = next } }, name, lines = 2, limit = MAX_TEMPLATE_VALUE)
                }
                if (complete && filled == null) Text(l("Подставленный текст слишком длинный.", "The filled template is too long.", "Підставлений текст задовгий."), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { filled?.let(apply) }, enabled = filled != null) { Text(action) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })
}

/** How the prompt was made and whether the user's facts survived. */
@Composable
fun ResultCard(prompt: Prompt) {
    val check = prompt.check
    val savings = prompt.savingsFor(prompt.body)
    if (check == null && prompt.notes.isEmpty() && savings == null) return
    val language = LocalLanguage.current
    var open by remember(prompt.id) { mutableStateOf(false) }
    Panel {
        Section(l("Как получился промпт", "How this prompt was made", "Як вийшов промпт"), help = HelpTopic.REPAIR)
        if (check != null) check.summary(language).takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = if (check.lost.isEmpty() && check.flaws.isEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error)
        }
        if (savings != null) Text(when {
            savings > 0 -> l("Короче на ~$savings ток.", "~$savings tokens shorter", "Коротше на ~$savings ток.")
            savings < 0 -> l("Длиннее на ~${-savings.toLong()} ток.", "~${-savings.toLong()} tokens longer", "Довше на ~${-savings.toLong()} ток.")
            else -> l("Размер почти не изменился", "About the same size", "Розмір майже не змінився")
        }, style = MaterialTheme.typography.bodyMedium)
        val single = prompt.notes.singleOrNull()?.takeIf { it.summary.length < 220 }
        if (single != null) Text(single.summary, style = MaterialTheme.typography.bodyMedium)
        else if (prompt.notes.isNotEmpty()) {
            TextButton(onClick = { open = !open }) { Text(l("Итоги этапов", "Stage summaries", "Підсумки етапів") + if (open) "  −" else "  +") }
            if (open) prompt.notes.forEach { note ->
                Text(note.stage.title[language], fontWeight = FontWeight.SemiBold)
                SelectionContainer { Text(note.summary, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
