package app.promptforge.studio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal

/** Texts that once lost, changed or invented something. Every reply here is synthetic. */
class EngineEdgeTest {
    private val free = Model("a:free", "Free A", BigDecimal.ZERO, BigDecimal.ZERO, 100_000)
    private val spare = free.copy(id = "b:free", name = "Free B")
    private val engine = GenerationEngine()

    private fun local(text: String, options: GenerationOptions = GenerationOptions(), answers: List<Pair<String, String>> = emptyList()) =
        LocalEngine.run(GenerationInput(text, options, ProviderProfile(), answers = answers)).body

    private class Script(vararg replies: Any) : AiProvider {
        val replies = replies.toMutableList()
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

    @Test fun spacedThousandsAreNotLost() {
        for (text in listOf("Напиши пост для блога на 10 000 подписчиков до 1 500 знаков", "Опиши iPhone 15 256 ГБ", "Write for 10 000 readers", "Бюджет 1 500 000 рублей")) {
            assertEquals(text, emptyList<String>(), lostFacts(text, text).map { it.text })
        }
        assertTrue(lostFacts("Опиши iPhone 15 256 ГБ", "Опиши iPhone 15, 256 ГБ").isEmpty())
        assertTrue(lostFacts("Блог на 10 000 подписчиков", "Блог на 10000 подписчиков").isEmpty())
        assertFalse("another number is still a loss", lostFacts("Блог на 10 000 подписчиков", "Блог на 12 000 подписчиков").isEmpty())
    }

    @Test(timeout = 60_000) fun longDataDoesNotFreezeTheEngine() {
        val texts = listOf("0.4821, ".repeat(12_000), "a1b2c3d4".repeat(12_000), "1 ".repeat(50_000), "до " + "1 ".repeat(50_000), "a.b-".repeat(25_000), "src/".repeat(25_000), "x = (".repeat(20_000))
        for (text in texts) {
            val started = System.nanoTime()
            extractFacts(text); assessPrompt(text); analyzeTask(text); compressPrompt(text)
            val seconds = (System.nanoTime() - started) / 1e9
            assertTrue("${text.take(8)}: $seconds s", seconds < 8)
        }
    }

    @Test fun codeWithoutAFenceStaysLiteral() {
        val code = "def total(items):\n    result = 0\n    # складываем\n    for item in items:\n        result += item.price\n    return result"
        val source = "Найди ошибку в функции и объясни её. Ответь кратко.\n\n$code"
        assertTrue(local(source), code in local(source))
        assertTrue(code in compressPrompt("Пожалуйста, найди ошибку в функции:\n\n$code"))
        val json = "{\n  \"name\": \"test\",\n  \"items\": [1, 2]\n}"
        assertTrue(json in local("Проверь настройки:\n$json"))
        assertTrue("plain prose is not code", codeRuns("Сделай отчёт:\n- продажи\n- расходы\nИтог: вывод (кратко)").isEmpty())
        assertTrue(codeRuns("Write a letter to the client.\nKeep it short; use a friendly tone.\nReturn only the letter.").isEmpty())
        assertEquals(Language.RU, taskLanguage("Объясни код:\n```\n${"public static void main string args return value\n".repeat(20)}```"))
    }

    @Test fun namesAndCommandsKeepTheirCase() {
        val body = local("Опиши шаги установки.\n- npm install\n- user_id\n- main.py\n- iPhone")
        for (name in listOf("npm install", "user_id", "main.py", "iPhone")) assertTrue("$name in $body", name in body)
        assertTrue("C# и F#", "C#" in local("Напиши пример на C# для новичка"))
        assertTrue("#hashtag" in local("Напиши пост с тегом\n#hashtag обязателен"))
    }

    @Test fun greetingIsRemovedOnlyWhenItIsAGreeting() {
        assertEquals("Напиши письмо клиенту", analyzeTask("Привет! Напиши письмо клиенту").goal)
        assertEquals("Write a letter", analyzeTask("Hi, write a letter").goal)
        for (text in listOf("History of Rome for children", "Highlight the key risks", "Приветственное письмо новому клиенту", "Hello World program in Rust", "Спасибо за покупку: текст открытки"))
            assertTrue(text, analyzeTask(text).goal.contains(text.substringBefore(' ')))
    }

