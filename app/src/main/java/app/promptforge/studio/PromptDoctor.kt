package app.promptforge.studio

/**
 * Finds what makes a ready prompt weak and repairs what can be repaired without guessing.
 * Every finding explains itself; a finding with [Finding.fixable] has a one-tap fix. Nothing leaves the device.
 */
private fun t(ru: String, en: String, uk: String) = label(ru, en, uk)

enum class Severity(val title: Label) {
    HIGH(t("Исправить обязательно", "Must fix", "Виправити обов’язково")),
    MEDIUM(t("Стоит исправить", "Worth fixing", "Варто виправити")),
    LOW(t("Можно улучшить", "Can be better", "Можна поліпшити"))
}

enum class Quality(val title: Label, val note: Label) {
    CLARITY(t("Ясность", "Clarity", "Ясність"), t("понятно, что сделать", "it is clear what to do", "зрозуміло, що зробити")),
    COMPLETE(t("Полнота", "Completeness", "Повнота"), t("есть данные, формат и критерии", "data, format and checks are present", "є дані, формат і критерії")),
    CONSISTENT(t("Согласованность", "Consistency", "Узгодженість"), t("требования не спорят между собой", "requirements do not conflict", "вимоги не суперечать одна одній")),
    STRUCTURE(t("Структура", "Structure", "Структура"), t("легко найти нужную часть", "every part is easy to find", "легко знайти потрібну частину")),
    ECONOMY(t("Экономность", "Economy", "Ощадність"), t("нет повторов и лишних слов", "no repetition or filler", "немає повторів і зайвих слів")),
    SAFETY(t("Безопасность", "Safety", "Безпека"), t("нет ключей и личных данных", "no keys or personal data", "немає ключів і особистих даних"))
}

