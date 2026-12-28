package app.promptforge.studio

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class Proposal(
    val plan: GenerationPlan, val fragmentRange: IntRange? = null, val editor: Prompt? = null,
    val estimate: java.math.BigDecimal = java.math.BigDecimal.ZERO
)
data class EditorDraft(val title: String, val text: TextFieldValue, val format: Format, val projectId: String)
data class UiState(
    val screen: Screen = Screen.HOME,
    override val archive: Archive = Archive(),
    val ready: Boolean = false,
    override val concept: String = "",
    override val options: GenerationOptions = GenerationOptions(),
    override val projectId: String = "",
    val historyProjectId: String? = null,
    val editor: Prompt? = null,
    val editorUncommitted: Boolean = false,
    val draft: EditorDraft? = null,
    override val catalog: List<Model> = emptyList(),
    val catalogEndpoint: String = "",
    val catalogTime: Long = 0,
    override val hasKey: Boolean = false,
    val status: String? = null,
    /** Why the last AI run failed, while the studio offers to finish it offline. */
    override val failure: String? = null,
    override val busy: Boolean = false,
    val runId: String = "",
    override val loadingModels: Boolean = false,
    override val stage: Stage? = null,
    override val stream: String = "",
    val proposal: Proposal? = null,
    override val interview: Interview? = null,
    val pendingStudioDraft: StudioDraft? = null,
    val pendingEditor: Prompt? = null,
    val pendingTemplate: TemplateFill? = null,
    val archivePending: Archive? = null,
    val chat: List<ChatTurn> = emptyList(),
    val assistInput: String = "",
    val assistContext: AssistContext = AssistContext.NONE,
    val assistProposal: AssistPlan? = null,
    override val master: MasterSpec = MasterSpec(),
    val app: AppSpec = AppSpec(),
    /** The studio picks the mode from the text until the user chooses one. */
    override val auto: Boolean = true,
    /** Repository material in the studio text; each run that sends it needs [repoConsent] first. */
    override val repoAttachment: RepoAttachment? = null,
    val repoConsent: Proposal? = null,
    val assistConsent: AssistPlan? = null,
    /** The first run stays open while it connects: a saved key alone must not close it. */
    val onboarding: Boolean = false
) : StudioUi {
    val firstRun: Boolean get() = !archive.settings.onboarded && archive.prompts.isEmpty() && (!hasKey || onboarding)
}
data class ExportFile(val name: String, val mime: String, val body: String)
data class TemplateFill(val template: Template, val variables: List<String>)

class StudioViewModel(application: Application) : AndroidViewModel(application), StudioActions {
    private val store = WorkspaceStore(application)
    private val keys = KeyVault(application)
    private val engine = GenerationEngine()
    private val assistant = AssistantEngine()
    private val state = MutableStateFlow(UiState())
    val ui = state.asStateFlow()
    private var generation: Job? = null
    private var modelJob: Job? = null
    private var draftSave: Job? = null
    private var editorSave: Job? = null
    private var masterSave: Job? = null
    private var appSave: Job? = null
    private var clearingWorkspace = false
    private var incoming: String? = null
    var pendingExport: ExportFile? = null
    /** GitHub reading; maps and the draft stay in no-backup storage, the token in [KeyVault]. */
    val repo = RepoWorkbench(viewModelScope, RepoStore(application.noBackupFilesDir.toPath().resolve("repos")),
        object : RepoWorkbench.TokenStore {
            override fun get() = keys.get(githubKeyProfile)
            override fun put(token: String) = keys.put(githubKeyProfile, token)
            override fun delete() { keys.delete(githubKeyProfile) }
        }, { code -> status(code) })

    init {
        viewModelScope.launch {
            val initialDraft = readRecovery { store.readStudioDraft() }
            val initialEditor = readRecovery { store.readEditorDraft() }
            readRecovery { store.readChat() }?.let { turns -> state.update { it.copy(chat = turns) } }
            readRecovery { store.readMaster() }?.let { spec -> state.update { it.copy(master = spec) } }
            readRecovery { store.readApp() }?.let { spec -> state.update { it.copy(app = spec) } }
            store.archive.catch { status("storage") }.collect { archive ->
                state.update {
                    val previous = connection(it.archive.settings.provider)
                    val next = connection(archive.settings.provider)
                    val catalogChanged = previous != next ||
                        it.archive.settings.provider.customInputPerMillion != archive.settings.provider.customInputPerMillion ||
                        it.archive.settings.provider.customOutputPerMillion != archive.settings.provider.customOutputPerMillion
                    val restoredEditor = if (it.ready) it.editor else initialEditor?.restoreBase(archive)
                    it.copy(archive = archive, ready = true,
                        concept = if (it.ready) it.concept else initialDraft?.concept.orEmpty(),
                        options = if (it.ready) it.options else initialDraft?.options ?: archive.settings.options,
                        projectId = if (it.ready) it.projectId else
                            initialDraft?.projectId?.takeIf { key -> archive.projects.any { project -> project.id == key } }.orEmpty(),
                        interview = if (it.ready) it.interview else initialDraft?.interview,
                        auto = if (it.ready) it.auto else initialDraft?.auto ?: true,
                        repoAttachment = if (it.ready) it.repoAttachment else initialDraft?.repo,
                        editor = restoredEditor,
                        editorUncommitted = if (it.ready) it.editorUncommitted else
                            restoredEditor != null && archive.prompts.none { prompt -> prompt.id == restoredEditor.id },
                        draft = if (it.ready) it.draft else initialEditor?.restoreDraft(archive),
                        catalog = if (catalogChanged) emptyList() else it.catalog,
                        catalogEndpoint = if (catalogChanged) "" else it.catalogEndpoint,
                        hasKey = if (previous != next) false else it.hasKey)
                }
                incoming?.let { incoming = null; openShared(it) }
            }
        }
        viewModelScope.launch {
            state.map { it.archive.settings.provider }.distinctUntilChanged { a, b -> connection(a) == connection(b) }
                .collectLatest { profile -> updateKeyFlag(profile) }
        }
    }