    @Test fun fillerLeavesRequirementsAndMarksAlone() {
        assertEquals("Напиши письмо", stripFiller("Пожалуйста, напиши письмо"))
        assertEquals("Объясни, почему он падает", stripFiller("Объясни, если можно, почему он падает"))
        assertEquals("Укажи, если можно вернуть товар", stripFiller("Укажи, если можно вернуть товар"))
        assertEquals("Check if possible duplicates exist", stripFiller("Check if possible duplicates exist"))
        assertEquals("Проверь файл .env и .NET", stripFiller("Проверь, пожалуйста, файл .env и .NET"))
        assertEquals("Не меняй  отступы .env", stripFiller("Не меняй  отступы .env"))
        assertTrue("проведи анализ" in compressPrompt("Возьми отчёт и проведи анализ продаж за год."))
    }

    @Test fun ownWordsAreNotTakenForAnIntroduction() {
        val options = GenerationOptions()
        val source = "Готово:\nПроверь список и поправь ошибки."
        assertEquals(source, cleanAnswer(source, options, false, source))
        val data = "Вот данные магазина «Утро» за 2026 год:\nСделай отчёт."
        assertEquals(data, cleanAnswer(data, options, false, ""))
        assertEquals("Сделай отчёт.", cleanAnswer("Конечно! Вот готовый промпт:\n\nСделай отчёт.", options, false, ""))
        val offer = "Сделай отчёт.\n\nЕсли нужно, могу перенести срок."
        assertEquals(offer, cleanAnswer(offer, options, false, "Добавь фразу: Если нужно, могу перенести срок."))
        assertEquals("Сделай отчёт.", cleanAnswer("Сделай отчёт.\n\nLet me know if you want another tone!", options, false, ""))
    }

    @Test fun similarRequirementsAreNotRepeats() {
        fun repeats(text: String) = Issue.REPEATS in assessPrompt(text).findings.map { it.issue }
        assertFalse(repeats("Скидка для новых клиентов: 10% на всё\nСкидка для новых клиентов: 15% на всё"))
        assertFalse(repeats("Отвечай на письма до обеда в офисе\nОтвечай на письма после обеда в офисе"))
        assertTrue(repeats("Отвечай только на русском языке.\n- отвечай только на русском языке"))
    }

    @Test fun headingsWithoutTextAreKept() {
        val source = "# Помощник по рецептам\n## Правила\nПиши кратко.\n## Источники\n### Книги\nТолько классика."
        val doc = parsePrompt(source, Language.RU)!!.doc
        for (style in DocStyle.entries) {
            val text = doc.render(style)
            for (words in listOf("Помощник по рецептам", "Пиши кратко", "Источники", "Книги", "Только классика")) assertTrue("$style: $words\n$text", words in text)
        }
    }

    @Test fun descriptionsOfPasswordsAreNotSecrets() {
        fun secret(text: String) = Issue.SECRET in assessPrompt(text).findings.map { it.issue }
        for (text in listOf("fun login(password: String)", "пароль: минимум восемь символов", "token = getToken()", "password: {{пароль}}")) assertFalse(text, secret(text))
        for (text in listOf("password: qwerty123", "password = \"correct-horse\"")) assertTrue(text, secret(text))
        val source = "fun login(password: String) = check(password)"
        assertEquals(source, fixPrompt(source, listOf(Issue.SECRET)))
    }

    @Test fun templateReplacesWholeValuesOnly() {
        val (body, values) = templateFrom("Цена $5, доставка $50. Магазин «Утро» работает утром. Сайт https://a.example и https://a.example/shop.")
        assertFalse(body, "}}0" in body || "}}/" in body)
        assertTrue(body, "«{{" in body)
        assertTrue("«" !in values.values.joinToString())
        var restored = body
        values.forEach { (name, value) -> restored = restored.replace("{{$name}}", value) }
        assertEquals("Цена $5, доставка $50. Магазин «Утро» работает утром. Сайт https://a.example и https://a.example/shop.", restored)
    }

