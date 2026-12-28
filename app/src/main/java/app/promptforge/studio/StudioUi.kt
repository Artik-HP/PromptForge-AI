package app.promptforge.studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What the studio shows. Both apps' states provide it, so the studio itself is written once. */
interface StudioUi {
    val concept: String
    val options: GenerationOptions
    val auto: Boolean
    val archive: Archive
    val projectId: String
    val interview: Interview?
    val repoAttachment: RepoAttachment?
    val catalog: List<Model>
    val hasKey: Boolean
    val loadingModels: Boolean
    val busy: Boolean
    val stage: Stage?
    val stream: String
    val failure: String?
    val master: MasterSpec
    /** A connected provider; without it the studio works offline. */
    val aiReady: Boolean get() = hasKey || !archive.settings.provider.openRouter
}

interface StudioActions {
    fun concept(text: String)
    fun options(options: GenerationOptions)
    fun autoMode()
    fun useProject(key: String)
    fun clearStudio()
    fun show(screen: Screen)
    fun interviewAnswer(question: String, answer: String)
    /** Questions found on the device. */
    fun clarify()
    /** Questions written by the model. */
    fun askQuestions()
    /** With AI, or by the offline engine. */
    fun create(ai: Boolean)
    fun runStage(stage: Stage)
    /** Repeats the action that failed: the questions, one stage or the whole run. */
    fun retry()
    fun pickModel(model: Model)
    fun saveDefaults()
    fun dismissFailure()
    fun master(spec: MasterSpec)
}