    private suspend fun <T> readRecovery(read: suspend () -> T?): T? = try {
        read()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        status("storage")
        null
    }

    private fun connection(profile: ProviderProfile) = "${profile.id}:${profile.baseUrl}"
    private suspend fun updateKeyFlag(profile: ProviderProfile) {
        val exists = withContext(Dispatchers.IO) { runCatching { keys.get(profile) != null }.getOrDefault(false) }
        state.update { if (connection(it.archive.settings.provider) == connection(profile)) it.copy(hasKey = exists) else it }
    }

    override fun show(screen: Screen) = state.update { it.copy(screen = screen, historyProjectId = null) }
    fun showProjectHistory(projectId: String) = state.update { it.copy(screen = Screen.HISTORY, historyProjectId = projectId) }
    fun status(code: String?) = state.update { it.copy(status = code) }
    override fun concept(text: String) {
        if (text.length <= MAX_TEXT) updateStudio {
            val options = if (it.auto) it.options.withSuggestion(suggestMode(text)) else it.options
            it.copy(concept = text, options = options, failure = null, repoAttachment = it.repoAttachment.takeIf { _ -> text.isNotBlank() },
                interview = it.interview.takeIf { _ -> sameInterviewTask(it.concept, text) && it.options.sameInterviewScope(options) })
        }
        else status("text_limit")
    }
    /** A mode or kind the user picks by hand ends the automatic choice. */
    override fun options(options: GenerationOptions) = updateStudio {
        it.copy(options = options, auto = it.auto && options.mode == it.options.mode && options.kind == it.options.kind,
            interview = it.interview.takeIf { _ -> it.options.sameInterviewScope(options) })
    }
    fun home(action: HomeAction) = when (action) {
        HomeAction.WRITE -> updateStudio {
            it.copy(screen = Screen.STUDIO, auto = true,
                options = if (it.concept.isBlank()) it.options.copy(mode = Mode.CREATE, kind = PromptKind.AUTO) else it.options)
        }
        HomeAction.IMPROVE -> updateStudio {
            it.copy(screen = Screen.STUDIO, auto = false, options = it.options.copy(mode = Mode.IMPROVE, kind = PromptKind.AUTO),
                interview = it.interview.takeIf { _ -> it.options.mode == Mode.IMPROVE })
        }
        HomeAction.REPO -> show(Screen.REPO)
        HomeAction.APP -> show(Screen.APP)
        HomeAction.ASSISTANT -> show(Screen.ASSISTANT)
    }
    override fun autoMode() = updateStudio {
        val suggestion = suggestMode(it.concept)
        val options = it.options.copy(mode = suggestion.mode, kind = suggestion.kind)
        it.copy(auto = true, options = options, interview = it.interview.takeIf { _ -> it.options.sameInterviewScope(options) })
    }
    override fun useProject(key: String) {
        val current = ui.value
        proposeStudioDraft(StudioDraft(current.concept, current.options, key, repo = current.repoAttachment, auto = current.auto))
    }
    fun dismissProposal() = state.update { it.copy(proposal = null) }
    fun edit(prompt: Prompt) {
        val current = ui.value
        when {
            current.editor?.id == prompt.id -> show(Screen.EDITOR)
            current.recoverEditor() != null -> state.update { it.copy(pendingEditor = prompt) }
            else -> openEditor(prompt)
        }
    }
    fun dismissEditorSwitch() = state.update { it.copy(pendingEditor = null) }
    fun confirmEditorSwitch() { ui.value.pendingEditor?.let(::openEditor) }
    fun discardEditorChanges() { ui.value.editor?.let { attachEditor(it, ui.value.editorUncommitted) } }
    private fun openEditor(prompt: Prompt) = attachEditor(prompt, ui.value.archive.prompts.none { it.id == prompt.id })
    private fun attachEditor(prompt: Prompt, uncommitted: Boolean = false) {
        state.update { it.copy(editor = prompt, draft = prompt.draft(), pendingEditor = null,
            editorUncommitted = uncommitted, screen = Screen.EDITOR) }
        scheduleEditorSave(immediate = true)
    }
    fun updateDraft(change: (EditorDraft) -> EditorDraft) {
        val previous = ui.value.draft
        state.update { it.copy(draft = it.draft?.let(change)) }
        val current = ui.value.draft
        if (previous?.text?.text != current?.text?.text || previous?.title != current?.title ||
            previous?.format != current?.format || previous?.projectId != current?.projectId) scheduleEditorSave()
    }
    private fun Prompt.draft() = EditorDraft(title, TextFieldValue(body), format, projectId)
    private fun EditorRecovery.restoreDraft(archive: Archive) =
        EditorDraft(title, TextFieldValue(body), format, projectId.takeIf { key -> archive.projects.any { it.id == key } }.orEmpty())
    private fun EditorRecovery.restoreBase(archive: Archive) =
        archive.prompts.firstOrNull { it.id == base.id && it.body == base.body && it.title == base.title && it.format == base.format }
            ?: base.copy(id = id(), projectId = base.projectId.takeIf { key -> archive.projects.any { it.id == key } }.orEmpty())
    fun newPrompt() = edit(Prompt(title = "", body = "", format = Format.MARKDOWN, projectId = ui.value.projectId))
    fun applyTemplate(template: Template) {
        try {
            val variables = templateVariables(template.body)
            if (variables.isEmpty()) openTemplate(template, template.body)
            else state.update { it.copy(pendingTemplate = TemplateFill(template, variables)) }
        } catch (error: IllegalArgumentException) {
            status(errorCode(error))
        }
    }
    fun dismissTemplate() = state.update { it.copy(pendingTemplate = null) }
    fun applyTemplateValues(body: String) {
        val pending = ui.value.pendingTemplate ?: return
        dismissTemplate()
        openTemplate(pending.template, body)
    }
    private fun openTemplate(template: Template, body: String) {
        val current = ui.value
        proposeStudioDraft(StudioDraft(body, current.options.copy(category = template.category), current.projectId))
    }
    fun openInStudio(prompt: Prompt, original: Boolean) {
        val useOriginal = original && prompt.original.isNotBlank()
        val options = if (useOriginal && prompt.generationOptions != null) prompt.generationOptions
        else ui.value.options.copy(mode = if (useOriginal) prompt.mode else Mode.IMPROVE,
            format = prompt.format, category = prompt.category)
        // The mode was chosen on purpose, so typing must not switch it.
        proposeStudioDraft(StudioDraft(if (useOriginal) prompt.original else prompt.body, options, prompt.projectId, repo = prompt.repo, auto = false))
    }
    /** Text shared by another app. It only fills the studio draft and never starts a request. */
    fun receive(raw: CharSequence?) {
        try {
            val text = sharedText(raw) ?: return
            if (ui.value.ready) openShared(text) else incoming = text
        } catch (error: IllegalArgumentException) {
            status(errorCode(error))
        }
    }
    // No project: its context belongs to the previous task.
    private fun openShared(text: String) = proposeStudioDraft(StudioDraft(text, ui.value.options))
    fun openVariant(prompt: Prompt, body: String, number: Int) = edit(prompt.copy(
        id = id(), title = "${prompt.title.take(110)} · $number", body = body, format = Format.MARKDOWN,
        favorite = false, revisions = emptyList(), notes = emptyList(), estimatedSavings = null, check = null,
        created = System.currentTimeMillis(), updated = System.currentTimeMillis()
    ))
    fun duplicate(prompt: Prompt, suffix: String) = work { if (store.duplicate(prompt.id, suffix) != null) status("duplicated") }

