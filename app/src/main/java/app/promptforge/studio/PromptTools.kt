package app.promptforge.studio

/** Offline helpers for ready prompts. They never call a provider. */

const val MAX_SHARE = 50_000

private val variantSeparator = Regex("(?m)^---[\\t ]*\\r?$")

fun splitVariants(text: String): List<String> = text.split(variantSeparator).map { it.trim() }.filter { it.isNotEmpty() }

/** A record title from the first meaningful line, without Markdown heading marks. */
fun titleOf(text: String): String =
    text.lineSequence().map { it.trim().trimStart('#').trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("```") }
        ?.let(::shortTitle).orEmpty()

/** Cuts a long line between words, so a title never ends with half a word or a comma. */
private fun shortTitle(line: String): String {
    val cut = if (line.length <= 72) line else line.take(73).substringBeforeLast(' ', line.take(72))
    return cut.trimEnd(' ', ',', ';', ':', '-', '–', '—').ifEmpty { line.take(72) }
}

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

/** A ready template shipped with the app. Its id starts with "seed-" so it is never stored or deleted. */
class BuiltInTemplate(val id: String, val category: String, val title: Label, val body: Label) {
    fun template(language: Language, favorite: Boolean = false) = Template(id, title[language], body[language], category, favorite)
}

val builtInTemplates = listOf(
    BuiltInTemplate("seed-token-efficient", "general",
        label("Короткий и точный промпт", "Short, precise prompt", "Стислий і точний промпт"),
        label("Составь короткий рабочий промпт по задаче ниже. Сохрани цель, входные данные, ограничения, формат результата и критерии проверки. Удали повторы и очевидные шаги. Добавь пример, только если без него возможна ошибка. Верни только итоговый промпт.\n\nЗадача\n{{задача}}",
            "Turn the task below into a short, actionable prompt. Keep the goal, inputs, constraints, output format and checks. Remove repetition and obvious steps. Include an example only if it prevents an error. Return only the prompt.\n\nTask\n{{task}}",
            "Склади стислий робочий промпт за завданням нижче. Збережи мету, вхідні дані, обмеження, формат результату й критерії перевірки. Прибери повтори й очевидні кроки. Додай приклад, лише якщо він запобігає помилці. Поверни лише підсумковий промпт.\n\nЗавдання\n{{завдання}}")),
    BuiltInTemplate("seed-system-assistant", "agents",
        label("Системный промпт ассистента", "Assistant system prompt", "Системний промпт асистента"),
        label("Напиши системный промпт для постоянного ассистента.\nНазначение: {{назначение}}\nПользователи: {{пользователи}}\nУкажи границы темы, тон, формат ответов, что делать с неясными и посторонними запросами. Не выдумывай факты: недостающее помечай [PLACEHOLDER: …]. Верни только системный промпт.",
            "Write a system prompt for a persistent assistant.\nPurpose: {{purpose}}\nUsers: {{users}}\nState the topic boundaries, tone, answer format and how to handle unclear or off-topic requests. Never invent facts: mark gaps as [PLACEHOLDER: …]. Return only the system prompt.",
            "Напиши системний промпт для постійного асистента.\nПризначення: {{призначення}}\nКористувачі: {{користувачі}}\nВкажи межі теми, тон, формат відповідей, що робити з неясними й сторонніми запитами. Не вигадуй факти: те, чого бракує, познач [PLACEHOLDER: …]. Поверни лише системний промпт.")),
    BuiltInTemplate("seed-meta-generator", "general",
        label("Мета-промпт: генератор промптов", "Meta prompt: prompt generator", "Мета-промпт: генератор промптів"),
        label("Создай мета-промпт, по которому нейросеть будет писать промпты для задач вида: {{вид_задач}}.\nЦелевые модели: {{модели}}\nМета-промпт должен: не выполнять задачу сам, выбирать вид промпта по сложности, помечать неизвестное [PLACEHOLDER: …], сохранять данные пользователя дословно и возвращать только готовый промпт.",
            "Create a meta prompt that makes a model write prompts for tasks like: {{task_kind}}.\nTarget models: {{models}}\nThe meta prompt must never perform the task, choose the prompt layout by complexity, mark unknowns as [PLACEHOLDER: …], keep user data verbatim and return only the finished prompt.",
            "Створи мета-промпт, за яким нейромережа писатиме промпти для завдань виду: {{вид_завдань}}.\nЦільові моделі: {{моделі}}\nМета-промпт має: не виконувати завдання сам, обирати вигляд промпту за складністю, позначати невідоме [PLACEHOLDER: …], зберігати дані користувача дослівно й повертати лише готовий промпт.")),
    BuiltInTemplate("seed-bugfix", "debug",
        label("Исправление ошибки в программе", "Fix a bug in an app", "Виправлення помилки в програмі"),
        label("Найди и исправь ошибку.\nСимптом: {{симптом}}\nКак воспроизвести: {{шаги}}\nОжидалось: {{ожидалось}}\nСначала воспроизведи ошибку тестом, найди причину, исправь минимальным изменением, убедись, что тест и остальные тесты проходят. Не меняй несвязанный код. В отчёте: причина, изменённые файлы, как проверить.",
            "Find and fix the bug.\nSymptom: {{symptom}}\nSteps to reproduce: {{steps}}\nExpected: {{expected}}\nFirst reproduce it with a test, find the cause, fix it with a minimal change and make sure that test and all others pass. Do not touch unrelated code. Report the cause, changed files and how to verify.",
            "Знайди й виправ помилку.\nСимптом: {{симптом}}\nЯк відтворити: {{кроки}}\nОчікувалося: {{очікувалося}}\nСпершу відтвори помилку тестом, знайди причину, виправ мінімальною зміною, переконайся, що цей та інші тести проходять. Не змінюй непов’язаний код. У звіті: причина, змінені файли, як перевірити.")),
    BuiltInTemplate("seed-new-feature", "code",
        label("Новая функция в существующем проекте", "New feature in an existing project", "Нова функція в наявному проєкті"),
        label("Добавь функцию в проект.\nФункция: {{функция}}\nГотово, когда: {{критерий}}\nИзучи структуру проекта и следуй его стилю. Перечисли файлы, которые изменишь. Добавь тесты по критерию готовности, обнови документацию. Не меняй поведение остальных функций. В отчёте: что сделано, как проверить.",
            "Add a feature to the project.\nFeature: {{feature}}\nDone when: {{acceptance}}\nStudy the project structure and follow its style. List the files you will change. Add tests for the acceptance check and update the docs. Do not change other features. Report what was done and how to verify it.",
            "Додай функцію в проєкт.\nФункція: {{функція}}\nГотово, коли: {{критерій}}\nВивчи структуру проєкту й дотримуйся його стилю. Перелічи файли, які зміниш. Додай тести за критерієм готовності, онови документацію. Не змінюй поведінку інших функцій. У звіті: що зроблено, як перевірити."))
)