/** The studio's fields in the order they are used; the run buttons are [StudioRun]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioForm(ui: StudioUi, actions: StudioActions, lines: Int) {
    val options = ui.options
    val enabled = !ui.busy
    val expert = ui.archive.settings.expert
    val suggestion = remember(ui.concept) { suggestMode(ui.concept).takeIf { ui.concept.isNotBlank() } }
    var picking by remember { mutableStateOf(false) }
    if (picking) ModePicker(options.mode, { picking = false }, { actions.autoMode(); picking = false }) { mode ->
        actions.options(options.copy(mode = mode)); picking = false
    }
    ui.failure?.let { code -> FailureCard(code, enabled, { actions.create(false) }, actions::retry, actions::dismissFailure) }
    Panel {
        if (expert) {
            Section(l("Режим работы", "Mode", "Режим роботи"), help = HelpTopic.MODE)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Mode.entries.forEach { mode ->
                    FilterChip(selected = mode == options.mode, onClick = { actions.options(options.copy(mode = mode)) },
                        enabled = enabled, label = { Text(mode.title.local(), style = MaterialTheme.typography.labelMedium) })
                }
            }
            HorizontalDivider()
        }
        Field(ui.concept, actions::concept, l("Опишите задачу или вставьте промпт", "Describe the task or paste a prompt", "Опишіть завдання або вставте промпт"),
            lines = lines, maxLines = lines * 4, limit = Int.MAX_VALUE, enabled = enabled, help = HelpTopic.TASK)
        if (ui.concept.isBlank()) IdeaChips(enabled, actions::concept)
        else Text("${ui.concept.characters()} ${l("симв.", "chars", "симв.")} · ~${tokenEstimate(ui.concept)} ${l("ток.", "tokens", "ток.")}",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { actions.show(Screen.LIBRARY) }) { Text(l("Из шаблона", "Use template", "Із шаблону")) }
            if (ui.concept.isNotEmpty()) TextButton(onClick = actions::clearStudio, enabled = enabled) {
                Text(l("Очистить черновик", "Clear draft", "Очистити чернетку"))
            }
            builderScreen(options.mode)?.let { screen ->
                TextButton(onClick = {
                    if (options.mode == Mode.META && ui.master.blank) actions.master(ui.master.copy(kind = MasterKind.META))
                    actions.show(screen)
                }) { Text(l("Заполнить по полям", "Fill in a form", "Заповнити за полями")) }
            }
        }
        if (!expert) ModeHint(options, suggestion, ui.auto, { picking = true }, { actions.show(Screen.REPO) })
        ui.repoAttachment?.let { attachment ->
            Text(l("Материалы репозитория", "Repository material", "Матеріали репозиторію") + ": ${attachment.slug} · " +
                l("файлов", "files", "файлів") + " ${attachment.files.size} · ~${attachment.tokens} " + l("ток.", "tokens", "ток."),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Choice(l("Для какой нейросети", "Target AI", "Для якої нейромережі"), options.target, targets.map { it.name }, { it },
            enabled = enabled, help = HelpTopic.TARGET) { actions.options(options.copy(target = it)) }
        if (options.target == "Custom") Field(options.targetContext, { actions.options(options.copy(targetContext = it)) },
            l("Название и возможности цели", "Target name and capabilities", "Назва й можливості цілі"), lines = 2, limit = 3000,
            enabled = enabled, help = HelpTopic.TARGET_CONTEXT)
        if (ui.archive.projects.isNotEmpty()) {
            val none = l("Без проекта", "No project", "Без проєкту")
            val projects = mapOf("" to none) + ui.archive.projects.associate { it.id to it.title }
            Choice(l("Проект", "Project", "Проєкт"), projects[ui.projectId] ?: none, projects.keys.toList(), { projects.getValue(it) },
                enabled = enabled, help = HelpTopic.PROJECT, select = actions::useProject)
        }
    }
    TaskInsight(ui.concept, options, ui.interview, enabled, actions::clarify)
    ui.interview?.let { interview -> InterviewPanel(interview, enabled, actions::interviewAnswer) }
    if (ui.aiReady && (options.mode == Mode.INTERVIEW || options.questions)) OutlinedButton(onClick = actions::askQuestions,
        modifier = Modifier.fillMaxWidth(), enabled = enabled && ui.concept.isNotBlank()) {
        Text(if (ui.interview == null) l("Задать вопросы с помощью AI", "Ask questions with AI", "Поставити питання за допомогою AI")
            else l("Уточнить по ответам", "Ask follow-up questions", "Уточнити за відповідями"))
    }
    StudioOptions(options, ui.archive, ui.catalog, ui.aiReady, enabled, actions::options, actions::pickModel, { actions.show(Screen.SETTINGS) },
        actions::saveDefaults, actions::runStage)
}

@Composable
fun StudioRun(ui: StudioUi, actions: StudioActions) = CreateBar(ui.options, ui.archive.settings.provider, ui.aiReady,
    !ui.busy && !ui.loadingModels && ui.concept.isNotBlank(), actions::create) { actions.show(Screen.SETTINGS) }

/** A paid run may be followed by one repair request; the consent dialog names its price too. */
@Composable
fun repairNote(plan: GenerationPlan): String {
    val price = remember(plan) { GenerationEngine().repairEstimate(plan) } ?: return ""
    return "\n\n" + l("Если ответ потеряет ваши данные, возможен один запрос на исправление", "If the answer loses your data, one repair request may follow",
        "Якщо відповідь втратить ваші дані, можливий один запит на виправлення") +
        ": ≈ USD " + price.setScale(6, java.math.RoundingMode.UP).stripTrailingZeros().toPlainString() + ", " + l("в пределах бюджета.", "within the budget.", "у межах бюджету.")
}

/** Variants of a prompt that returned several, or none. */
fun variantsOf(base: Prompt, body: String, format: Format): List<String> =
    if (base.mode != Mode.VARIANTS) emptyList()
    else splitVariants(runCatching { PromptFiles.export(base.copy(body = body, format = format), Format.TEXT) }.getOrDefault(body))
        .takeIf { it.size > 1 }.orEmpty()