enum class Issue(val quality: Quality, val severity: Severity, val penalty: Int, val fixable: Boolean, val title: Label, val advice: Label) {
    SECRET(Quality.SAFETY, Severity.HIGH, 70, true, t("В тексте есть ключ или пароль", "The text contains a key or password", "У тексті є ключ або пароль"),
        t("Нейросети и её поставщику он не нужен. Замените его пометкой.", "Neither the model nor its provider needs it. Replace it with a marker.", "Нейромережі та її постачальнику він не потрібен. Замініть його позначкою.")),
    PERSONAL(Quality.SAFETY, Severity.LOW, 15, false, t("Есть личные данные", "Personal data is present", "Є особисті дані"),
        t("Проверьте, можно ли отправлять эти контакты нейросети.", "Check that these contacts may be sent to a model.", "Перевірте, чи можна надсилати ці контакти нейромережі.")),
    LOST_FACTS(Quality.COMPLETE, Severity.HIGH, 40, true, t("Потеряны данные из исходного текста", "Facts from the original text are lost", "Втрачено дані з вихідного тексту"),
        t("Верните их, если они нужны для результата.", "Bring them back if the result depends on them.", "Поверніть їх, якщо вони потрібні для результату.")),
    CONTRADICTION(Quality.CONSISTENT, Severity.HIGH, 45, false, t("Требования противоречат друг другу", "Requirements contradict each other", "Вимоги суперечать одна одній"),
        t("Оставьте одно из них, иначе модель выберет сама.", "Keep one of them, or the model will choose for you.", "Залиште одну з них, інакше модель обере сама.")),
    NO_MATERIAL(Quality.COMPLETE, Severity.HIGH, 40, true, t("Промпт ссылается на текст, которого нет", "The prompt refers to a text that is not there", "Промпт посилається на текст, якого немає"),
        t("Вставьте материал или добавьте для него отмеченное место.", "Paste the material or add a marked place for it.", "Вставте матеріал або додайте для нього позначене місце.")),
    BROKEN_BLOCK(Quality.STRUCTURE, Severity.HIGH, 35, true, t("Блок кода не закрыт", "A code block is not closed", "Блок коду не закрито"),
        t("Модель примет остаток промпта за код.", "The model will read the rest of the prompt as code.", "Модель сприйме решту промпту як код.")),
    MARKERS(Quality.COMPLETE, Severity.HIGH, 30, false, t("Есть незаполненные места", "There are blanks to fill", "Є незаповнені місця"),
        t("Впишите данные вместо пометок [PLACEHOLDER: …] и выберите вариант в [CHOOSE: …].", "Replace the [PLACEHOLDER: …] marks with data and pick an option in [CHOOSE: …].", "Впишіть дані замість позначок [PLACEHOLDER: …] й оберіть варіант у [CHOOSE: …].")),
    TOO_SHORT(Quality.CLARITY, Severity.HIGH, 40, false, t("Слишком мало подробностей", "Too few details", "Замало подробиць"),
        t("Добавьте, что должно получиться, для кого и из каких данных.", "Add what should come out, for whom and from which data.", "Додайте, що має вийти, для кого і з яких даних.")),
    NO_ACTION(Quality.CLARITY, Severity.MEDIUM, 30, false, t("Не видно действия", "No action is stated", "Не видно дії"),
        t("Начните с глагола: «Напиши…», «Сравни…», «Найди…».", "Start with a verb: “Write…”, “Compare…”, “Find…”.", "Почніть із дієслова: «Напиши…», «Порівняй…», «Знайди…».")),
    NO_FORMAT(Quality.COMPLETE, Severity.MEDIUM, 25, true, t("Не сказано, в каком виде нужен результат", "The result format is not stated", "Не сказано, у якому вигляді потрібен результат"),
        t("Например: таблица с тремя столбцами, письмо до 120 слов, код одним файлом.", "For example: a three-column table, an email up to 120 words, code in one file.", "Наприклад: таблиця з трьома стовпцями, лист до 120 слів, код одним файлом.")),
    NO_CHECKS(Quality.COMPLETE, Severity.LOW, 15, true, t("Нет критериев готовности", "No success criteria", "Немає критеріїв готовності"),
        t("Модель проверит себя, если знает, что считается хорошим результатом.", "A model can check itself when it knows what a good result is.", "Модель перевірить себе, якщо знає, що вважати добрим результатом.")),
    VAGUE(Quality.CLARITY, Severity.LOW, 15, false, t("Есть расплывчатые слова", "Some words are vague", "Є розпливчасті слова"),
        t("Замените их измеримым условием: не «красиво», а «в две колонки, без рамок».", "Replace them with something measurable: not “nice” but “two columns, no borders”.", "Замініть їх вимірною умовою: не «гарно», а «у дві колонки, без рамок».")),
    MANY_TASKS(Quality.CLARITY, Severity.LOW, 15, false, t("В одном промпте много разных задач", "One prompt holds many different tasks", "В одному промпті багато різних завдань"),
        t("Разделите его на цепочку: режим «Цепочка» сделает это сам.", "Split it into a chain: the Chain mode does it for you.", "Розділіть його на ланцюжок: режим «Ланцюжок» зробить це сам.")),
    WALL(Quality.STRUCTURE, Severity.MEDIUM, 35, true, t("Сплошной текст без разделов", "A wall of text with no sections", "Суцільний текст без розділів"),
        t("Разделы помогают модели не пропустить требование.", "Sections help a model not to miss a requirement.", "Розділи допомагають моделі не пропустити вимогу.")),
    REPEATS(Quality.ECONOMY, Severity.LOW, 25, true, t("Есть повторы", "There are repetitions", "Є повтори"),
        t("Повтор тратит токены и не делает требование важнее.", "Repetition costs tokens and does not make a requirement stronger.", "Повтор витрачає токени й не робить вимогу важливішою.")),
    FILLER(Quality.ECONOMY, Severity.LOW, 15, true, t("Есть лишние обороты", "There is filler", "Є зайві звороти"),
        t("Вежливые и длинные обороты не меняют ответ.", "Polite and wordy phrases do not change the answer.", "Ввічливі й довгі звороти не змінюють відповідь.")),
    VARIABLES(Quality.COMPLETE, Severity.LOW, 5, false, t("Есть переменные {{…}}", "There are {{…}} variables", "Є змінні {{…}}"),
        t("Это нормально для шаблона: перед отправкой нажмите «Заполнить и копировать».", "That is fine for a template: tap “Fill in and copy” before sending.", "Це нормально для шаблону: перед надсиланням натисніть «Заповнити й копіювати»."))
}

