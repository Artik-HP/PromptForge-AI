package app.promptforge.desktop

import app.promptforge.studio.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.nio.file.Files
import java.util.concurrent.Executors

/** Windows storage, DPAPI keys and the desktop flow. Every record and key here is fictional. */
class DesktopTest {
    private val directory = Files.createTempDirectory("promptforge-desktop-test")
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val profile = ProviderProfile()
    private val fictionalKey = "sk-or-v1-fictional-test-key-0000"

    @After fun cleanUp() {
        scope.cancel()
        main.close()
        directory.toFile().deleteRecursively()
    }

    @Test fun archiveAndDraftsSurviveARestart() {
        val store = DesktopStore(directory)
        val prompt = Prompt(title = "Вымышленная запись", body = "Тестовый текст")
        store.writeArchive(Archive(prompts = listOf(prompt)))
        val chat = (1..60).map { ChatTurn(it % 2 == 0, "сообщение $it", it.toLong()) }
        store.writeDrafts(DesktopDrafts(concept = "черновик", master = MasterSpec(role = "Аналитик"), chat = chat))

        val reopened = DesktopStore(directory)
        assertEquals(listOf(prompt), reopened.readArchive().first.prompts)
        val drafts = reopened.readDrafts().first
        assertEquals("черновик", drafts.concept)
        assertEquals("Аналитик", drafts.master.role)
        assertEquals(MAX_CHAT_TURNS, drafts.chat.size)
        assertEquals("сообщение 60", drafts.chat.last().text)
        assertFalse(Files.list(directory).use { files -> files.anyMatch { it.fileName.toString().endsWith(".tmp") } })
    }

    @Test fun damagedFileIsSetAsideNotOverwritten() {
        val file = directory.resolve("workspace.json")
        Files.writeString(file, "{ broken")
        val (archive, recovered) = DesktopStore(directory).readArchive()
        assertTrue(recovered)
        assertTrue(archive.prompts.isEmpty())
        val aside = Files.list(directory).use { files -> files.filter { it.fileName.toString().startsWith("workspace.json.corrupt-") }.toList() }
        assertEquals(1, aside.size)
        assertEquals("{ broken", Files.readString(aside.single()))
    }

