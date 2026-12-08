package app.promptforge.studio

import org.junit.Assert.*
import org.junit.Test

/** Offline builders: meta prompts, the app-from-scratch prompt and the local score. Nothing here calls a provider. */
class BuilderTest {
    @Test fun metaPromptAddsCorePrinciplesAndADefaultOutput() {
        val spec = MasterSpec(role = "Генератор писем", mission = "Пиши промпты для писем клиентам", inputs = "повод, клиент", kind = MasterKind.META)
        val text = buildMasterPrompt(spec, Language.RU)
        assertTrue(text.startsWith("# Мета-промпт: Генератор писем"))
        assertTrue("## Базовые принципы" in text)
        assertTrue("[PLACEHOLDER: что нужно]" in text)
        assertTrue("## Что выдавать\nТолько готовый промпт" in text)
        assertTrue("{{повод}}" in text && "{{клиент}}" in text)
        // A master prompt never gets the meta principles.
        assertFalse("Базовые принципы" in buildMasterPrompt(spec.copy(kind = MasterKind.MASTER), Language.RU))
    }

    @Test fun metaExamplesAreCompleteInEveryLanguageAndEditingKeepsTheKind() {
        for (language in Language.entries) {
            val spec = masterExample(language, MasterKind.META)
            assertEquals(MasterKind.META, spec.kind)
            assertTrue(spec.toList().count { it.isNotBlank() } >= 9)
            val text = buildMasterPrompt(spec, language)
            assertTrue(language.name, scorePrompt(text).total >= 70)
        }
        val edited = MasterSpec(kind = MasterKind.META).edited(9, "пример")
        assertEquals(MasterKind.META, edited.kind)
        assertEquals("пример", edited.examples)
        assertEquals(10, metaFields.size)
        assertEquals(masterFields.size, metaFields.size)
    }

    @Test fun masterDraftsSavedBeforeMetaPromptsStillLoad() {
        val old = """{"role":"Аналитик","mission":"","context":"","rules":"","steps":"","inputs":"","output":"","checks":"","fallback":""}"""
        val spec = wireJson.decodeFromString<MasterSpec>(old)
        assertEquals("Аналитик", spec.role)
        assertEquals(MasterKind.MASTER, spec.kind)
        assertEquals("", spec.examples)
    }

    @Test fun appPromptCoversEveryPhaseAndKeepsUserTextVerbatim() {
        val spec = AppSpec(name = "Заметки", idea = "Быстрые заметки с тегами.", platforms = setOf(AppPlatform.ANDROID, AppPlatform.WEB),
            stack = "Kotlin, Compose", features = "- Создать заметку — сохраняется за 1 касание\n2) Поиск по тегам", level = AppLevel.RELEASE)
        val text = buildAppPrompt(spec, Language.RU)
        assertEquals(1, splitVariants(text).size)
        assertTrue(text.startsWith("# Программа с нуля: Заметки"))
        assertTrue("1. Создать заметку — сохраняется за 1 касание" in text)
        assertTrue("2. Поиск по тегам" in text)
        assertTrue("Стек: Kotlin, Compose" in text)
        (1..8).forEach { assertTrue("phase $it", "### Этап $it." in text) }
        assertFalse("### Этап 9." in text)
        assertTrue(AppPlatform.ANDROID.release.ru in text && AppPlatform.WEB.release.ru in text)
        assertFalse(AppPlatform.WINDOWS.release.ru in text)
        assertTrue(openMarkers(text).isEmpty())
        assertFalse("Предложи стек" in text)
    }

    @Test fun appLevelsChangeThePhasesAndGapsBecomeMarkers() {
        val idea = AppSpec(idea = "Трекер привычек")
        val mvp = buildAppPrompt(idea.copy(level = AppLevel.MVP), Language.EN)
        val production = buildAppPrompt(idea.copy(level = AppLevel.PRODUCTION), Language.EN)
        assertTrue("### Phase 6." in mvp && "### Phase 7." !in mvp)
        assertTrue("### Phase 9. Operations" in production)
        // Missing name, platforms and features are marked, and a missing stack asks the agent to propose one.
        assertTrue(listOf("[PLACEHOLDER: app name]", "[PLACEHOLDER: platforms]", "[PLACEHOLDER: feature list]").all { it in openMarkers(mvp) })
        assertTrue("Propose a stack" in mvp)
        assertEquals("app_empty", runCatching { buildAppPrompt(AppSpec(audience = "все"), Language.RU) }.exceptionOrNull()?.message)
    }