    @Test fun answersReachAReadyPrompt() {
        val source = "# Задача\nНапиши статью о кофе.\n\n# Требования\n- Пиши просто."
        for (mode in listOf(Mode.IMPROVE, Mode.ADAPT)) {
            val body = local(source, GenerationOptions(mode = mode), listOf("Для кого текст?" to "для бариста", "Какой сорт описать?" to "арабика"))
            assertTrue("$mode: $body", "бариста" in body && "арабика" in body && "Уточнения" in body)
        }
    }

    @Test fun answersReachAnImagePrompt() {
        val body = local("Нарисуй баннер для магазина «Утро»", GenerationOptions(category = "image"), listOf("Какая техника?" to "акварель"))
        assertTrue(body, "акварель" in body && "Утро" in body)
    }

    @Test fun plainTextKeepsMasksAndPowers() {
        val body = local("# Задача\nПроверь **все** файлы src/**/*.kt и посчитай 2**10. Не трогай `a**b**c`.\n\n# Формат\nСписок.", GenerationOptions(format = Format.TEXT))
        assertTrue(body, "src/**/*.kt" in body && "2**10" in body && "a**b**c" in body && "**все**" !in body)
    }

    // Generation

    private val source = "Напиши письмо клиенту: доставка 15 марта, скидка 10%, ссылка https://shop.example/track."
    private val first = "Напиши письмо клиенту: доставка 15 марта, скидка 10%. Тон дружелюбный, без оправданий."

    private fun plan(input: GenerationInput) = engine.plan(input, listOf(free, spare))
    private fun input(options: GenerationOptions = GenerationOptions()) = GenerationInput(source, options, ProviderProfile(model = free.id))

    @Test fun stoppedRepairHandsOverTheFirstAnswer() = runTest {
        var kept: GenerationOutput? = null
        try {
            engine.run(plan(input()), Script(first, CancellationException("stop")), true, finished = { kept = it })
            fail("cancellation must reach the caller")
        } catch (_: CancellationException) { }
        assertEquals(first, kept!!.body)
        assertEquals(listOf("https://shop.example/track"), kept!!.check!!.lost)

        var refused: GenerationOutput? = null
        val refusal = Script("Извините, я не могу помочь с этим запросом.", CancellationException("stop"))
        try { engine.run(plan(input()), refusal, true, finished = { refused = it }) } catch (_: CancellationException) { }
        assertNull("a refusal is not a result", refused)
    }

    @Test fun shortRepairDoesNotReplaceThePrompt() = runTest {
        val output = engine.run(plan(input()), Script(first, "15 марта, 10%, https://shop.example/track"), true)
        assertEquals(first, output.body)
    }

    @Test fun repositoryMaterialNeverGoesToASpareModel() {
        val options = GenerationOptions(spareModel = true)
        assertTrue(plan(input(options)).spares.isNotEmpty())
        assertTrue(plan(input(options).copy(repo = RepoAttachment("o/r", false, listOf("a.kt"), 10))).spares.isEmpty())
        assertTrue(plan(input(options).copy(project = Project(title = "p", repo = "o/r"))).spares.isEmpty())
        assertTrue(plan(input(options.copy(mode = Mode.REPO))).spares.isEmpty())
    }

    @Test fun oldRecordsWithoutRepositoryStillOpen() {
        val prompt = Prompt(title = "Запись", body = "Текст", repo = RepoAttachment("o/r", true, listOf("a.kt"), 5))
        val json = wireJson.encodeToString(Prompt.serializer(), prompt)
        assertEquals(prompt, wireJson.decodeFromString(Prompt.serializer(), json))
        val old = wireJson.encodeToString(Prompt.serializer(), prompt.copy(repo = null)).replace(Regex(",?\"repo\":null"), "")
        assertNull(wireJson.decodeFromString(Prompt.serializer(), old).repo)
    }

    @Test fun budgetExampleIsAValidValue() {
        for (language in Language.entries) assertNotNull(HelpTopic.BUDGET.example!![language].toBigDecimalOrNull())
        assertTrue(listOf("repair_stopped", "selection_changed").all { it in errorLabels })
    }
}
