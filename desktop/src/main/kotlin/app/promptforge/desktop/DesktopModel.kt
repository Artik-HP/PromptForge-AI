package app.promptforge.desktop

import app.promptforge.studio.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path

data class DesktopProposal(val plan: GenerationPlan, val estimate: BigDecimal)

/** A confirmation the user must accept before something is replaced or deleted. */
data class Pending(val title: Label, val body: Label, val action: Label, val accept: () -> Unit)

data class DesktopState(
    val screen: Screen = Screen.STUDIO,
    val ready: Boolean = false,
    val archive: Archive = Archive(),
    val concept: String = "",
    val options: GenerationOptions = GenerationOptions(),
    val interview: Interview? = null,
    val editor: EditorState? = null,
    val master: MasterSpec = MasterSpec(),
    val app: AppSpec = AppSpec(),
    val chat: List<ChatTurn> = emptyList(),
    val assistInput: String = "",
    val assistContext: AssistContext = AssistContext.NONE,
    val catalog: List<Model> = emptyList(),
    val catalogEndpoint: String = "",
    val catalogTime: Long = 0,
    val hasKey: Boolean = false,
    val loadingModels: Boolean = false,
    val busy: Boolean = false,
    val stage: Stage? = null,
    val stream: String = "",
    val proposal: DesktopProposal? = null,
    val assistProposal: AssistPlan? = null,
    val confirm: Pending? = null,
    val fill: Pair<Template, List<String>>? = null,
    val status: String? = null
)

/**
 * State holder of the Windows app. Planning, pricing, consent and formatting come from the shared
 * engines; this class only adds files, DPAPI keys and the desktop flow.
 */
