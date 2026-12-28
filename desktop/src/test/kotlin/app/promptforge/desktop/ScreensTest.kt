package app.promptforge.desktop

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import app.promptforge.studio.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.Executors
import javax.imageio.ImageIO

/**
 * The real Windows interface driven off-screen, without a key and without a network.
 * Set PROMPTFORGE_SCREENS to a folder to keep a picture of every step.
 */
@OptIn(ExperimentalTestApi::class)
class ScreensTest {
    private val directory = Files.createTempDirectory("promptforge-screens-test")
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val pictures = System.getenv("PROMPTFORGE_SCREENS")?.let { Paths.get(it) }
    private var shot = 0

    @After fun cleanUp() {
        scope.cancel()
        main.close()
        directory.toFile().deleteRecursively()
    }

    private fun ComposeUiTest.save(name: String) {
        val folder = pictures ?: return
        waitForIdle()
        Files.createDirectories(folder)
        val roots = onAllNodes(isRoot())
        val image = roots[roots.fetchSemanticsNodes().lastIndex].captureToImage()
        ImageIO.write(image.toAwtImage(), "png", folder.resolve("%02d-%s.png".format(++shot, name)).toFile())
    }

    private fun ComposeUiTest.see(text: String) =
        waitUntil("«$text»", 10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.press(text: String) {
        see(text)
        val button = onAllNodes(hasText(text) and hasClickAction()).onFirst()
        runCatching { button.performScrollTo() }
        button.performClick()
        waitForIdle()
    }

    @Test fun firstPromptIsCreatedCheckedAndFoundWithoutAKey() = runDesktopComposeUiTest(1220, 860) {
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> error("no network in this test") }
        setContent { DesktopApp(model) }

        press("Русский")
        save("key")
        onAllNodesWithContentDescription("Справка", substring = true).onFirst().performClick()
        see("Для чего")
        save("key-help")
        press("Понятно")
        press("Работать без AI")
        save("first-prompt")
        onNode(hasSetTextAction()).performTextInput("Напиши письмо клиенту Анне о переносе встречи с 14 на 20 марта, вежливо, до 120 слов")
        press("Создать промпт")
        see("Как получился промпт")
        save("editor")
        val body = model.ui.value.archive.prompts.single().body
        assertTrue(body, body.contains("20 марта") && body.contains("120 слов") && body.contains("Анне"))

        press("Проверить и исправить")
        see("Оценка без AI")
        save("check")
        press("Закрыть")
        press("Ещё")
        see("Сделать короче")
        save("more")
        press("Закрыть")

        model.show(Screen.STUDIO)
        see("Что я понял")
        // A short message may still lie over the card for a few seconds.
        waitUntil("message gone", 20_000) { onAllNodesWithText("Результат сохранён", substring = true).fetchSemanticsNodes().isEmpty() }
        save("studio")
        press("Каким будет промпт")
        see("Язык результата")
        onNodeWithText("Как работает AI").performScrollTo()
        save("studio-options")

        Screen.entries.forEach { screen ->
            model.show(screen)
            see(screen.title[Language.RU])
            save(screen.name.lowercase())
        }
        model.show(Screen.HELP)
        onNode(hasSetTextAction()).performTextInput("бюджет")
        see("Поля и кнопки")
        save("help-search")
        assertTrue(model.ui.value.archive.usage.isEmpty())
    }

    /** No label may be missing or crash a screen in any language. */
    @Test fun everyScreenOpensInEveryLanguage() = runDesktopComposeUiTest(900, 700) {
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> error("no network in this test") }
        setContent { DesktopApp(model) }
        waitUntil { model.ui.value.ready }
        model.finishOnboarding("Compare three delivery options for a small online shop")
        waitUntil("prompt", 10_000) { model.ui.value.archive.prompts.isNotEmpty() && !model.ui.value.busy }
        Language.entries.forEach { language ->
            model.chooseLanguage(language)
            Screen.entries.forEach { screen ->
                model.show(screen)
                waitForIdle()
                see(screen.title[language])
            }
            model.show(Screen.STUDIO)
            save("studio-" + language.name.lowercase())
        }
    }
}