data class Finding(val issue: Issue, val details: List<String> = emptyList())
data class Assessment(val total: Int, val scores: Map<Quality, Int>, val findings: List<Finding>) {
    val fixable: List<Issue> get() = findings.map { it.issue }.filter { it.fixable }
}

private fun word(stems: String) = Regex("(?<![\\p{L}\\p{N}_])(?:$stems)(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)

private val vague = word("хорош(?:о|ий|ую|ее)|качественн(?:о|ый|ую|ое)|красив(?:о|ый|ую|ое)|интересн(?:о|ый|ую|ое)|нормальн(?:о|ый|ую|ое)|как-нибудь|что-нибудь|побольше|поменьше|и так далее|и т\\.\\s?д|получше|" +
    "добре|якісн(?:о|ий|у|е)|гарн(?:о|ий|у|е)|цікав(?:о|ий|у|е)|нормальн(?:о|ий|у|е)|якось|щось|побільше|і так далі|і т\\.\\s?д|кращ(?:е|ий)|" +
    "nice|good|better|interesting|properly|somehow|something|and so on|etc|as needed|high[- ]quality|beautiful")

/** Pairs of requirements that cannot both hold. */
private val conflicts = listOf(
    word("кратко|коротко|лаконично|стисло|briefly|concisely?|be brief") to word("подробно|максимально детально|развёрнуто|докладно|розгорнуто|in detail|detailed|comprehensive(?:ly)?"),
    word("официальн\\p{L}*|строг\\p{L}+ тон\\p{L}*|офіційн\\p{L}*|formal(?:ly)?") to word("неформальн\\p{L}*|разговорн\\p{L}*|невимушен\\p{L}*|informal(?:ly)?|casual(?:ly)?"),
    word("без пример\\p{L}*|не приводи примеры|без приклад\\p{L}*|without examples|no examples") to word("(?:приведи|добавь|дай) (?:\\p{L}+ )?пример\\p{L}*|(?:наведи|додай|дай) (?:\\p{L}+ )?приклад\\p{L}*|(?:include|add|give) (?:[a-z]+ )?examples?"),
    word("только json|лише json|only json|json only") to word("(?:объясни|поясни|добавь пояснени\\p{L}*|додай пояснення|explain)(?: \\p{L}+){0,3}"),
    word("без эмодзи|без емодзі|no emojis?|without emojis?") to word("(?:добавь|используй|додай|використовуй) (?:\\p{L}+ )?(?:эмодзи|емодзі)|(?:add|use) (?:[a-z]+ )?emojis?"),
    word("(?:ответь|пиши|отвечай|напиши) (?:\\p{L}+ )?на русском|відповідай російською|(?:answer|write|reply) in russian") to word("(?:ответь|пиши|отвечай|напиши) (?:\\p{L}+ )?на английском|відповідай англійською|(?:answer|write|reply) in english")
)
private const val COUNTED = "(слов|слів|words?|симв|знак|char|предлож|речен|sentences?|пункт|bullets?|points?|абзац|paragraphs?)"
private val upper = Regex("(?:до|не более|не больше|максимум|не більше|up to|at most|under|max(?:imum)?|no more than)\\s+(\\d[\\d\\s]{0,15})\\s*$COUNTED", RegexOption.IGNORE_CASE)
private val lower = Regex("(?:от|не менее|не меньше|минимум|не менше|щонайменше|мінімум|at least|min(?:imum)?|over|no less than)\\s+(\\d[\\d\\s]{0,15})\\s*$COUNTED", RegexOption.IGNORE_CASE)
private fun unit(name: String) = when (name.lowercase().take(4)) {
    "слов", "слів", "word" -> "w"
    "симв", "знак", "char" -> "c"
    "пред", "рече", "sent" -> "s"
    "абза", "para" -> "p"
    else -> "i"
}

private val secrets = Regex("(?<![A-Za-z0-9_-])(?:sk-[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,}|xox[abprs]-[A-Za-z0-9-]{10,}|eyJ[A-Za-z0-9_-]{15,}\\.[A-Za-z0-9_-]{15,}\\.[A-Za-z0-9_-]{10,})")
private val namedSecret = Regex("((?:пароль|password|passwd|api[_ -]?key|secret|token|токен)\\s*[:=]\\s*)([^\\s\\[{<,;]{6,})", RegexOption.IGNORE_CASE)
/** "password: String" and "пароль: минимум 8 символов" describe a secret; only a value with digits and letters, or a quoted one, is a secret. */
private fun MatchResult.holdsSecret(): Boolean = groupValues[2].let { value ->
    val quoted = value.first() in "\"'«“" && value.length >= 8 && value.last() in "\"'»”"
    !value.startsWith("{{") && '(' !in value && ')' !in value && (quoted || value.any(Char::isDigit) && value.any(Char::isLetter))
}
private val phone = Regex("(?<![\\d.])\\+\\d[\\d\\s()-]{8,16}\\d(?!\\d)")

private val pointsBelow = Regex("(?:текст|код|данные|письмо|стать[яюи]|файл|таблиц[ауы]|лог|дані|лист|статт[яюі]|text|code|data|article|email|file|table|log)\\p{L}*\\s+(?:ниже|нижче|below)|(?:следующ\\p{L}+|наступн\\p{L}+|the following)\\s+(?:текст|код|данны|письм|стать|дані|лист|text|code|data|article)\\p{L}*", RegexOption.IGNORE_CASE)

private fun fences(text: String) = text.lines().count { it.trimStart().startsWith("```") }

private fun conflictsIn(text: String): List<String> {
    // Quoted and fenced text is material: its words are not requirements.
    val plain = StringBuilder().also { out -> text.outsideCode { out.append(it).append(' '); it } }.toString()
    val pairs = conflicts.mapNotNull { (one, other) ->
        val first = one.find(plain)
        val second = other.find(plain)
        if (first != null && second != null) "«${first.value.trim()}» ↔ «${second.value.trim()}»" else null
    }
    fun value(match: MatchResult) = match.groupValues[1].filter { it.isDigit() }.toLongOrNull() ?: 0
    val most = upper.findAll(plain).toList()
    val least = lower.findAll(plain).toList()
    val lengths = least.flatMap { low -> most.filter { unit(it.groupValues[2]) == unit(low.groupValues[2]) && value(it) < value(low) }.map { "«${low.value.trim()}» ↔ «${it.value.trim()}»" } }
    return (pairs + lengths).distinct()
}

private val joiningWords = setOf("и", "а", "та", "й", "і", "and", "also", "также", "также,", "також", "ещё", "еще", "ще")
/** One word, number or sign is enough to make another requirement, so only case, punctuation between words and conjunctions are ignored. */
private fun requirementKey(line: String) = line.lowercase().replace(Regex("^(?:[-*•]|\\d{1,3}[.)])\\s+"), "").split(Regex("\\s+"))
    .map { it.trimEnd('.', ',', ';', ':', '!') }.filter { it.isNotEmpty() && it !in joiningWords }

private fun repeatedLines(text: String): Set<Int> {
    val seen = mutableSetOf<List<String>>()
    val repeated = mutableSetOf<Int>()
    val code = codeRuns(text)
    var fenced = false
    text.lines().forEachIndexed { index, line ->
        val trimmed = line.trim()
        val fence = trimmed.startsWith("```") || trimmed.startsWith("~~~")
        if (fence) fenced = !fenced
        if (fence || fenced || trimmed.startsWith("|") || line.startsWith("    ") || line.startsWith("\t") || code.any { index in it }) return@forEachIndexed
        if (trimmed.startsWith("#") || trimmed == "---") { if (trimmed == "---") seen.clear(); return@forEachIndexed }
        if (trimmed.length < 24) return@forEachIndexed
        if (!seen.add(requirementKey(trimmed))) repeated += index
    }
    return repeated
}

/** Overlap of word stems, 0–1. Endings are cut because Russian and Ukrainian words change them. */
internal fun similarity(one: String, other: String): Double {
    fun stems(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }.map { it.take(5) }.toSet()
    val first = stems(one)
    val second = stems(other)
    if (first.isEmpty() || second.isEmpty()) return 0.0
    return first.intersect(second).size.toDouble() / first.union(second).size
}

/** Local quality check. With [original] it also reports facts that the prompt lost on the way. */
fun assessPrompt(text: String, original: String = ""): Assessment {
    if (text.isBlank()) return Assessment(0, Quality.entries.associateWith { 0 }, emptyList())
    val hints = checkPrompt(text).toSet()
    val findings = mutableListOf<Finding>()
    fun add(issue: Issue, vararg details: String) { findings += Finding(issue, details.toList()) }

    val keys = secrets.findAll(text).map { it.value.take(6) + "…" }.toList() +
        namedSecret.findAll(text).filter { it.holdsSecret() }.map { it.groupValues[1].trim() + " …" }
    if (keys.isNotEmpty()) add(Issue.SECRET, *keys.distinct().take(4).toTypedArray())
    val personal = extractFacts(text).filter { it.kind == FactKind.EMAIL }.map { it.text } + phone.findAll(text).map { it.value }
    if (personal.isNotEmpty()) add(Issue.PERSONAL, *personal.distinct().take(4).toTypedArray())
    if (original.isNotBlank() && original != text) lostFacts(original, text).takeIf { it.isNotEmpty() }?.let { lost -> add(Issue.LOST_FACTS, *lost.map { it.text }.take(8).toTypedArray()) }
    // Variants and chains repeat and vary requirements on purpose, so conflicts are looked for inside each part.
    splitVariants(text).flatMap(::conflictsIn).distinct().takeIf { it.isNotEmpty() }?.let { add(Issue.CONTRADICTION, *it.toTypedArray()) }
    val markers = openMarkers(text)
    val variables = runCatching { templateVariables(text) }.getOrDefault(emptyList())
    pointsBelow.find(text)?.let { match ->
        val rest = text.substring(match.range.last + 1)
        if (rest.trim().length < 60 && fences(text) < 2 && markers.isEmpty() && variables.isEmpty() && extractFacts(text).none { it.kind == FactKind.LINK || it.kind == FactKind.PATH })
            add(Issue.NO_MATERIAL, match.value)
    }
    if (fences(text) % 2 == 1) add(Issue.BROKEN_BLOCK)
    if (markers.isNotEmpty()) add(Issue.MARKERS, *markers.take(8).toTypedArray())
    if (Hint.TOO_SHORT in hints) add(Issue.TOO_SHORT)
    val lines = text.lines().map { it.trim().trimStart('#', '-', '*', '•', ' ').replace(Regex("^\\d+[.)]\\s*"), "") }.filter { it.isNotEmpty() }
    val structured = parsePrompt(text, Language.RU) != null
    val sentences = lines.flatMap { it.split(Regex("(?<=[.!?:])\\s+")) }
    val image = detectIntent(lines.firstOrNull().orEmpty(), text.take(400)) == Intent.IMAGE || Regex("(?m)^(?:Исключить|Exclude|Виключити): ").containsMatchIn(text)
    if (!image) {
        if (Hint.TOO_SHORT !in hints && sentences.none(::startsWithVerb)) add(Issue.NO_ACTION)
        if (Hint.NO_FORMAT in hints) add(Issue.NO_FORMAT)
        if (Hint.NO_CHECKS in hints) add(Issue.NO_CHECKS)
    }
    val instructions = StringBuilder().also { out -> text.outsideCode { out.append(it).append(' '); it } }.toString()
    vague.findAll(instructions).map { it.value.lowercase() }.distinct().take(5).toList().takeIf { it.isNotEmpty() }?.let { add(Issue.VAGUE, *it.toTypedArray()) }
    if (!structured && sentences.count { it.length > 12 && startsWithVerb(it) } >= 7) add(Issue.MANY_TASKS)
    if (!structured && fences(text) == 0 && lines.any { it.length > 700 }) add(Issue.WALL)
    val repeats = repeatedLines(text)
    if (splitVariants(text).size == 1 && repeats.isNotEmpty())
        add(Issue.REPEATS, *repeats.take(3).map { text.lines()[it].trim().take(80) }.toTypedArray())
    if (splitTail(splitMaterial(text).first).first.let { stripFiller(it) != it || shortenPhrases(it) != it }) add(Issue.FILLER)
    if (variables.isNotEmpty()) add(Issue.VARIABLES, *variables.take(6).map { "{{$it}}" }.toTypedArray())

    val scores = Quality.entries.associateWith { quality -> (100 - findings.filter { it.issue.quality == quality }.sumOf { it.issue.penalty }).coerceAtLeast(0) }
    // The weakest side limits the prompt more than the average suggests.
    val total = ((scores.values.average() * 2 + scores.values.min()) / 3).toInt()
    return Assessment(total, scores, findings.sortedBy { it.issue.severity.ordinal })
}

private val shorter = listOf(
    "для того,? чтобы" to "чтобы", "с той целью,? чтобы" to "чтобы", "таким образом,? чтобы" to "так, чтобы", "в том случае,? если" to "если", "в случае,? если" to "если",
    "в связи с тем,? что" to "так как", "по причине того,? что" to "так как", "на сегодняшний день" to "сейчас", "в настоящее время" to "сейчас", "на данный момент" to "сейчас",
    "в обязательном порядке" to "обязательно",
    "для того,? щоб" to "щоб", "з тією метою,? щоб" to "щоб", "у тому разі,? якщо" to "якщо", "у випадку,? якщо" to "якщо", "у зв['’]язку з тим,? що" to "бо", "на сьогоднішній день" to "зараз", "на даний момент" to "зараз",
    "in order to" to "to", "so as to" to "to", "due to the fact that" to "because", "in the event that" to "if", "at this point in time" to "now", "for the purpose of" to "for",
    "a large number of" to "many", "is able to" to "can", "are able to" to "can", "it is important to note that" to "", "please note that" to "", "make sure to" to ""
).map { (long, short) -> Regex("(?<![\\p{L}\\p{N}_])$long(?![\\p{L}\\p{N}_])\\s*", RegexOption.IGNORE_CASE) to short }

/** Wordy set phrases with an exact short equivalent. Code and quotes stay literal. */
internal fun shortenPhrases(text: String): String = text.outsideCode { part ->
    shorter.fold(part) { current, (pattern, short) ->
        pattern.replace(current) { match ->
            val tail = match.value.takeLastWhile { it.isWhitespace() }
            val word = if (match.value.first().isUpperCase()) short.capitalized() else short
            if (word.isEmpty()) "" else word + tail
        }
    }.let { result -> if (result == part) part else Regex("(?m)(^|[.!?] )(\\p{Ll})").replace(result) { match ->
        // Only a sentence that lost its first words needs a new capital; other lines keep the author's case.
        if (part.contains(match.value)) match.value else match.groupValues[1] + match.groupValues[2].uppercase() } }
}

/** Shorter text with the same requirements: filler, wordy phrases and repeated lines go, facts stay. */
fun compressPrompt(text: String): String {
    val (head, tail) = splitTail(text)
    if (tail.isNotEmpty()) return compressPrompt(head) + "\n" + tail
    val code = codeRuns(text)
    if (code.isNotEmpty()) {
        // Code without a fence stays literal; the text around it is shortened piece by piece.
        val lines = text.lines()
        val pieces = mutableListOf<String>()
        var next = 0
        fun prose(until: Int) { lines.subList(next, until).joinToString("\n").takeIf { it.isNotBlank() }?.let { pieces += compressPrompt(it) } }
        for (run in code) { prose(run.first); pieces += lines.slice(run).joinToString("\n"); next = run.last + 1 }
        prose(lines.size)
        return pieces.joinToString("\n")
    }
    val short = shortenPhrases(stripFiller(text))
    val repeated = repeatedLines(short)
    val clean = tidyPrompt(short.lines().filterIndexed { index, _ -> index !in repeated }.joinToString("\n"), Format.MARKDOWN)
    // A shorter text that lost a fact is not an improvement.
    return if (lostFacts(text, clean).isEmpty()) clean else tidyPrompt(text, Format.MARKDOWN)
}

/** Applies the safe fixes of [issues]. Facts are restored verbatim; missing data becomes a marked place. */
fun fixPrompt(text: String, issues: Collection<Issue>, original: String = "", target: String = ""): String {
    val language = taskLanguage(text) ?: Language.RU
    var result = text
    if (Issue.BROKEN_BLOCK in issues && fences(result) % 2 == 1) result = result.trimEnd() + "\n```"
    if (Issue.SECRET in issues) {
        val mark = "[PLACEHOLDER: ${t("секрет, не вставляйте его в промпт", "secret, keep it out of the prompt", "секрет, не вставляйте його в промпт")[language]}]"
        result = secrets.replace(result) { mark }
        result = namedSecret.replace(result) { match -> if (match.holdsSecret()) match.groupValues[1] + mark else match.value }
    }
    if (Issue.REPEATS in issues || Issue.FILLER in issues) result = compressPrompt(result)
    if (Issue.WALL in issues && parsePrompt(result, language) == null) result = LocalEngine.run(GenerationInput(result,
        GenerationOptions(outputLanguage = language, target = target.ifBlank { "ChatGPT" }, strict = false, maxChars = MAX_TEXT), ProviderProfile())).body
    val recipe = analyzeTask(result, target, language).intent.recipe
    if (Issue.NO_FORMAT in issues && Hint.NO_FORMAT in checkPrompt(result))
        result = appendSection(result, DocSection(Part.FORMAT, listOf(DocItem(recipe.format[language])), Layout.PROSE), language)
    if (Issue.NO_CHECKS in issues && Hint.NO_CHECKS in checkPrompt(result))
        result = appendSection(result, DocSection(Part.CHECKS, recipe.checks.map { DocItem(it[language]) }), language)
    if (Issue.NO_MATERIAL in issues && assessPrompt(result).findings.any { it.issue == Issue.NO_MATERIAL })
        result = appendSection(result, DocSection(Part.INPUT, listOf(DocItem("[PLACEHOLDER: ${Slot.MATERIAL.gap!![language]}]")), Layout.PROSE), language)
    if (Issue.LOST_FACTS in issues && original.isNotBlank()) lostFacts(original, result).takeIf { it.isNotEmpty() }?.let { lost ->
        // A bare number means nothing without its sentence, so the whole phrase of the original comes back.
        val phrases = original.lines().flatMap { it.split(Regex("(?<=[.!?])\\s+")) }.map { it.trim() }
            .filter { phrase -> phrase.isNotEmpty() && lost.any { it.text in phrase } }.map { it.take(400) }.distinct()
        val kept = phrases + lost.map { it.text }.filter { fact -> phrases.none { fact in it } }
        result = appendSection(result, DocSection(Part.OTHER, kept.map { DocItem(it) }, title = t("Обязательные данные", "Required facts", "Обов’язкові дані")[language]), language)
    }
    return result
}

/** The offline audit: the same findings the editor shows, written as a report. */
fun auditReport(text: String, language: Language): String {
    val result = assessPrompt(text)
    val score = scorePrompt(text)
    return buildString {
        appendLine("# ${t("Локальный аудит", "Local audit", "Локальний аудит")[language]}: ${result.total}/100")
        appendLine(t("Эвристическая оценка по правилам, без AI. Она показывает слабые места, а не гарантирует качество ответа.",
            "A rule-based estimate made without AI. It points at weak spots and does not guarantee the quality of answers.",
            "Евристична оцінка за правилами, без AI. Вона показує слабкі місця, а не гарантує якість відповіді.")[language])
        appendLine()
        appendLine("## ${t("Оценки", "Scores", "Оцінки")[language]}")
        result.scores.forEach { (quality, value) -> appendLine("- ${quality.title[language]}: $value/100 — ${quality.note[language]}") }
        appendLine("- ${t("Объём", "Size", "Обсяг")[language]}: ${t("слов", "words", "слів")[language]} — ${score.words}, ${t("токенов", "tokens", "токенів")[language]} — ~${tokenEstimate(text)}")
        Severity.entries.forEach { severity ->
            val list = result.findings.filter { it.issue.severity == severity }
            if (list.isNotEmpty()) {
                appendLine().appendLine("## ${severity.title[language]}")
                list.forEach { finding ->
                    append("- ${finding.issue.title[language]}")
                    if (finding.details.isNotEmpty()) append(": ${finding.details.joinToString("; ")}")
                    appendLine(". ${finding.issue.advice[language]}")
                }
            }
        }
        if (result.findings.isEmpty()) appendLine().appendLine(t("Слабых мест не найдено.", "No weak spots were found.", "Слабких місць не знайдено.")[language])
        val missing = analyzeTask(text, fallback = language).missing.filter { it != Slot.OUTCOME }.take(4)
        if (missing.isNotEmpty() && result.total < 90) {
            appendLine().appendLine("## ${t("Что стоит уточнить", "What to clarify", "Що варто уточнити")[language]}")
            missing.forEach { appendLine("- ${it.question[language]}") }
        }
    }.trimEnd()
}

/** Turns the changeable facts of a prompt into variables, so it can be reused as a template. */
fun templateFrom(text: String): Pair<String, Map<String, String>> {
    val language = detectLanguage(text) ?: Language.RU
    val names = mapOf(FactKind.EMAIL to t("почта", "email", "пошта"), FactKind.LINK to t("ссылка", "link", "посилання"), FactKind.MONEY to t("сумма", "amount", "сума"),
        FactKind.DATE to t("дата", "date", "дата"), FactKind.QUOTE to t("название", "name", "назва"))
    val room = MAX_TEMPLATE_VARIABLES - runCatching { templateVariables(text).size }.getOrDefault(MAX_TEMPLATE_VARIABLES)
    val named = mutableListOf<Pair<String, Fact>>()
    for (fact in extractFacts(text).filter { it.kind in names && it.text.length <= 120 }) {
        if (named.size >= room) break
        val base = names.getValue(fact.kind)[language]
        var name = base
        var number = 2
        while (named.any { it.first == name } || "{{$name}}" in text) name = "$base${number++}"
        if (fact.bare().isNotBlank() && "{{" !in fact.text) named += name to fact
    }
    // Longer values go first, and a value is replaced only as a whole word: "$5" is not a part of "$50".
    var result = text
    val replaced = mutableSetOf<String>()
    for ((name, fact) in named.sortedByDescending { it.second.text.length }) {
        val quoted = fact.kind == FactKind.QUOTE
        val pattern = if (quoted) Regex(Regex.escape(fact.text)) else
            Regex("(?<![\\p{L}\\p{N}])(?<!\\d[.,])" + Regex.escape(fact.text) + "(?![\\p{L}\\p{N}/]|[.,?#&=-][\\p{L}\\p{N}])")
        val variable = if (quoted) "${fact.text.first()}{{$name}}${fact.text.last()}" else "{{$name}}"
        val next = result.outsideFences { part -> pattern.replace(part) { variable } }
        if (next != result) { result = next; replaced += name }
    }
    return result to named.filter { it.first in replaced }.associate { (name, fact) -> name to fact.bare() }
}
private fun Fact.bare() = if (kind == FactKind.QUOTE) text.substring(1, text.length - 1) else text

private fun String.outsideFences(change: (String) -> String): String {
    var fenced = false
    return lines().joinToString("\n") { line ->
        val fence = line.trimStart().startsWith("```")
        if (fence) fenced = !fenced
        if (fenced || fence) line else change(line)
    }
}

/** A marked place to fill: [options] are the ready answers of a [CHOOSE: …] mark. */
data class Gap(val marker: String, val question: String, val options: List<String>)

fun gapsIn(text: String): List<Gap> = openMarkers(text).map { marker ->
    val inner = marker.substringAfter(':').dropLast(1).trim()
    val options = if (marker.startsWith("[CHOOSE")) inner.split(if ('|' in inner) "|" else " / ").map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
    if (options.size > 1) Gap(marker, options.joinToString(" / "), options) else Gap(marker, inner.capitalized(), emptyList())
}

/** Puts [values] (by marker) into the text; blank ones leave the mark. Null when the document would stop being valid. */
fun fillGaps(text: String, values: Map<String, String>, format: Format = Format.MARKDOWN): String? {
    val result = values.entries.fold(text) { current, (marker, value) ->
        val clean = value.trim()
        if (clean.isEmpty()) current else current.replace(marker, when (format) {
            Format.JSON -> kotlinx.serialization.json.JsonPrimitive(clean).toString().drop(1).dropLast(1)
            Format.XML -> clean.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            Format.YAML -> clean.replace(Regex("\\s+"), " ")
            else -> clean
        })
    }
    return result.takeIf { it.length <= MAX_TEXT && runCatching { PromptFiles.validate(it, format) }.isSuccess }
}
