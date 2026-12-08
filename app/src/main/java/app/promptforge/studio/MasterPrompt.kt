package app.promptforge.studio

/** What the offline builder assembles: a reusable operating manual, or an instruction that writes prompts. */
enum class MasterKind(val title: Label) {
    MASTER(label("Мастер-промпт", "Master prompt", "Майстер-промпт")),
    META(label("Мета-промпт", "Meta prompt", "Мета-промпт"))
}

/** Offline master and meta prompt builder: assembled only from the user's own fields. */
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
    val fallback: String = "",
    val examples: String = "",
    val kind: MasterKind = MasterKind.MASTER
) {
    fun toList() = listOf(role, mission, context, rules, steps, inputs, output, checks, fallback, examples)
    val blank: Boolean get() = toList().all { it.isBlank() }
    fun edited(index: Int, value: String) = when (index) {
        0 -> copy(role = value)
        1 -> copy(mission = value)
        2 -> copy(context = value)
        3 -> copy(rules = value)
        4 -> copy(steps = value)
        5 -> copy(inputs = value)
        6 -> copy(output = value)
        7 -> copy(checks = value)
        8 -> copy(fallback = value)
        9 -> copy(examples = value)
        else -> this
    }

    companion object {
        fun of(values: List<String>, kind: MasterKind = MasterKind.MASTER): MasterSpec {
            val v = values + List(10) { "" }
            return MasterSpec(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], kind)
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
    "fallback" to label("Если данных не хватает", "When data is missing", "Якщо даних бракує"),
    "examples" to label("Пример", "Example", "Приклад")
)

private val metaHeadings = mapOf(
    "title" to label("Мета-промпт", "Meta prompt", "Мета-промпт"),
    "role" to label("Роль", "Role", "Роль"),
    "mission" to label("Какие промпты создавать", "Prompts to produce", "Які промпти створювати"),
    "context" to label("Целевые модели и среда", "Target models and environment", "Цільові моделі та середовище"),
    "rules" to label("Правила для каждого промпта", "Rules for every prompt", "Правила для кожного промпту"),
    "steps" to label("Как создавать промпт", "How to write the prompt", "Як створювати промпт"),
    "inputs" to label("Данные запроса", "Request data", "Дані запиту"),
    "output" to label("Что выдавать", "What to return", "Що видавати"),
    "checks" to label("Проверка промпта перед выдачей", "Check the prompt before returning it", "Перевірка промпту перед видачею"),
    "fallback" to label("Если запроса не хватает", "When the request is incomplete", "Якщо запиту бракує"),
    "examples" to label("Пример", "Example", "Приклад"),
    "core" to label("Базовые принципы", "Core principles", "Базові принципи")
)

/** Fixed rules that make a meta prompt produce prompts instead of answers. */
private val metaCore = listOf(
    label("Ты пишешь промпт для другой нейросети и никогда не выполняешь задачу сам.",
        "You write a prompt for another AI model and never perform the task yourself.",
        "Ти пишеш промпт для іншої нейромережі й ніколи не виконуєш завдання сам."),
    label("Вид промпта выбирай по сложности: 1–3 предложения, задача со списком требований или разделы «Цель, Контекст, Требования, Ограничения, Формат результата, Критерии успеха».",
        "Choose the layout by complexity: 1–3 sentences, a task with a requirement list, or the sections Objective, Context, Requirements, Constraints, Output format, Success criteria.",
        "Вигляд промпту обирай за складністю: 1–3 речення, завдання зі списком вимог або розділи «Мета, Контекст, Вимоги, Обмеження, Формат результату, Критерії успіху»."),
    label("Не выдумывай факты: недостающее важное помечай [PLACEHOLDER: что нужно], неразрешимое противоречие — [CHOOSE: A | B].",
        "Never invent facts: mark essential missing data as [PLACEHOLDER: what is needed] and an unresolvable conflict as [CHOOSE: A | B].",
        "Не вигадуй факти: важливе, чого бракує, позначай [PLACEHOLDER: що потрібно], нерозв’язну суперечність — [CHOOSE: A | B]."),
    label("Имена, числа, код, пути и цитаты из запроса сохраняй дословно.",
        "Keep names, numbers, code, paths and quotes from the request verbatim.",
        "Імена, числа, код, шляхи й цитати із запиту зберігай дослівно."),
    label("Без приветствий, вежливых оборотов и общих фраз вроде «будь точным».",
        "No greetings, politeness or generic filler such as “be accurate”.",
        "Без привітань, ввічливих зворотів і загальних фраз на кшталт «будь точним».")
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
    val meta = spec.kind == MasterKind.META
    val headings = if (meta) metaHeadings else masterHeadings
    fun heading(key: String) = headings.getValue(key)[language]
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
    if (meta) parts += "## ${heading("core")}\n" + metaCore.joinToString("\n") { "- ${it[language]}" }
    bullets("rules", spec.rules)
    items(spec.steps).takeIf { it.isNotEmpty() }?.let { steps ->
        parts += "## ${heading("steps")}\n" + steps.mapIndexed { index, step -> "${index + 1}. ${step.replace(Regex("^\\d+[.)]\\s*"), "")}" }.joinToString("\n")
    }
    masterInputs(spec.inputs).takeIf { it.isNotEmpty() }?.let { names ->
        parts += "## ${heading("inputs")}\n" + names.joinToString("\n") { "- ${it.replace('_', ' ')}: {{$it}}" }
    }
    when {
        spec.output.isNotBlank() -> prose("output", spec.output)
        meta -> prose("output", label("Только готовый промпт, без пояснений до и после.",
            "Only the finished prompt, with no explanation before or after it.", "Лише готовий промпт, без пояснень до і після.")[language])
    }
    bullets("checks", spec.checks)
    prose("fallback", spec.fallback)
    prose("examples", spec.examples)
    val text = parts.joinToString("\n\n")
    requireTextSize(text)
    return text
}

