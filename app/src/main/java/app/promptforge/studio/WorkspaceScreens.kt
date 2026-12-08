package app.promptforge.studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryScreen(ui: UiState, model: StudioViewModel) {
    var query by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf<Mode?>(null) }
    var project by remember(ui.historyProjectId) { mutableStateOf(ui.historyProjectId ?: ui.projectId) }
    var category by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Prompt?>(null) }
    val language = LocalLanguage.current
    val all = l("Все", "All", "Усі")
    val projects = mapOf("" to all) + ui.archive.projects.associate { it.id to it.title }
    val names = mapOf("" to all) + (categories.map { it.key } + ui.archive.categories.map { it.id })
        .associateWith { categoryName(ui.archive, it, language) }
    val results = remember(ui.archive.prompts, query, favorites, mode, project, category) {
        ui.archive.prompts.filter {
            (query.isBlank() || it.title.contains(query, true) || it.body.contains(query, true) || it.original.contains(query, true)) &&
                (!favorites || it.favorite) && (mode == null || it.mode == mode) &&
                (project.isBlank() || it.projectId == project) && (category.isBlank() || it.category == category)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading(Screen.HISTORY.title.local(), l("Сохранённые промпты и редакции", "Saved prompts and revisions", "Збережені промпти й редакції")) }
        item {
            Panel {
                Field(query, { query = it }, l("Поиск по названию и тексту", "Search title and text", "Пошук за назвою й текстом"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(l("Режим", "Mode", "Режим"), mode?.title?.get(language) ?: all, listOf(null) + Mode.entries,
                        { it?.title?.get(language) ?: all }, Modifier.weight(1f)) { mode = it }
                    Choice(l("Категория", "Category", "Категорія"), names[category] ?: all, names.keys.toList(),
                        { names.getValue(it) }, Modifier.weight(1f)) { category = it }
                }
                if (projects.size > 1) Choice(l("Проект", "Project", "Проєкт"), projects[project] ?: all,
                    projects.keys.toList(), { projects.getValue(it) }) { project = it }
                FilterChip(favorites, { favorites = !favorites }, { Text(l("Избранное", "Favorites", "Обране")) })
            }
        }
        if (results.isEmpty()) item {
            Panel {
                Text(l("Промпты не найдены.", "No prompts found.", "Промпти не знайдено."))
                TextButton(onClick = { model.show(Screen.STUDIO) }) { Text(l("Открыть студию", "Open studio", "Відкрити студію")) }
            }
        }
        items(results, key = Prompt::id) { prompt ->
            Panel {
                Text(prompt.title, Modifier.fillMaxWidth().clickable { model.edit(prompt) },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(prompt.body, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                Text("${prompt.mode.title[language]} · ${displayTime(prompt.created)}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (prompt.updated != prompt.created) Text(l("Изменён", "Edited", "Змінено") + " · " + displayTime(prompt.updated),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    TextButton(onClick = { model.edit(prompt) }) { Text(l("Открыть", "Open", "Відкрити")) }
                    TextButton(onClick = { model.favorite(prompt) }, enabled = !ui.busy) {
                        Text(if (prompt.favorite) l("Убрать из избранного", "Unfavorite", "Вилучити з обраного") else l("В избранное", "Favorite", "До обраного"))
                    }
                    val suffix = l(" (копия)", " (copy)", " (копія)")
                    TextButton(onClick = { model.duplicate(prompt, suffix) }, enabled = !ui.busy) {
                        Text(l("Дублировать", "Duplicate", "Дублювати"))
                    }
                    TextButton(onClick = { deleting = prompt }, enabled = !ui.busy) { Text(l("Удалить", "Delete", "Видалити")) }
                }
            }
        }
    }
    deleting?.let { item ->
        val explanation = if (ui.recoverEditor()?.base?.id == item.id) "\n\n" +
            l("Будет удалён и черновик этого промпта.", "This also removes this prompt's editor draft.", "Чернетку цього промпту також буде видалено.") else ""
        Confirm(l("Удалить промпт?", "Delete prompt?", "Видалити промпт?"), item.title + explanation,
            l("Удалить", "Delete", "Видалити"), { deleting = null }) { model.delete("prompt", item.id); deleting = null }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(ui: UiState, model: StudioViewModel) {
    val language = LocalLanguage.current
    var query by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Template?>(null) }
    var deleting by remember { mutableStateOf<Template?>(null) }
    val all = l("Все", "All", "Усі")
    val names = mapOf("" to all) + (categories.map { it.key } + ui.archive.categories.map { it.id })
        .associateWith { categoryName(ui.archive, it, language) }
    val saved = ui.archive.templates.associateBy { it.id }
    val compactId = "seed-token-efficient"
    val compact = Template(
        id = compactId,
        title = l("Короткий и точный промпт", "Short, precise prompt", "Стислий і точний промпт"),
        body = l(
            "Составь короткий рабочий промпт по задаче ниже. Сохрани цель, входные данные, ограничения, формат результата и критерии проверки. Удали повторы и очевидные шаги. Добавь пример, только если без него возможна ошибка. Верни только итоговый промпт.\n\nЗадача\n{{задача}}",
            "Turn the task below into a short, actionable prompt. Keep the goal, inputs, constraints, output format and checks. Remove repetition and obvious steps. Include an example only if it prevents an error. Return only the prompt.\n\nTask\n{{task}}",
            "Склади стислий робочий промпт за завданням нижче. Збережи мету, вхідні дані, обмеження, формат результату й критерії перевірки. Прибери повтори й очевидні кроки. Додай приклад, лише якщо він запобігає помилці. Поверни лише підсумковий промпт.\n\nЗавдання\n{{завдання}}"
        ),
        favorite = saved[compactId]?.favorite ?: false
    )
    val builtIn = categories.map { item ->
        val key = "seed-${item.key}"
        Template(key, item.title[language], item.starter[language], item.key, saved[key]?.favorite ?: false)
    }
    val templates = (ui.archive.templates.filterNot { it.id.startsWith("seed-") } + compact + builtIn).filter {
        (!favorites || it.favorite) && (category.isBlank() || it.category == category) &&
            (query.isBlank() || it.title.contains(query, true) || it.body.contains(query, true))
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading(Screen.LIBRARY.title.local(), l("Готовые заготовки по категориям", "Starting points for different tasks", "Готові заготовки за категоріями")) }
        item {
            Panel {
                Field(query, { query = it }, l("Поиск шаблонов", "Search templates", "Пошук шаблонів"))
                Choice(l("Категория", "Category", "Категорія"), names[category] ?: all, names.keys.toList(), { names.getValue(it) }) { category = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(favorites, { favorites = !favorites }, { Text(l("Избранное", "Favorites", "Обране")) })
                    TextButton(onClick = { editing = Template(title = "", body = "", category = category.ifBlank { "general" }) }) {
                        Text(l("Новый шаблон", "New template", "Новий шаблон"))
                    }
                }
            }
        }
        if (templates.isEmpty()) item { Text(l("Шаблоны не найдены.", "No templates found.", "Шаблони не знайдено.")) }
        items(templates, key = Template::id) { template ->
            Panel {
                Section(template.title)
                Text(template.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { model.applyTemplate(template) }) { Text(l("В студию", "Use in studio", "До студії")) }
                    TextButton(onClick = { model.template(template.copy(favorite = !template.favorite)) }) {
                        Text(if (template.favorite) l("Убрать из избранного", "Unfavorite", "Вилучити з обраного") else l("В избранное", "Favorite", "До обраного"))
                    }
                    if (!template.id.startsWith("seed-")) {
                        TextButton(onClick = { editing = template }) { Text(l("Изменить", "Edit", "Змінити")) }
                        TextButton(onClick = { deleting = template }) { Text(l("Удалить", "Delete", "Видалити")) }
                    }
                }
            }
        }
    }
    editing?.let { item ->
        var title by remember(item.id) { mutableStateOf(item.title) }
        var body by remember(item.id) { mutableStateOf(item.body) }
        var key by remember(item.id) { mutableStateOf(item.category) }
        EditDialog(l("Шаблон", "Template", "Шаблон"), { editing = null }, title.isNotBlank() && body.isNotBlank(), {
            model.template(item.copy(title = title.trim(), body = body, category = key)); editing = null
        }) {
            Field(title, { title = it }, l("Название", "Title", "Назва"), limit = 120)
            Field(body, { body = it }, l("Текст шаблона", "Template text", "Текст шаблону"), lines = 4)
            Text(l("Для подстановки добавьте переменную, например {{аудитория}}.",
                "Use a variable such as {{audience}} for reusable text.", "Для підстановки додайте змінну, наприклад {{аудиторія}}."),
                style = MaterialTheme.typography.bodySmall)
            Choice(l("Категория", "Category", "Категорія"), names[key].orEmpty(), names.keys.filter { it.isNotBlank() },
                { names.getValue(it) }) { key = it }
        }
    }
    deleting?.let { item ->
        Confirm(l("Удалить шаблон?", "Delete template?", "Видалити шаблон?"), item.title,
            l("Удалить", "Delete", "Видалити"), { deleting = null }) { model.delete("template", item.id); deleting = null }
    }
}

@Composable
fun TemplateValuesDialog(
    fill: TemplateFill, dismiss: () -> Unit, apply: (Map<String, String>) -> Unit,
    action: String = l("Подставить в студию", "Apply to studio", "Підставити в студію")
) {
    var values by androidx.compose.runtime.saveable.rememberSaveable(fill.template.id) {
        mutableStateOf<List<String>>(ArrayList(List(fill.variables.size) { "" }))
    }
    val replacements = fill.variables.zip(values).toMap()
    val complete = values.all { it.isNotBlank() }
    val fits = remember(fill.template.body, values) { !complete || runCatching { fillTemplate(fill.template.body, replacements) }.isSuccess }
    AlertDialog(onDismissRequest = dismiss, properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(l("Переменные шаблона", "Template variables", "Змінні шаблону")) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(fill.template.title)
                fill.variables.forEachIndexed { index, name ->
                    Field(values[index], { next -> values = ArrayList(values).apply { this[index] = next } },
                        name, lines = 2, limit = MAX_TEMPLATE_VALUE)
                }
                if (!fits) Text(l("Подставленный текст слишком длинный.", "The filled template is too long.", "Підставлений текст задовгий."),
                    color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { apply(replacements) }, enabled = complete && fits) {
                Text(action)
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })
}

@Composable
fun EditDialog(title: String, dismiss: () -> Unit, enabled: Boolean, save: () -> Unit,
               content: @Composable ColumnScope.() -> Unit) {
    // An accidental tap outside must not throw away typed text.
    AlertDialog(onDismissRequest = dismiss, properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(title) }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }, confirmButton = { TextButton(onClick = save, enabled = enabled) { Text(l("Сохранить", "Save", "Зберегти")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectsScreen(ui: UiState, model: StudioViewModel) {
    var editing by remember { mutableStateOf<Project?>(null) }
    var deleting by remember { mutableStateOf<Project?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Heading(Screen.PROJECTS.title.local(),
                l("Промпты, контекст и инструкции для одной задачи", "Group prompts, context and instructions by task", "Промпти, контекст та інструкції для одного завдання"))
            Spacer(Modifier.height(12.dp))
            Button(onClick = { editing = Project(title = "") }) { Text(l("Новый проект", "New project", "Новий проєкт")) }
        }
        if (ui.archive.projects.isEmpty()) item { Panel { Text(l("Проектов пока нет.", "No projects yet.", "Проєктів ще немає.")) } }
        items(ui.archive.projects, key = Project::id) { project ->
            Panel {
                Section(project.title)
                Text(l("Промптов", "Prompts", "Промптів") + " · " + ui.archive.prompts.count { it.projectId == project.id })
                if (project.context.isNotBlank()) Text(project.context, maxLines = 3, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = { model.useProject(project.id) }, enabled = !ui.busy) { Text(l("В студию", "Open in studio", "До студії")) }
                    TextButton(onClick = { model.showProjectHistory(project.id) }) { Text(l("Промпты", "Prompts", "Промпти")) }
                    TextButton(onClick = { editing = project }) { Text(l("Изменить", "Edit", "Змінити")) }
                    TextButton(onClick = { deleting = project }, enabled = !ui.busy) { Text(l("Удалить", "Delete", "Видалити")) }
                }
            }
        }
    }
    editing?.let { item ->
        var title by remember(item.id) { mutableStateOf(item.title) }
        var context by remember(item.id) { mutableStateOf(item.context) }
        var instruction by remember(item.id) { mutableStateOf(item.instructions) }
        EditDialog(l("Проект", "Project", "Проєкт"), { editing = null }, title.isNotBlank(), {
            model.saveProject(item.copy(title = title.trim(), context = context, instructions = instruction)); editing = null
        }) {
            Field(title, { title = it }, l("Название", "Title", "Назва"), limit = 120)
            Field(context, { context = it }, l("Контекст проекта", "Project context", "Контекст проєкту"), lines = 3, limit = 24_000)
            Field(instruction, { instruction = it }, l("Инструкции проекта", "Project instructions", "Інструкції проєкту"), lines = 3, limit = 8000)
        }
    }
    deleting?.let { project ->
        Confirm(l("Удалить проект?", "Delete project?", "Видалити проєкт?"),
            l("Промпты проекта останутся в общей истории.", "The project's prompts will remain in history.", "Промпти проєкту залишаться в загальній історії."),
            l("Удалить", "Delete", "Видалити"), { deleting = null }) { model.delete("project", project.id); deleting = null }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompareScreen(ui: UiState, model: StudioViewModel) {
    val draft = ui.draft
    // Always compare what the editor holds now, not a copy taken when the screen was first opened.
    val prompt = ui.editor?.let { base ->
        if (draft == null) base else base.copy(title = draft.title, body = draft.text.text, format = draft.format)
    }
    val after = prompt?.body.orEmpty()
    val saved = ui.archive.prompts.firstOrNull { it.id == prompt?.id && it.body != after }
    val sources = mutableListOf<Pair<String, String>>()
    if (saved != null) sources += l("Сохранённый текст", "Saved text", "Збережений текст") to saved.body
    val original = prompt?.original.orEmpty()
    if (original.isNotBlank()) sources += l("Исходная идея", "Original idea", "Початкова ідея") to original
    prompt?.revisions?.filter { it.body.isNotBlank() }?.forEachIndexed { index, revision ->
        sources += l("Предыдущая версия", "Earlier version", "Попередня версія") + " ${index + 1} · ${displayTime(revision.time)}" to revision.body
    }
    if (sources.isEmpty()) sources += l("Пустой текст", "Empty text", "Порожній текст") to ""
    var source by remember(prompt?.id, after) { mutableIntStateOf(0) }
    val sourceIndex = source.coerceIn(sources.indices)
    val before = sources[sourceIndex].second
    val diff = remember(before, after) { comparePrompts(before, after) }
    val statuses = mapOf(DiffType.ADDED to l("Добавлено", "Added", "Додано"),
        DiffType.CHANGED to l("Изменено", "Changed", "Змінено"), DiffType.REMOVED to l("Удалено", "Removed", "Видалено"))
    val names = listOf(l("Различия", "Diff", "Відмінності"), l("До", "Before", "До"), l("После", "After", "Після"))
    var selected by remember(prompt?.id) { mutableIntStateOf(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Heading(Screen.COMPARE.title.local(), prompt?.title)
            if (prompt != null) {
                Choice(l("С чем сравнить", "Comparison baseline", "З чим порівняти"), sources[sourceIndex].first,
                    sources.indices.toList(), { sources[it].first }) { source = it }
                val estimate = remember(before, after) { "~${tokenEstimate(before)} → ~${tokenEstimate(after)}" }
                Text(l("Оценка токенов", "Estimated tokens", "Оцінка токенів") + " · " + estimate,
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEachIndexed { index, name -> FilterChip(selected == index, { selected = index }, { Text(name) }) }
                }
            }
        }
        if (prompt == null) item {
            Panel {
                Text(l("Выберите промпт в истории или редакторе.", "Choose a prompt in history or the editor.", "Виберіть промпт в історії або редакторі."))
                TextButton(onClick = { model.show(Screen.HISTORY) }) { Text(Screen.HISTORY.title.local()) }
            }
        } else if (selected == 0) {
            items(diff) { line ->
                val changed = line.type != DiffType.SAME
                if (changed) Panel {
                    Text(statuses.getValue(line.type), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (line.type != DiffType.ADDED) Text("− " + line.old, color = MaterialTheme.colorScheme.error)
                            if (line.type != DiffType.REMOVED) Text("+ " + line.new, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                } else SelectionContainer { Text(line.old, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        } else item { Panel { SelectionContainer { Text(if (selected == 1) before else after) } } }
    }
}

@Composable
fun AnalyticsScreen(ui: UiState) {
    val usage = ui.archive.usage
    val labels = listOf(l("Промпты", "Prompts", "Промпти"), l("AI-ответы", "AI responses", "AI-відповіді"))
    val input = usage.mapNotNull { it.promptTokens }.sumOf { it.toLong() }
    val output = usage.mapNotNull { it.completionTokens }.sumOf { it.toLong() }
    val cost = usage.mapNotNull { it.cost?.toBigDecimalOrNull() }.fold(BigDecimal.ZERO, BigDecimal::add)
    val savings = usage.mapNotNull { it.estimatedSavings }.sumOf { it.toLong() }
    val missing = usage.count { it.cost == null }
    val missingTokens = usage.count { it.promptTokens == null || it.completionTokens == null }
    Page {
        Heading(Screen.ANALYTICS.title.local(), l("Локальные данные о результатах и расходе", "Local output and usage data", "Локальні дані про результати й витрати"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Metric(labels[0], ui.archive.prompts.size.toString(), Modifier.weight(1f))
            Metric(labels[1], usage.size.toString(), Modifier.weight(1f))
        }
        Panel {
            Section(l("Расход", "Usage", "Витрати"), l("Статистика использует токены и стоимость из ответов API. Отменённые сетевые вызовы могут отсутствовать в отчёте.", "Usage uses tokens and costs returned by the API. Canceled network calls may be absent.", "Статистика використовує токени та вартість із відповідей API. Скасовані мережеві виклики можуть бути відсутні."))
            Text(l("Вход / выход", "Input / output", "Вхід / вихід") + " · $input / $output")
            Text(l("Стоимость по ответам", "Reported cost", "Вартість за відповідями") + " · ${cost.stripTrailingZeros().toPlainString()} USD")
            if (missing > 0) Text(l("Ответов без стоимости", "Responses without cost", "Відповідей без вартості") + " · $missing")
            if (missingTokens > 0) Text(l("Ответов без полного учёта токенов", "Responses without full token usage", "Відповідей без повного обліку токенів") + " · $missingTokens")
            Text(if (savings >= 0) l("Экономия токенов при оптимизации", "Tokens saved by optimization", "Економія токенів під час оптимізації") + " · ~$savings"
                else l("Рост объёма после оптимизации", "Size growth after optimization", "Зростання обсягу після оптимізації") + " · ~${-savings} " + l("ток.", "tokens", "ток."))
        }
        if (usage.isNotEmpty()) Panel {
            Section(l("Модели", "Models", "Моделі"))
            usage.groupingBy { "${it.provider} · ${it.model}" }.eachCount().entries.sortedByDescending { it.value }.forEach {
                Text("${it.key} · ${it.value}")
            }
        }
    }
}