    override fun clearStudio() {
        val current = ui.value
        proposeStudioDraft(StudioDraft("", current.options, current.projectId))
    }
    fun dismissStudioDraft() = state.update { it.copy(pendingStudioDraft = null) }
    fun replaceStudioDraft() {
        ui.value.pendingStudioDraft?.let(::loadStudioDraft)
    }
    private fun proposeStudioDraft(draft: StudioDraft) {
        val current = ui.value
        if (current.busy) { status("busy"); return }
        val losesAnswers = current.interview?.answered?.isNotEmpty() == true && current.keptInterview(draft) == null
        if ((current.concept.isNotBlank() && current.concept != draft.concept) || losesAnswers) {
            state.update { it.copy(pendingStudioDraft = draft) }
        } else loadStudioDraft(draft)
    }
    private fun loadStudioDraft(draft: StudioDraft) = updateStudio(immediate = true) {
        it.copy(concept = draft.concept, options = draft.options, projectId = draft.projectId,
            interview = it.keptInterview(draft), pendingStudioDraft = null, screen = Screen.STUDIO,
            repoAttachment = draft.repo.takeIf { _ -> draft.concept.isNotBlank() }, auto = draft.auto)
    }
    private fun updateStudio(immediate: Boolean = false, change: (UiState) -> UiState) {
        state.update(change)
        scheduleStudioSave(immediate)
    }
    fun flushDrafts() {
        scheduleStudioSave(immediate = true)
        scheduleEditorSave(immediate = true)
        if (masterSave?.isActive == true) {
            masterSave?.cancel()
            val spec = ui.value.master
            masterSave = work { store.saveMaster(spec) }
        }
        if (appSave?.isActive == true) {
            appSave?.cancel()
            val spec = ui.value.app
            appSave = work { store.saveApp(spec) }
        }
    }
    private fun scheduleEditorSave(immediate: Boolean = false) {
        val snapshot = ui.value
        if (!snapshot.ready || clearingWorkspace) return
        val draft = snapshot.recoverEditor()
        editorSave?.cancel()
        editorSave = work {
            if (!immediate) delay(350)
            store.saveEditorDraft(draft)
        }
    }
    private fun scheduleStudioSave(immediate: Boolean = false) {
        val snapshot = ui.value
        if (!snapshot.ready || clearingWorkspace) return
        val draft = StudioDraft(snapshot.concept, snapshot.options, snapshot.projectId, snapshot.interview,
            snapshot.repoAttachment, snapshot.auto).takeIf { it.concept.isNotEmpty() }
        draftSave?.cancel()
        draftSave = work {
            if (!immediate) delay(350)
            store.saveStudioDraft(draft)
        }
    }