    @Test fun phasePromptsAreStandaloneAndSaveInOrder() {
        val spec = appExample(Language.UK).copy(layout = AppLayout.PHASES, agent = AppAgent.CHAT)
        val prompts = buildAppPrompts(spec, Language.UK)
        assertEquals(8, prompts.size)
        prompts.forEachIndexed { index, prompt ->
            assertTrue(prompt.startsWith("# Сімейний бюджет · етап ${index + 1} з 8"))
            assertTrue("Сімейний бюджет" in prompt && "Додавання витрати за 3 дотики" in prompt)
            assertTrue(AppAgent.CHAT.workflow.uk in prompt)
        }
        assertEquals(prompts, splitVariants(buildAppPrompt(spec, Language.UK)))
        val (project, records) = appRecords(spec, Language.UK)
        assertEquals("Сімейний бюджет", project.title)
        assertEquals(8, records.size)
        assertTrue(records.all { it.projectId == project.id && it.mode == Mode.BLUEPRINT && it.category == "code" })
        assertEquals(records, records.sortedByDescending { it.created })
    }

    @Test fun appExamplesWorkInEveryLanguageAndOldDraftsLoad() {
        for (language in Language.entries) {
            val text = buildAppPrompt(appExample(language), language)
            assertTrue(language.name, openMarkers(text).isEmpty())
            assertTrue(language.name, text.length in 3000..MAX_TEXT)
        }
        val saved = wireJson.encodeToString(AppSpec.serializer(), appExample(Language.RU))
        assertEquals(appExample(Language.RU), wireJson.decodeFromString(AppSpec.serializer(), saved))
        assertEquals(AppSpec(name = "X"), wireJson.decodeFromString(AppSpec.serializer(), """{"name":"X","unknown":1}"""))
        assertTrue(AppSpec().blank)
        assertFalse(AppSpec(platforms = setOf(AppPlatform.CLI)).blank)
        assertEquals("y", AppSpec().edited(4, "y").features)
    }

    @Test fun localScoreFollowsTheHints() {
        assertEquals(0, scorePrompt("  ").total)
        val weak = scorePrompt("Сделай отчёт")
        assertEquals(40, weak.total)
        val good = scorePrompt("# Отчёт\nПосчитай выручку по категориям из CSV за {{месяц}}. Верни таблицу month, category, revenue. Проверь, что сумма совпадает с исходными строками.")
        assertEquals(90, good.total)
        assertEquals(1, good.sections)
        assertEquals(1, good.variables)
        assertTrue(good.words > 15)
    }

    @Test fun builtInTemplatesHaveValidVariablesInEveryLanguage() {
        assertEquals(builtInTemplates.size, builtInTemplates.map { it.id }.distinct().size)
        for (template in builtInTemplates) {
            assertTrue(template.id.startsWith("seed-"))
            assertTrue(categories.any { it.key == template.category })
            for (language in Language.entries) assertTrue("${template.id} $language", templateVariables(template.body[language]).isNotEmpty())
        }
    }

    @Test fun everyModeAndKindHasLabelsAndBuildersPointToScreens() {
        Mode.entries.forEach { assertTrue(it.title.ru.isNotBlank() && it.title.en.isNotBlank() && it.title.uk.isNotBlank()) }
        PromptKind.entries.filter { it != PromptKind.AUTO }.forEach { assertTrue(it.instruction.isNotBlank()) }
        assertEquals(Screen.MASTER, builderScreen(Mode.META))
        assertEquals(Screen.APP, builderScreen(Mode.BLUEPRINT))
        assertNull(builderScreen(Mode.AUDIT))
        assertFalse(Mode.AUDIT.writesPrompt || Mode.DEVELOP.writesPrompt)
    }
}
