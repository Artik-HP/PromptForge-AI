package app.promptforge.studio

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class ResultCheckTest {
    private val free = Model("a:free", "Free A", BigDecimal.ZERO, BigDecimal.ZERO, 100_000)
    private val engine = GenerationEngine()
    private val source = "Напиши письмо клиенту: доставка 15 марта, скидка 10%, ссылка https://shop.example/track."
    private val good = "Напиши письмо клиенту: доставка 15 марта, скидка 10%, ссылка https://shop.example/track. Формат: тема и текст."

    private class Script(val replies: MutableList<Any>) : AiProvider {
        val requests = mutableListOf<ChatRequest>()
        override suspend fun check() = Unit
        override suspend fun models() = emptyList<Model>()
        override suspend fun complete(request: ChatRequest, onText: (String) -> Unit): Completion {
            requests += request
            return when (val reply = replies.removeAt(0)) {
                is Throwable -> throw reply
                else -> Completion(reply.toString(), request.model.id, 20, 10, BigDecimal.ZERO)
            }
        }
    }

    private fun input(options: GenerationOptions = GenerationOptions(), text: String = source) = GenerationInput(text, options, ProviderProfile(model = free.id))
    private suspend fun run(options: GenerationOptions, vararg replies: Any, models: List<Model> = listOf(free), text: String = source): Pair<GenerationOutput, Script> {
        val script = Script(replies.toMutableList())
        return engine.run(engine.plan(input(options, text), models), script, approved = true) to script
    }

    @Test fun goodAnswerNeedsNoRepair() = runTest {
        val (output, script) = run(GenerationOptions(), "Вот готовый промпт:\n\n$good\n\nЕсли нужно, могу доработать его под другой тон.")
        assertEquals(good, output.body)
        assertEquals(1, script.requests.size)
        assertEquals(3, output.check!!.facts)
        assertTrue(output.check.lost.isEmpty() && !output.check.repaired)
    }

    @Test fun lostFactsAreRepairedOnce() = runTest {
        val (output, script) = run(GenerationOptions(), "Напиши письмо клиенту о доставке.", good)
        assertEquals(good, output.body)
        assertTrue(output.check!!.repaired)
        assertEquals(2, script.requests.size)
        assertTrue("https://shop.example/track" in script.requests[1].user && "15 марта" in script.requests[1].user)
        assertFalse("source text never enters the system prompt", "15 марта" in script.requests.joinToString { it.system })
        assertTrue(script.requests[1].temperature <= .2f)
    }

    @Test fun worseOrFailedRepairKeepsTheFirstAnswer() = runTest {
        val first = "Напиши письмо: доставка 15 марта, скидка 10%."
        val (worse) = run(GenerationOptions(), first, "Письмо.")
        assertEquals(first, worse.body)
        assertEquals(listOf("https://shop.example/track"), worse.check!!.lost)
        val (failed) = run(GenerationOptions(), first, ProviderError("server", 503))
        assertEquals(first, failed.body)
        val (off, script) = run(GenerationOptions(autoRepair = false), first)
        assertEquals(1, script.requests.size)
        assertFalse(off.check!!.repaired)
    }

    @Test fun repairStaysInsideTheBudget() = runTest {
        val paid = free.copy(id = "paid", outputRate = BigDecimal("0.00001"))
        val input = input(GenerationOptions(budget = "0.03")).copy(profile = ProviderProfile(model = "paid"))
        val plan = engine.plan(input, listOf(paid))
        val script = Script(mutableListOf("Письмо о доставке."))
        val output = engine.run(plan, script, approved = true)
        assertEquals("a second request would not fit", 1, script.requests.size)
        assertTrue(output.check!!.lost.isNotEmpty())
        assertTrue(engine.repairEstimate(plan)!! > BigDecimal.ZERO)
    }

    @Test fun overLimitAnswerIsShortened() = runTest {
        val (output) = run(GenerationOptions(maxChars = 200), good + " Очень подробно.".repeat(20), good)
        assertEquals(good, output.body)
        val error = runCatching { run(GenerationOptions(maxChars = 200), "слово ".repeat(80), "слово ".repeat(70)) }.exceptionOrNull()
        assertTrue(error is StrictLimitError)
    }

    @Test fun cutOffAnswerGetsMoreRoom() = runTest {
        val (output, script) = run(GenerationOptions(outputTokens = 1000), ProviderError("output_limit"), good)
        assertEquals(good, output.body)
        assertEquals(listOf(1000, 2000), script.requests.map { it.output })
        val error = runCatching { run(GenerationOptions(), ProviderError("output_limit"), ProviderError("output_limit")) }.exceptionOrNull()
        assertEquals("output_limit", (error as ProviderError).code)
    }

    @Test fun spareModelIsUsedOnlyWhenAllowed() = runTest {
        val spare = free.copy(id = "b:free", name = "Free B")
        val models = listOf(free, spare, free.copy(id = "paid", inputRate = BigDecimal.ONE))
        val (output, script) = run(GenerationOptions(spareModel = true), ProviderError("rate", 429), good, models = models)
        assertEquals("b:free", script.requests.last().model.id)
        assertEquals("Free B", output.check!!.model)
        val error = runCatching { run(GenerationOptions(), ProviderError("rate", 429), good, models = models) }.exceptionOrNull()
        assertEquals("rate", (error as ProviderError).code)
        assertTrue("repository material never changes its model", engine.plan(input(GenerationOptions(mode = Mode.REPO, spareModel = true)), models).spares.isEmpty())
    }

    @Test fun separatorsAreRestoredLocally() {
        val options = GenerationOptions(mode = Mode.VARIANTS, variants = 3)
        assertEquals(3, splitVariants(cleanAnswer("A\n\n***\n\nB\n\n***\n\nC", options, false)).size)
        assertEquals(3, splitVariants(cleanAnswer("## Вариант 1\nA\n\n## Вариант 2\nB\n\n## Вариант 3\nC", options, false)).size)
        assertEquals("A\n***\nB", cleanAnswer("A\n***\nB", GenerationOptions(), false))
    }

    @Test fun reasoningAndFencesAreRemoved() {
        assertEquals(good, cleanAnswer("<think>план</think>\n```markdown\n$good\n```", GenerationOptions(), false))
        assertEquals("Вот список задач", cleanAnswer("Вот список задач", GenerationOptions(), false))
    }

    @Test fun longMaterialIsNotCountedAsFacts() {
        val text = "Сократи текст ниже до 5 пунктов:\n" + "Отчёт за 2024 год содержит 135 строк и 48 таблиц. ".repeat(50)
        assertEquals(listOf("5 пунктов"), mustKeep(input(text = text)).map { it.text })
    }

    @Test fun checkSurvivesStorageAndOldRecordsOpen() {
        val prompt = Prompt(title = "t", body = "b", check = ResultCheck(3, listOf("x"), listOf(Flaw.LOST), true))
        assertEquals(prompt, wireJson.decodeFromString(Prompt.serializer(), wireJson.encodeToString(Prompt.serializer(), prompt)))
        assertNull(wireJson.decodeFromString(Prompt.serializer(), """{"id":"1","title":"t","body":"b"}""").check)
        assertTrue(prompt.check!!.summary(Language.RU).startsWith("Данные на месте: 2 из 3"))
    }
}
