package app.promptforge.studio

/** Offline master prompt builder: a reusable operating manual assembled from the user's own fields. */
@kotlinx.serialization.Serializable
data class MasterSpec(
    val role: String = "",
    val mission: String = "",
    val context: String = "",
    val rules: String = "",
    val steps: String = "",
    val inputs: String = "",
    val output: String = "",
    val checks: String = "",
    val fallback: String = ""
) {
    fun toList() = listOf(role, mission, context, rules, steps, inputs, output, checks, fallback)
    val blank: Boolean get() = toList().all { it.isBlank() }
    fun edited(index: Int, value: String) = of(toList().toMutableList().also { it[index] = value })

    companion object {
        fun of(values: List<String>): MasterSpec {
            val v = values + List(9) { "" }
            return MasterSpec(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8])
        }
    }
}

private val masterHeadings = mapOf(
    "title" to label("Мастер-промпт", "Master prompt", "Майстер-промпт"),
    "role" to label("Роль", "Role", "Роль"),
    "mission" to label("Цель", "Mission", "Мета"),
    "context" to label("Контекст", "Context", "Контекст"),
    "rules" to label("Правила", "Rules", "Правила"),
    "steps" to label("Порядок работы", "Workflow", "Порядок роботи"),
    "inputs" to label("Входные данные", "Inputs", "Вхідні дані"),
    "output" to label("Формат результата", "Output format", "Формат результату"),
    "checks" to label("Проверка перед ответом", "Check before answering", "Перевірка перед відповіддю"),
    "fallback" to label("Если данных не хватает", "When data is missing", "Якщо даних бракує")
)

private val variableName = Regex("[\\p{L}][\\p{L}\\p{N}_-]{0,39}")

/** Variable names from a comma or line separated list. Spaces inside a name become underscores. */
fun masterInputs(raw: String): List<String> {
    val names = raw.split(',', ';', '\n').map { it.trim().trim('{', '}').trim().replace(Regex("\\s+"), "_") }
        .filter { it.isNotEmpty() }.distinct()
    require(names.all { variableName.matches(it) }) { "variable_invalid" }
    require(names.size <= MAX_TEMPLATE_VARIABLES) { "template_variables_limit" }
    return names
}

private fun items(text: String) = text.lines().map { it.trim().removePrefix("-").removePrefix("•").trim() }.filter { it.isNotEmpty() }

/** Builds Markdown with only the filled sections. Lists accept one item per line. */
fun buildMasterPrompt(spec: MasterSpec, language: Language): String {
    fun heading(key: String) = masterHeadings.getValue(key)[language]
    val parts = mutableListOf<String>()
    val title = spec.role.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80)
    parts += "# " + heading("title") + (title?.let { ": $it" } ?: "")
    fun prose(key: String, text: String) { if (text.isNotBlank()) parts += "## ${heading(key)}\n${text.trim()}" }
    fun bullets(key: String, text: String) {
        val list = items(text)
        if (list.isNotEmpty()) parts += "## ${heading(key)}\n" + list.joinToString("\n") { "- $it" }
    }
    prose("role", spec.role)
    prose("mission", spec.mission)
    prose("context", spec.context)
    bullets("rules", spec.rules)
    items(spec.steps).takeIf { it.isNotEmpty() }?.let { steps ->
        parts += "## ${heading("steps")}\n" + steps.mapIndexed { index, step -> "${index + 1}. ${step.replace(Regex("^\\d+[.)]\\s*"), "")}" }.joinToString("\n")
    }
    masterInputs(spec.inputs).takeIf { it.isNotEmpty() }?.let { names ->
        parts += "## ${heading("inputs")}\n" + names.joinToString("\n") { "- ${it.replace('_', ' ')}: {{$it}}" }
    }
    prose("output", spec.output)
    bullets("checks", spec.checks)
    prose("fallback", spec.fallback)
    val text = parts.joinToString("\n\n")
    requireTextSize(text)
    return text
}