class DesktopModel(
    private val store: DesktopStore = DesktopStore(),
    private val keys: DesktopKeys = DesktopKeys(store.directory),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val providerFactory: (ProviderProfile, String?) -> AiProvider = { profile, key -> ChatApi(profile, key) }
) {
    private val state = MutableStateFlow(DesktopState())
    val ui = state.asStateFlow()
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val engine = GenerationEngine()
    private val assistant = AssistantEngine()
    private var job: Job? = null
    private var draftSave: Job? = null

    init {
        scope.launch {
            val (archive, archiveLost) = withContext(io) { store.readArchive() }
            val (drafts, draftsLost) = withContext(io) { store.readDrafts() }
            state.update {
                it.copy(ready = true, archive = archive, concept = drafts.concept, options = drafts.options ?: archive.settings.options,
                    interview = drafts.interview, editor = drafts.editor, master = drafts.master, app = drafts.app, chat = drafts.chat,
                    status = if (archiveLost || draftsLost) "storage_recovered" else null)
            }
            refreshKey()
        }
    }

    fun status(code: String?) = state.update { it.copy(status = code) }
    fun show(screen: Screen) = state.update { it.copy(screen = screen) }
    fun dismissConfirm() = state.update { it.copy(confirm = null) }
    fun acceptConfirm() { ui.value.confirm?.let { dismissConfirm(); it.accept() } }
    private fun ask(title: Label, body: Label, action: Label, accept: () -> Unit) =
        state.update { it.copy(confirm = Pending(title, body, action, accept)) }

    // Persistence
    private fun changeArchive(change: (Archive) -> Archive) {
        val archive = state.updateAndGet { it.copy(archive = change(it.archive)) }.archive
        scope.launch { safely { withContext(io) { store.writeArchive(archive) } } }
    }
    private fun changeDrafts(change: (DesktopState) -> DesktopState) {
        state.update(change)
        if (!ui.value.ready) return
        draftSave?.cancel()
        draftSave = scope.launch {
            delay(400)
            safely { val drafts = snapshot(); withContext(io) { store.writeDrafts(drafts) } }
        }
    }
    private fun snapshot() = ui.value.let {
        DesktopDrafts(it.concept, it.options, "", it.interview, it.editor, it.master, it.chat, it.app)
    }
    /** Called when the window closes: writes drafts on the calling thread. */
    fun flush() {
        draftSave?.cancel()
        if (ui.value.ready) runCatching { store.writeDrafts(snapshot()) }
    }

    // Studio
    fun concept(text: String) {
        if (text.length > MAX_TEXT) { status("text_limit"); return }
        changeDrafts { it.copy(concept = text, interview = it.interview.takeIf { _ -> sameInterviewTask(it.concept, text) }) }
    }
    fun options(options: GenerationOptions) = changeDrafts {
        it.copy(options = options, interview = it.interview.takeIf { _ -> it.options.sameInterviewScope(options) })
    }
    fun interviewAnswer(question: String, answer: String) {
        if (answer.length > 3000) { status("context_limit"); return }
        changeDrafts {
            it.copy(interview = it.interview?.let { session ->
                session.copy(answers = session.answers.filterNot { pair -> pair.first == question } + (question to answer))
            })
        }
    }
    /** Replaces the studio text, asking first when other text would be lost. */
    fun toStudio(text: String, options: GenerationOptions = ui.value.options) {
        val current = ui.value
        if (current.busy) { status("busy"); return }
        val load = { changeDrafts { it.copy(concept = text, options = options, interview = null, screen = Screen.STUDIO) } }
        if (current.concept.isNotBlank() && current.concept != text) ask(
            label("Заменить черновик?", "Replace draft?", "Замінити чернетку?"),
            label("В студии уже есть текст. Он будет заменён новым.", "The studio already has text. It will be replaced.", "У студії вже є текст. Його буде замінено."),
            label("Заменить", "Replace", "Замінити"), load)
        else load()
    }
    fun clearStudio() = ask(label("Очистить черновик?", "Clear draft?", "Очистити чернетку?"),
        label("Текст черновика будет удалён.", "The draft text will be deleted.", "Текст чернетки буде видалено."),
        label("Очистить", "Clear", "Очистити")) { changeDrafts { it.copy(concept = "", interview = null) } }

    private fun DesktopState.requireCatalog() {
        val selected = archive.settings.provider
        require(!selected.openRouter || hasKey) { "key_missing" }
        require(catalogEndpoint == connection(selected) && System.currentTimeMillis() - catalogTime <= 1_800_000) { "catalog_required" }
    }

    fun prepare(questions: Boolean) {
        if (job?.isActive == true) return
        try {
            val current = ui.value
            current.requireCatalog()
            val settings = current.archive.settings
            val input = GenerationInput(current.concept, current.options, settings.provider, settings.instructions,
                category = current.archive.categories.firstOrNull { it.id == current.options.category },
                answers = current.interview?.answered.orEmpty(), openQuestions = current.interview?.open.orEmpty())
            val plan = engine.plan(input, current.catalog, questions)
            require(engine.estimate(plan.copy(stages = plan.stages.take(1))) <= plan.budget) { "budget_exceeded" }
            val proposal = DesktopProposal(plan, engine.estimate(plan))
            if (plan.paid) state.update { it.copy(proposal = proposal) } else generate(proposal, false)
        } catch (error: Exception) {
            status(code(error))
        }
    }
    fun dismissProposal() = state.update { it.copy(proposal = null) }
    fun approve() {
        val proposal = ui.value.proposal ?: return
        dismissProposal()
        generate(proposal, true)
    }
    fun cancel() { job?.cancel() }

    private fun generate(proposal: DesktopProposal, approved: Boolean) = launchRun {
        val plan = proposal.plan
        val key = withContext(io) { keys.get(plan.input.profile) }
        val value = try {
            withTimeout(360_000) {
                engine.run(plan, providerFactory(plan.input.profile, key), approved, { stage, chunk ->
                    state.update { it.copy(stage = stage, stream = if (chunk == null) "" else (it.stream + chunk).takeLast(12_000)) }
                }, { record -> withContext(NonCancellable) { addUsage(record) } })
            }
        } catch (error: StrictLimitError) {
            // Already paid for: offer it unsaved instead of discarding it.
            if (ui.value.editor?.dirty == true) throw error
            openEditor(plan.input.record(error.body), uncommitted = true)
            status("strict_kept")
            return@launchRun
        }
        if (value.questions.isNotEmpty()) {
            changeDrafts { it.copy(interview = it.interview.merge(value.questions), screen = Screen.STUDIO) }
            return@launchRun
        }
        val prompt = plan.input.record(value.body).copy(notes = value.notes, estimatedSavings = value.estimatedSavings)
        changeArchive { it.copy(prompts = listOf(prompt) + it.prompts) }
        if (ui.value.editor?.dirty == true) status("generated_kept_draft")
        else { openEditor(prompt); status("generated") }
    }

    private fun GenerationInput.record(body: String) = Prompt(
        title = titleOf(original), original = original, body = body, format = options.format, mode = options.mode,
        category = options.category, generationOptions = options
    )

    private fun addUsage(record: UsageRecord) = changeArchive { it.copy(usage = listOf(record) + it.usage) }

    /** One network run at a time; shared by generation and the assistant. */
    private fun launchRun(stage: Stage? = null, block: suspend CoroutineScope.() -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            state.update { it.copy(busy = true, stage = stage, stream = "", status = null) }
            try {
                block()
            } catch (_: TimeoutCancellationException) {
                status("timeout")
            } catch (_: CancellationException) {
                status("cancelled")
            } catch (error: Exception) {
                status(code(error))
            } finally {
                state.update { it.copy(busy = false, stage = null, stream = "") }
            }
        }
    }

    // Editor
    fun openEditor(prompt: Prompt, uncommitted: Boolean = ui.value.archive.prompts.none { it.id == prompt.id }) {
        val current = ui.value
        val open = { changeDrafts { it.copy(editor = EditorState(prompt, prompt.title, prompt.body, prompt.format, uncommitted), screen = Screen.EDITOR) } }
        if (current.editor?.dirty == true && current.editor.base.id != prompt.id) ask(
            label("Заменить черновик редактора?", "Replace editor draft?", "Замінити чернетку редактора?"),
            label("Несохранённые правки будут отброшены.", "Unsaved edits will be discarded.", "Незбережені правки буде відкинуто."),
            label("Отбросить и открыть", "Discard and open", "Відкинути й відкрити"), open)
        else if (current.editor?.base?.id == prompt.id) show(Screen.EDITOR)
        else open()
    }
    fun newPrompt() = openEditor(Prompt(title = "", body = ""), uncommitted = true)
    fun editor(change: (EditorState) -> EditorState) {
        val next = ui.value.editor?.let(change) ?: return
        if (next.body.length > MAX_TEXT) { status("text_limit"); return }
        changeDrafts { it.copy(editor = next) }
    }
    fun discardEditor() = changeDrafts { it.copy(editor = it.editor?.let { e -> EditorState(e.base, e.base.title, e.base.body, e.base.format, e.uncommitted) }) }
    fun saveEditor() {
        val edit = ui.value.editor ?: return
        try {
            require(edit.body.isNotBlank()) { "empty_input" }
            require(edit.title.isNotBlank()) { "title_required" }
            PromptFiles.validate(edit.body, edit.format)
            val latest = ui.value.archive.prompts.firstOrNull { it.id == edit.base.id } ?: edit.base
            val saved = latest.revise(edit.title.trim().take(120), edit.body, edit.format, latest.projectId)
            changeArchive { archive -> archive.copy(prompts = listOf(saved) + archive.prompts.filterNot { it.id == saved.id }) }
            changeDrafts { it.copy(editor = EditorState(saved, saved.title, saved.body, saved.format)) }
            status("saved")
        } catch (error: Exception) {
            status(code(error))
        }
    }
    fun tidyEditor() = editor { it.copy(body = tidyPrompt(it.body, it.format)) }
    fun editorTemplate() {
        val edit = ui.value.editor ?: return
        if (edit.body.isBlank()) return
        changeArchive { it.copy(templates = it.templates + Template(title = edit.title.ifBlank { titleOf(edit.body) }.take(120), body = edit.body, category = edit.base.category)) }
        status("template_added")
    }

    // History
    fun favorite(prompt: Prompt) = changeArchive { archive ->
        archive.copy(prompts = archive.prompts.map { if (it.id == prompt.id) it.copy(favorite = !it.favorite) else it })
    }
    fun duplicate(prompt: Prompt, suffix: String) {
        val now = System.currentTimeMillis()
        val copy = prompt.copy(id = id(), title = prompt.title.take(120 - suffix.length) + suffix, favorite = false,
            revisions = emptyList(), created = now, updated = now)
        changeArchive { it.copy(prompts = listOf(copy) + it.prompts) }
        status("duplicated")
    }
    fun deletePrompt(prompt: Prompt) = ask(label("Удалить промпт?", "Delete prompt?", "Видалити промпт?"),
        label(prompt.title, prompt.title, prompt.title), label("Удалить", "Delete", "Видалити")) {
        changeArchive { archive -> archive.copy(prompts = archive.prompts.filterNot { it.id == prompt.id }) }
        if (ui.value.editor?.base?.id == prompt.id) changeDrafts { it.copy(editor = null) }
        status("deleted")
    }

    // Templates
    fun useTemplate(template: Template) {
        val variables = try { templateVariables(template.body) } catch (error: Exception) { status(code(error)); return }
        if (variables.isEmpty()) toStudio(template.body, ui.value.options.copy(category = template.category))
        else state.update { it.copy(fill = template to variables) }
    }
    fun dismissFill() = state.update { it.copy(fill = null) }
    fun applyFill(values: Map<String, String>) {
        val (template, _) = ui.value.fill ?: return
        try {
            val body = fillTemplate(template.body, values)
            dismissFill()
            toStudio(body, ui.value.options.copy(category = template.category))
        } catch (error: Exception) {
            status(code(error))
        }
    }
    fun saveTemplate(template: Template) {
        changeArchive { archive -> archive.copy(templates = archive.templates.filterNot { it.id == template.id } + template) }
        status("saved")
    }
    fun deleteTemplate(template: Template) = ask(label("Удалить шаблон?", "Delete template?", "Видалити шаблон?"),
        label(template.title, template.title, template.title), label("Удалить", "Delete", "Видалити")) {
        changeArchive { archive -> archive.copy(templates = archive.templates.filterNot { it.id == template.id }) }
    }

    // Master prompt builder
    fun master(spec: MasterSpec) = changeDrafts { it.copy(master = spec) }
    private val masterMode get() = if (ui.value.master.kind == MasterKind.META) Mode.META else Mode.MASTER
    fun openMaster(text: String) = openEditor(Prompt(title = titleOf(text), body = text, mode = masterMode), uncommitted = true)
    fun refineMaster(text: String) = toStudio(text, ui.value.options.copy(mode = masterMode))

    // App from scratch
    fun app(spec: AppSpec) = changeDrafts { it.copy(app = spec) }
    fun openApp(text: String) = openEditor(Prompt(title = titleOf(text), body = text, mode = Mode.BLUEPRINT, category = "code"), uncommitted = true)
    fun refineApp(text: String) = toStudio(text, ui.value.options.copy(mode = Mode.BLUEPRINT, category = "code"))
    fun saveAppPhases() {
        try {
            val (project, prompts) = appRecords(ui.value.app, ui.value.archive.settings.language)
            changeArchive { it.copy(projects = it.projects + project, prompts = prompts + it.prompts) }
            status("phases_saved")
        } catch (error: Exception) {
            status(code(error))
        }
    }
    fun masterTemplate(text: String) {
        changeArchive { it.copy(templates = it.templates + Template(title = titleOf(text).ifBlank { "Master prompt" }, body = text)) }
        status("template_added")
    }

    // Assistant
    fun assistInput(text: String) {
        if (text.length <= MAX_QUESTION) state.update { it.copy(assistInput = text) } else status("question_limit")
    }
    fun assistContext(context: AssistContext) = state.update { it.copy(assistContext = context) }
    fun askAssistant() {
        if (job?.isActive == true) return
        try {
            val current = ui.value
            current.requireCatalog()
            val text = when (current.assistContext) {
                AssistContext.NONE -> ""
                AssistContext.STUDIO -> current.concept
                AssistContext.EDITOR -> current.editor?.body.orEmpty()
            }
            val settings = current.archive.settings
            val plan = assistant.plan(current.assistInput, current.chat, current.assistContext, text,
                settings.provider, current.catalog, current.options, settings.language)
            if (plan.paid) state.update { it.copy(assistProposal = plan) } else answer(plan, false)
        } catch (error: Exception) {
            status(code(error))
        }
    }
    fun dismissAssist() = state.update { it.copy(assistProposal = null) }
    fun approveAssist() {
        val plan = ui.value.assistProposal ?: return
        dismissAssist()
        answer(plan, true)
    }
    private fun answer(plan: AssistPlan, approved: Boolean) = launchRun(Stage.ASSIST) {
        val key = withContext(io) { keys.get(plan.profile) }
        val reply = withTimeout(180_000) {
            assistant.run(plan, providerFactory(plan.profile, key), approved,
                { chunk -> state.update { it.copy(stream = (it.stream + chunk).takeLast(12_000)) } },
                { record -> withContext(NonCancellable) { addUsage(record) } })
        }
        changeDrafts {
            it.copy(chat = (it.chat + ChatTurn(true, plan.question) + ChatTurn(false, reply)).takeLast(MAX_CHAT_TURNS),
                assistInput = if (it.assistInput.trim() == plan.question) "" else it.assistInput)
        }
    }
    fun clearChat() = ask(label("Очистить чат?", "Clear chat?", "Очистити чат?"),
        label("Сообщения помощника будут удалены.", "Assistant messages will be deleted.", "Повідомлення помічника буде видалено."),
        label("Очистить", "Clear", "Очистити")) { changeDrafts { it.copy(chat = emptyList()) } }
    fun replyToEditor(reply: String) {
        val body = proposedPrompt(reply) ?: reply
        openEditor(Prompt(title = titleOf(body), body = body), uncommitted = true)
    }
    fun replyToStudio(reply: String) = toStudio(proposedPrompt(reply) ?: reply)

    // Settings and provider
    fun configure(change: (Settings) -> Settings) {
        val before = ui.value.archive.settings.provider
        changeArchive { it.copy(settings = change(it.settings)) }
        val after = ui.value.archive.settings.provider
        if (connection(before) != connection(after)) {
            state.update { it.copy(catalog = emptyList(), catalogEndpoint = "", hasKey = false) }
            scope.launch { refreshKey() }
        }
    }
    fun saveKey(key: String) = scope.launch {
        safely {
            require(!ui.value.busy) { "busy" }
            val profile = ui.value.archive.settings.provider
            withContext(io) { keys.put(profile, key.trim()) }
            refreshKey()
            status("saved")
        }
    }
    fun deleteKey() = ask(label("Удалить ключ?", "Delete key?", "Видалити ключ?"),
        label("Ключ будет удалён с этого компьютера.", "The key will be removed from this computer.", "Ключ буде видалено з цього комп’ютера."),
        label("Удалить", "Delete", "Видалити")) {
        scope.launch {
            safely {
                withContext(io) { keys.delete(ui.value.archive.settings.provider) }
                refreshKey()
                status("deleted")
            }
        }
    }
    private suspend fun refreshKey() {
        val profile = ui.value.archive.settings.provider
        val exists = withContext(io) { runCatching { keys.get(profile) != null }.getOrDefault(false) }
        state.update { if (connection(it.archive.settings.provider) == connection(profile)) it.copy(hasKey = exists) else it }
    }
    fun loadModels(check: Boolean) {
        if (ui.value.loadingModels) return
        val profile = ui.value.archive.settings.provider
        scope.launch {
            state.update { it.copy(loadingModels = true) }
            safely {
                val api = providerFactory(profile, withContext(io) { keys.get(profile) })
                if (check) api.check()
                val models = api.models()
                require(models.isNotEmpty()) { "model_missing" }
                state.update {
                    if (connection(it.archive.settings.provider) != connection(profile)) it
                    else it.copy(catalog = models, catalogEndpoint = connection(profile), catalogTime = System.currentTimeMillis())
                }
                status(if (check) "connection_ok" else "models_ok")
            }
            state.update { it.copy(loadingModels = false) }
        }
    }
    fun chooseModel(stage: Stage?, model: Model?) = configure { settings ->
        val profile = settings.provider
        val next = when {
            stage == null -> profile.copy(model = model?.id.orEmpty())
            model == null -> profile.copy(stageModels = profile.stageModels - stage)
            else -> profile.copy(stageModels = profile.stageModels + (stage to model.id))
        }
        settings.copy(providers = settings.providers.map { if (it.id == next.id) next else it })
    }

    // Files
    fun exportPrompt(format: Format, target: Path) = scope.launch {
        safely {
            val edit = ui.value.editor ?: return@safely
            val prompt = edit.base.copy(title = edit.title, body = edit.body, format = edit.format)
            val text = PromptFiles.export(prompt, format)
            withContext(io) { Files.writeString(target, text) }
            status("exported")
        }
    }
    fun importPrompt(source: Path) = scope.launch {
        safely {
            val prompt = withContext(io) {
                val content = Files.newInputStream(source).use { PromptFiles.read(it) }
                val format = PromptFiles.detect(source.fileName.toString())
                PromptFiles.validate(content, format)
                Prompt(title = source.fileName.toString().substringBeforeLast('.').take(120), body = content, format = format)
            }
            openEditor(prompt, uncommitted = true)
        }
    }
    fun exportBackup(target: Path) = scope.launch {
        safely {
            val text = PromptFiles.encodeArchive(ui.value.archive)
            withContext(io) { Files.writeString(target, text) }
            status("exported")
        }
    }
    fun importBackup(source: Path) = scope.launch {
        safely {
            val archive = withContext(io) { PromptFiles.decodeArchive(Files.newInputStream(source).use { PromptFiles.read(it) }) }
            ask(label("Восстановить данные?", "Restore data?", "Відновити дані?"),
                label("Копия заменит историю, шаблоны, настройки и статистику. Черновики останутся.",
                    "The backup replaces history, templates, preferences and statistics. Drafts stay.",
                    "Копія замінить історію, шаблони, налаштування та статистику. Чернетки залишаться."),
                label("Восстановить", "Restore", "Відновити")) {
                changeArchive { archive }
                state.update { it.copy(catalog = emptyList(), catalogEndpoint = "") }
                scope.launch { refreshKey() }
                status("restored")
            }
        }
    }
    fun eraseAll() = ask(label("Удалить все локальные данные?", "Delete all local data?", "Видалити всі локальні дані?"),
        label("История, шаблоны, черновики, чат, настройки и ключи будут удалены с компьютера.",
            "History, templates, drafts, chat, settings and keys will be deleted from this computer.",
            "Історію, шаблони, чернетки, чат, налаштування та ключі буде видалено з комп’ютера."),
        label("Удалить всё", "Delete everything", "Видалити все")) {
        if (ui.value.busy) { status("busy"); return@ask }
        draftSave?.cancel()
        scope.launch {
            safely {
                withContext(io) { keys.clear(); store.erase() }
                state.value = DesktopState(ready = true, status = "deleted")
            }
        }
    }

    private suspend fun safely(block: suspend () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            status(code(error))
        }
    }

    private fun connection(profile: ProviderProfile) = "${profile.id}:${profile.baseUrl}"
    private fun code(error: Exception): String = when (error) {
        is ProviderError -> error.code
        else -> error.message?.takeIf { it in errorLabels } ?: "operation_error"
    }
}
