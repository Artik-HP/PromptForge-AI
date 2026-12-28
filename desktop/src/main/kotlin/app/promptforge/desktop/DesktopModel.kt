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
    val screen: Screen = Screen.HOME,
    val ready: Boolean = false,
    override val archive: Archive = Archive(),
    override val concept: String = "",
    override val options: GenerationOptions = GenerationOptions(),
    override val projectId: String = "",
    val historyProjectId: String? = null,
    override val auto: Boolean = true,
    override val repoAttachment: RepoAttachment? = null,
    val repoConsent: DesktopProposal? = null,
    val assistConsent: AssistPlan? = null,
    /** The first run stays open while it connects: a saved key alone must not close it. */
    val onboarding: Boolean = false,
    override val interview: Interview? = null,
    val editor: EditorState? = null,
    override val master: MasterSpec = MasterSpec(),
    val app: AppSpec = AppSpec(),
    val chat: List<ChatTurn> = emptyList(),
    val assistInput: String = "",
    val assistContext: AssistContext = AssistContext.NONE,
    override val catalog: List<Model> = emptyList(),
    val catalogEndpoint: String = "",
    val catalogTime: Long = 0,
    override val hasKey: Boolean = false,
    override val loadingModels: Boolean = false,
    override val busy: Boolean = false,
    override val stage: Stage? = null,
    override val stream: String = "",
    val proposal: DesktopProposal? = null,
    val assistProposal: AssistPlan? = null,
    val confirm: Pending? = null,
    val fill: Pair<Template, List<String>>? = null,
    val status: String? = null,
    /** Why the last AI run failed, while the studio offers to finish it offline. */
    override val failure: String? = null
) : StudioUi {
    val firstRun: Boolean get() = !archive.settings.onboarded && archive.prompts.isEmpty() && (!hasKey || onboarding)
}

/**
 * State holder of the Windows app. Planning, pricing, consent and formatting come from the shared
 * engines; this class only adds files, DPAPI keys and the desktop flow.
 */