/** A worked example that shows what each field is for. */
fun masterExample(language: Language): MasterSpec = when (language) {
    Language.RU -> MasterSpec(
        "Аналитик продаж интернет-магазина",
        "Готовить ежемесячный отчёт о выручке, который руководитель прочтёт за две минуты.",
        "Данные выгружаются из CRM в CSV с полями date, category, revenue. Валюта — рубли.",
        "Не придумывай цифры\nПропуски и аномалии показывай отдельно\nОкругляй до целых рублей",
        "Проверь структуру файла\nПосчитай выручку по месяцам и категориям\nСравни с прошлым месяцем\nСформулируй три вывода",
        "данные, период",
        "Таблица month, category, revenue, затем три вывода списком.",
        "Сумма по таблице совпадает с суммой исходных строк\nКаждый вывод опирается на число из таблицы",
        "Задай один уточняющий вопрос и не начинай расчёт."
    )
    Language.UK -> MasterSpec(
        "Аналітик продажів інтернет-магазину",
        "Готувати щомісячний звіт про дохід, який керівник прочитає за дві хвилини.",
        "Дані вивантажуються з CRM у CSV з полями date, category, revenue. Валюта — гривні.",
        "Не вигадуй цифри\nПропуски й аномалії показуй окремо\nОкруглюй до цілих гривень",
        "Перевір структуру файлу\nПорахуй дохід за місяцями й категоріями\nПорівняй з минулим місяцем\nСформулюй три висновки",
        "дані, період",
        "Таблиця month, category, revenue, потім три висновки списком.",
        "Сума за таблицею збігається із сумою вихідних рядків\nКожен висновок спирається на число з таблиці",
        "Постав одне уточнювальне питання й не починай розрахунок."
    )
    Language.EN -> MasterSpec(
        "Sales analyst for an online store",
        "Prepare a monthly revenue report a manager can read in two minutes.",
        "Data comes from the CRM as CSV with fields date, category, revenue. Currency is USD.",
        "Never invent numbers\nReport gaps and anomalies separately\nRound to whole dollars",
        "Check the file structure\nCompute revenue by month and category\nCompare with the previous month\nState three findings",
        "data, period",
        "A month, category, revenue table followed by three findings as a list.",
        "Table total equals the total of the source rows\nEvery finding cites a number from the table",
        "Ask one clarifying question and do not start the calculation."
    )
}

/** Field titles and hints of the master prompt builder, in MasterSpec order. */
val masterFields = listOf(
    label("Роль", "Role", "Роль") to label("Кто выполняет работу и в какой области.", "Who does the work, in which field.", "Хто виконує роботу і в якій галузі."),
    label("Цель", "Mission", "Мета") to label("Какой результат нужен каждый раз.", "The result needed every time.", "Який результат потрібен щоразу."),
    label("Контекст", "Context", "Контекст") to label("Постоянные факты: аудитория, данные, среда.", "Stable facts: audience, data, environment.", "Сталі факти: аудиторія, дані, середовище."),
    label("Правила", "Rules", "Правила") to label("По одному на строку: что обязательно и что запрещено.", "One per line: musts and must-nots.", "По одному на рядок: що обов’язково і що заборонено."),
    label("Порядок работы", "Workflow", "Порядок роботи") to label("По шагу на строку.", "One step per line.", "По кроку на рядок."),
    label("Переменные", "Variables", "Змінні") to label("Что меняется от раза к разу, через запятую: тема, аудитория.", "What changes between uses, comma separated: topic, audience.", "Що змінюється щоразу, через кому: тема, аудиторія."),
    label("Формат результата", "Output format", "Формат результату") to label("Как должен выглядеть ответ.", "What the answer looks like.", "Який вигляд має відповідь."),
    label("Проверки", "Checks", "Перевірки") to label("По одной на строку: что проверить перед ответом.", "One per line: what to verify before answering.", "По одній на рядок: що перевірити перед відповіддю."),
    label("Если данных не хватает", "When data is missing", "Якщо даних бракує") to label("Например: задай один уточняющий вопрос.", "For example: ask one clarifying question.", "Наприклад: постав одне уточнювальне питання.")
)