    fun configure(change: (Settings) -> Settings) = work { store.configure(change) }
    fun saveProvider(profile: ProviderProfile, key: String) = work {
        require(!ui.value.busy) { "busy" }
        val url = validateProfile(profile)
        val normalized = if (profile.openRouter) profile else profile.copy(baseUrl = url.toString().trimEnd('/'))
        if (key.isNotBlank()) withContext(Dispatchers.IO) { keys.put(normalized, key.trim()) }
        store.configure { settings ->
            settings.copy(activeProvider = normalized.id, providers = settings.providers.filterNot { it.id == normalized.id } + normalized)
        }
        updateKeyFlag(normalized)
        status("saved")
    }
    fun deleteKey() = work {
        require(!ui.value.busy) { "busy" }
        val profile = ui.value.archive.settings.provider
        withContext(Dispatchers.IO) { keys.delete(profile) }
        updateKeyFlag(profile)
        status("saved")
    }
    fun deleteProvider() = work {
        val profile = ui.value.archive.settings.provider
        require(!ui.value.busy && !profile.openRouter) { "busy" }
        withContext(Dispatchers.IO) { keys.delete(profile) }
        store.configure { it.copy(activeProvider = "openrouter", providers = it.providers.filterNot { p -> p.id == profile.id }) }
        status("saved")
    }
    fun connection(check: Boolean) {
        if (modelJob?.isActive == true) return
        val profile = ui.value.archive.settings.provider
        modelJob = work {
            state.update { it.copy(loadingModels = true, status = null) }
            try {
                val api = withContext(Dispatchers.IO) { ChatApi(profile, keys.get(profile)) }
                if (check) api.check()
                val models = api.models()
                require(models.isNotEmpty()) { "model_missing" }
                val endpoint = connection(profile)
                state.update {
                    if (endpoint == connection(it.archive.settings.provider))
                        it.copy(catalog = models, catalogEndpoint = endpoint, catalogTime = System.currentTimeMillis()) else it
                }
                status(if (check) "connection_ok" else "models_ok")
            } finally { state.update { it.copy(loadingModels = false) } }
        }
    }

    /** The language chosen on the first run is also the language of the prompts, until the user picks another. */
    fun chooseLanguage(language: Language) = work {
        store.configure { it.copy(language = language, options = it.options.copy(outputLanguage = language)) }
        updateStudio { it.copy(options = it.options.copy(outputLanguage = language)) }
    }
    /** The main button: AI when it is connected and wanted, otherwise the offline engine. */
    override fun create(ai: Boolean) = if (ai) prepare(false) else createLocal()
    override fun askQuestions() = prepare(true)
    override fun runStage(stage: Stage) = prepare(false, only = stage)
    private var lastRun: () -> Unit = { prepare(false) }
    override fun retry() = lastRun()
    override fun pickModel(model: Model) { configure { it.replaceProvider(it.provider.copy(model = model.id)) } }
    override fun saveDefaults() {
        val options = ui.value.options
        configure { it.copy(options = options) }
        status("saved")
    }
    override fun clarify() {
        val current = ui.value
        val interview = localInterview(current.concept, current.options)
        if (interview.questions.isEmpty()) status("no_questions")
        else updateStudio { it.copy(interview = it.interview.merge(interview.questions, interview.choices)) }
    }
    private fun UiState.studioInput() = GenerationInput(concept, options, archive.settings.provider, archive.settings.instructions,
        archive.projects.firstOrNull { it.id == projectId }, archive.categories.firstOrNull { it.id == options.category },
        interview?.answered.orEmpty(), false, interview?.undecided.orEmpty(), interview?.defaults.orEmpty(), repoAttachment)
    private fun createLocal() {
        if (generation?.isActive == true) return
        val input = ui.value.studioInput()
        generation = viewModelScope.launch {
            state.update { it.copy(busy = true, stage = null, stream = "", status = null, failure = null) }
            try {
                val value = withContext(Dispatchers.Default) { LocalEngine.run(input) }
                keep(input.record(value.body).copy(notes = value.notes, estimatedSavings = value.estimatedSavings))
            } catch (error: CancellationException) {
                status("cancelled")
            } catch (error: StrictLimitError) {
                keepUnsaved(input, error)
            } catch (error: Exception) {
                status(errorCode(error))
            } finally {
                state.update { it.copy(busy = false, stage = null, stream = "") }
            }
        }
    }
    private suspend fun keep(prompt: Prompt) {
        store.put(prompt)
        if (ui.value.recoverEditor() != null && ui.value.editor?.id != prompt.id) status("generated_kept_draft")
        else {
            attachEditor(prompt)
            status("generated")
        }
    }
    // The answer already exists: offer it as an unsaved draft instead of discarding it.
    private fun keepUnsaved(input: GenerationInput, error: StrictLimitError) {
        if (ui.value.recoverEditor() == null) {
            attachEditor(input.record(error.body), uncommitted = true)
            status("strict_kept")
        } else status("strict_limit")
    }
    override fun dismissFailure() = state.update { it.copy(failure = null) }
    private fun fail(error: Exception, studio: Boolean = true) {
        val code = errorCode(error)
        if (studio && code in offlineWayOut && ui.value.screen == Screen.STUDIO) state.update { it.copy(failure = code) } else status(code)
    }

    /** Loads the model list when it is missing or stale, picks a free model if none is chosen, then runs [next]. */
    private fun withCatalog(studio: Boolean, next: () -> Unit) {
        val current = ui.value
        val selected = current.archive.settings.provider
        if (current.catalogReady && selected.model.isNotBlank()) return next()
        if (modelJob?.isActive == true) return
        if (selected.openRouter && !current.hasKey) return fail(IllegalArgumentException("key_missing"), studio)
        modelJob = viewModelScope.launch {
            state.update { it.copy(loadingModels = true, status = null, failure = null) }
            try {
                val api = withContext(Dispatchers.IO) { ChatApi(selected, keys.get(selected)) }
                val models = withTimeout(60_000) { api.models() }
                require(models.isNotEmpty()) { "model_missing" }
                if (selected.model.isBlank()) {
                    val chosen = freeDefault(models) ?: error("model_missing")
                    store.configure { it.replaceProvider(selected.copy(model = chosen.id)) }
                    withTimeout(5_000) { ui.first { it.archive.settings.provider.model.isNotBlank() } }
                }
                state.update {
                    if (connection(selected) != connection(it.archive.settings.provider)) it
                    else it.copy(catalog = models, catalogEndpoint = connection(selected), catalogTime = System.currentTimeMillis())
                }
            } catch (error: TimeoutCancellationException) {
                fail(ProviderError("timeout"), studio)
                return@launch
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                fail(error, studio)
                return@launch
            } finally {
                state.update { it.copy(loadingModels = false) }
            }
            if (ui.value.catalogReady) next()
        }
    }
    private val UiState.catalogReady: Boolean get() =
        catalogEndpoint == connection(archive.settings.provider) && System.currentTimeMillis() - catalogTime <= 1_800_000

