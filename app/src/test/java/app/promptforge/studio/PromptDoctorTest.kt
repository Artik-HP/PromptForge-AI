package app.promptforge.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptDoctorTest {
    private fun issues(text: String, original: String = "") = assessPrompt(text, original).findings.map { it.issue }.toSet()

    @Test fun findsConflictsButNotInQuotes() {
        assertTrue(Issue.CONTRADICTION in issues("Опиши кратко историю города. Расскажи подробно о каждом веке."))
        assertTrue(Issue.CONTRADICTION in issues("Напиши статью: не менее 500 слов, но до 300 слов."))
        assertFalse(Issue.CONTRADICTION in issues("Напиши статью: не менее 300 слов и до 500 слов."))
        assertFalse(Issue.CONTRADICTION in issues("Замени слово «кратко» на «подробно» во всём тексте."))
    }

    @Test fun secretsAreFoundAndMasked() {
        val key = "sk-or-v1-" + "a1b2".repeat(8)
        val text = "Проверь запрос с ключом $key и password: qwerty123"
        assertTrue(Issue.SECRET in issues(text))
        val fixed = fixPrompt(text, listOf(Issue.SECRET))
        assertFalse(key in fixed || "qwerty123" in fixed)
        assertFalse(Issue.SECRET in issues(fixed))
        assertFalse("reports never repeat a key", key in auditReport(text, Language.RU))
    }

    @Test fun missingMaterialAndOpenBlocks() {
        val text = "Исправь ошибки, сохрани смысл и стиль автора. Верни текст целиком. Текст ниже:"
        assertTrue(Issue.NO_MATERIAL in issues(text))
        assertTrue(openMarkers(fixPrompt(text, listOf(Issue.NO_MATERIAL))).isNotEmpty())
        val block = "Объясни код и проверь его.\n```\nval a = 1"
        assertTrue(Issue.BROKEN_BLOCK in issues(block))
        assertFalse(Issue.BROKEN_BLOCK in issues(fixPrompt(block, listOf(Issue.BROKEN_BLOCK))))
    }

    @Test fun lostFactsReturnWithTheirSentence() {
        val original = "Напиши письмо. Скидка 15% действует до 1 мая."
        val prompt = "Напиши письмо клиенту о скидке, формат: текст с темой, проверь тон."
        assertTrue(Issue.LOST_FACTS in issues(prompt, original))
        val fixed = fixPrompt(prompt, listOf(Issue.LOST_FACTS), original)
        assertTrue("Скидка 15% действует до 1 мая" in fixed)
        assertFalse(Issue.LOST_FACTS in issues(fixed, original))
    }

    @Test fun fixesRaiseTheScoreAndSettle() {
        val weak = "Пожалуйста, составь отчёт о продажах магазина для того, чтобы понять спад.\nСравни каждый месяц года с предыдущим месяцем.\nСравни каждый месяц года с предыдущим месяцем."
        val before = assessPrompt(weak)
        val fixed = fixPrompt(weak, before.fixable)
        val after = assessPrompt(fixed)
        assertTrue("$before\n$after\n$fixed", after.total > before.total)
        assertTrue(after.fixable.isEmpty())
        assertEquals(fixed, fixPrompt(fixed, Issue.entries))
        assertFalse("пожалуйста" in fixed.lowercase())
    }

    @Test fun compressionKeepsCodeQuotesAndMeaning() {
        val text = "Please fix this in order to pass tests.\n```\n// please keep\nprint(\"in order to\")\n```\nReply with \"please wait\"."
        val short = compressPrompt(text)
        assertTrue(short.startsWith("Fix this to pass tests."))
        assertTrue("// please keep\nprint(\"in order to\")" in short && "\"please wait\"" in short)
        val limits = "- Не используй сторонние библиотеки в проекте\n- Используй сторонние библиотеки в проекте"
        assertEquals("a negation is not a repeat", limits, compressPrompt(limits))
        val numbers = "Сделай заголовок страницы длиной 30 знаков\nСделай заголовок страницы длиной 60 знаков"
        assertEquals(numbers, compressPrompt(numbers))
    }

    @Test fun templateTakesChangeableFacts() {
        val (body, values) = templateFrom("Напиши письмо в «Утро» на a@b.co: оплата 5000 рублей до 12 марта.")
        assertEquals(setOf("Утро", "a@b.co", "5000 рублей", "12 марта"), values.values.toSet())
        assertEquals("Напиши письмо в «Утро» на a@b.co: оплата 5000 рублей до 12 марта.", fillTemplate(body, values))
    }

    @Test fun goodPromptScoresHigh() {
        val text = "# Задача\nСоставь отчёт о продажах за 2025 год.\n\n## Формат ответа\nТаблица по месяцам.\n\n## Критерии готовности\n- Итог сходится с суммой месяцев."
        assertTrue(assessPrompt(text).toString(), assessPrompt(text).total >= 90)
        assertEquals(0, assessPrompt(" ").total)
        assertTrue(auditReport(text, Language.EN).startsWith("# Local audit"))
    }

    @Test fun gapsAreListedAndFilledWithoutTouchingTheRest() {
        val text = "# Задача\nНапиши письмо для [PLACEHOLDER: имя клиента].\nТон: [CHOOSE: официальный | дружелюбный]. Подпись: [PLACEHOLDER: имя клиента]."
        val gaps = gapsIn(text)
        assertEquals(listOf("Имя клиента", "официальный / дружелюбный"), gaps.map { it.question })
        assertEquals(listOf("официальный", "дружелюбный"), gaps[1].options)
        val filled = fillGaps(text, mapOf(gaps[0].marker to "Анна", gaps[1].marker to ""))!!
        assertEquals(2, Regex("Анна").findAll(filled).count())
        assertTrue(filled.contains(gaps[1].marker))
        assertEquals(1, gapsIn(filled).size)
    }

    @Test fun gapValuesCannotBreakADocument() {
        val json = PromptFiles.render("Адрес: [PLACEHOLDER: адрес]", Format.JSON)
        val marker = gapsIn(json).single().marker
        val filled = fillGaps(json, mapOf(marker to "ул. \"Новая\"\nдом 5"), Format.JSON)!!
        PromptFiles.validate(filled, Format.JSON)
        assertTrue(filled.contains("Новая"))
        assertNull(fillGaps("[PLACEHOLDER: текст]", mapOf("[PLACEHOLDER: текст]" to "я".repeat(MAX_TEXT + 1))))
    }

    @Test fun everyHelpTopicIsCompleteInThreeLanguages() {
        HelpTopic.entries.forEach { topic ->
            Language.entries.forEach { language ->
                assertTrue("$topic", topic.title[language].isNotBlank() && topic.why[language].length > 15 && topic.how[language].length > 15)
                topic.example?.let { assertTrue("$topic", it[language].isNotBlank()) }
            }
            assertFalse("$topic", topic.why.ru == topic.why.en || topic.how.en == topic.how.uk)
        }
        // The example for template variables must work in every language.
        Language.entries.forEach { assertEquals(2, templateVariables(HelpTopic.TEMPLATE.example!![it]).size) }
    }
}
