package app.promptforge.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.promptforge.studio.*
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Path
import java.nio.file.Paths
import javax.imageio.ImageIO

fun main() = application {
    val model = remember { DesktopModel() }
    val icon = remember {
        Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")
            ?.use { BitmapPainter(ImageIO.read(it).toComposeImageBitmap()) }
    }
    Window(onCloseRequest = { model.flush(); exitApplication() }, title = "PromptForge AI", icon = icon,
        state = rememberWindowState(width = 1220.dp, height = 860.dp)) {
        DesktopApp(model, window)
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

/** Screens of the Windows app. Comparison and help stay Android-only for now. */
val desktopScreens = listOf(Screen.HOME, Screen.STUDIO, Screen.EDITOR, Screen.HISTORY, Screen.LIBRARY, Screen.PROJECTS, Screen.TOOLS,
    Screen.REPO, Screen.APP, Screen.MASTER, Screen.ASSISTANT, Screen.ANALYTICS, Screen.SETTINGS)
val desktopTools = toolScreens.filter { it in desktopScreens }

fun copyText(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)

fun chooseFile(parent: Frame?, title: String, save: Boolean, name: String = ""): Path? {
    val dialog = FileDialog(parent, title, if (save) FileDialog.SAVE else FileDialog.LOAD)
    dialog.file = name
    dialog.isVisible = true
    return dialog.file?.let { Paths.get(dialog.directory, it) }
}

@Composable
fun DesktopApp(model: DesktopModel, window: Frame? = null) {
    val ui by model.ui.collectAsState()
    val repo by model.repo.ui.collectAsState()
    val language = ui.archive.settings.language
    val night = when (ui.archive.settings.theme) { Theme.SYSTEM -> isSystemInDarkTheme(); Theme.DARK -> true; Theme.LIGHT -> false }
    CompositionLocalProvider(LocalLanguage provides language) {
        MaterialTheme(colorScheme = if (night) dark else light) {
            val messages = remember { SnackbarHostState() }
            LaunchedEffect(ui.status, language) {
                val code = ui.status ?: return@LaunchedEffect
                messages.showSnackbar((errorLabels[code] ?: errorLabels.getValue("operation_error"))[language])
                if (model.ui.value.status == code) model.status(null)
            }
            Scaffold(snackbarHost = { SnackbarHost(messages) }) { padding ->
                Row(Modifier.padding(padding).fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer, header = {
                        Glyph("spark", MaterialTheme.colorScheme.primary, Modifier.padding(top = 12.dp, bottom = 8.dp).size(28.dp))
                    }) {
                        Section.entries.forEach { section ->
                            NavigationRailItem(selected = ui.screen.section == section, onClick = { model.show(section.home) },
                                icon = { Glyph(section.home.name, LocalContentColor.current, Modifier.size(21.dp)) },
                                label = { Text(section.title.local(), maxLines = 1, style = MaterialTheme.typography.labelSmall) })
                        }
                        Spacer(Modifier.weight(1f))
                        NavigationRailItem(selected = ui.screen == Screen.SETTINGS, onClick = { model.show(Screen.SETTINGS) },
                            icon = { Glyph("gear", LocalContentColor.current, Modifier.size(21.dp)) },
                            label = { Text(Screen.SETTINGS.title.local(), maxLines = 1, style = MaterialTheme.typography.labelSmall) })
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (ui.busy) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(ui.stage?.title?.local() ?: l("Подключение", "Connecting", "Підключення"))
                                LinearProgressIndicator(Modifier.weight(1f))
                                TextButton(onClick = model::cancel) { Text(l("Отмена", "Cancel", "Скасувати")) }
                            }
                        }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            if (!ui.ready) CircularProgressIndicator(Modifier.padding(40.dp))
                            else Box(Modifier.widthIn(max = 1040.dp).fillMaxSize()) {
                                when (ui.screen) {
                                    Screen.HOME -> if (!ui.archive.settings.onboarded && ui.archive.prompts.isEmpty() && !ui.hasKey)
                                        Onboarding(ui.hasKey && ui.catalog.isNotEmpty(), ui.loadingModels,
                                            { language -> model.configure { it.copy(language = language) } }, model::connectOpenRouter, model::finishOnboarding)
                                    else HomeContent(ui.concept, model::home) { model.show(Screen.STUDIO) }
                                    Screen.EDITOR -> EditorPane(ui, model, window)
                                    Screen.HISTORY, Screen.LIBRARY, Screen.PROJECTS -> Column(Modifier.fillMaxSize()) {
                                        LibraryTabs(ui.screen) { screen -> model.show(screen) }
                                        Box(Modifier.weight(1f)) {
                                            when (ui.screen) {
                                                Screen.HISTORY -> HistoryPane(ui, model)
                                                Screen.LIBRARY -> LibraryPane(ui, model)
                                                else -> ProjectsPane(ui, model)
                                            }
                                        }
                                    }
                                    Screen.TOOLS -> ToolsContent(desktopTools, model::show)
                                    Screen.REPO -> RepoContent(repo, model.repo, ui.archive.projects, model::repoBuild, model::repoImprove, model::linkRepo)
                                    Screen.MASTER -> MasterPane(ui, model)
                                    Screen.APP -> AppPane(ui, model)
                                    Screen.ASSISTANT -> AssistantPane(ui, model)
                                    Screen.ANALYTICS -> AnalyticsPane(ui)
                                    Screen.SETTINGS -> SettingsPane(ui, model, window)
                                    else -> StudioPane(ui, model)
                                }
                            }
                        }
                    }
                }
            }
            Dialogs(ui, model)
        }
    }
}