    fun prepare(ask: Boolean, fragment: Prompt? = null, selection: IntRange? = null, only: Stage? = null) {
        if (generation?.isActive == true) return
        if (fragment == null) lastRun = { prepare(ask, only = only) }
        withCatalog(fragment == null) { prepareRun(ask, fragment, selection, only) }
    }
    private fun prepareRun(ask: Boolean, fragment: Prompt?, selection: IntRange?, only: Stage?) {
        try {
            val current = ui.value
            val settings = current.archive.settings
            val selected = settings.provider
            current.requireCatalog()
            // The model list may take a while; text typed meanwhile must not be replaced by a result made from the old text.
            if (fragment != null && !current.stillHolds(fragment)) { status("selection_changed"); return }
            val options = if (fragment == null) current.options else current.options.forFragment(fragment)
            val interview = current.interview.takeIf { fragment == null }
            val source = if (fragment != null && selection != null) fragment.body.substring(selection) else current.concept
            val input = GenerationInput(source, options, selected, settings.instructions,
                current.archive.projects.firstOrNull { it.id == (fragment?.projectId ?: current.projectId) },
                current.archive.categories.firstOrNull { it.id == options.category },
                interview?.answered.orEmpty(), fragment != null, interview?.undecided.orEmpty(), interview?.defaults.orEmpty(),
                if (fragment != null) fragment.repo else current.repoAttachment)
            val plan = engine.plan(input, current.catalog, ask, only)
            // A budget that cannot cover even the first stage would only fail after the approval.
            require(engine.estimate(plan.copy(stages = plan.stages.take(1))) <= plan.budget) { "budget_exceeded" }
            val proposal = Proposal(plan, selection, fragment, engine.estimate(plan))
            // Repository material needs its own consent before the usual spending approval.
            if (input.repo != null) state.update { it.copy(repoConsent = proposal) }
            else if (plan.paid) state.update { it.copy(proposal = proposal) } else run(proposal, false)
        } catch (error: Exception) {
            fail(error, fragment == null)
        }
    }
    private fun UiState.stillHolds(prompt: Prompt) = editor?.id == prompt.id && draft?.let {
        it.text.text == prompt.body && it.title == prompt.title && it.format == prompt.format && it.projectId == prompt.projectId } == true
    private fun UiState.requireCatalog() {
        val selected = archive.settings.provider
        require(!selected.openRouter || hasKey) { "key_missing" }
        require(catalogEndpoint == connection(selected) && System.currentTimeMillis() - catalogTime <= 1_800_000) { "catalog_required" }
    }

    // Assistant: a single request per question, priced and approved like generation.
    fun assistInput(text: String) {
        if (text.length <= MAX_QUESTION) state.update { it.copy(assistInput = text) } else status("question_limit")
    }
    fun assistContext(context: AssistContext) = state.update { it.copy(assistContext = context) }
    fun ask() {
        if (generation?.isActive == true) return
        withCatalog(false, ::askRun)
    }
    private fun askRun() {
        try {
            val current = ui.value
            current.requireCatalog()
            val text = when (current.assistContext) {
                AssistContext.NONE -> ""
                AssistContext.STUDIO -> current.concept
                AssistContext.EDITOR -> current.draft?.text?.text.orEmpty()
            }
            val settings = current.archive.settings
            val plan = assistant.plan(current.assistInput, current.chat, current.assistContext, text,
                settings.provider, current.catalog, current.options, settings.language).copy(repo = when (current.assistContext) {
                    AssistContext.NONE -> null
                    AssistContext.STUDIO -> current.repoAttachment
                    AssistContext.EDITOR -> current.editor?.repo
                })
            if (plan.repo != null) state.update { it.copy(assistConsent = plan) }
            else if (plan.paid) state.update { it.copy(assistProposal = plan) } else runAssist(plan, false)
        } catch (error: Exception) {
            status(errorCode(error))
        }
    }
    fun dismissAssistConsent() = state.update { it.copy(assistConsent = null) }
    fun approveAssistRepo(plan: AssistPlan) {
        if (ui.value.assistConsent != plan) return
        dismissAssistConsent()
        if (plan.paid) state.update { it.copy(assistProposal = plan) } else runAssist(plan, false)
    }
    fun dismissAssist() = state.update { it.copy(assistProposal = null) }
    fun approveAssist(plan: AssistPlan) {
        if (ui.value.assistProposal != plan) return
        dismissAssist()
        runAssist(plan, true)
    }
    private fun runAssist(plan: AssistPlan, approved: Boolean) {
        if (generation?.isActive == true) return
        val run = id()
        generation = viewModelScope.launch {
            state.update { it.copy(busy = true, runId = run, stage = Stage.ASSIST, stream = "", status = null) }
            try {
                val key = withContext(Dispatchers.IO) { keys.get(plan.profile) }
                val reply = withTimeout(180_000) {
                    assistant.run(plan, ChatApi(plan.profile, key), approved, { chunk ->
                        state.update { if (it.runId != run) it else it.copy(stream = (it.stream + chunk).takeLast(12_000)) }
                    }, { record -> withContext(NonCancellable) { store.put(record) } })
                }
                val turns = state.updateAndGet {
                    it.copy(chat = (it.chat + ChatTurn(true, plan.question) + ChatTurn(false, reply)).takeLast(MAX_CHAT_TURNS),
                        assistInput = if (it.assistInput.trim() == plan.question) "" else it.assistInput)
                }.chat
                withContext(NonCancellable) { store.saveChat(turns) }
            } catch (error: TimeoutCancellationException) {
                status("timeout")
            } catch (error: CancellationException) {
                status("cancelled")
            } catch (error: Exception) {
                status(errorCode(error))
            } finally {
                state.update { it.copy(busy = false, runId = "", stage = null, stream = "") }
            }
        }
    }
    fun clearChat() = work {
        require(!ui.value.busy) { "busy" }
        state.update { it.copy(chat = emptyList()) }
        store.saveChat(emptyList())
        status("deleted")
    }
    /** The assistant's proposal, or the whole reply, becomes an unsaved editor draft. */
    fun replyToEditor(reply: String) {
        val body = proposedPrompt(reply) ?: reply
        edit(Prompt(title = titleOf(body), body = body, format = Format.MARKDOWN, projectId = ui.value.projectId))
    }
    fun replyToStudio(reply: String) {
        val current = ui.value
        proposeStudioDraft(StudioDraft(proposedPrompt(reply) ?: reply, current.options, current.projectId))
    }