@Composable
private fun <T> PickDialog(title: String, items: List<T>, heading: @Composable (Int, T) -> String, text: (T) -> String, dismiss: () -> Unit, pick: (Int, T) -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        LazyColumn(Modifier.heightIn(max = 450.dp)) {
            items(items.size) { index ->
                val item = items[index]
                Column(Modifier.fillMaxWidth().clickable { pick(index, item) }.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(heading(index, item), fontWeight = FontWeight.SemiBold)
                    Text(text(item).take(150), maxLines = 3, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text(l("Закрыть", "Close", "Закрити")) } })
}

@Composable
fun VariantsDialog(variants: List<String>, dismiss: () -> Unit, open: (String, Int) -> Unit) =
    PickDialog(l("Выберите вариант", "Choose a variant", "Виберіть варіант"), variants,
        { index, text -> "${index + 1} · ~${tokenEstimate(text)} " + l("ток.", "tokens", "ток.") }, { it }, dismiss) { index, text -> open(text, index + 1) }

@Composable
fun RevisionsDialog(revisions: List<Revision>, dismiss: () -> Unit, load: (Revision) -> Unit) =
    PickDialog(l("Предыдущие редакции", "Previous revisions", "Попередні редакції"), revisions,
        { _, revision -> displayTime(revision.time) }, { it.body }, dismiss) { _, revision -> load(revision) }

@Composable
fun ExportDialog(dismiss: () -> Unit, export: (Format) -> Unit) = AlertDialog(onDismissRequest = dismiss,
    title = { Text(l("Формат файла", "File format", "Формат файлу")) },
    text = {
        Column {
            listOf(Format.TEXT, Format.MARKDOWN, Format.JSON, Format.YAML, Format.XML).forEach { format ->
                TextButton(onClick = { dismiss(); export(format) }) { Text(format.name) }
            }
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text(l("Отмена", "Cancel", "Скасувати")) } })

/** The part of "More" that is the same in both apps; [open] functions keep the platform's own navigation. */
fun editorEntries(prompt: Prompt, saved: Boolean, revisions: Int, variants: Int, enabled: Boolean, export: () -> Unit, refine: () -> Unit,
                  regenerate: () -> Unit, compare: () -> Unit, history: () -> Unit, openVariant: () -> Unit, favorite: () -> Unit): List<MenuEntry> {
    val text = prompt.body.isNotBlank()
    return listOf(
        MenuEntry(label("Доработать в студии", "Refine in studio", "Доопрацювати у студії"),
            label("Перенести текст в студию и улучшить его с AI или без.", "Move the text to the studio and improve it with or without AI.", "Перенести текст у студію й поліпшити його з AI чи без."), enabled && text, refine),
        MenuEntry(label("Повторить по исходнику", "Regenerate from original", "Повторити за оригіналом"),
            label("Вернуться к первой идее с теми же настройками.", "Go back to the first idea with the same settings.", "Повернутися до першої ідеї з тими самими налаштуваннями."),
            enabled && prompt.original.isNotBlank(), regenerate),
        MenuEntry(label("Открыть вариант", "Open a variant", "Відкрити варіант"),
            label("Вынести один из вариантов ($variants) в отдельный промпт.", "Move one of the variants ($variants) into its own prompt.", "Винести один із варіантів ($variants) в окремий промпт."),
            enabled && variants > 0, openVariant),
        MenuEntry(label("Сравнить", "Compare", "Порівняти"),
            label("Показать, что изменилось с исходной идеи или прошлой версии.", "Show what changed since the idea or an earlier version.", "Показати, що змінилося з початкової ідеї чи минулої версії."), text, compare),
        MenuEntry(label("Версии ($revisions)", "Revisions ($revisions)", "Версії ($revisions)"),
            label("Вернуть текст одной из сохранённых редакций.", "Bring back a saved earlier text.", "Повернути текст однієї зі збережених редакцій."), enabled && revisions > 0, history),
        MenuEntry(label("Экспорт", "Export", "Експорт"),
            label("Сохранить файл TXT, MD, JSON, YAML или XML.", "Save a TXT, MD, JSON, YAML or XML file.", "Зберегти файл TXT, MD, JSON, YAML або XML."), text, export),
        MenuEntry(if (prompt.favorite) label("Убрать из избранного", "Remove favorite", "Вилучити з обраного") else label("В избранное", "Favorite", "До обраного"),
            label("Избранные промпты быстро находятся в истории.", "Favorites are easy to find in history.", "Обрані промпти швидко знаходяться в історії."), enabled && saved, favorite)
    )
}