class DesktopModel(
    private val store: DesktopStore = DesktopStore(),
    private val keys: DesktopKeys = DesktopKeys(store.directory),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val providerFactory: (ProviderProfile, String?) -> AiProvider = { profile, key -> ChatApi(profile, key) }
) : StudioActions {
    private val state = MutableStateFlow(DesktopState())
    val ui = state.asStateFlow()
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val engine = GenerationEngine()
    private val assistant = AssistantEngine()
    private var job: Job? = null
    private var draftSave: Job? = null
    /** Guards the files: every write takes the current state, so queued writes cannot finish in the wrong order. */
    private val disk = Any()
    @Volatile private var archiveDirty = false
    /** GitHub reading; maps live next to the workspace files, the token in DPAPI like provider keys. */
    val repo = RepoWorkbench(scope, RepoStore(store.directory.resolve("repos")), object : RepoWorkbench.TokenStore {
        override fun get() = keys.get(githubKeyProfile)
        override fun put(token: String) = keys.put(githubKeyProfile, token)
        override fun delete() = keys.delete(githubKeyProfile)
    }, { code -> status(code) })

    init {
        scope.launch {
            val (archive, archiveLost) = withContext(io) { store.readArchive() }
            val (drafts, draftsLost) = withContext(io) { store.readDrafts() }
            state.update {
                it.copy(ready = true, archive = archive, concept = drafts.concept, options = drafts.options ?: archive.settings.options,
                    projectId = drafts.projectId.takeIf { key -> archive.projects.any { project -> project.id == key } }.orEmpty(),
                    auto = drafts.auto, repoAttachment = drafts.repo.takeIf { _ -> drafts.concept.isNotBlank() },
                    interview = drafts.interview, editor = drafts.editor, master = drafts.master, app = drafts.app, chat = drafts.chat,
                    status = if (archiveLost || draftsLost) "storage_recovered" else null)
            }
            refreshKey()
        }
    }

    fun status(code: String?) = state.update { it.copy(status = code) }
    override fun show(screen: Screen) = state.update { it.copy(screen = screen, historyProjectId = null) }
    fun showProjectHistory(projectId: String?) = state.update { it.copy(screen = Screen.HISTORY, historyProjectId = projectId) }
    fun dismissConfirm() = state.update { it.copy(confirm = null) }
    fun acceptConfirm() { ui.value.confirm?.let { dismissConfirm(); it.accept() } }
    private fun ask(title: Label, body: Label, action: Label, accept: () -> Unit) =
        state.update { it.copy(confirm = Pending(title, body, action, accept)) }

    // Persistence
    private fun changeArchive(change: (Archive) -> Archive) {
        state.update { it.copy(archive = change(it.archive)) }
        archiveDirty = true
        scope.launch { safely { withContext(io) { writeArchive() } } }
    }
    private fun writeArchive() = synchronized(disk) {
        if (!archiveDirty) return@synchronized
        archiveDirty = false
        try { store.writeArchive(ui.value.archive) } catch (error: Exception) { archiveDirty = true; throw error }
    }
    private fun changeDrafts(change: (DesktopState) -> DesktopState) {
        state.update(change)
        if (!ui.value.ready) return
        draftSave?.cancel()
        draftSave = scope.launch {
            delay(400)
            safely { withContext(io) { writeDrafts() } }
        }
    }
    private fun snapshot() = ui.value.let {
        DesktopDrafts(it.concept, it.options, it.projectId, it.interview, it.editor, it.master, it.chat, it.app, it.auto, it.repoAttachment)
    }
    private fun writeDrafts() = synchronized(disk) { store.writeDrafts(snapshot()) }
    /** Called when the window closes: writes everything still unsaved on the calling thread. */
    fun flush() {
        draftSave?.cancel()
        if (!ui.value.ready) return
        runCatching { writeArchive() }
        runCatching { writeDrafts() }
    }

    // Studio
    override fun concept(text: String) {
        if (text.length > MAX_TEXT) { status("text_limit"); return }
        changeDrafts {
            val options = if (it.auto) it.options.withSuggestion(suggestMode(text)) else it.options
            it.copy(concept = text, options = options, failure = null, repoAttachment = it.repoAttachment.takeIf { _ -> text.isNotBlank() },
                interview = it.interview.takeIf { _ -> sameInterviewTask(it.concept, text) && it.options.sameInterviewScope(options) })
        }
    }
    /** A mode or kind the user picks by hand ends the automatic choice. */
    override fun options(options: GenerationOptions) = changeDrafts {
        it.copy(options = options, auto = it.auto && options.mode == it.options.mode && options.kind == it.options.kind,
            interview = it.interview.takeIf { _ -> it.options.sameInterviewScope(options) })
    }
    override fun autoMode() = changeDrafts {
        val suggestion = suggestMode(it.concept)
        val options = it.options.copy(mode = suggestion.mode, kind = suggestion.kind)
        it.copy(auto = true, options = options, interview = it.interview.takeIf { _ -> it.options.sameInterviewScope(options) })
    }
    fun home(action: HomeAction) = when (action) {
        HomeAction.WRITE -> changeDrafts {
            it.copy(screen = Screen.STUDIO, auto = true,
                options = if (it.concept.isBlank()) it.options.copy(mode = Mode.CREATE, kind = PromptKind.AUTO) else it.options)
        }
        HomeAction.IMPROVE -> changeDrafts {
            it.copy(screen = Screen.STUDIO, auto = false, options = it.options.copy(mode = Mode.IMPROVE, kind = PromptKind.AUTO),
                interview = it.interview.takeIf { _ -> it.options.mode == Mode.IMPROVE })
        }
        HomeAction.REPO -> show(Screen.REPO)
        HomeAction.APP -> show(Screen.APP)
        HomeAction.ASSISTANT -> show(Screen.ASSISTANT)
    }
    /** The project gives context to the next runs and keeps their prompts in its history. */
    override fun useProject(key: String) = changeDrafts { it.copy(projectId = key.takeIf { id -> it.archive.projects.any { p -> p.id == id } }.orEmpty()) }
    override fun interviewAnswer(question: String, answer: String) {
        if (answer.length > 3000) { status("context_limit"); return }
        changeDrafts {
            it.copy(interview = it.interview?.let { session ->
                session.copy(answers = session.answers.filterNot { pair -> pair.first == question } + (question to answer))
            })
        }
    }
    /** Replaces the studio text, asking first when other text would be lost. */
    fun toStudio(text: String, options: GenerationOptions = ui.value.options, attachment: RepoAttachment? = null, projectId: String? = null,
        /** False when the mode was chosen on purpose and typing must not switch it. */
        auto: Boolean = true) {
        val current = ui.value
        if (current.busy) { status("busy"); return }
        val load = { changeDrafts { it.copy(concept = text, options = options, interview = null, screen = Screen.STUDIO,
            repoAttachment = attachment, auto = auto && attachment == null && it.auto, projectId = projectId ?: it.projectId) } }
        if (current.concept.isNotBlank() && current.concept != text) ask(
            label("Заменить черновик?", "Replace draft?", "Замінити чернетку?"),
            label("В студии уже есть текст. Он будет заменён новым.", "The studio already has text. It will be replaced.", "У студії вже є текст. Його буде замінено."),
            label("Заменить", "Replace", "Замінити"), load)
        else load()
    }
    override fun clearStudio() = ask(label("Очистить черновик?", "Clear draft?", "Очистити чернетку?"),
        label("Текст черновика будет удалён.", "The draft text will be deleted.", "Текст чернетки буде видалено."),
        label("Очистить", "Clear", "Очистити")) { changeDrafts { it.copy(concept = "", interview = null, repoAttachment = null, auto = true) } }

    private fun DesktopState.requireCatalog() {
        val selected = archive.settings.provider
        require(!selected.openRouter || hasKey) { "key_missing" }
        require(catalogEndpoint == connection(selected) && System.currentTimeMillis() - catalogTime <= 1_800_000) { "catalog_required" }
    }

    /** The language chosen on the first run is also the language of the prompts, until the user picks another. */
    fun chooseLanguage(language: Language) {
        configure { it.copy(language = language, options = it.options.copy(outputLanguage = language)) }
        changeDrafts { it.copy(options = it.options.copy(outputLanguage = language)) }
    }
    /** The main button: AI when it is connected and wanted, otherwise the offline engine. */
    override fun create(ai: Boolean) = if (ai) prepare(false) else createLocal()
    override fun askQuestions() = prepare(true)
    override fun runStage(stage: Stage) = prepare(false, stage)
    private var lastRun: () -> Unit = { prepare(false) }
    override fun retry() = lastRun()
    override fun pickModel(model: Model) = chooseModel(null, model)
    override fun saveDefaults() {
        val options = ui.value.options
        configure { it.copy(options = options) }
        status("saved")
    }
    override fun clarify() {
        val interview = localInterview(ui.value.concept, ui.value.options)
        if (interview.questions.isEmpty()) status("no_questions")
        else changeDrafts { it.copy(interview = it.interview.merge(interview.questions, interview.choices)) }
    }
    private fun DesktopState.studioInput() = GenerationInput(concept, options, archive.settings.provider, archive.settings.instructions,
        project = archive.projects.firstOrNull { it.id == projectId }, category = archive.categories.firstOrNull { it.id == options.category },
        answers = interview?.answered.orEmpty(), openQuestions = interview?.undecided.orEmpty(), assumed = interview?.defaults.orEmpty(), repo = repoAttachment)
    private fun createLocal() {
        val input = ui.value.studioInput()
        launchRun {
            val value = try {
                withContext(Dispatchers.Default) { LocalEngine.run(input) }
            } catch (error: StrictLimitError) {
                keepUnsaved(input, error)
                return@launchRun
            }
            keep(input.record(value.body).copy(notes = value.notes, estimatedSavings = value.estimatedSavings))
        }
    }
    private fun keep(prompt: Prompt) {
        changeArchive { it.copy(prompts = listOf(prompt) + it.prompts) }
        if (ui.value.editor?.dirty == true) status("generated_kept_draft")
        else { openEditor(prompt); status("generated") }
    }
    // The answer already exists: offer it unsaved instead of discarding it.
    private fun keepUnsaved(input: GenerationInput, error: StrictLimitError) {
        if (ui.value.editor?.dirty == true) throw error
        openEditor(input.record(error.body), uncommitted = true)
        status("strict_kept")
    }
    override fun dismissFailure() = state.update { it.copy(failure = null) }
    private fun fail(code: String, studio: Boolean) {
        if (studio && code in offlineWayOut && ui.value.screen == Screen.STUDIO) state.update { it.copy(failure = code) } else status(code)
    }

    /** Loads the model list when it is missing or stale, picks a free model if none is chosen, then runs [next]. */
    private fun withCatalog(studio: Boolean, next: () -> Unit) {
        val current = ui.value
        val profile = current.archive.settings.provider
        if (current.catalogReady && profile.model.isNotBlank()) return next()
        if (current.loadingModels) return
        if (profile.openRouter && !current.hasKey) return fail("key_missing", studio)
        scope.launch {
            state.update { it.copy(loadingModels = true, failure = null) }
            try {
                val models = withTimeout(60_000) { providerFactory(profile, withContext(io) { keys.get(profile) }).models() }
                require(models.isNotEmpty()) { "model_missing" }
                if (profile.model.isBlank()) chooseModel(null, freeDefault(models) ?: error("model_missing"))
                state.update {
                    if (connection(it.archive.settings.provider) != connection(profile)) it
                    else it.copy(catalog = models, catalogEndpoint = connection(profile), catalogTime = System.currentTimeMillis())
                }
            } catch (_: TimeoutCancellationException) {
                return@launch fail("timeout", studio)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                return@launch fail(code(error), studio)
            } finally {
                state.update { it.copy(loadingModels = false) }
            }
            if (ui.value.catalogReady) next()
        }
    }
    private val DesktopState.catalogReady: Boolean get() =
        catalogEndpoint == connection(archive.settings.provider) && System.currentTimeMillis() - catalogTime <= 1_800_000

    fun prepare(questions: Boolean, only: Stage? = null) {
        if (job?.isActive == true) return
        lastRun = { prepare(questions, only) }
        withCatalog(true) { prepareRun(questions, only) }
    }
    private fun prepareRun(questions: Boolean, only: Stage?) {
        try {
            val current = ui.value
            current.requireCatalog()
            val plan = engine.plan(current.studioInput(), current.catalog, questions, only)
            require(engine.estimate(plan.copy(stages = plan.stages.take(1))) <= plan.budget) { "budget_exceeded" }
            val proposal = DesktopProposal(plan, engine.estimate(plan))
            // Repository material needs its own consent before the usual spending approval.
            if (plan.input.repo != null) state.update { it.copy(repoConsent = proposal) }
            else if (plan.paid) state.update { it.copy(proposal = proposal) } else generate(proposal, false)
        } catch (error: Exception) {
            fail(code(error), true)
        }
    }
    fun dismissProposal() = state.update { it.copy(proposal = null) }
    fun dismissRepoConsent() = state.update { it.copy(repoConsent = null) }
    fun approveRepo() {
        val proposal = ui.value.repoConsent ?: return
        dismissRepoConsent()
        if (proposal.plan.paid) state.update { it.copy(proposal = proposal) } else generate(proposal, false)
    }
    fun approve() {
        val proposal = ui.value.proposal ?: return
        dismissProposal()
        generate(proposal, true)
    }
    fun cancel() { job?.cancel() }

    private fun generate(proposal: DesktopProposal, approved: Boolean) = launchRun(studio = true) {
        val plan = proposal.plan
        val key = withContext(io) { keys.get(plan.input.profile) }
        var first: GenerationOutput? = null
        val value = try {
            withTimeout(360_000) {
                engine.run(plan, providerFactory(plan.input.profile, key), approved, { stage, chunk ->
                    state.update { it.copy(stage = stage, stream = if (chunk == null) "" else (it.stream + chunk).takeLast(12_000)) }
                }, { record -> withContext(NonCancellable) { addUsage(record) } }, { first = it })
            }
        } catch (error: StrictLimitError) {
            keepUnsaved(plan.input, error)
            return@launchRun
        } catch (error: CancellationException) {
            // Stopped or timed out during the optional repair: the first answer is complete, so it is saved.
            val answer = first ?: throw error
            if (plan.input.options.strict && answer.body.characters() > plan.input.options.maxChars) keepUnsaved(plan.input, StrictLimitError(answer.body))
            else {
                keep(plan.input.record(answer.body).copy(notes = answer.notes, estimatedSavings = answer.estimatedSavings, check = answer.check))
                status("repair_stopped")
            }
            return@launchRun
        }
        if (value.noQuestions) {
            status("no_questions")
            return@launchRun
        }
        if (value.questions.isNotEmpty()) {
            changeDrafts { it.copy(interview = it.interview.merge(value.questions, value.choices), screen = Screen.STUDIO) }
            return@launchRun
        }
        keep(plan.input.record(value.body).copy(notes = value.notes, estimatedSavings = value.estimatedSavings, check = value.check))
    }

    private fun GenerationInput.record(body: String) = Prompt(
        title = titleOf(original), original = original, body = body, format = options.format, mode = options.mode,
        category = options.category, generationOptions = options, projectId = project?.id.orEmpty(), repo = repo
    )

    private fun addUsage(record: UsageRecord) = changeArchive { it.copy(usage = listOf(record) + it.usage) }

    /** One network run at a time; shared by generation and the assistant. */
    private fun launchRun(stage: Stage? = null, studio: Boolean = false, block: suspend CoroutineScope.() -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            state.update { it.copy(busy = true, stage = stage, stream = "", status = null, failure = null) }
            try {
                block()
            } catch (_: TimeoutCancellationException) {
                fail("timeout", studio)
            } catch (_: CancellationException) {
                status("cancelled")
            } catch (error: Exception) {
                fail(code(error), studio)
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
    /** The original idea goes back to the studio with the options it was made with. */
    fun regenerate(prompt: Prompt) = toStudio(prompt.original, prompt.generationOptions ?: ui.value.options.copy(mode = prompt.mode),
        prompt.repo, prompt.projectId, auto = false)
    fun refine(prompt: Prompt) = toStudio(prompt.body, ui.value.options.copy(mode = Mode.IMPROVE, format = prompt.format), prompt.repo, prompt.projectId, auto = false)
    /** Unsaved edits are not a revision yet, so replacing them needs a confirmation. */
    fun loadRevision(revision: Revision) {
        val load = { editor { it.copy(body = revision.body, format = revision.format ?: it.format) } }
        if (ui.value.editor?.dirty == true) ask(
            label("Загрузить прежнюю версию?", "Load earlier version?", "Завантажити попередню версію?"),
            label("Текущие правки будут заменены текстом выбранной версии.", "The selected version will replace the current edits.", "Текст вибраної версії замінить поточні правки."),
            label("Загрузить", "Load", "Завантажити"), load)
        else load()
    }
    fun openVariant(prompt: Prompt, body: String, number: Int) = openEditor(Prompt(title = "${prompt.title.take(110)} · $number", body = body,
        original = prompt.original, format = Format.MARKDOWN, mode = prompt.mode, category = prompt.category, projectId = prompt.projectId, repo = prompt.repo), uncommitted = true)
    fun editorTemplate(body: String) {
        val edit = ui.value.editor ?: return
        if (body.isBlank()) return
        changeArchive { it.copy(templates = it.templates + Template(title = edit.title.ifBlank { titleOf(body) }.take(120), body = body, category = edit.base.category)) }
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
    fun applyFill(body: String) {
        val (template, _) = ui.value.fill ?: return
        dismissFill()
        toStudio(body, ui.value.options.copy(category = template.category))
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
    override fun master(spec: MasterSpec) = changeDrafts { it.copy(master = spec) }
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
    // Repository task: built offline; only "Improve with AI" sends anything, after its own consent.
    private val repoProject get() = repo.ui.value.draft.projectId.takeIf { key -> ui.value.archive.projects.any { it.id == key } }
    fun repoBuild(text: String, attachment: RepoAttachment) = openEditor(Prompt(title = titleOf(text), body = text, format = Format.MARKDOWN, mode = Mode.REPO,
        category = "code", projectId = repoProject.orEmpty(), repo = attachment), uncommitted = true)
    fun repoImprove(text: String, attachment: RepoAttachment) = toStudio(text,
        ui.value.options.copy(mode = Mode.REPO, category = "code", kind = PromptKind.CODING), attachment, repoProject)
    fun linkRepo(projectId: String, map: RepoMap) {
        changeArchive { archive -> archive.copy(projects = archive.projects.map { if (it.id == projectId) it.withRepoMap(map) else it }) }
        status("repo_linked")
    }

    // Projects
    fun saveProject(project: Project) {
        changeArchive { archive ->
            archive.copy(projects = if (archive.projects.any { it.id == project.id }) archive.projects.map { if (it.id == project.id) project else it }
                else archive.projects + project)
        }
        status("saved")
    }
    fun deleteProject(project: Project) = ask(label("Удалить проект?", "Delete project?", "Видалити проєкт?"),
        label("Промпты проекта останутся в истории без проекта.", "The project's prompts stay in history without a project.",
            "Промпти проєкту залишаться в історії без проєкту."), label("Удалить", "Delete", "Видалити")) {
        changeArchive { archive ->
            archive.copy(projects = archive.projects.filterNot { it.id == project.id },
                prompts = archive.prompts.map { if (it.projectId == project.id) it.copy(projectId = "") else it })
        }
        if (ui.value.projectId == project.id) changeDrafts { it.copy(projectId = "", interview = null) }
        status("deleted")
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
        withCatalog(false, ::askRun)
    }
    private fun askRun() {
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
                settings.provider, current.catalog, current.options, settings.language).copy(repo = when (current.assistContext) {
                    AssistContext.NONE -> null
                    AssistContext.STUDIO -> current.repoAttachment
                    AssistContext.EDITOR -> current.editor?.base?.repo
                })
            if (plan.repo != null) state.update { it.copy(assistConsent = plan) }
            else if (plan.paid) state.update { it.copy(assistProposal = plan) } else answer(plan, false)
        } catch (error: Exception) {
            status(code(error))
        }
    }
    fun dismissAssistConsent() = state.update { it.copy(assistConsent = null) }
    fun approveAssistRepo() {
        val plan = ui.value.assistConsent ?: return
        dismissAssistConsent()
        if (plan.paid) state.update { it.copy(assistProposal = plan) } else answer(plan, false)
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
    // First run: language, then an OpenRouter key or work without AI, then the first prompt.
    fun connectOpenRouter(key: String) {
        if (ui.value.loadingModels) return
        scope.launch {
            state.update { it.copy(loadingModels = true, onboarding = !it.archive.settings.onboarded) }
            safely {
                val profile = ui.value.archive.settings.providers.firstOrNull { it.openRouter } ?: ProviderProfile()
                withContext(io) { keys.put(profile, key.trim()) }
                configure { settings -> settings.copy(activeProvider = profile.id, providers = settings.providers.filterNot { it.id == profile.id } + profile) }
                refreshKey()
                val api = providerFactory(profile, withContext(io) { keys.get(profile) })
                api.check()
                val models = api.models()
                val chosen = models.firstOrNull { it.id == profile.model } ?: freeDefault(models) ?: error("model_missing")
                chooseModel(null, chosen)
                state.update { it.copy(catalog = models, catalogEndpoint = connection(profile), catalogTime = System.currentTimeMillis()) }
                status("connection_ok")
            }
            state.update { it.copy(loadingModels = false) }
        }
    }
    fun finishOnboarding(firstPrompt: String?) {
        configure { it.copy(onboarded = true) }
        state.update { it.copy(onboarding = false) }
        if (firstPrompt.isNullOrBlank()) { show(Screen.HOME); return }
        concept(firstPrompt.trim())
        show(Screen.STUDIO)
        create(ui.value.aiReady)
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
                withContext(io) {
                    synchronized(disk) {
                        keys.clear()
                        store.erase()
                        archiveDirty = false
                        state.value = DesktopState(ready = true)
                    }
                }
                repo.erase()
                status("deleted")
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