    // Master prompts built offline open as unsaved drafts; nothing is sent anywhere.
    override fun master(spec: MasterSpec) {
        state.update { it.copy(master = spec) }
        if (!ui.value.ready || clearingWorkspace) return
        masterSave?.cancel()
        masterSave = work {
            delay(350)
            store.saveMaster(spec)
        }
    }
    fun openMaster(text: String) = edit(Prompt(title = titleOf(text), body = text, format = Format.MARKDOWN,
        mode = if (ui.value.master.kind == MasterKind.META) Mode.META else Mode.MASTER, projectId = ui.value.projectId))
    fun refineMaster(text: String) {
        val current = ui.value
        proposeStudioDraft(StudioDraft(text, current.options.copy(mode = Mode.MASTER), current.projectId))
    }
    fun masterTemplate(text: String) = work {
        require(text.isNotBlank()) { "empty_input" }
        store.put(Template(title = titleOf(text).ifBlank { "Master prompt" }, body = text))
        status("template_added")
    }

    fun refineMeta(text: String) {
        val current = ui.value
        proposeStudioDraft(StudioDraft(text, current.options.copy(mode = Mode.META), current.projectId))
    }

    // "App from scratch": built offline; saving creates a project with one record per phase.
    fun app(spec: AppSpec) {
        state.update { it.copy(app = spec) }
        if (!ui.value.ready || clearingWorkspace) return
        appSave?.cancel()
        appSave = work {
            delay(350)
            store.saveApp(spec)
        }
    }
    fun openApp(text: String) = edit(Prompt(title = titleOf(text), body = text, format = Format.MARKDOWN,
        mode = Mode.BLUEPRINT, category = "code", projectId = ui.value.projectId))
    fun refineApp(text: String) {
        val current = ui.value
        proposeStudioDraft(StudioDraft(text, current.options.copy(mode = Mode.BLUEPRINT, category = "code"), current.projectId))
    }
    fun saveAppPhases(language: Language) = work {
        val (project, prompts) = withContext(Dispatchers.Default) { appRecords(ui.value.app, language) }
        store.putAll(project, prompts)
        status("phases_saved")
    }

    // "Repository task": built offline; only "Improve with AI" sends anything, after its own consent.
    fun repoBuild(text: String, attachment: RepoAttachment) = edit(Prompt(title = titleOf(text), body = text, format = Format.MARKDOWN,
        mode = Mode.REPO, category = "code", repo = attachment, projectId = repo.ui.value.draft.projectId.takeIf { key -> ui.value.archive.projects.any { it.id == key } }.orEmpty()))
    fun repoImprove(text: String, attachment: RepoAttachment) {
        val current = ui.value
        val project = repo.ui.value.draft.projectId.takeIf { key -> current.archive.projects.any { it.id == key } } ?: current.projectId
        proposeStudioDraft(StudioDraft(text, current.options.copy(mode = Mode.REPO, category = "code", kind = PromptKind.CODING),
            project, repo = attachment, auto = false))
    }
    fun linkRepo(projectId: String, map: RepoMap) = work {
        val project = ui.value.archive.projects.firstOrNull { it.id == projectId } ?: error("operation_error")
        store.put(project.withRepoMap(map))
        status("repo_linked")
    }
    fun dismissRepoConsent() = state.update { it.copy(repoConsent = null) }
    fun approveRepo(proposal: Proposal) {
        if (ui.value.repoConsent != proposal) return
        dismissRepoConsent()
        if (proposal.plan.paid) state.update { it.copy(proposal = proposal) } else run(proposal, false)
    }

    // First run: language → OpenRouter key or "without AI" → first prompt.
    fun connectOpenRouter(key: String) {
        if (modelJob?.isActive == true) return
        modelJob = work {
            state.update { it.copy(loadingModels = true, status = null, onboarding = !it.archive.settings.onboarded) }
            try {
                val profile = ui.value.archive.settings.providers.firstOrNull { it.openRouter } ?: ProviderProfile()
                withContext(Dispatchers.IO) { keys.put(profile, key.trim()) }
                store.configure { settings ->
                    settings.copy(activeProvider = profile.id, providers = settings.providers.filterNot { it.id == profile.id } + profile)
                }
                updateKeyFlag(profile)
                val api = withContext(Dispatchers.IO) { ChatApi(profile, keys.get(profile)) }
                api.check()
                val models = api.models()
                val chosen = models.firstOrNull { it.id == profile.model } ?: freeDefault(models) ?: error("model_missing")
                store.configure { it.replaceProvider(it.provider.copy(model = chosen.id)) }
                state.update { it.copy(catalog = models, catalogEndpoint = connection(profile), catalogTime = System.currentTimeMillis()) }
                status("connection_ok")
            } finally { state.update { it.copy(loadingModels = false) } }
        }
    }
    fun finishOnboarding(firstPrompt: String?) = work {
        store.configure { it.copy(onboarded = true) }
        state.update { it.copy(onboarding = false) }
        if (firstPrompt.isNullOrBlank()) { show(Screen.HOME); return@work }
        concept(firstPrompt.trim())
        show(Screen.STUDIO)
        create(ui.value.aiReady)
    }

