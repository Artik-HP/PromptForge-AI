package app.promptforge.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.promptforge.studio.*
import java.awt.Frame
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioPane(ui: DesktopState, model: DesktopModel) {
    val options = ui.options
    val language = LocalLanguage.current
    val enabled = !ui.busy
    val expert = ui.archive.settings.expert
    var more by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val suggestion = remember(ui.concept) { suggestMode(ui.concept).takeIf { ui.concept.isNotBlank() } }
    if (picking) ModePicker(options.mode, { picking = false }, { model.autoMode(); picking = false }) { mode ->
        model.options(options.copy(mode = mode)); picking = false
    }
    Page {
        Heading(Screen.STUDIO.title.local(), l("Во что превратим идею?", "What will you turn your idea into?", "На що перетворимо ідею?"))
        Panel {
            if (expert) {
                Section(l("Режим работы", "Mode", "Режим роботи"), modeHelp())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mode.entries.forEach { mode ->
                        FilterChip(mode == options.mode, { model.options(options.copy(mode = mode)) }, { Text(mode.title.local()) }, enabled = enabled)
                    }
                }
            }
            Field(ui.concept, model::concept, l("Опишите задачу или вставьте промпт", "Describe the task or paste a prompt", "Опишіть завдання або вставте промпт"),
                lines = 6, maxLines = 18, limit = Int.MAX_VALUE, enabled = enabled)
            Text("${ui.concept.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(ui.concept)} ${l("ток.", "tokens", "ток.")}",
                style = MaterialTheme.typography.labelMedium)
            if (!expert) ModeHint(options, suggestion, ui.auto, { picking = true }, { model.show(Screen.REPO) })
            ui.repoAttachment?.let { attachment ->
                Text(l("Материалы репозитория", "Repository material", "Матеріали репозиторію") + ": ${attachment.slug} · " +
                    l("файлов", "files", "файлів") + " ${attachment.files.size} · ~${attachment.tokens} " + l("ток.", "tokens", "ток."),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Choice(l("Для какой нейросети", "Target AI", "Для якої нейромережі"), options.target, targets.map { it.name }, { it },
                    Modifier.weight(1f), enabled) { model.options(options.copy(target = it)) }
                val none = l("Без проекта", "No project", "Без проєкту")
                if (ui.archive.projects.isNotEmpty()) {
                    val projects = mapOf("" to none) + ui.archive.projects.associate { it.id to it.title }
                    Choice(l("Проект", "Project", "Проєкт"), projects[ui.projectId] ?: none, projects.keys.toList(), { projects.getValue(it) },
                        Modifier.weight(1f), enabled, select = model::useProject)
                }
            }
            if (options.target == "Custom") Field(options.targetContext, { model.options(options.copy(targetContext = it)) },
                l("Название и возможности цели", "Target name and capabilities", "Назва й можливості цілі"), lines = 2, limit = 3000, enabled = enabled)
            if (!expert) TextButton(onClick = { more = !more }) {
                Text(if (more) l("Скрыть дополнительное", "Hide more options", "Сховати додаткове") else l("Дополнительно", "More options", "Додатково"))
            }
        }
        if (expert || more) Panel {
            Section(l("Параметры запуска", "Run settings", "Налаштування запуску"), l(
                "Модель генерации обрабатывает текст. Нулевой бюджет допускает только бесплатные модели OpenRouter, остальные запуски требуют разрешения.",
                "The generation model processes the text. A zero budget allows only free OpenRouter models; other runs need approval.",
                "Модель генерації обробляє текст. Нульовий бюджет дозволяє лише безплатні моделі OpenRouter, інші запуски потребують дозволу."))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { model.show(Screen.LIBRARY) }) { Text(l("Из шаблона", "Use template", "Із шаблону")) }
                builderScreen(options.mode)?.let { screen ->
                    TextButton(onClick = {
                        if (options.mode == Mode.META && ui.master.blank) model.master(ui.master.copy(kind = MasterKind.META))
                        model.show(screen)
                    }) { Text(l("Конструктор без AI", "Builder without AI", "Конструктор без AI")) }
                }
                if (ui.concept.isNotEmpty()) TextButton(onClick = model::clearStudio, enabled = enabled) {
                    Text(l("Очистить черновик", "Clear draft", "Очистити чернетку"))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val depth = Depth.entries.associateWith { it.title[language] }
                Choice(l("Глубина", "Depth", "Глибина"), depth.getValue(options.depth), Depth.entries, { depth.getValue(it) },
                    Modifier.weight(1f), enabled, { "×${it.requests}" }) { model.options(options.copy(depth = it)) }
                val names = (categories.map { it.key } + ui.archive.categories.map { it.id }).associateWith { categoryName(ui.archive, it, language) }
                Choice(l("Категория", "Category", "Категорія"), categoryName(ui.archive, options.category, language),
                    names.keys.toList(), { names.getValue(it) }, Modifier.weight(1f), enabled) { model.options(options.copy(category = it)) }
            }
            PromptShape(options, enabled, model::options)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val languages = mapOf(Language.RU to "Русский", Language.EN to "English", Language.UK to "Українська")
                Choice(l("Язык результата", "Output language", "Мова результату"), languages.getValue(options.outputLanguage),
                    Language.entries, { languages.getValue(it) }, Modifier.weight(1f), enabled) { model.options(options.copy(outputLanguage = it)) }
                Choice(l("Формат", "Format", "Формат"), options.format.name, Format.entries, { it.name }, Modifier.weight(1f), enabled) {
                    model.options(options.copy(format = it))
                }
                Field(options.budget, { model.options(options.copy(budget = it)) }, l("Бюджет запуска, USD", "Run budget, USD", "Бюджет запуску, USD"),
                    Modifier.weight(1f), limit = 18, type = KeyboardType.Decimal, enabled = enabled)
            }
            if (options.format == Format.CUSTOM) Field(options.customFormat, { model.options(options.copy(customFormat = it)) },
                l("Правила формата", "Format rules", "Правила формату"), lines = 2, limit = 2000, enabled = enabled)
            if (options.mode == Mode.VARIANTS) Choice(l("Число вариантов", "Number of variants", "Кількість варіантів"),
                options.variants.toString(), (2..6).toList(), { it.toString() }, enabled = enabled) { model.options(options.copy(variants = it)) }
            val provider = ui.archive.settings.provider
            if (ui.catalog.isNotEmpty()) Choice(l("Модель генерации", "Generation model", "Модель генерації"),
                provider.model.ifBlank { l("Выберите модель", "Choose a model", "Виберіть модель") }, ui.catalog, { it.id },
                enabled = enabled, itemNote = ::priceLabel) { model.chooseModel(null, it) }
            else OutlinedButton(onClick = { model.show(Screen.SETTINGS) }) {
                Text(provider.model.ifBlank { l("Подключить модель в настройках", "Connect a model in Settings", "Підключити модель у налаштуваннях") })
            }
            Toggle(l("Экономить токены", "Use fewer tokens", "Заощаджувати токени"), options.tokenEfficient || options.mode == Mode.OPTIMIZE,
                enabled && options.mode != Mode.OPTIMIZE) { model.options(options.copy(tokenEfficient = it)) }
            Toggle(l("Строгий лимит символов", "Enforce character limit", "Суворий ліміт символів"), options.strict, enabled) {
                model.options(options.copy(strict = it))
            }
            Toggle(l("Предложить уточняющие вопросы", "Offer clarifying questions", "Запропонувати уточнювальні питання"), options.questions, enabled) {
                model.options(options.copy(questions = it))
            }
            Text(l("Творческая свобода", "Creative freedom", "Творча свобода") + " · " + (options.creativity * 100).toInt() + "%")
            Slider(options.creativity, { model.options(options.copy(creativity = it)) }, enabled = enabled)
        }
        ui.interview?.let { interview -> InterviewPanel(interview, enabled, model::interviewAnswer) }
        if (ui.busy && ui.stage != Stage.ASSIST && ui.stream.isNotBlank()) Panel {
            Text(ui.stream.takeLast(2400), style = MaterialTheme.typography.bodySmall)
        }
        Text(l("Получатель текста", "Text recipient", "Одержувач тексту") + " · ${ui.archive.settings.provider.name} · " + l("онлайн", "online", "онлайн"),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val asking = options.mode == Mode.INTERVIEW || options.questions
            Button(onClick = { model.prepare(false) }, enabled = enabled && ui.concept.isNotBlank(), shape = RoundedCornerShape(16.dp)) {
                Text(when {
                    options.mode == Mode.AUDIT -> l("Провести аудит", "Run audit", "Провести аудит")
                    asking && ui.interview == null -> l("Создать без уточнений", "Generate without questions", "Створити без уточнень")
                    else -> l("Сгенерировать", "Generate", "Згенерувати")
                })
            }
            if (asking) OutlinedButton(onClick = { model.prepare(true) }, enabled = enabled && ui.concept.isNotBlank()) {
                Text(if (ui.interview == null) l("Задать уточняющие вопросы", "Ask clarifying questions", "Поставити уточнювальні питання")
                    else l("Уточнить по ответам", "Ask follow-up questions", "Уточнити за відповідями"))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorPane(ui: DesktopState, model: DesktopModel, window: Frame?) {
    val edit = ui.editor
    var checking by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var filling by remember { mutableStateOf<List<String>?>(null) }
    val enabled = !ui.busy
    val importTitle = l("Импорт файла", "Import file", "Імпорт файлу")
    Page {
        Heading(Screen.EDITOR.title.local(), l("Редактирование, проверка и экспорт промпта", "Edit, validate and export your prompt", "Редагування, перевірка й експорт промпту"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = model::newPrompt, enabled = enabled) { Text(l("Новый промпт", "New prompt", "Новий промпт")) }
            OutlinedButton(onClick = { chooseFile(window, importTitle, save = false)?.let(model::importPrompt) }, enabled = enabled) { Text(importTitle) }
        }
        if (edit == null) {
            Panel { Text(l("Откройте промпт из истории или создайте новый.", "Open a prompt from history or create a new one.", "Відкрийте промпт з історії або створіть новий.")) }
            return@Page
        }
        val variables = remember(edit.body) { runCatching { templateVariables(edit.body) }.getOrDefault(emptyList()) }
        Panel {
            if (edit.dirty) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l("Несохранённые правки", "Unsaved edits", "Незбережені правки"), Modifier.weight(1f), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium)
                if (!edit.uncommitted) TextButton(onClick = model::discardEditor, enabled = enabled) { Text(l("Сбросить правки", "Discard edits", "Скинути правки")) }
            }
            Field(edit.title, { next -> model.editor { it.copy(title = next) } }, l("Название", "Title", "Назва"), limit = 120, enabled = enabled)
            OutlinedTextField(edit.body, { next -> model.editor { it.copy(body = next) } }, Modifier.fillMaxWidth(),
                label = { Text(l("Текст промпта", "Prompt text", "Текст промпту")) }, minLines = 16, maxLines = 30, enabled = enabled,
                shape = RoundedCornerShape(14.dp), textStyle = MaterialTheme.typography.bodyMedium)
            Text("${edit.body.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(edit.body)} ${l("ток.", "tokens", "ток.")}",
                style = MaterialTheme.typography.labelMedium)
            Choice(l("Формат", "Format", "Формат"), edit.format.name, Format.entries, { it.name }, enabled = enabled) { next -> model.editor { it.copy(format = next) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = model::saveEditor, enabled = enabled && edit.title.isNotBlank() && edit.body.isNotBlank()) { Text(l("Сохранить", "Save", "Зберегти")) }
                OutlinedButton(onClick = { copyText(edit.body); model.status("copied") }, enabled = edit.body.isNotBlank()) { Text(l("Копировать", "Copy", "Копіювати")) }
                if (variables.isNotEmpty()) OutlinedButton(onClick = { filling = variables }) { Text(l("Заполнить и копировать", "Fill and copy", "Заповнити й копіювати")) }
                OutlinedButton(onClick = { checking = true }, enabled = edit.body.isNotBlank()) { Text(l("Проверить без AI", "Check without AI", "Перевірити без AI")) }
                OutlinedButton(onClick = { exporting = true }, enabled = edit.body.isNotBlank()) { Text(l("Экспорт", "Export", "Експорт")) }
                OutlinedButton(onClick = model::editorTemplate, enabled = edit.body.isNotBlank()) { Text(l("Сохранить как шаблон", "Save as template", "Зберегти як шаблон")) }
                OutlinedButton(onClick = { model.toStudio(edit.body, ui.options.copy(mode = Mode.IMPROVE, format = edit.format)) },
                    enabled = enabled && edit.body.isNotBlank()) { Text(l("Доработать в студии", "Refine in studio", "Доопрацювати у студії")) }
            }
        }
        if (edit.base.notes.isNotEmpty()) Panel {
            Section(l("Итоги этапов", "Stage summaries", "Підсумки етапів"))
            edit.base.notes.forEach { note ->
                Text(note.stage.title.local(), fontWeight = FontWeight.SemiBold)
                SelectionContainer { Text(note.summary) }
            }
        }
    }
    if (checking && edit != null) {
        val score = remember(edit.body) { scorePrompt(edit.body) }
        val hints = score.hints
        val tidy = remember(edit.body, edit.format) { tidyPrompt(edit.body, edit.format) }
        AlertDialog(onDismissRequest = { checking = false }, title = { Text(l("Локальная проверка", "Local check", "Локальна перевірка")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScoreSummary(score)
                    if (hints.isEmpty()) Text(l("Явных пробелов не найдено.", "No obvious gaps found.", "Явних прогалин не знайдено."))
                    hints.forEach { Text("• " + it.title.local()) }
                    if (tidy != edit.body) Text(l("Можно убрать повторы и пустые строки", "Repeats and blank lines can be removed",
                        "Можна прибрати повтори й порожні рядки") + " · ~${tokenEstimate(edit.body)} → ~${tokenEstimate(tidy)}")
                }
            },
            confirmButton = { if (tidy != edit.body) TextButton(onClick = { model.tidyEditor(); checking = false }) { Text(l("Убрать лишнее", "Tidy up", "Прибрати зайве")) } },
            dismissButton = { TextButton(onClick = { checking = false }) { Text(l("Закрыть", "Close", "Закрити")) } })
    }
    if (exporting && edit != null) {
        val title = l("Экспорт", "Export", "Експорт")
        AlertDialog(onDismissRequest = { exporting = false }, title = { Text(l("Формат файла", "File format", "Формат файлу")) }, text = {
            Column {
                listOf(Format.TEXT, Format.MARKDOWN, Format.JSON, Format.YAML, Format.XML).forEach { format ->
                    TextButton(onClick = {
                        exporting = false
                        val name = edit.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").take(70).ifBlank { "prompt" }
                        chooseFile(window, title, save = true, name = "$name.${format.extension}")?.let { model.exportPrompt(format, it) }
                    }) { Text(format.name) }
                }
            }
        }, confirmButton = { TextButton(onClick = { exporting = false }) { Text(l("Отмена", "Cancel", "Скасувати")) } })
    }
    filling?.let { names ->
        FillDialog(edit?.title.orEmpty(), names, { filling = null }, { values ->
            runCatching { fillTemplate(edit?.body.orEmpty(), values) }.onSuccess { copyText(it); model.status("copied") }
                .onFailure { model.status("text_limit") }
            filling = null
        }, l("Копировать результат", "Copy result", "Копіювати результат"))
    }
}

