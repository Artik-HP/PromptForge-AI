package app.promptforge.studio

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun roomHistoryAndVersionsSurviveReopen() = runBlocking {
        val database = "promptforge-test-${id()}.db"
        val first = Prompt(title = "Offline sample", original = "Idea", body = "Original")
        val revised = first.revise(first.title, "Updated", Format.MARKDOWN, "project-fixture")
        fun openDatabase() = Room.databaseBuilder(context, ForgeDatabase::class.java, database).build()
        var db = openDatabase()
        try {
            val store = WorkspaceStore(context, db)
            store.put(Project(id = "project-fixture", title = "Work"))
            store.put(revised)
            store.put(Template(title = "Starter", body = first.body, favorite = true))
            db.close()
            db = openDatabase()
            val reopened = WorkspaceStore(context, db)
            val loaded = reopened.archive.first()
            assertEquals(revised, loaded.prompts.single())
            assertEquals("Original", loaded.prompts.single().revisions.single().body)
            assertTrue(loaded.templates.single().favorite)
            assertTrue(reopened.toggleFavorite(revised.id)!!.favorite)
            val savedFromOlderEditor = reopened.revisePrompt(first, revised.title, "Newer draft", Format.TEXT, revised.projectId)
            assertTrue(savedFromOlderEditor.favorite)
            assertEquals("Updated", savedFromOlderEditor.revisions.first().body)
            reopened.delete("project", "project-fixture")
            val detached = reopened.archive.first()
            assertEquals("", detached.prompts.single().projectId)
            assertTrue(detached.projects.isEmpty())
        } finally {
            db.close()
            context.deleteDatabase(database)
        }
    }

    @Test fun platformKeyStoreEncryptsAndBindsCredentialToEndpoint() {
        val alias = "forge-regression-${id()}"
        val profile = ProviderProfile(id = id(), baseUrl = "https://example.org/v1")
        val fixture = "fake-test-credential-${id()}"
        val vault = KeyVault(context, alias)
        try {
            assertNull(vault.get(profile))
            vault.put(profile, fixture)
            assertEquals(fixture, KeyVault(context, alias).get(profile))
            assertNull(vault.get(profile.copy(baseUrl = "https://example.com/v1")))
            val files = File(context.noBackupFilesDir, "provider_credentials").listFiles().orEmpty()
            assertTrue(files.isNotEmpty())
            assertTrue(files.all { !it.readBytes().decodeToString().contains(fixture) })
            assertNull(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null).encoded)
            vault.delete(profile)
            assertNull(vault.get(profile))
        } finally {
            vault.delete(profile)
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
        }
    }

    @Test fun machineFormatsAreValidOnAndroidRuntime() {
        val body = "Русский · Українська · English <&>"
        for (format in listOf(Format.XML, Format.JSON, Format.YAML)) {
            PromptFiles.validate(PromptFiles.render(body, format), format)
        }
    }

    @Test fun brokenMachineFormatsAreRejectedOnAndroidRuntime() {
        listOf(Format.JSON to """{"a": bare}""", Format.XML to "<prompt>a\u0001b</prompt>",
            Format.XML to "<a><b></a>", Format.YAML to "a: 1\na: 2").forEach { (format, text) ->
            assertEquals(text, "format_invalid",
                runCatching { PromptFiles.validate(text, format) }.exceptionOrNull()?.message)
        }
        assertTrue(sameInterviewTask("Отчёт о продажах", " Отчёт  о\nпродажах "))
    }

    @Test fun duplicateCopiesTheStoredRecordWithoutItsHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, ForgeDatabase::class.java).build()
        try {
            val store = WorkspaceStore(context, db)
            val source = Prompt(title = "Отчёт", body = "Old", favorite = true).revise("Отчёт", "New", Format.TEXT, "")
            store.put(source)
            val copy = store.duplicate(source.id, " (копия)")!!
            assertEquals("Отчёт (копия)", copy.title)
            assertEquals("New", copy.body)
            assertTrue(copy.id != source.id && !copy.favorite && copy.revisions.isEmpty())
            assertEquals(2, store.archive.first().prompts.size)
            assertNull(store.duplicate("missing", " (копия)"))
        } finally {
            db.close()
        }
    }

    @Test fun unreadableRowsDoNotHideTheRestOfTheWorkspace() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, ForgeDatabase::class.java).build()
        try {
            val store = WorkspaceStore(context, db)
            store.put(Prompt(title = "Целая запись", body = "Текст"))
            store.put(Project(id = "p", title = "Проект"))
            db.entries().put(Stored("prompt", "broken", "{\"title\":"))
            db.entries().put(Stored("usage", "future", "{\"model\":\"m\",\"provider\":\"p\",\"stage\":\"UNKNOWN\"}"))
            val archive = store.archive.first()
            assertEquals("Целая запись", archive.prompts.single().title)
            assertTrue(archive.usage.isEmpty())
            store.delete("project", "p")
            assertNotNull(db.entries().find("prompt", "broken"))
            assertEquals(Settings(), readSettings("{broken"))
        } finally {
            db.close()
        }
    }

    @Test fun chatAndMasterDraftsAreLocalAndErasedWithTheWorkspace() = runBlocking {
        val preferencesFile = File(context.cacheDir, "forge-${id()}.preferences_pb")
        val job = SupervisorJob()
        val preferences = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { preferencesFile }
        val db = Room.inMemoryDatabaseBuilder(context, ForgeDatabase::class.java).build()
        val store = WorkspaceStore(context, db, preferences)
        try {
            val turns = (1..45).map { ChatTurn(it % 2 == 1, "Сообщение $it") }
            store.saveChat(turns)
            assertEquals(turns.takeLast(MAX_CHAT_TURNS), store.readChat())
            store.saveMaster(masterExample(Language.UK))
            assertEquals(masterExample(Language.UK), store.readMaster())
            store.saveApp(appExample(Language.RU))
            assertEquals(appExample(Language.RU), store.readApp())
            // Saving phases writes the project and every prompt together.
            val (project, prompts) = appRecords(appExample(Language.RU).copy(layout = AppLayout.PHASES), Language.RU)
            store.putAll(project, prompts)
            val saved = store.archive.first()
            assertEquals(listOf(project), saved.projects)
            assertEquals(prompts.map { it.id }.toSet(), saved.prompts.map { it.id }.toSet())
            assertFalse(PromptFiles.encodeArchive(store.archive.first()).contains("Сообщение 45"))
            store.restore(PromptFiles.decodeArchive(PromptFiles.encodeArchive(store.archive.first())))
            assertEquals(MAX_CHAT_TURNS, store.readChat().size)
            store.restore(Archive(), clearStudioDraft = true)
            assertTrue(store.readChat().isEmpty())
            assertNull(store.readMaster())
            assertNull(store.readApp())
        } finally {
            db.close()
            job.cancelAndJoin()
            preferencesFile.delete()
        }
    }

    @Test fun offlinePromptToolsWorkWithAndroidRegex() {
        assertEquals(listOf("one", "two"), splitVariants("one\n---\ntwo"))
        assertEquals(listOf(Hint.TOO_SHORT, Hint.NO_FORMAT, Hint.NO_CHECKS), checkPrompt("Сделай отчёт"))
    }

    /** 1.7.0 shipped a JVM-only inline flag that ICU rejects; these patterns must compile and match on Android. */
    @Test fun modeHintsInterviewAndRepoMaskingWorkWithAndroidIcuRegex() {
        assertEquals(Mode.IMPROVE, suggestMode("Ты — опытный редактор.\nЗадача: сократи письмо.\nФормат ответа: один абзац.").mode)
        assertEquals(Mode.CREATE, suggestMode("письмо клиенту о переносе сроков").mode)
        assertEquals(PromptKind.IMAGE, suggestMode("НАРИСУЙ кота в космосе").kind)
        assertEquals(PromptKind.CODING, suggestMode("Найди баг в коде функции оплаты").kind)
        assertTrue(suggestMode("https://github.com/octo/demo").repository)
        val (questions, choices) = parseQuestions("1. Какой стек? | Kotlin | Swift\n2. **Какую архитектуру вы предлагаете?** | MVVM | MVI\nNONE")
        assertEquals(listOf("Какой стек?"), questions)
        assertEquals(listOf("Kotlin", "Swift"), choices["Какой стек?"])
        assertFalse(maskSecrets("token = ghp_" + "a".repeat(36)).contains("ghp_"))
        assertEquals(FileKind.SECRET, classifyPath("app/.env.local"))
        assertEquals("octo/demo", parseRepoRef("https://github.com/octo/demo/tree/main").slug)
    }

    @Test fun templateVariablesWorkWithAndroidIcuRegex() {
        val input = "План для {{аудитория}}. Тема {{тема}}."
        assertEquals(listOf("аудитория", "тема"), templateVariables(input))
        assertEquals("План для школы. Тема отчёт.",
            fillTemplate(input, mapOf("аудитория" to "школы", "тема" to "отчёт")))
    }

    @Test fun studioDraftSurvivesRestoreUntilLocalDataIsErased() = runBlocking {
        val preferencesFile = File(context.cacheDir, "forge-${id()}.preferences_pb")
        val job = SupervisorJob()
        val preferences = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { preferencesFile }
        val db = Room.inMemoryDatabaseBuilder(context, ForgeDatabase::class.java).build()
        val store = WorkspaceStore(context, db, preferences)
        val draft = StudioDraft("Черновик", GenerationOptions(mode = Mode.INTERVIEW), "project-fixture",
            Interview(listOf("Какие данные?"), listOf("Какие данные?" to "CSV")))
        val editor = EditorRecovery(Prompt(title = "Файл", body = "Импорт"), "Файл", "Правки",
            Format.MARKDOWN, "")
        try {
            assertNull(store.readStudioDraft())
            store.saveStudioDraft(draft)
            store.saveEditorDraft(editor)
            val reopened = WorkspaceStore(context, db, preferences)
            assertEquals(draft, reopened.readStudioDraft())
            assertEquals(editor, reopened.readEditorDraft())
            val backup = PromptFiles.encodeArchive(reopened.archive.first())
            assertFalse(backup.contains(draft.concept))
            assertFalse(backup.contains(editor.body))
            reopened.restore(PromptFiles.decodeArchive(backup))
            assertEquals(draft, reopened.readStudioDraft())
            assertEquals(editor, reopened.readEditorDraft())
            reopened.saveStudioDraft(null)
            assertNull(reopened.readStudioDraft())
            reopened.saveStudioDraft(draft)
            reopened.restore(Archive(), clearStudioDraft = true)
            assertNull(reopened.readStudioDraft())
            assertNull(reopened.readEditorDraft())
        } finally {
            db.close()
            job.cancelAndJoin()
            preferencesFile.delete()
        }
    }

    /** Android compiles patterns with ICU, not with the JVM engine the unit tests use. */
    @Test fun offlineEngineWorksWithTheDevicePatterns() {
        val code = "def total(items):\n    result = 0\n    return result"
        val source = "Привет! Найди, пожалуйста, ошибку в функции для 10 000 заказов, до 120 слов, без жаргона.\n\n$code"
        val body = LocalEngine.run(GenerationInput(source, GenerationOptions(), ProviderProfile())).body
        assertTrue(body, code in body && "10 000" in body)
        assertTrue(body, "Привет" !in body && "пожалуйста" !in body)
        assertTrue(lostFacts(source, body).isEmpty())
        assertTrue(Issue.SECRET in assessPrompt("password: qwerty123").findings.map { it.issue })
        assertTrue(Issue.SECRET !in assessPrompt("fun login(password: String)").findings.map { it.issue })
        val started = System.nanoTime()
        listOf("a1b2c3d4".repeat(5_000), "0.4821, ".repeat(5_000), "1 ".repeat(20_000)).forEach { extractFacts(it); assessPrompt(it) }
        assertTrue((System.nanoTime() - started) / 1_000_000_000 < 30)
    }
}
