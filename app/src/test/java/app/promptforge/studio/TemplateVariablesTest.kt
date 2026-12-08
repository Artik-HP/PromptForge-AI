package app.promptforge.studio

import org.junit.Assert.*
import org.junit.Test

class TemplateVariablesTest {
    @Test fun repeatedVariablesAreCollectedOnceAndFilledLiterally() {
        val body = "Для {{аудитория}}: {{задача}}. Повтори для {{ аудитория }}."
        assertEquals(listOf("аудитория", "задача"), templateVariables(body))
        assertEquals("Для класс: {{аудитория}}. Повтори для класс.",
            fillTemplate(body, mapOf("аудитория" to "класс", "задача" to "{{аудитория}}")))
    }

    @Test fun missingFieldsAndExcessiveExpansionAreRejected() {
        assertEquals("template_values_required",
            runCatching { fillTemplate("{{task}}", emptyMap()) }.exceptionOrNull()?.message)
        assertEquals("text_limit", runCatching {
            fillTemplate("{{task}}".repeat(60), mapOf("task" to "x".repeat(MAX_TEMPLATE_VALUE)))
        }.exceptionOrNull()?.message)
        assertEquals("template_variables_limit", runCatching {
            templateVariables((1..13).joinToString(" ") { "{{item$it}}" })
        }.exceptionOrNull()?.message)
    }
}