@Composable
fun FillDialog(title: String, variables: List<String>, dismiss: () -> Unit, apply: (Map<String, String>) -> Unit, action: String) {
    var values by remember(variables) { mutableStateOf(List(variables.size) { "" }) }
    AlertDialog(onDismissRequest = dismiss, properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(l("Переменные шаблона", "Template variables", "Змінні шаблону")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title)
                variables.forEachIndexed { index, name ->
                    Field(values[index], { next -> values = values.toMutableList().also { it[index] = next } }, name, lines = 2, limit = MAX_TEMPLATE_VALUE)
                }
            }
        },
        confirmButton = { TextButton(onClick = { apply(variables.zip(values).toMap()) }, enabled = values.all { it.isNotBlank() }) { Text(action) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryPane(ui: DesktopState, model: DesktopModel) {
    var query by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(false) }
    val copySuffix = l(" (копия)", " (copy)", " (копія)")
    val project = ui.archive.projects.firstOrNull { it.id == ui.historyProjectId }
    val shown = ui.archive.prompts.filter {
        (project == null || it.projectId == project.id) &&
            (!favorites || it.favorite) && (query.isBlank() || it.title.contains(query, true) || it.body.contains(query, true))
    }
    Page {
        Heading(Screen.HISTORY.title.local(), "${ui.archive.prompts.size}")
        Panel {
            Field(query, { query = it }, l("Поиск по названию и тексту", "Search title and text", "Пошук за назвою й текстом"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(favorites, { favorites = !favorites }, { Text(l("Избранное", "Favorites", "Обране")) })
                if (project != null) FilterChip(true, { model.showProjectHistory(null) },
                    { Text(l("Проект", "Project", "Проєкт") + ": " + project.title + " ✕") })
            }
        }
        if (shown.isEmpty()) Text(l("Записей нет.", "No records.", "Записів немає."))
        shown.take(200).forEach { prompt ->
            Panel {
                Section((if (prompt.favorite) "★ " else "") + prompt.title.ifBlank { "—" })
                Text("${prompt.mode.title.local()} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(prompt.updated))}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(prompt.body, maxLines = 3, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { model.openEditor(prompt) }) { Text(l("Открыть", "Open", "Відкрити")) }
                    TextButton(onClick = { model.favorite(prompt) }) {
                        Text(if (prompt.favorite) l("Убрать из избранного", "Unfavorite", "Вилучити з обраного") else l("В избранное", "Favorite", "До обраного"))
                    }
                    TextButton(onClick = { model.duplicate(prompt, copySuffix) }) { Text(l("Дублировать", "Duplicate", "Дублювати")) }
                    TextButton(onClick = { model.deletePrompt(prompt) }, enabled = !ui.busy) { Text(l("Удалить", "Delete", "Видалити")) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryPane(ui: DesktopState, model: DesktopModel) {
    val language = LocalLanguage.current
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Template?>(null) }
    val builtIn = builtInTemplates.map { it.template(language) } +
        categories.map { Template("seed-${it.key}", it.title[language], it.starter[language], it.key) }
    val shown = (ui.archive.templates.filterNot { it.id.startsWith("seed-") } + builtIn).filter {
        query.isBlank() || it.title.contains(query, true) || it.body.contains(query, true)
    }
    Page {
        Heading(Screen.LIBRARY.title.local(), l("Готовые заготовки по категориям", "Starting points for different tasks", "Готові заготовки за категоріями"))
        Panel {
            Field(query, { query = it }, l("Поиск шаблонов", "Search templates", "Пошук шаблонів"))
            TextButton(onClick = { editing = Template(title = "", body = "") }) { Text(l("Новый шаблон", "New template", "Новий шаблон")) }
        }
        shown.forEach { template ->
            Panel {
                Section(template.title)
                Text(template.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { model.useTemplate(template) }) { Text(l("В студию", "Use in studio", "До студії")) }
                    if (!template.id.startsWith("seed-")) {
                        TextButton(onClick = { editing = template }) { Text(l("Изменить", "Edit", "Змінити")) }
                        TextButton(onClick = { model.deleteTemplate(template) }) { Text(l("Удалить", "Delete", "Видалити")) }
                    }
                }
            }
        }
    }
    editing?.let { item ->
        var title by remember(item.id) { mutableStateOf(item.title) }
        var body by remember(item.id) { mutableStateOf(item.body) }
        AlertDialog(onDismissRequest = { editing = null }, properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text(l("Шаблон", "Template", "Шаблон")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(title, { title = it }, l("Название", "Title", "Назва"), limit = 120)
                    Field(body, { body = it }, l("Текст шаблона", "Template text", "Текст шаблону"), lines = 6)
                    Text(l("Для подстановки добавьте переменную, например {{аудитория}}.", "Use a variable such as {{audience}} for reusable text.",
                        "Для підстановки додайте змінну, наприклад {{аудиторія}}."), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { model.saveTemplate(item.copy(title = title.trim(), body = body)); editing = null },
                enabled = title.isNotBlank() && body.isNotBlank()) { Text(l("Сохранить", "Save", "Зберегти")) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(l("Отмена", "Cancel", "Скасувати")) } })
    }
}

@Composable
fun AnalyticsPane(ui: DesktopState) {
    val usage = ui.archive.usage
    val cost = usage.mapNotNull { it.cost?.toBigDecimalOrNull() }.fold(BigDecimal.ZERO, BigDecimal::add)
    Page {
        Heading(Screen.ANALYTICS.title.local(), l("Локальные данные о результатах и расходе", "Local output and usage data", "Локальні дані про результати й витрати"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Metric(l("Промпты", "Prompts", "Промпти"), ui.archive.prompts.size.toString(), Modifier.weight(1f))
            Metric(l("AI-ответы", "AI responses", "AI-відповіді"), usage.size.toString(), Modifier.weight(1f))
            Metric(l("Стоимость по ответам", "Reported cost", "Вартість за відповідями"), "${cost.stripTrailingZeros().toPlainString()} USD", Modifier.weight(1f))
        }
        Panel {
            Text(l("Вход / выход", "Input / output", "Вхід / вихід") + " · " + usage.mapNotNull { it.promptTokens }.sumOf { it.toLong() } +
                " / " + usage.mapNotNull { it.completionTokens }.sumOf { it.toLong() })
            usage.groupingBy { "${it.provider} · ${it.model}" }.eachCount().entries.sortedByDescending { it.value }
                .forEach { Text("${it.key} · ${it.value}") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPane(ui: DesktopState, model: DesktopModel, window: Frame?) {
    val settings = ui.archive.settings
    val provider = settings.provider
    val language = LocalLanguage.current
    val enabled = !ui.busy && !ui.loadingModels
    Page {
        Heading(Screen.SETTINGS.title.local())
        Panel {
            Section(l("AI-провайдер", "AI provider", "AI-провайдер"), l(
                "Создайте личный ключ на openrouter.ai, сохраните его здесь, проверьте подключение и выберите модель. Ключ шифруется Windows DPAPI для вашей учётной записи и передаётся только выбранному провайдеру.",
                "Create a personal key at openrouter.ai, save it here, check the connection and choose a model. The key is encrypted with Windows DPAPI for your account and sent only to the selected provider.",
                "Створіть особистий ключ на openrouter.ai, збережіть його тут, перевірте підключення й виберіть модель. Ключ шифрується Windows DPAPI для вашого облікового запису й надсилається лише вибраному провайдеру."))
            Choice(l("Подключение", "Connection", "Підключення"), provider.name, settings.providers, { it.name }, enabled = enabled) { chosen ->
                model.configure { it.copy(activeProvider = chosen.id) }
            }
            Text(provider.baseUrl, style = MaterialTheme.typography.bodySmall)
            Text(if (ui.hasKey) l("Ключ сохранён на этом компьютере", "Key saved on this computer", "Ключ збережено на цьому комп’ютері")
                else l("Сохранённого ключа нет", "No saved key", "Збереженого ключа немає"), style = MaterialTheme.typography.labelMedium)
            var key by remember(provider.id) { mutableStateOf("") }
            OutlinedTextField(key, { if (it.length <= 4096) key = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
                label = { Text(l("Новый API-ключ", "New API key", "Новий API-ключ")) },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(onClick = { model.saveKey(key); key = "" }, enabled = enabled && key.isNotBlank()) { Text(l("Сохранить ключ", "Save key", "Зберегти ключ")) }
                TextButton(onClick = model::deleteKey, enabled = enabled && ui.hasKey) { Text(l("Удалить ключ", "Delete key", "Видалити ключ")) }
                Button(onClick = { model.loadModels(true) }, enabled = enabled && (ui.hasKey || !provider.openRouter)) {
                    Text(l("Проверить подключение", "Check connection", "Перевірити підключення"))
                }
                OutlinedButton(onClick = { model.loadModels(false) }, enabled = enabled) { Text(l("Загрузить модели", "Load models", "Завантажити моделі")) }
            }
            if (ui.loadingModels) LinearProgressIndicator(Modifier.fillMaxWidth())
            Toggle(l("Показывать текст по мере получения", "Stream the response", "Показувати текст у міру отримання"), provider.stream, enabled) { stream ->
                model.configure { current -> current.copy(providers = current.providers.map { if (it.id == provider.id) it.copy(stream = stream) else it }) }
            }
        }
        Panel {
            Section(l("Модели", "Models", "Моделі"))
            if (ui.catalog.isEmpty()) Text(l("Загрузите каталог у выбранного провайдера.", "Load the selected provider's catalog.", "Завантажте каталог вибраного провайдера."))
            else {
                var freeOnly by remember(provider.id) { mutableStateOf(provider.openRouter) }
                FilterChip(freeOnly, { freeOnly = !freeOnly }, { Text(l("Только бесплатные", "Free only", "Лише безплатні")) })
                val shown = ui.catalog.filter { !freeOnly || it.free }
                Choice(l("Модель по умолчанию", "Default model", "Типова модель"), provider.model.ifBlank { l("Выберите модель", "Choose a model", "Виберіть модель") },
                    shown, { it.id }, enabled = enabled, itemNote = ::priceLabel) { model.chooseModel(null, it) }
                val same = l("Как модель генерации", "Same as generation", "Як модель генерації")
                Choice(Stage.ASSIST.title[language], provider.stageModels[Stage.ASSIST] ?: same, listOf(null) + shown, { it?.id ?: same },
                    enabled = enabled, itemNote = { it?.let(::priceLabel).orEmpty() }) { model.chooseModel(Stage.ASSIST, it) }
            }
        }
        Panel {
            Section(l("Интерфейс и инструкции", "Interface and preferences", "Інтерфейс та інструкції"))
            val languages = mapOf(Language.RU to "Русский", Language.EN to "English", Language.UK to "Українська")
            val themes = mapOf(Theme.SYSTEM to l("Системная", "System", "Системна"), Theme.LIGHT to l("Светлая", "Light", "Світла"), Theme.DARK to l("Тёмная", "Dark", "Темна"))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice(l("Язык интерфейса", "Interface language", "Мова інтерфейсу"), languages.getValue(settings.language), Language.entries,
                    { languages.getValue(it) }, Modifier.weight(1f)) { selected -> model.configure { it.copy(language = selected) } }
                Choice(l("Тема", "Theme", "Тема"), themes.getValue(settings.theme), Theme.entries, { themes.getValue(it) }, Modifier.weight(1f)) { selected ->
                    model.configure { it.copy(theme = selected) }
                }
            }
            ExpertToggle(settings.expert) { expert -> model.configure { it.copy(expert = expert) } }
            var instructions by remember(settings.instructions) { mutableStateOf(settings.instructions) }
            Field(instructions, { instructions = it }, l("Постоянные пользовательские инструкции", "Global prompt preferences", "Постійні користувацькі інструкції"), lines = 3, limit = 8000)
            TextButton(onClick = { model.configure { it.copy(instructions = instructions, options = ui.options) }; model.status("saved") }) {
                Text(l("Сохранить инструкции и параметры студии", "Save preferences and studio options", "Зберегти інструкції та параметри студії"))
            }
        }
        Panel {
            Section(l("Данные и конфиденциальность", "Data and privacy", "Дані та конфіденційність"))
            Text(l("Данные хранятся в папке профиля Windows. Резервная копия содержит тексты и настройки без ключей.",
                "Data is stored in your Windows profile. Backups contain texts and settings without keys.",
                "Дані зберігаються в профілі Windows. Резервна копія містить тексти й налаштування без ключів."))
            SelectionContainer { Text(defaultDataDirectory().toString(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            val backupTitle = l("Резервная копия", "Export backup", "Резервна копія")
            val restoreTitle = l("Восстановить", "Restore", "Відновити")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { chooseFile(window, backupTitle, save = true, name = "PromptForge-backup.json")?.let(model::exportBackup) }, enabled = enabled) { Text(backupTitle) }
                OutlinedButton(onClick = { chooseFile(window, restoreTitle, save = false)?.let(model::importBackup) }, enabled = enabled) { Text(restoreTitle) }
                TextButton(onClick = model::eraseAll, enabled = enabled) { Text(l("Удалить все данные", "Delete all data", "Видалити всі дані")) }
            }
        }
    }
}

/** Projects on Windows: context and instructions for the studio, history per project, a linked repository. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectsPane(ui: DesktopState, model: DesktopModel) {
    var editing by remember { mutableStateOf<Project?>(null) }
    Page {
        Heading(Screen.PROJECTS.title.local(), l(
            "Контекст и инструкции проекта добавляются к каждому запуску студии, а промпты сохраняются в его историю.",
            "A project's context and instructions are added to every studio run and its prompts go to its history.",
            "Контекст та інструкції проєкту додаються до кожного запуску студії, а промпти зберігаються в його історію."))
        Button(onClick = { editing = Project(title = "") }) { Text(l("Новый проект", "New project", "Новий проєкт")) }
        if (ui.archive.projects.isEmpty()) Panel { Text(l("Проектов пока нет.", "No projects yet.", "Проєктів ще немає.")) }
        ui.archive.projects.forEach { project ->
            Panel {
                Section(project.title.ifBlank { "—" })
                val count = ui.archive.prompts.count { it.projectId == project.id }
                Text(l("Промптов", "Prompts", "Промптів") + ": $count" + (if (project.repo.isEmpty()) "" else " · GitHub: ${project.repo}") +
                    (if (ui.projectId == project.id) " · " + l("выбран в студии", "selected in the studio", "вибрано в студії") else ""),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (project.context.isNotBlank()) Text(project.context, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { model.useProject(project.id); model.show(Screen.STUDIO) }, enabled = !ui.busy) {
                        Text(l("В студию", "Open in studio", "До студії"))
                    }
                    TextButton(onClick = { model.showProjectHistory(project.id) }) { Text(l("Промпты", "Prompts", "Промпти")) }
                    TextButton(onClick = { editing = project }) { Text(l("Изменить", "Edit", "Змінити")) }
                    TextButton(onClick = { model.deleteProject(project) }, enabled = !ui.busy) { Text(l("Удалить", "Delete", "Видалити")) }
                }
            }
        }
    }
    editing?.let { item ->
        var title by remember(item.id) { mutableStateOf(item.title) }
        var context by remember(item.id) { mutableStateOf(item.context) }
        var instructions by remember(item.id) { mutableStateOf(item.instructions) }
        AlertDialog(onDismissRequest = { editing = null },
            title = { Text(if (item.title.isEmpty()) l("Новый проект", "New project", "Новий проєкт") else item.title) },
            text = {
                Column(Modifier.widthIn(min = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(title, { title = it }, l("Название", "Title", "Назва"), limit = 120)
                    Field(context, { context = it }, l("Контекст проекта", "Project context", "Контекст проєкту"), lines = 4, limit = 24_000)
                    Field(instructions, { instructions = it }, l("Инструкции проекта", "Project instructions", "Інструкції проєкту"), lines = 3, limit = 8000)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    model.saveProject(item.copy(title = title.trim(), context = context, instructions = instructions)); editing = null
                }, enabled = title.isNotBlank()) { Text(l("Сохранить", "Save", "Зберегти")) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(l("Отмена", "Cancel", "Скасувати")) } })
    }
}