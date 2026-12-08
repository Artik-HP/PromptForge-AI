package app.promptforge.studio

/** Offline helpers for ready prompts. They never call a provider. */

const val MAX_SHARE = 50_000

private val variantSeparator = Regex("(?m)^---[\\t ]*\\r?$")

fun splitVariants(text: String): List<String> = text.split(variantSeparator).map { it.trim() }.filter { it.isNotEmpty() }

/** A record title from the first meaningful line, without Markdown heading marks. */
fun titleOf(text: String): String =
    text.lineSequence().map { it.trim().trimStart('#').trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("```") }
        ?.take(72).orEmpty()

/** Text received from another app, or null when there is nothing usable. */
fun sharedText(raw: CharSequence?): String? {
    val text = raw?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    requireTextSize(text)
    return text
}

enum class Hint(val title: Label) {
    TOO_SHORT(label("Очень короткая задача: добавьте цель и входные данные.",
        "Very short task: add the goal and inputs.", "Дуже коротке завдання: додайте мету й вхідні дані.")),
    NO_FORMAT(label("Не видно, в каком виде нужен результат.",
        "The expected output form is not stated.", "Не видно, у якому вигляді потрібен результат.")),
    NO_CHECKS(label("Не заданы критерии проверки результата.",
        "No success checks are stated.", "Не задано критерії перевірки результату.")),
    PLACEHOLDERS(label("Остались незаполненные переменные {{…}}.",
        "Unfilled {{…}} variables remain.", "Залишилися незаповнені змінні {{…}}.")),
    MARKERS(label("Остались пометки [PLACEHOLDER: …] или [CHOOSE: …]: впишите данные или выберите вариант.",
        "[PLACEHOLDER: …] or [CHOOSE: …] markers remain: fill in the data or pick an option.",
        "Залишилися позначки [PLACEHOLDER: …] або [CHOOSE: …]: впишіть дані або виберіть варіант.")),
    REPEATS(label("Есть повторяющиеся строки.", "Some lines are repeated.", "Є повторювані рядки.")),
    FILLER(label("Есть вежливые обороты, которые не меняют результат.",
        "Contains polite filler that does not change the result.", "Є ввічливі звороти, які не змінюють результат."))
}

// Word stems in the three interface languages. A match only silences a hint.
private val formatStems = listOf("формат", "format", "json", "yaml", "xml", "csv", "markdown", "таблиц", "table", "спис", "list",
    "верни", "выведи", "return", "output", "поверни", "виведи")
private val checkStems = listOf("критер", "критері", "провер", "перевір", "criteri", "verify", "check", "test", "тест")
private val fillers = listOf("пожалуйста", "не мог бы ты", "будь добр", "будь ласка", "чи не міг би ти",
    "please", "could you", "kindly", "would you mind")

fun checkPrompt(text: String): List<Hint> {
    if (text.isBlank()) return emptyList()
    val lower = text.lowercase()
    val words = lower.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    fun mentions(stems: List<String>) = words.any { word -> stems.any { word.startsWith(it) } }
    val spaced = " " + words.joinToString(" ") + " "
    return buildList {
        if (words.size < 8) add(Hint.TOO_SHORT)
        if (!mentions(formatStems)) add(Hint.NO_FORMAT)
        if (!mentions(checkStems)) add(Hint.NO_CHECKS)
        if (runCatching { templateVariables(text).isNotEmpty() }.getOrDefault(true)) add(Hint.PLACEHOLDERS)
        if (openMarkers(text).isNotEmpty()) add(Hint.MARKERS)
        if (scanLines(text).any { it.repeated }) add(Hint.REPEATS)
        if (fillers.any { " $it " in spaced }) add(Hint.FILLER)
    }
}

private val marker = Regex("""\[(PLACEHOLDER|CHOOSE):[^\]\r\n]*]""")

/** Unresolved [PLACEHOLDER: …] and [CHOOSE: …] markers left by generation, in order of appearance. */
fun openMarkers(text: String): List<String> = marker.findAll(text).map { it.value }.distinct().toList()

private class Line(val text: String, val verbatim: Boolean, val repeated: Boolean)

/** Marks code (fenced or indented) as verbatim and finds long sentences that occur twice in the same section. */
private fun scanLines(text: String): List<Line> {
    var fenced = false
    val seen = mutableSetOf<String>()
    return text.lines().map { line ->
        val trimmed = line.trim()
        val fence = trimmed.startsWith("```") || trimmed.startsWith("~~~")
        val verbatim = fenced || fence || line.startsWith("    ") || line.startsWith("\t")
        if (fence) fenced = !fenced
        // A heading or separator starts a new scope: the same line may be intentional there.
        if (!verbatim && (trimmed.startsWith("#") || trimmed == "---")) seen.clear()
        val candidate = !verbatim && trimmed.length >= 40 && !trimmed.startsWith("|")
        Line(line, verbatim, candidate && !seen.add(trimmed))
    }
}

/** Removes repeated sentences and surplus blank lines. Code blocks and Markdown hard breaks stay as they are. */
fun tidyPrompt(text: String, format: Format): String {
    if (format == Format.JSON || format == Format.YAML || format == Format.XML) return text
    val result = mutableListOf<String>()
    var blank = false
    for (line in scanLines(text)) {
        if (line.repeated) continue
        if (line.verbatim) {
            result += line.text
            blank = false
            continue
        }
        val hardBreak = format == Format.MARKDOWN && line.text.isNotBlank() && line.text.endsWith("  ")
        val clean = if (hardBreak) line.text else line.text.trimEnd()
        if (clean.isEmpty() && (blank || result.isEmpty())) continue
        blank = clean.isEmpty()
        result += clean
    }
    while (result.lastOrNull()?.isEmpty() == true) result.removeAt(result.lastIndex)
    return result.joinToString("\n")
}
