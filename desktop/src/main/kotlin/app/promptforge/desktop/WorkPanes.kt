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

@Composable
fun StudioPane(ui: DesktopState, model: DesktopModel) {
    Column(Modifier.fillMaxSize()) {
        Page(Modifier.weight(1f)) {
            Heading(Screen.STUDIO.title.local(), l("Опишите задачу — получите готовый промпт.", "Describe a task and get a finished prompt.", "Опишіть завдання — отримайте готовий промпт."))
            if (ui.busy && ui.stage != Stage.ASSIST && ui.stream.isNotBlank()) Panel {
                Text(ui.stream.takeLast(2400), style = MaterialTheme.typography.bodySmall)
            }
            StudioForm(ui, model, lines = 6)
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ui.loadingModels) LinearProgressIndicator(Modifier.fillMaxWidth())
                StudioRun(ui, model)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorPane(ui: DesktopState, model: DesktopModel, window: Frame?) {
    val edit = ui.editor
    var exporting by remember { mutableStateOf(false) }
    var revisions by remember { mutableStateOf(false) }
    var variantsOpen by remember { mutableStateOf(false) }
    val enabled = !ui.busy
    val importTitle = l("Импорт файла", "Import file", "Імпорт файлу")
    val exportTitle = l("Экспорт", "Export", "Експорт")
    Page {
        Heading(Screen.EDITOR.title.local(), l("Проверьте промпт и скопируйте его в свою нейросеть.", "Check the prompt and copy it into your AI.", "Перевірте промпт і скопіюйте його у свою нейромережу."))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = model::newPrompt, enabled = enabled) { Text(l("Новый промпт", "New prompt", "Новий промпт")) }
            OutlinedButton(onClick = { chooseFile(window, importTitle, save = false)?.let(model::importPrompt) }, enabled = enabled) { Text(importTitle) }
        }
        if (edit == null) {
            Panel { Text(l("Откройте промпт из истории или создайте новый.", "Open a prompt from history or create a new one.", "Відкрийте промпт з історії або створіть новий.")) }
            return@Page
        }
        val current = edit.base.copy(title = edit.title, body = edit.body, format = edit.format,
            favorite = ui.archive.prompts.firstOrNull { it.id == edit.base.id }?.favorite == true)
        val saved = remember(edit.base.revisions) { edit.base.revisions.filter { it.body.isNotBlank() } }
        val variants = remember(edit.base.mode, edit.format, edit.body) { variantsOf(edit.base, edit.body, edit.format) }
        Panel {
            if (edit.dirty) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l("Несохранённые правки", "Unsaved edits", "Незбережені правки"), Modifier.weight(1f), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium)
                if (!edit.uncommitted) TextButton(onClick = model::discardEditor, enabled = enabled) { Text(l("Сбросить правки", "Discard edits", "Скинути правки")) }
            }
            Field(edit.title, { next -> model.editor { it.copy(title = next) } }, l("Название", "Title", "Назва"), limit = 120, enabled = enabled)
            OutlinedTextField(edit.body, { next -> model.editor { it.copy(body = next) } }, Modifier.fillMaxWidth(),
                label = { Text(l("Текст промпта", "Prompt text", "Текст промпту")) }, minLines = 14, maxLines = 26, enabled = enabled,
                shape = RoundedCornerShape(14.dp), textStyle = MaterialTheme.typography.bodyMedium)
            Text("${edit.body.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(edit.body)} ${l("ток.", "tokens", "ток.")}",
                style = MaterialTheme.typography.labelMedium)
            EditorTools(edit.base, edit.title, edit.body, edit.format, enabled, edit.base.generationOptions?.target ?: ui.options.target,
                save = model::saveEditor, copy = { copyText(it); model.status("copied") },
                change = { value -> model.editor { it.copy(body = value) } }, addTemplate = model::editorTemplate,
                extra = editorEntries(current, ui.archive.prompts.any { it.id == edit.base.id }, saved.size, variants.size, enabled,
                    export = { exporting = true },
                    refine = { model.refine(current) },
                    regenerate = { model.regenerate(edit.base) }, compare = { model.show(Screen.COMPARE) },
                    history = { revisions = true }, openVariant = { variantsOpen = true }, favorite = { model.favorite(edit.base) }))
            Choice(l("Формат", "Format", "Формат"), edit.format.name, Format.entries, { it.name }, enabled = enabled, help = HelpTopic.FORMAT) { next -> model.editor { it.copy(format = next) } }
        }
        ResultCard(edit.base.copy(body = edit.body))
        if (revisions) RevisionsDialog(saved, { revisions = false }) { revision ->
            revisions = false
            model.loadRevision(revision)
        }
        if (variantsOpen) VariantsDialog(variants, { variantsOpen = false }) { text, number -> variantsOpen = false; model.openVariant(edit.base, text, number) }
        if (exporting) ExportDialog({ exporting = false }) { format ->
            val name = edit.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").take(70).ifBlank { "prompt" }
            chooseFile(window, exportTitle, save = true, name = "$name.${format.extension}")?.let { model.exportPrompt(format, it) }
        }
    }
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
        Heading(Screen.LIBRARY.title.local(), l("Готовые заготовки по категориям", "Starting points for different tasks", "Готові заготовки за категоріями"), help = HelpTopic.TEMPLATE)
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
                    Field(body, { body = it }, l("Текст шаблона", "Template text", "Текст шаблону"), lines = 6, help = HelpTopic.TEMPLATE)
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
            Section(l("AI-провайдер", "AI provider", "AI-провайдер"), help = HelpTopic.KEY)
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
            Field(instructions, { instructions = it }, l("Постоянные пользовательские инструкции", "Global prompt preferences", "Постійні користувацькі інструкції"), lines = 3, limit = 8000, help = HelpTopic.INSTRUCTIONS)
            TextButton(onClick = { model.configure { it.copy(instructions = instructions, options = ui.options) }; model.status("saved") }) {
                Text(l("Сохранить инструкции и параметры студии", "Save preferences and studio options", "Зберегти інструкції та параметри студії"))
            }
        }
        Panel {
            Section(l("Данные и конфиденциальность", "Data and privacy", "Дані та конфіденційність"), help = HelpTopic.BACKUP)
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
            "Контекст та інструкції проєкту додаються до кожного запуску студії, а промпти зберігаються в його історію."), help = HelpTopic.PROJECT)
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
                    Field(context, { context = it }, l("Контекст проекта", "Project context", "Контекст проєкту"), lines = 4, limit = 24_000, help = HelpTopic.PROJECT)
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