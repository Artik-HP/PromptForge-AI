package app.promptforge.studio

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class RegressionTest {
    private val free = Model("test:free", "Free test", BigDecimal.ZERO, BigDecimal.ZERO, 100_000)
    private val engine = GenerationEngine()
    private val profile = ProviderProfile(model = free.id)

    private class Reply(val text: String) : AiProvider {
        val requests = mutableListOf<ChatRequest>()
        override suspend fun check() = Unit
        override suspend fun models() = emptyList<Model>()
        override suspend fun complete(request: ChatRequest, onText: (String) -> Unit): Completion {
            requests += request
            return Completion(text, request.model.id, 1, 1, BigDecimal.ZERO)
        }
    }

    private fun server(response: MockResponse, block: suspend (ChatApi) -> Unit) = MockWebServer().use { server ->
        server.start()
        server.enqueue(response)
        runBlocking { block(ChatApi(profile, "fixture-key", productionClient, server.url("/api/v1"))) }
    }
    private fun request(stream: Boolean) = ChatRequest(free, "s", "u", 100, 0f, stream)

    @Test fun reasoningTagsInsideTheArtifactAreKept() {
        val text = "Think inside <reasoning>steps</reasoning>, then answer in <think>x</think> tags."
        val body = """{"choices":[{"finish_reason":"stop","message":{"content":"$text"}}]}"""
        server(MockResponse().setBody(body)) { assertEquals(text, it.complete(request(false)) {}.text) }
    }

    @Test fun leadingHiddenBlocksAreStillRemoved() {
        val body = """{"choices":[{"finish_reason":"stop","message":{"content":"\n<think>a</think>\n<reasoning>b</reasoning>\nVisible"}}]}"""
        server(MockResponse().setBody(body)) { assertEquals("Visible", it.complete(request(false)) {}.text.trim()) }
    }

    @Test fun usageSurvivesAStreamErrorAndATruncatedStream() {
        val failed = "data: {\"error\":{\"code\":502},\"usage\":{\"prompt_tokens\":7,\"completion_tokens\":3}}\n\n"
        val cut = "data: {\"choices\":[{\"delta\":{\"content\":\"a\"}}],\"usage\":{\"prompt_tokens\":7}}\n\ndata: {\"cho"
        for (events in listOf(failed, cut)) {
            server(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events)) {
                val error = runCatching { it.complete(request(true)) {} }.exceptionOrNull() as ProviderError
                assertEquals(7, error.partial?.inputTokens)
            }
        }
    }

    @Test fun unquotedWordsAreNotValidJson() {
        for (text in listOf("""{"a": hello}""", """{"a": [1, 01]}""", """{"a": NaN}""")) {
            assertEquals(text, "format_invalid",
                runCatching { PromptFiles.validate(text, Format.JSON) }.exceptionOrNull()?.message)
        }
        PromptFiles.validate("""{"a":[-1.5e+3,0,true,false,null,"hello"]}""", Format.JSON)
    }

    @Test fun wrongBackupFileIsReportedAsInvalidBackup() {
        assertEquals("backup_invalid", runCatching { PromptFiles.decodeArchive("just notes") }.exceptionOrNull()?.message)
    }

    @Test fun fragmentKeepsItsSurroundingWhitespace() = runTest {
        val input = GenerationInput("  old line\n", GenerationOptions(), profile, fragment = true)
        val result = engine.run(engine.plan(input, listOf(free)), Reply("new line"), false)
        assertEquals("  new line\n", result.body)
    }

    @Test fun fragmentKeepsASelectedCodeFence() = runTest {
        val source = "```\nrun\n```"
        val input = GenerationInput(source, GenerationOptions(), profile, fragment = true)
        assertEquals(source, engine.run(engine.plan(input, listOf(free)), Reply(source), false).body)
    }

    @Test fun auditIsNotAskedToBecomeAShortPrompt() = runTest {
        val api = Reply("Report")
        val input = GenerationInput("Review me", GenerationOptions(mode = Mode.AUDIT), profile)
        engine.run(engine.plan(input, listOf(free)), api, false)
        assertFalse(api.requests.single().system.contains(EFFICIENT_PROMPT_RULE))
        assertTrue(api.requests.single().system.contains(EFFICIENT_AUDIT_RULE))
    }

    @Test fun modesKeepTheirOwnContractUnderTheEfficiencyRule() = runTest {
        val variants = Reply("one\n---\ntwo")
        val input = GenerationInput("Task", GenerationOptions(mode = Mode.VARIANTS, variants = 2), profile)
        engine.run(engine.plan(input, listOf(free)), variants, false)
        assertTrue(variants.requests.single().system.contains(EFFICIENT_VARIANTS_RULE))
        for (mode in listOf(Mode.ADAPT, Mode.INTERVIEW)) {
            val api = Reply("Prompt")
            engine.run(engine.plan(input.copy(options = input.options.copy(mode = mode)), listOf(free)), api, false)
            assertTrue(api.requests.single().system.contains(mode.instruction))
            assertTrue(api.requests.single().system.contains(EFFICIENT_PROMPT_RULE))
        }
    }

    @Test fun mandatoryFormatNumberAndExclusionReachTheModelAndTheResultUnchanged() = runTest {
        val cases = listOf(
            "Верни JSON с полями id и total. Не больше 12 строк. Исключи черновые заказы." to "JSON {id,total}; ≤12 строк; без черновых заказов.",
            "Answer as a Markdown table. Exactly 3 options. Never mention prices." to "Markdown table, exactly 3 options, no prices.",
            "Output YAML. Timeout 30 s. Do not touch the auth module." to "YAML output; timeout 30 s; leave auth module untouched."
        )
        for ((source, answer) in cases) {
            val api = Reply(answer)
            val input = GenerationInput(source, GenerationOptions(mode = Mode.OPTIMIZE), profile)
            val result = engine.run(engine.plan(input, listOf(free)), api, false)
            assertTrue(api.requests.single().user.contains(source))
            assertEquals(answer, result.body)
            assertEquals(tokenEstimate(source) - tokenEstimate(answer), result.estimatedSavings)
        }
    }

    @Test fun savingsFollowTheTextThatIsActuallySaved() {
        val record = Prompt(title = "T", original = "a".repeat(400), body = "short", estimatedSavings = 98)
        val grown = record.revise("T", "b".repeat(800), Format.TEXT, "")
        assertEquals(-100, grown.estimatedSavings)
        assertNull(Prompt(title = "T", original = "idea", body = "x").revise("T", "y", Format.TEXT, "").estimatedSavings)
    }

    @Test fun fragmentUsesItsOwnPromptContext() {
        val studio = GenerationOptions(target = "Midjourney", targetContext = "secret studio target", style = "poetry",
            category = "image", outputLanguage = Language.EN, budget = "2")
        val manual = studio.forFragment(Prompt(title = "T", body = "B", category = "code"))
        assertEquals("code", manual.category)
        assertEquals(GenerationOptions().target, manual.target)
        assertEquals("", manual.targetContext + manual.style)
        assertEquals("2", manual.budget)
        val saved = GenerationOptions(target = "Claude", style = "dry")
        assertEquals("Claude", studio.forFragment(Prompt(title = "T", body = "B", generationOptions = saved)).target)
    }

    @Test fun interviewKeepsAnsweredQuestionsWhenTheListIsFull() {
        val old = (1..12).map { "Q$it?" }
        val interview = Interview(old, listOf("Q1?" to "kept", "Q2?" to "  "))
        val merged = interview.merge(listOf("N1?", "N2?"))
        assertEquals(MAX_QUESTIONS, merged.questions.size)
        assertEquals(listOf("Q1?" to "kept"), merged.answers)
        assertTrue(merged.questions.containsAll(listOf("Q1?", "N1?", "N2?")))
        assertFalse("Q2?" in merged.questions)
    }

    @Test fun whitespaceEditsKeepTheInterviewAndNewWordsDoNot() {
        assertTrue(sameInterviewTask("Sales report", "Sales  report\n"))
        assertFalse(sameInterviewTask("Sales report", "Sales report for May"))
        val state = UiState(concept = "Task", interview = Interview(listOf("Q?"), listOf("Q?" to "A")))
        assertNotNull(state.keptInterview(StudioDraft("Task", state.options)))
        assertNull(state.keptInterview(StudioDraft("Task", state.options, projectId = "other")))
        assertNull(state.keptInterview(StudioDraft("Other task", state.options)))
    }

    @Test fun unansweredQuestionsAreSentOnlyWhereTheyMatter() = runTest {
        val input = GenerationInput("Task", GenerationOptions(), profile, openQuestions = listOf("Which period?"),
            answers = listOf("Blank?" to " "))
        val questions = Reply("Which format?")
        engine.run(engine.plan(input, listOf(free), ask = true), questions, false)
        assertTrue(questions.requests.single().user.contains("Which period?"))
        assertFalse(questions.requests.single().user.contains("Blank?"))
        val create = Reply("Prompt")
        engine.run(engine.plan(input, listOf(free)), create, false)
        assertFalse(create.requests.single().user.contains("Which period?"))
    }

    @Test fun strictLimitKeepsTheRejectedResultForTheEditor() = runTest {
        val input = GenerationInput("Task", GenerationOptions(maxChars = 100), profile)
        val error = runCatching { engine.run(engine.plan(input, listOf(free)), Reply("x".repeat(200)), false) }
            .exceptionOrNull() as StrictLimitError
        assertEquals(200, error.body.length)
    }

    @Test fun estimateGrowsWithStagesAndNeverUndershootsTheFirstReservation() {
        val paid = free.copy(inputRate = BigDecimal("0.000001"), outputRate = BigDecimal("0.000002"))
        val input = GenerationInput("Task", GenerationOptions(budget = "1"), profile)
        val one = engine.estimate(engine.plan(input, listOf(paid)))
        val deep = engine.estimate(engine.plan(input.copy(options = input.options.copy(depth = Depth.MAXIMUM)), listOf(paid)))
        assertTrue(one > BigDecimal.ZERO)
        assertTrue(deep > one.multiply(BigDecimal("2")))
    }

    @Test fun unquotedJsonKeysAndNonUtf8FilesAreRejected() {
        assertTrue(runCatching { PromptFiles.validate("{a: 1}", Format.JSON) }.isFailure)
        assertEquals("file_invalid", runCatching {
            PromptFiles.read(byteArrayOf(0xC3.toByte(), 0x28).inputStream())
        }.exceptionOrNull()?.message)
    }

    @Test fun backupWithLooseJsonFromAnEarlierVersionStillRestores() {
        val archive = Archive(prompts = listOf(Prompt(title = "Old", body = """{"a": bare}""", format = Format.JSON)))
        assertEquals(archive, PromptFiles.decodeArchive(PromptFiles.encodeArchive(archive)))
    }
}