/** A worked example that shows what each field is for. */
fun masterExample(language: Language, kind: MasterKind = MasterKind.MASTER): MasterSpec =
    if (kind == MasterKind.META) metaExample(language) else when (language) {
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

private fun metaExample(language: Language): MasterSpec = when (language) {
    Language.RU -> MasterSpec(
        "Генератор промптов для карточек товаров",
        "По короткому описанию товара пиши промпт, по которому нейросеть создаст продающее описание для маркетплейса.",
        "Промпты выполняют ChatGPT и Claude. Описания читают покупатели с телефона.",
        "Промпт требует 3–5 преимуществ, подтверждённых характеристиками\nПромпт запрещает медицинские и гарантийные обещания\nДлина описания задаётся в промпте явно",
        "Определи категорию товара и аудиторию\nВыпиши факты из описания\nСобери промпт по базовым принципам\nПроверь его по списку ниже",
        "товар, характеристики, площадка",
        "",
        "Все характеристики из запроса есть в промпте\nНет фактов, которых не было в запросе\nУказаны длина и структура описания",
        "Верни промпт с пометками [PLACEHOLDER: …] для недостающих характеристик.",
        "Запрос: «Термокружка 450 мл, сталь, держит тепло 6 ч». Промпт: «Напиши описание термокружки для маркетплейса: 450 мл, нержавеющая сталь, держит тепло 6 часов. 3 преимущества списком, до 600 знаков…»",
        MasterKind.META
    )
    Language.UK -> MasterSpec(
        "Генератор промптів для карток товарів",
        "За коротким описом товару пиши промпт, за яким нейромережа створить продажний опис для маркетплейсу.",
        "Промпти виконують ChatGPT і Claude. Описи читають покупці з телефона.",
        "Промпт вимагає 3–5 переваг, підтверджених характеристиками\nПромпт забороняє медичні й гарантійні обіцянки\nДовжину опису задано в промпті явно",
        "Визнач категорію товару й аудиторію\nВипиши факти з опису\nЗбери промпт за базовими принципами\nПеревір його за списком нижче",
        "товар, характеристики, майданчик",
        "",
        "Усі характеристики із запиту є в промпті\nНемає фактів, яких не було в запиті\nЗазначено довжину й структуру опису",
        "Поверни промпт із позначками [PLACEHOLDER: …] для характеристик, яких бракує.",
        "Запит: «Термокухоль 450 мл, сталь, тримає тепло 6 год». Промпт: «Напиши опис термокухля для маркетплейсу: 450 мл, нержавна сталь, тримає тепло 6 годин. 3 переваги списком, до 600 знаків…»",
        MasterKind.META
    )
    Language.EN -> MasterSpec(
        "Product listing prompt generator",
        "From a short product description, write a prompt that makes an AI model produce a selling marketplace description.",
        "The prompts run in ChatGPT and Claude. Shoppers read the descriptions on their phones.",
        "The prompt asks for 3–5 benefits backed by specifications\nThe prompt forbids medical and warranty promises\nThe prompt states the description length explicitly",
        "Identify the product category and audience\nList the facts from the description\nAssemble the prompt by the core principles\nCheck it against the list below",
        "product, specifications, marketplace",
        "",
        "Every specification from the request is in the prompt\nNo facts beyond the request\nLength and structure of the description are stated",
        "Return the prompt with [PLACEHOLDER: …] markers for missing specifications.",
        "Request: “Travel mug 450 ml, steel, keeps warm 6 h”. Prompt: “Write a marketplace description of a travel mug: 450 ml, stainless steel, keeps drinks warm for 6 hours. 3 benefits as a list, up to 600 characters…”",
        MasterKind.META
    )
}

/** Field titles and hints of the builder, in MasterSpec order. */
val masterFields = listOf(
    label("Роль", "Role", "Роль") to label("Кто выполняет работу и в какой области.", "Who does the work, in which field.", "Хто виконує роботу і в якій галузі."),
    label("Цель", "Mission", "Мета") to label("Какой результат нужен каждый раз.", "The result needed every time.", "Який результат потрібен щоразу."),
    label("Контекст", "Context", "Контекст") to label("Постоянные факты: аудитория, данные, среда.", "Stable facts: audience, data, environment.", "Сталі факти: аудиторія, дані, середовище."),
    label("Правила", "Rules", "Правила") to label("По одному на строку: что обязательно и что запрещено.", "One per line: musts and must-nots.", "По одному на рядок: що обов’язково і що заборонено."),
    label("Порядок работы", "Workflow", "Порядок роботи") to label("По шагу на строку.", "One step per line.", "По кроку на рядок."),
    label("Переменные", "Variables", "Змінні") to label("Что меняется от раза к разу, через запятую: тема, аудитория.", "What changes between uses, comma separated: topic, audience.", "Що змінюється щоразу, через кому: тема, аудиторія."),
    label("Формат результата", "Output format", "Формат результату") to label("Как должен выглядеть ответ.", "What the answer looks like.", "Який вигляд має відповідь."),
    label("Проверки", "Checks", "Перевірки") to label("По одной на строку: что проверить перед ответом.", "One per line: what to verify before answering.", "По одній на рядок: що перевірити перед відповіддю."),
    label("Если данных не хватает", "When data is missing", "Якщо даних бракує") to label("Например: задай один уточняющий вопрос.", "For example: ask one clarifying question.", "Наприклад: постав одне уточнювальне питання."),
    label("Пример", "Example", "Приклад") to label("Необязательно: короткий образец входа и ответа.", "Optional: a short sample of input and answer.", "Необов’язково: короткий зразок входу й відповіді.")
)

/** Field titles and hints for a meta prompt; the fixed core principles are added automatically. */
val metaFields = listOf(
    label("Роль генератора", "Generator role", "Роль генератора") to label("Например: генератор промптов для писем клиентам.", "For example: a prompt generator for customer emails.", "Наприклад: генератор промптів для листів клієнтам."),
    label("Какие промпты создавать", "Prompts to produce", "Які промпти створювати") to label("Для каких задач и с каким результатом.", "For which tasks and with what result.", "Для яких завдань і з яким результатом."),
    label("Целевые модели и среда", "Target models and environment", "Цільові моделі та середовище") to label("Кто будет выполнять промпты и где.", "Which models run the prompts and where.", "Хто виконуватиме промпти і де."),
    label("Правила для каждого промпта", "Rules for every prompt", "Правила для кожного промпту") to label("По одному на строку. Базовые принципы добавляются сами.", "One per line. Core principles are added automatically.", "По одному на рядок. Базові принципи додаються самі."),
    label("Как создавать промпт", "How to write the prompt", "Як створювати промпт") to label("По шагу на строку.", "One step per line.", "По кроку на рядок."),
    label("Данные запроса", "Request data", "Дані запиту") to label("Что пользователь передаёт, через запятую: задача, аудитория.", "What the user passes, comma separated: task, audience.", "Що користувач передає, через кому: завдання, аудиторія."),
    label("Что выдавать", "What to return", "Що видавати") to label("Пусто — только готовый промпт.", "Empty means only the finished prompt.", "Порожньо — лише готовий промпт."),
    label("Проверка промпта", "Prompt checks", "Перевірка промпту") to label("По одной на строку: что проверить перед выдачей.", "One per line: what to check before returning.", "По одній на рядок: що перевірити перед видачею."),
    label("Если запроса не хватает", "When the request is incomplete", "Якщо запиту бракує") to label("Например: поставь [PLACEHOLDER: …] или задай вопрос.", "For example: insert [PLACEHOLDER: …] or ask a question.", "Наприклад: постав [PLACEHOLDER: …] або запитай."),
    label("Пример", "Example", "Приклад") to label("Необязательно: запрос и промпт, который из него получится.", "Optional: a request and the prompt it should produce.", "Необов’язково: запит і промпт, який з нього вийде.")
)

fun MasterKind.fields() = if (this == MasterKind.META) metaFields else masterFields
