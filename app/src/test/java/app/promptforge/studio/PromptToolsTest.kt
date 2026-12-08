package app.promptforge.studio

import org.junit.Assert.*
import org.junit.Test

class PromptToolsTest {
    private val sentence = "Return every order as a row with its identifier and total."

    @Test fun completePromptHasNoHintsInThreeLanguages() {
        listOf(
            "Посчитай выручку по месяцам из файла продаж. Верни таблицу. Проверь, что сумма совпадает.",
            "Порахуй дохід за місяцями з файлу продажів. Поверни таблицю. Перевір, що сума збігається.",
            "Compute monthly revenue from the sales file. Return a table. Verify that totals match."
        ).forEach { assertEquals(it, emptyList<Hint>(), checkPrompt(it)) }
    }

    @Test fun hintsPointAtMissingParts() {
        assertEquals(listOf(Hint.TOO_SHORT, Hint.NO_FORMAT, Hint.NO_CHECKS), checkPrompt("Сделай отчёт"))
        val hints = checkPrompt("Пожалуйста, напиши письмо для {{клиент}} о том, что заказ уже готов.")
        assertTrue(hints.containsAll(listOf(Hint.PLACEHOLDERS, Hint.FILLER)))
        assertTrue(Hint.REPEATS in checkPrompt("$sentence\n$sentence"))
        assertTrue(checkPrompt("  ").isEmpty())
    }

    @Test fun unresolvedEngineMarkersAreReported() {
        val text = "Напиши письмо арендодателю. Верни текст до 150 слов и проверь тон. Дата выезда: [PLACEHOLDER: дата]. Тон: [CHOOSE: строгий | мягкий]."
        assertEquals(listOf(Hint.MARKERS), checkPrompt(text))
        assertEquals(listOf("[PLACEHOLDER: дата]", "[CHOOSE: строгий | мягкий]"), openMarkers(text))
        assertTrue(openMarkers("Ссылка [PLACEHOLDER без двоеточия] и [placeholder: строчные]").isEmpty())
        // Instructions that only show the syntax are not gaps.
        assertTrue(openMarkers("Помечай [PLACEHOLDER: …], [PLACEHOLDER: what is needed] и [CHOOSE: A | B].").isEmpty())
    }

    @Test fun tidyRemovesRepeatsAndSurplusBlankLines() {
        assertEquals("$sentence\n\nLimit: 12 rows.", tidyPrompt("\n$sentence   \n\n\n\n$sentence\nLimit: 12 rows.\n\n", Format.TEXT))
    }

    @Test fun tidyLeavesCodeSectionsShortLinesAndHardBreaksAlone() {
        val code = "```\n$sentence\n$sentence\n\n\n\n```"
        assertEquals(code, tidyPrompt(code, Format.MARKDOWN))
        val sections = "# A\n$sentence\n# B\n$sentence"
        assertEquals(sections, tidyPrompt(sections, Format.MARKDOWN))
        val short = "- JSON\n- JSON"
        assertEquals(short, tidyPrompt(short, Format.MARKDOWN))
        assertEquals("line  \nnext", tidyPrompt("line  \nnext", Format.MARKDOWN))
        val json = "{\"a\":  1}\n\n\n"
        assertEquals(json, tidyPrompt(json, Format.JSON))
    }

    @Test fun variantsAreSplitTheSameWayTheEngineCountsThem() {
        assertEquals(listOf("one", "two"), splitVariants("---\none\n---  \ntwo\n"))
        assertEquals(listOf("a --- b"), splitVariants("a --- b"))
    }

    @Test fun sharedTextIsTrimmedAndBounded() {
        assertEquals("idea", sharedText("  idea \n"))
        assertNull(sharedText("   "))
        assertNull(sharedText(null))
        assertEquals("text_limit", runCatching { sharedText("x".repeat(MAX_TEXT + 1)) }.exceptionOrNull()?.message)
    }

    @Test fun caseAndFinalPeriodKeepTheInterview() {
        assertTrue(sameInterviewTask("Отчёт о продажах", "отчёт о продажах."))
        assertFalse(sameInterviewTask("Скидка 1.5 процента", "Скидка 15 процента"))
    }
}