    @Test fun keyIsEncryptedAndBoundToTheProviderAddress() {
        val keys = DesktopKeys(directory)
        keys.put(profile, fictionalKey)
        assertEquals(fictionalKey, keys.get(profile))
        val stored = Files.list(directory.resolve("provider_credentials")).use { it.toList() }.single()
        assertFalse(String(Files.readAllBytes(stored), Charsets.ISO_8859_1).contains(fictionalKey))
        assertNull(keys.get(profile.copy(baseUrl = "https://example.test/api/v1")))

        Files.write(stored, Files.readAllBytes(stored).also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })
        assertEquals("key_invalid", runCatching { keys.get(profile) }.exceptionOrNull()?.message)
        keys.delete(profile)
        assertNull(keys.get(profile))
    }

    private val free = Model("synthetic/free:free", "Synthetic free", BigDecimal.ZERO, BigDecimal.ZERO, 100_000)

    private class Synthetic(val model: Model, val reply: String) : AiProvider {
        val requests = mutableListOf<ChatRequest>()
        override suspend fun check() = Unit
        override suspend fun models() = listOf(model)
        override suspend fun complete(request: ChatRequest, onText: (String) -> Unit): Completion {
            requests += request
            onText(reply)
            return Completion(reply, request.model.id, 12, 6, BigDecimal.ZERO)
        }
    }

    private fun waitFor(model: DesktopModel, condition: (DesktopState) -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!condition(model.ui.value)) delay(20) }
    }

    @Test fun freeModelGeneratesSavesAndAnswersWithoutApproval() {
        DesktopKeys(directory).put(profile, fictionalKey)
        val provider = Synthetic(free, "# Синтетический промпт\nВерни список из трёх пунктов и проверь каждый.")
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> provider }
        waitFor(model) { it.ready && it.hasKey }

        model.loadModels(false)
        waitFor(model) { it.catalog.isNotEmpty() && !it.loadingModels }
        model.chooseModel(null, free)
        model.concept("Сделай промпт для вымышленного отчёта")
        model.prepare(false)
        waitFor(model) { it.archive.prompts.isNotEmpty() && !it.busy }

        val state = model.ui.value
        assertNull(state.proposal)
        assertEquals(Screen.EDITOR, state.screen)
        assertTrue(state.archive.prompts.first().body.startsWith("# Синтетический"))
        assertTrue(state.archive.usage.isNotEmpty())

        model.assistInput("Что улучшить?")
        model.assistContext(AssistContext.EDITOR)
        model.askAssistant()
        waitFor(model) { it.chat.size == 2 && !it.busy }
        assertNull(model.ui.value.assistProposal)
        assertTrue(provider.requests.last().user.contains("Синтетический промпт"))

        model.flush()
        val reopened = DesktopStore(directory)
        assertEquals(2, reopened.readDrafts().first.chat.size)
        assertEquals(1, reopened.readArchive().first.prompts.size)
    }

    @Test fun withoutAKeyThePromptIsBuiltOnThisComputer() {
        val provider = Synthetic(free, "не должно понадобиться")
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> provider }
        waitFor(model) { it.ready }
        assertFalse(model.ui.value.aiReady)

        model.chooseLanguage(Language.RU)
        model.finishOnboarding("Напиши письмо клиенту Анне о переносе встречи на 20 марта, до 120 слов")
        waitFor(model) { it.archive.prompts.isNotEmpty() && !it.busy }
        val prompt = model.ui.value.archive.prompts.single()
        assertEquals(Screen.EDITOR, model.ui.value.screen)
        assertTrue(prompt.body.contains("20 марта") && prompt.body.contains("120 слов"))
        assertTrue(provider.requests.isEmpty())
        assertTrue(model.ui.value.archive.usage.isEmpty())

        model.show(Screen.STUDIO)
        model.clarify()
        assertTrue(model.ui.value.interview?.questions.orEmpty().isNotEmpty() || model.ui.value.status == "no_questions")
    }

    @Test fun missingCatalogIsLoadedAndAFreeModelChosen() {
        DesktopKeys(directory).put(profile, fictionalKey)
        val provider = Synthetic(free, "# Синтетический промпт\nОпиши вымышленный товар в трёх пунктах.")
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> provider }
        waitFor(model) { it.ready && it.hasKey }
        model.concept("Опиши вымышленный товар в трёх пунктах")
        model.show(Screen.STUDIO)
        model.create(true)
        waitFor(model) { it.archive.prompts.isNotEmpty() && !it.busy }
        assertEquals(free.id, model.ui.value.archive.settings.provider.model)
        assertNotNull(model.ui.value.archive.prompts.first().check)
    }

    @Test fun failedProviderOffersAnOfflineResult() {
        DesktopKeys(directory).put(profile, fictionalKey)
        val broken = object : AiProvider {
            override suspend fun check() = Unit
            override suspend fun models() = listOf(free)
            override suspend fun complete(request: ChatRequest, onText: (String) -> Unit): Completion = throw ProviderError("network")
        }
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> broken }
        waitFor(model) { it.ready && it.hasKey }
        model.concept("Составь вымышленный план обучения на 4 недели")
        model.show(Screen.STUDIO)
        model.create(true)
        waitFor(model) { it.failure != null && !it.busy }
        assertEquals("network", model.ui.value.failure)
        assertTrue(model.ui.value.concept.contains("4 недели"))

        model.create(false)
        waitFor(model) { it.archive.prompts.isNotEmpty() && !it.busy }
        assertNull(model.ui.value.failure)
        assertTrue(model.ui.value.archive.prompts.single().body.contains("4 недели"))
    }

    @Test fun appBuilderDraftSurvivesARestartAndSavesPhasesAsAProject() {
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> Synthetic(free, "") }
        waitFor(model) { it.ready }
        val spec = AppSpec(name = "Вымышленный трекер", idea = "Учёт вымышленных задач.", platforms = setOf(AppPlatform.WINDOWS),
            features = "Добавить задачу\nОтметить выполненной", layout = AppLayout.PHASES, level = AppLevel.MVP)
        model.app(spec)
        model.saveAppPhases()
        waitFor(model) { it.archive.prompts.size == 6 }
        val state = model.ui.value
        val project = state.archive.projects.single()
        assertEquals("Вымышленный трекер", project.title)
        assertTrue(state.archive.prompts.all { it.projectId == project.id && it.mode == Mode.BLUEPRINT })
        assertTrue(state.archive.prompts.first().title.contains("1"))
        model.flush()

        val reopened = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> Synthetic(free, "") }
        waitFor(reopened) { it.ready }
        assertEquals(spec, reopened.ui.value.app)
        waitFor(reopened) { it.archive.prompts.size == 6 }
    }

    @Test fun closingRightAfterSavingKeepsTheLatestArchive() {
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> Synthetic(free, "") }
        waitFor(model) { it.ready }
        repeat(30) { number ->
            model.configure { it.copy(instructions = "правило $number") }
            if (number % 10 == 9) {
                model.flush()
                assertEquals("правило $number", DesktopStore(directory).readArchive().first.settings.instructions)
            }
        }
        // Writes queued before the last flush must not bring back an older version.
        Thread.sleep(300)
        assertEquals("правило 29", DesktopStore(directory).readArchive().first.settings.instructions)
    }

    @Test fun eraseRemovesWorkspaceDraftsAndKeysAfterConfirmation() {
        DesktopKeys(directory).put(profile, fictionalKey)
        DesktopStore(directory).writeArchive(Archive(prompts = listOf(Prompt(title = "Удаляемая запись", body = "x"))))
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> Synthetic(free, "") }
        waitFor(model) { it.ready && it.hasKey && it.archive.prompts.size == 1 }

        model.eraseAll()
        assertNotNull(model.ui.value.confirm)
        assertEquals(1, model.ui.value.archive.prompts.size)
        model.acceptConfirm()
        waitFor(model) { it.archive.prompts.isEmpty() && !it.hasKey }
        assertNull(DesktopKeys(directory).get(profile))
        assertTrue(DesktopStore(directory).readArchive().first.prompts.isEmpty())
    }

    @Test fun repositoryConsentFollowsThePromptThroughTheEditor() {
        DesktopKeys(directory).put(profile, fictionalKey)
        val provider = Synthetic(free, "# Задача\nИсправь сумму в корзине и проверь тестом.")
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> provider }
        waitFor(model) { it.ready && it.hasKey }
        model.loadModels(false)
        waitFor(model) { it.catalog.isNotEmpty() && !it.loadingModels }
        model.chooseModel(null, free)
        val attachment = RepoAttachment("owner/fictional", true, listOf("src/cart.ts"), 40)
        model.repoBuild("# Задача\nИсправь сумму в корзине.", attachment)
        waitFor(model) { it.editor != null }
        model.refine(model.ui.value.editor!!.base)
        waitFor(model) { it.concept.isNotBlank() }
        assertEquals(attachment, model.ui.value.repoAttachment)
        assertFalse("the chosen mode stays", model.ui.value.auto)
        model.prepare(false)
        waitFor(model) { it.repoConsent != null }
        assertEquals("nothing leaves before the consent", 0, provider.requests.size)
        model.dismissRepoConsent()

        model.assistInput("Что улучшить?")
        model.assistContext(AssistContext.EDITOR)
        model.askAssistant()
        waitFor(model) { it.assistConsent != null }
        assertEquals(0, provider.requests.size)
    }

    @Test fun retryRepeatsTheFailedStage() {
        DesktopKeys(directory).put(profile, fictionalKey)
        var broken = true
        val requests = mutableListOf<ChatRequest>()
        val provider = object : AiProvider {
            override suspend fun check() = Unit
            override suspend fun models() = listOf(free)
            override suspend fun complete(request: ChatRequest, onText: (String) -> Unit): Completion {
                requests += request
                if (broken) throw ProviderError("network")
                return Completion("1. Для кого текст?\n2. Какой объём?", request.model.id, 5, 5, BigDecimal.ZERO)
            }
        }
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope) { _, _ -> provider }
        waitFor(model) { it.ready && it.hasKey }
        model.loadModels(false)
        waitFor(model) { it.catalog.isNotEmpty() && !it.loadingModels }
        model.chooseModel(null, free)
        model.show(Screen.STUDIO)
        model.concept("Напиши вымышленный отчёт")
        model.askQuestions()
        waitFor(model) { it.failure != null && !it.busy }
        broken = false
        val asked = requests.first().system
        model.retry()
        waitFor(model) { !it.busy && it.failure == null && requests.last().system == asked && requests.size > 1 && it.interview != null }
        assertTrue("no prompt was created instead of questions", model.ui.value.archive.prompts.isEmpty())
    }

    @Test fun firstRunStaysOpenWhileItConnects() {
        val state = DesktopState(ready = true)
        assertTrue(state.firstRun)
        assertTrue(state.copy(hasKey = true, onboarding = true).firstRun)
        assertFalse(state.copy(hasKey = true).firstRun)
    }

    @Test fun earlierVersionAsksBeforeReplacingEdits() {
        val prompt = Prompt(title = "Запись", body = "Новый текст", revisions = listOf(Revision(body = "Старый текст")))
        DesktopStore(directory).writeArchive(Archive(prompts = listOf(prompt)))
        val model = DesktopModel(DesktopStore(directory), DesktopKeys(directory), scope)
        waitFor(model) { it.ready }
        model.openEditor(prompt)
        waitFor(model) { it.editor != null }
        model.editor { it.copy(body = "Моя правка") }
        model.loadRevision(prompt.revisions.first())
        assertEquals("Моя правка", model.ui.value.editor!!.body)
        model.ui.value.confirm!!.accept()
        assertEquals("Старый текст", model.ui.value.editor!!.body)
    }

    @Test fun eraseRemovesDamagedCopiesAndSecondCopyDoesNotStart() {
        val store = DesktopStore(directory)
        store.writeArchive(Archive(prompts = listOf(Prompt(title = "a", body = "b"))))
        Files.writeString(directory.resolve("workspace.json.corrupt-1"), "{ private")
        Files.writeString(directory.resolve("drafts.json.tmp"), "{ private")
        Files.writeString(directory.resolve("notes.txt"), "другой файл")
        store.erase()
        assertEquals(listOf("notes.txt"), Files.list(directory).use { files -> files.map { it.fileName.toString() }.toList() })

        val lock = lockDataDirectory(directory)!!
        assertNull(lockDataDirectory(directory))
        lock.close()
        lockDataDirectory(directory)!!.close()
    }
}