    override fun interviewAnswer(question: String, answer: String) {
        if (answer.length > 3000) { status("context_limit"); return }
        updateStudio {
            it.copy(interview = it.interview?.let { session ->
                session.copy(answers = session.answers.filterNot { pair -> pair.first == question } + (question to answer))
            })
        }
    }
    fun approve(proposal: Proposal) {
        if (ui.value.proposal != proposal) return
        dismissProposal()
        run(proposal, true)
    }
    fun cancel() = generation?.cancel()

    private fun run(proposal: Proposal, approved: Boolean) {
        if (generation?.isActive == true) return
        val run = id()
        var first: GenerationOutput? = null
        generation = viewModelScope.launch {
            val plan = proposal.plan
            state.update { it.copy(busy = true, runId = run, stage = null, stream = "", status = null, failure = null) }
            try {
                val key = withContext(Dispatchers.IO) { keys.get(plan.input.profile) }
                val value = withTimeout(360_000) {
                    engine.run(plan, ChatApi(plan.input.profile, key), approved, { stage, chunk ->
                        state.update {
                            if (it.runId != run) it
                            else it.copy(stage = stage, stream = if (chunk == null) "" else (it.stream + chunk).takeLast(12_000))
                        }
                    }, { record ->
                        withContext(NonCancellable) { store.put(record) }
                    }, { first = it })
                }
                if (value.noQuestions) {
                    status("no_questions")
                } else if (value.questions.isNotEmpty()) {
                    updateStudio { it.copy(interview = it.interview.merge(value.questions, value.choices), screen = Screen.STUDIO) }
                } else {
                    if (proposal.editor != null && proposal.fragmentRange != null) {
                        val before = proposal.editor
                        val result = before.body.replaceRange(proposal.fragmentRange, value.body)
                        if (runCatching { PromptFiles.validate(result, before.format) }.isFailure) {
                            // Keep the answer in the editor so the syntax can be fixed by hand.
                            if (ui.value.editor?.id == before.id) {
                                updateDraft { it.copy(text = TextFieldValue(result)) }
                                status("format_kept")
                                return@launch
                            }
                            error("format_invalid")
                        }
                        val titled = before.title.ifBlank { result.lineSequence().firstOrNull { it.isNotBlank() }?.take(72).orEmpty() }
                        val prompt = store.revisePrompt(before, titled, result, before.format, before.projectId)
                        if (ui.value.recoverEditor() != null && ui.value.editor?.id != prompt.id) status("generated_kept_draft")
                        else {
                            attachEditor(prompt)
                            status("generated")
                        }
                    } else keep(plan.input.record(value.body).copy(notes = value.notes, estimatedSavings = value.estimatedSavings, check = value.check))
                }
            } catch (error: TimeoutCancellationException) {
                if (!keepFirst(plan.input, first)) fail(ProviderError("timeout"), proposal.editor == null)
            } catch (error: CancellationException) {
                if (!keepFirst(plan.input, first)) status("cancelled")
            } catch (error: StrictLimitError) {
                keepUnsaved(plan.input, error)
            } catch (error: Exception) {
                fail(error, proposal.editor == null)
            } finally {
                state.update { it.copy(busy = false, runId = "", stage = null, stream = "") }
            }
        }
    }

    /** The run stopped during the optional repair: the first answer is complete, so it is saved. */
    private suspend fun keepFirst(input: GenerationInput, first: GenerationOutput?): Boolean {
        val value = first ?: return false
        withContext(NonCancellable) {
            try {
                if (input.options.strict && value.body.characters() > input.options.maxChars) keepUnsaved(input, StrictLimitError(value.body))
                else {
                    keep(input.record(value.body).copy(notes = value.notes, estimatedSavings = value.estimatedSavings, check = value.check))
                    status("repair_stopped")
                }
            } catch (error: Exception) { status(errorCode(error)) }
        }
        return true
    }

    private fun GenerationInput.record(body: String) = Prompt(
        title = original.lineSequence().firstOrNull { it.isNotBlank() }?.take(72).orEmpty(),
        original = original, body = body, format = options.format, mode = options.mode,
        category = options.category, projectId = project?.id.orEmpty(), generationOptions = options, repo = repo
    )