/** How much each hint lowers the local score; a short task weighs most because nothing else can compensate. */
private val hintWeights = mapOf(
    Hint.TOO_SHORT to 30, Hint.NO_FORMAT to 15, Hint.NO_CHECKS to 15, Hint.PLACEHOLDERS to 10,
    Hint.MARKERS to 15, Hint.REPEATS to 10, Hint.FILLER to 5
)

data class PromptScore(val total: Int, val hints: List<Hint>, val words: Int, val sections: Int, val variables: Int)

/** Heuristic 0–100 readiness score from the same signals as [checkPrompt]. It is a hint, not a quality measure. */
fun scorePrompt(text: String): PromptScore {
    val hints = checkPrompt(text)
    val words = text.split(Regex("[^\\p{L}\\p{N}]+")).count { it.isNotEmpty() }
    val sections = text.lines().count { line -> line.trimStart().let { it.startsWith("#") || it.startsWith("<") && it.endsWith(">") && !it.startsWith("</") } }
    val variables = runCatching { templateVariables(text).size }.getOrDefault(0)
    val total = if (text.isBlank()) 0 else (100 - hints.sumOf { hintWeights.getValue(it) }).coerceIn(0, 100)
    return PromptScore(total, hints, words, sections, variables)
}

private val marker = Regex("""\[(PLACEHOLDER|CHOOSE):[^\]\r\n]*]""")

/** The generic forms that instructions use to show the marker syntax; they are not gaps to fill. */
private val syntaxExamples = setOf("…", "...", "что нужно", "what is needed", "що потрібно", "a | b")

/** Unresolved [PLACEHOLDER: …] and [CHOOSE: …] markers left by generation, in order of appearance. */
fun openMarkers(text: String): List<String> = marker.findAll(text)
    .filterNot { it.value.substringAfter(':').dropLast(1).trim().lowercase() in syntaxExamples }
    .map { it.value }.distinct().toList()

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
