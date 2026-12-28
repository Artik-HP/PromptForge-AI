package app.promptforge.studio

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model by lazy { androidx.lifecycle.ViewModelProvider(this)[StudioViewModel::class.java] }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity receives the same intent again; the draft already holds that text.
        if (savedInstanceState == null) receive(intent)
        setContent {
            val ui by model.ui.collectAsStateWithLifecycle()
            val repo by model.repo.ui.collectAsStateWithLifecycle()
            ForgeApp(ui, repo, model)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_SEND -> model.receive(intent.getCharSequenceExtra(Intent.EXTRA_TEXT))
            Intent.ACTION_PROCESS_TEXT -> model.receive(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
        }
    }

    override fun onStop() {
        model.flushDrafts()
        super.onStop()
    }
}

private val light = lightColorScheme(
    primary = Color(0xFF5946A6), onPrimary = Color.White, primaryContainer = Color(0xFFE9E0FF),
    onPrimaryContainer = Color(0xFF24154D), secondary = Color(0xFF3D665D), secondaryContainer = Color(0xFFD2F4E8),
    background = Color(0xFFF8F7FC), surface = Color(0xFFF8F7FC), surfaceContainer = Color(0xFFF0EDF7),
    surfaceContainerLow = Color(0xFFFCFAFF), surfaceContainerHigh = Color(0xFFEAE6F3),
    onSurface = Color(0xFF211F2C), onSurfaceVariant = Color(0xFF5C586A), outlineVariant = Color(0xFFDCD5E7)
)
private val dark = darkColorScheme(
    primary = Color(0xFFCEBFFF), onPrimary = Color(0xFF2C1D58), primaryContainer = Color(0xFF423078),
    onPrimaryContainer = Color(0xFFE9E0FF), secondary = Color(0xFF9ED9C9), secondaryContainer = Color(0xFF244E44),
    background = Color(0xFF13121D), surface = Color(0xFF13121D), surfaceContainer = Color(0xFF211F2D),
    surfaceContainerLow = Color(0xFF1A1925), surfaceContainerHigh = Color(0xFF2B2938),
    onSurface = Color(0xFFF1EBFA), onSurfaceVariant = Color(0xFFC6BFD4), outlineVariant = Color(0xFF484354)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ForgeApp(ui: UiState, repo: RepoState, model: StudioViewModel) {
    val language = ui.archive.settings.language
    val night = when (ui.archive.settings.theme) { Theme.SYSTEM -> isSystemInDarkTheme(); Theme.DARK -> true; Theme.LIGHT -> false }
    val context = LocalContext.current
    val window = (context as? Activity)?.window
    SideEffect {
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !night
            controller.isAppearanceLightNavigationBars = !night
        }
    }
    CompositionLocalProvider(LocalLanguage provides language) {
        MaterialTheme(colorScheme = if (night) dark else light) {
            val messages = remember { SnackbarHostState() }
            val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) model.importFile(uri, false)
            }
            val backup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) model.importFile(uri, true)
            }
            val create = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                val file = model.pendingExport
                model.pendingExport = null
                if (result.resultCode == Activity.RESULT_OK) {
                    // The process can be recreated while the system picker is open.
                    if (file == null) model.status("export_lost")
                    else result.data?.data?.let { model.finishExport(it, file) }
                }
            }
            val export: (ExportFile) -> Unit = { file ->
                model.pendingExport = file
                create.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = file.mime
                    putExtra(Intent.EXTRA_TITLE, file.name)
                })
            }
            LaunchedEffect(ui.status, language) {
                val code = ui.status ?: return@LaunchedEffect
                messages.showSnackbar((errorLabels[code] ?: errorLabels.getValue("operation_error"))[language])
                if (model.ui.value.status == code) model.status(null)
            }
            BackHandler(ui.screen != Screen.HOME) { model.show(if (ui.screen in toolScreens) Screen.TOOLS else Screen.HOME) }
            BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                val wide = maxWidth >= 720.dp
                Scaffold(
                    topBar = {
                        Surface(color = MaterialTheme.colorScheme.background) {
                            Row(Modifier.statusBarsPadding().height(64.dp).fillMaxWidth().padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                        Glyph("spark", MaterialTheme.colorScheme.onPrimaryContainer, Modifier.size(23.dp))
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Text("PromptForge AI", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (ui.busy) TextButton(onClick = model::cancel) { Text(l("Отмена", "Cancel", "Скасувати")) }
                                else IconButton(onClick = { model.show(Screen.SETTINGS) },
                                    modifier = Modifier.semantics { contentDescription = Screen.SETTINGS.title[language] }) {
                                    Glyph("gear", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(22.dp))
                                }
                            }
                        }
                    },
                    bottomBar = {
                        if (!wide) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            Section.entries.forEach { section ->
                                NavigationBarItem(selected = ui.screen.section == section, onClick = { model.show(section.home) },
                                    icon = { Glyph(section.home.name, LocalContentColor.current, Modifier.size(21.dp)) },
                                    label = { Text(section.title.local(), maxLines = 1, softWrap = false,
                                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)) })
                            }
                        }
                    },
                    snackbarHost = { SnackbarHost(messages) }
                ) { padding ->
                    Row(Modifier.padding(padding).fillMaxSize().imePadding()) {
                        if (wide) Column(Modifier.width(176.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Section.entries.forEach { section ->
                                val selected = ui.screen.section == section
                                Surface(shape = RoundedCornerShape(16.dp),
                                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent) {
                                    Row(Modifier.fillMaxWidth().clickable(role = Role.Tab) { model.show(section.home) }.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Glyph(section.home.name, MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(22.dp))
                                        Text(section.title.local(), style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                        if (!ui.ready) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        else Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                            Box(Modifier.widthIn(max = 900.dp).fillMaxWidth().fillMaxHeight()) {
                                when (ui.screen) {
                                    Screen.HOME -> if (ui.firstRun)
                                        Onboarding(ui.hasKey && ui.catalog.isNotEmpty(), ui.loadingModels,
                                            { model.chooseLanguage(it) }, model::connectOpenRouter, model::finishOnboarding)
                                    else HomeContent(ui.concept, { action -> model.home(action) }, { model.show(Screen.STUDIO) })
                                    Screen.STUDIO -> StudioScreen(ui, model)
                                    Screen.EDITOR -> EditorScreen(ui, model, { import.launch(arrayOf("*/*")) }, export)
                                    Screen.HISTORY, Screen.LIBRARY, Screen.PROJECTS -> Column(Modifier.fillMaxSize()) {
                                        LibraryTabs(ui.screen, model::show)
                                        Box(Modifier.weight(1f)) {
                                            when (ui.screen) {
                                                Screen.HISTORY -> HistoryScreen(ui, model)
                                                Screen.LIBRARY -> LibraryScreen(ui, model)
                                                else -> ProjectsScreen(ui, model)
                                            }
                                        }
                                    }
                                    Screen.TOOLS -> ToolsContent(toolScreens, model::show)
                                    Screen.REPO -> RepoContent(repo, model.repo, ui.archive.projects, model::repoBuild, model::repoImprove, model::linkRepo)
                                    Screen.MASTER -> MasterScreen(ui, model)
                                    Screen.APP -> AppScreen(ui, model)
                                    Screen.ASSISTANT -> AssistantScreen(ui, model)
                                    Screen.COMPARE -> CompareContent(ui.editor?.let { base ->
                                        // What the editor holds now, not a copy taken when the screen was first opened.
                                        ui.draft?.let { base.copy(title = it.title, body = it.text.text, format = it.format) } ?: base
                                    }, ui.archive, model::show)
                                    Screen.ANALYTICS -> AnalyticsScreen(ui)
                                    Screen.SETTINGS -> SettingsScreen(ui, model, { model.exportBackup(export) }, { backup.launch(arrayOf("*/*")) })
                                    Screen.HELP -> HelpContent(model::show)
                                }
                            }
                        }
                    }
                }
            }
            ui.repoConsent?.let { proposal ->
                proposal.plan.input.repo?.let { attachment ->
                    RepoConsentDialog(attachment, proposal.plan.input.profile.name,
                        proposal.estimate.setScale(6, java.math.RoundingMode.UP).stripTrailingZeros().toPlainString(),
                        model::dismissRepoConsent) { model.approveRepo(proposal) }
                }
            }
            ui.assistConsent?.let { plan ->
                plan.repo?.let { attachment ->
                    RepoConsentDialog(attachment, plan.profile.name, plan.estimate.setScale(6, java.math.RoundingMode.UP).stripTrailingZeros().toPlainString(),
                        model::dismissAssistConsent) { model.approveAssistRepo(plan) }
                }
            }
            ui.proposal?.let { proposal ->
                val plan = proposal.plan
                Confirm(
                    l("Разрешить расходы?", "Authorize spending?", "Дозволити витрати?"),
                    l("Провайдер получит исходный текст и контекст проекта.", "The provider will receive the source and project context.", "Провайдер отримає вихідний текст і контекст проєкту.") +
                        "\n\n${plan.input.profile.name} · ${plan.stages.size} · USD ${plan.budget.toPlainString()}\n" +
                        l("Оценка расхода", "Estimated spend", "Оцінка витрат") + " ≈ USD " +
                        proposal.estimate.setScale(6, java.math.RoundingMode.UP).stripTrailingZeros().toPlainString() + "\n" +
                        (if (proposal.estimate <= plan.budget) "" else l(
                            "Бюджета может не хватить на все этапы. Выполненные этапы будут оплачены.",
                            "The budget may not cover every stage. Completed stages are still billed.",
                            "Бюджету може не вистачити на всі етапи. Виконані етапи буде оплачено.") + "\n") +
                        plan.stages.joinToString("\n") { "${it.stage.title[language]} · ${it.model.id}" } + repairNote(plan) +
                        if (plan.input.profile.openRouter) "" else "\n\n" + l("Тарифы собственного API проверяются на его стороне.", "Your API controls its own billing.", "Власний API контролює свої тарифи."),
                    l("Разрешить этот запуск", "Authorize this run", "Дозволити цей запуск"),
                    model::dismissProposal, { model.approve(proposal) }
                )
            }
            ui.assistProposal?.let { plan ->
                Confirm(
                    l("Разрешить расходы?", "Authorize spending?", "Дозволити витрати?"),
                    l("Провайдер получит вопрос, последние сообщения чата и выбранный текст.",
                        "The provider will receive the question, recent chat messages and the selected text.",
                        "Провайдер отримає питання, останні повідомлення чату й вибраний текст.") +
                        "\n\n${plan.profile.name} · ${plan.model.id}\n" +
                        l("Бюджет", "Budget", "Бюджет") + " USD ${plan.budget.toPlainString()}\n" +
                        l("Оценка расхода", "Estimated spend", "Оцінка витрат") + " ≈ USD " +
                        plan.estimate.setScale(6, java.math.RoundingMode.UP).stripTrailingZeros().toPlainString(),
                    l("Разрешить этот вопрос", "Authorize this question", "Дозволити це питання"),
                    model::dismissAssist, { model.approveAssist(plan) }
                )
            }
            ui.pendingTemplate?.let { draft ->
                VariablesDialog(draft.template.title, draft.template.body, draft.variables,
                    l("Подставить в студию", "Apply to studio", "Підставити в студію"), model::dismissTemplate, model::applyTemplateValues)
            }
            ui.pendingEditor?.let {
                Confirm(
                    l("Заменить черновик редактора?", "Replace editor draft?", "Замінити чернетку редактора?"),
                    l("Текущие правки будут отброшены. Чтобы сохранить их в истории, сначала нажмите «Сохранить» в редакторе.",
                        "The current edits will be discarded. To keep them in history, save them in the editor first.",
                        "Поточні правки буде відкинуто. Щоб зберегти їх в історії, спочатку натисніть «Зберегти» в редакторі."),
                    l("Отбросить и открыть", "Discard and open", "Відкинути й відкрити"),
                    model::dismissEditorSwitch, model::confirmEditorSwitch
                )
            }
            ui.pendingStudioDraft?.let { draft ->
                val clear = draft.concept.isEmpty()
                val sameText = !clear && draft.concept == ui.concept
                Confirm(
                    if (clear) l("Очистить черновик?", "Clear draft?", "Очистити чернетку?")
                    else l("Заменить черновик?", "Replace draft?", "Замінити чернетку?"),
                    if (clear) l("Текст черновика будет удалён с устройства.",
                        "This clears the studio draft from this device.", "Текст чернетки буде видалено зі студії та з пристрою.")
                    else if (sameText) l("Контекст задачи изменится, и ответы на уточняющие вопросы будут удалены.",
                        "The task context will change and your interview answers will be removed.",
                        "Контекст завдання зміниться, і відповіді на уточнювальні питання буде видалено.")
                    else l("В студии уже есть текст. Подтвердите, чтобы загрузить новый текст вместо текущего.",
                        "The studio already contains text. Confirm to replace it with the new text.",
                        "У студії вже є текст. Підтвердьте його заміну новим текстом."),
                    if (clear) l("Очистить", "Clear", "Очистити") else l("Заменить", "Replace", "Замінити"),
                    model::dismissStudioDraft, model::replaceStudioDraft
                )
            }
            ui.archivePending?.let {
                Confirm(l("Восстановить данные?", "Restore data?", "Відновити дані?"),
                    l("Копия заменит историю, проекты, шаблоны, настройки и статистику.", "The backup will replace history, projects, templates, preferences and statistics.", "Копія замінить історію, проєкти, шаблони, налаштування та статистику.") +
                        "\n\n${it.prompts.size} · ${it.projects.size} · ${it.templates.size}",
                    l("Восстановить", "Restore", "Відновити"), model::dismissBackup, { model.restore() })
            }
        }
    }
}