@Composable
private fun Dialogs(ui: DesktopState, model: DesktopModel) {
    val language = LocalLanguage.current
    fun usd(value: java.math.BigDecimal) = "USD " + value.setScale(6, java.math.RoundingMode.UP).stripTrailingZeros().toPlainString()
    ui.proposal?.let { proposal ->
        val plan = proposal.plan
        Confirm(l("Разрешить расходы?", "Authorize spending?", "Дозволити витрати?"),
            l("Провайдер получит исходный текст и параметры.", "The provider will receive the source and settings.", "Провайдер отримає вихідний текст і параметри.") +
                "\n\n${plan.input.profile.name} · " + l("бюджет", "budget", "бюджет") + " ${usd(plan.budget)}\n" +
                l("Оценка расхода", "Estimated spend", "Оцінка витрат") + " ≈ ${usd(proposal.estimate)}\n" +
                plan.stages.joinToString("\n") { "${it.stage.title[language]} · ${it.model.id}" },
            l("Разрешить этот запуск", "Authorize this run", "Дозволити цей запуск"), model::dismissProposal, model::approve)
    }
    ui.assistProposal?.let { plan ->
        Confirm(l("Разрешить расходы?", "Authorize spending?", "Дозволити витрати?"),
            l("Провайдер получит вопрос, последние сообщения чата и выбранный текст.",
                "The provider will receive the question, recent chat messages and the selected text.",
                "Провайдер отримає питання, останні повідомлення чату й вибраний текст.") +
                "\n\n${plan.profile.name} · ${plan.model.id}\n" + l("Бюджет", "Budget", "Бюджет") + " ${usd(plan.budget)}\n" +
                l("Оценка расхода", "Estimated spend", "Оцінка витрат") + " ≈ ${usd(plan.estimate)}",
            l("Разрешить этот вопрос", "Authorize this question", "Дозволити це питання"), model::dismissAssist, model::approveAssist)
    }
    ui.repoConsent?.let { proposal ->
        ui.repoAttachment?.let { attachment ->
            RepoConsentDialog(attachment, proposal.plan.input.profile.name,
                proposal.estimate.setScale(6, java.math.RoundingMode.UP).stripTrailingZeros().toPlainString(),
                model::dismissRepoConsent, model::approveRepo)
        }
    }
    ui.confirm?.let { Confirm(it.title[language], it.body[language], it.action[language], model::dismissConfirm, model::acceptConfirm) }
    ui.fill?.let { (template, variables) -> FillDialog(template.title, variables, model::dismissFill, model::applyFill,
        l("Подставить в студию", "Apply to studio", "Підставити в студію")) }
}
