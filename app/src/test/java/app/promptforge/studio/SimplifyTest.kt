package app.promptforge.studio

import org.junit.Assert.*
import org.junit.Test

/** The short path: automatic mode choice, navigation sections and the first-run model. */
class SimplifyTest {
    @Test fun pastedPromptIsImprovedAndIdeaIsCreated() {
        val prompt = """
            Ты — опытный редактор.
            Задача: сократи текст письма.
            Требования: сохрани факты и даты.
            Формат ответа: один абзац.
        """.trimIndent()
        assertEquals(Mode.IMPROVE, suggestMode(prompt).mode)
        assertEquals(Mode.IMPROVE, suggestMode("# Role\nYou are a support agent.\n## Rules\n- Be brief").mode)
        assertEquals(Mode.CREATE, suggestMode("письмо клиенту о переносе сроков").mode)
        assertEquals(PromptKind.AUTO, suggestMode("письмо клиенту о переносе сроков").kind)
    }

    @Test fun kindFollowsCyrillicAndLatinKeywords() {
        assertEquals(PromptKind.IMAGE, suggestMode("Нарисуй кота в космосе").kind)
        assertEquals(PromptKind.IMAGE, suggestMode("logo for a coffee shop").kind)
        assertEquals(PromptKind.CODING, suggestMode("Найди баг в коде функции оплаты").kind)
        assertEquals(PromptKind.CODING, suggestMode("Знайди помилку у функції оплати").kind)
        assertTrue(suggestMode("https://github.com/octo/demo").repository)
    }

    @Test fun automaticChoiceKeepsModesTheUserPicked() {
        val suggestion = suggestMode("Нарисуй кота")
        assertEquals(Mode.CREATE, GenerationOptions(mode = Mode.IMPROVE).withSuggestion(suggestion).mode)
        assertEquals(PromptKind.IMAGE, GenerationOptions().withSuggestion(suggestion).kind)
        // Modes outside the everyday pair and hand-picked kinds stay as they are.
        assertEquals(Mode.META, GenerationOptions(mode = Mode.META).withSuggestion(suggestion).mode)
        assertEquals(PromptKind.SYSTEM, GenerationOptions(kind = PromptKind.SYSTEM).withSuggestion(suggestion).kind)
    }

    @Test fun everyScreenBelongsToAtMostFiveSections() {
        assertEquals(5, Section.entries.size)
        Screen.entries.filter { it != Screen.SETTINGS }.forEach { assertNotNull(it.name, it.section) }
        assertNull(Screen.SETTINGS.section)
        Section.entries.forEach { assertEquals(it, it.home.section) }
        // Every 1.6.0 screen is still reachable.
        listOf(Screen.STUDIO, Screen.EDITOR, Screen.HISTORY, Screen.LIBRARY, Screen.MASTER, Screen.APP, Screen.ASSISTANT,
            Screen.PROJECTS, Screen.COMPARE, Screen.ANALYTICS, Screen.HELP).forEach { screen ->
            assertTrue(screen.name, screen in libraryScreens || screen in toolScreens || screen == Screen.STUDIO || screen == Screen.EDITOR)
        }
    }

    @Test fun firstRunPicksAFreeModel() {
        val free = Model("a:free", "A", java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, 8_000)
        val bigFree = free.copy(id = "b:free", context = 128_000)
        val paid = free.copy(id = "c", inputRate = java.math.BigDecimal.ONE, context = 1_000_000)
        assertEquals("b:free", freeDefault(listOf(free, paid, bigFree))?.id)
        assertNull(freeDefault(listOf(paid)))
    }

    @Test fun olderSettingsAndDraftsLoadWithDefaults() {
        val settings = wireJson.decodeFromString<Settings>("""{"language":"RU"}""")
        assertFalse(settings.expert)
        assertFalse(settings.onboarded)
        val draft = wireJson.decodeFromString<StudioDraft>("""{"concept":"Идея","options":{}}""")
        assertTrue(draft.auto)
        assertNull(draft.repo)
        val project = wireJson.decodeFromString<Project>("""{"id":"p","title":"Old"}""")
        assertEquals("", project.repo)
    }
}