    fun saveEditor(base: Prompt, title: String, body: String, format: Format, project: String) = work {
        require(body.isNotBlank()) { "empty_input" }
        require(title.isNotBlank()) { "title_required" }
        PromptFiles.validate(body, format)
        val saved = store.revisePrompt(base, title.trim().take(120), body, format, project)
        if (ui.value.editor?.id == base.id) {
            // Keep the cursor, the current screen and anything typed while the record was being written.
            state.update {
                val draft = it.draft?.let { edit ->
                    edit.copy(title = if (edit.title == title) saved.title else edit.title,
                        projectId = if (edit.projectId == project) saved.projectId else edit.projectId)
                }
                it.copy(editor = saved, draft = draft, editorUncommitted = false)
            }
            scheduleEditorSave(immediate = true)
        }
        status("saved")
    }
    fun favorite(prompt: Prompt) = work {
        val saved = store.toggleFavorite(prompt.id) ?: return@work
        state.update { if (it.editor?.id == saved.id) it.copy(editor = it.editor.copy(favorite = saved.favorite)) else it }
    }
    fun template(item: Template) = work { store.put(item); status("saved") }
    fun addEditorTemplate(title: String, prompt: Prompt) = work {
        require(title.isNotBlank() && prompt.body.isNotBlank()) { "empty_input" }
        store.put(Template(title = title.trim().take(120), body = prompt.body, category = prompt.category))
        status("template_added")
    }
    fun saveProject(item: Project) = work { store.put(item); status("saved") }
    fun category(item: CustomCategory) = work { store.put(item); status("saved") }
    fun delete(kind: String, key: String) = work {
        require(!ui.value.busy) { "busy" }
        store.delete(kind, key)
        if (kind == "prompt" && ui.value.editor?.id == key) {
            state.update { it.copy(editor = null, draft = null, editorUncommitted = false) }
            scheduleEditorSave(immediate = true)
        }
        if (kind == "category" && ui.value.options.category == key) options(ui.value.options.copy(category = "general"))
        if (kind == "project") {
            if (ui.value.projectId == key) updateStudio { it.copy(projectId = "", interview = null) }
            if (ui.value.draft?.projectId == key || ui.value.editor?.projectId == key) {
                state.update {
                    it.copy(editor = it.editor?.let { record -> if (record.projectId == key) record.copy(projectId = "") else record },
                        draft = it.draft?.let { edit -> if (edit.projectId == key) edit.copy(projectId = "") else edit })
                }
                scheduleEditorSave(immediate = true)
            }
        }
        status("deleted")
    }

    fun importFile(uri: Uri, backup: Boolean) = work {
        require(!ui.value.busy) { "busy" }
        val prompt = withContext(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Import.txt"
            val input = requireNotNull(resolver.openInputStream(uri)) { "file_invalid" }
            val content = PromptFiles.read(input)
            if (backup) {
                val archive = PromptFiles.decodeArchive(content)
                state.update { it.copy(archivePending = archive) }
                null
            } else {
                val format = PromptFiles.detect(name)
                PromptFiles.validate(content, format)
                Prompt(title = name.substringBeforeLast('.').take(120), body = content, format = format)
            }
        }
        if (prompt != null) edit(prompt)
    }
    fun dismissBackup() = state.update { it.copy(archivePending = null) }
    fun restore() = work {
        require(!ui.value.busy) { "busy" }
        val archive = ui.value.archivePending ?: return@work
        store.restore(archive)
        val recovery = ui.value.recoverEditor()
        val restoredEditor = recovery?.restoreBase(archive)
        updateStudio {
            it.copy(archivePending = null, editor = restoredEditor, draft = recovery?.restoreDraft(archive),
                editorUncommitted = restoredEditor != null && archive.prompts.none { record -> record.id == restoredEditor.id },
                pendingStudioDraft = null, pendingEditor = null, pendingTemplate = null,
                projectId = it.projectId.takeIf { key -> archive.projects.any { project -> project.id == key } }.orEmpty(),
                options = (if (it.concept.isEmpty()) archive.settings.options else it.options).let { options ->
                    val known = categories.any { c -> c.key == options.category } || archive.categories.any { c -> c.id == options.category }
                    if (known) options else options.copy(category = "general")
                })
        }
        scheduleEditorSave(immediate = true)
        status("restored")
    }
    fun erase() = work {
        require(!ui.value.busy) { "busy" }
        clearingWorkspace = true
        try {
            draftSave?.cancelAndJoin()
            editorSave?.cancelAndJoin()
            masterSave?.cancelAndJoin()
            appSave?.cancelAndJoin()
            withContext(Dispatchers.IO) { keys.clear() }
            repo.erase()
            store.restore(Archive(), clearStudioDraft = true)
            state.update { UiState(ready = true, status = "deleted") }
        } finally {
            clearingWorkspace = false
        }
    }
    fun exportPrompt(prompt: Prompt, format: Format, onReady: (ExportFile) -> Unit) = work {
        val text = withContext(Dispatchers.Default) { PromptFiles.export(prompt, format) }
        val file = prompt.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").take(70).ifBlank { "prompt" }
        onReady(ExportFile("$file.${format.extension}", format.mime, text))
    }
    fun exportBackup(onReady: (ExportFile) -> Unit) = work {
        val archive = ui.value.archive
        val text = withContext(Dispatchers.Default) { PromptFiles.encodeArchive(archive) }
        onReady(ExportFile("PromptForge-backup.json", "application/json", text))
    }
    fun finishExport(uri: Uri, file: ExportFile) = work {
        withContext(Dispatchers.IO) {
            val output = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                ?: error("file_invalid")
            output.use { it.write(file.body.toByteArray()) }
        }
        status("exported")
    }

    private fun work(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            status(errorCode(error))
        }
    }
    private fun errorCode(error: Exception): String = when (error) {
        is ProviderError -> error.code
        else -> error.message?.takeIf { it in errorLabels } ?: "operation_error"
    }
}

/** Interview that stays valid if [draft] replaces the studio content. */
fun UiState.keptInterview(draft: StudioDraft): Interview? = draft.interview ?: interview.takeIf {
    sameInterviewTask(concept, draft.concept) && options.sameInterviewScope(draft.options) && projectId == draft.projectId
}

fun UiState.recoverEditor(): EditorRecovery? {
    val base = editor ?: return null
    val draft = draft ?: return null
    if (draft.matches(base) && (!editorUncommitted || draft.text.text.isBlank())) return null
    return EditorRecovery(base.copy(revisions = emptyList()), draft.title, draft.text.text, draft.format, draft.projectId)
}

fun EditorDraft.matches(base: Prompt): Boolean =
    title == base.title && text.text == base.body && format == base.format && projectId == base.projectId
