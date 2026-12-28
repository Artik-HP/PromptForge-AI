package app.promptforge.studio

/**
 * Reads a task written in plain words without AI: its language, the facts that must survive any rewriting,
 * the role of every phrase and the kind of work. Everything runs on the device.
 *
 * Patterns avoid \b, \w and inline flags: Android (ICU) and the JVM treat them differently next to Cyrillic.
 * Repetitions are bounded or start only at the beginning of a run: a long line of numbers must not freeze the app.
 */

enum class FactKind { LINK, EMAIL, VARIABLE, CODE, PATH, QUOTE, MONEY, DATE, NUMBER }

/** A detail of the user's text that a rewritten prompt has to keep. */
data class Fact(val kind: FactKind, val text: String)

private const val MONTHS = "янв|фев|мар|апр|мая|май|июн|июл|авг|сен|окт|ноя|дек|січ|лют|бер|кві|тра|чер|лип|сер|вер|жов|лис|гру|" +
    "jan|feb|apr|may|jun|jul|aug|sep|oct|nov|dec"
private const val CURRENCY = "руб\\p{L}*|₽|\\$|€|₴|£|грн|гривен\\p{L}*|гривн\\p{L}*|usd|eur|uah|rub|долл\\p{L}*|евро|євро|dollars?|euros?"
/** Small words after a number belong to the sentence, not to the number: "с 14 на 20 марта". */
private const val JOINING = "на|до|по|от|из|за|или|для|при|без|над|под|та|або|від|із|зі|to|and|or|of|in|on|at|by|for|from|with|the|is|are"
private val factPatterns = listOf(
    FactKind.LINK to Regex("https?://[^\\s<>\"'»”)\\]]*[^\\s<>\"'»”)\\].,;:!?]"),
    FactKind.EMAIL to Regex("(?<![A-Za-z0-9_.+-])[A-Za-z0-9_.+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+"),
    FactKind.VARIABLE to Regex("\\{\\{[^{}\\n]{1,60}\\}\\}"),
    FactKind.CODE to Regex("`[^`\\n]{1,200}`"),
    FactKind.QUOTE to Regex("«[^»\\n]{2,200}»|“[^”\\n]{2,200}”|\"[^\"\\n]{2,200}\""),
    FactKind.PATH to Regex("[A-Za-z]:\\\\[^\\s\"<>|,;]+|(?:~|\\.{1,2})?/(?:[A-Za-z0-9_.@-]+/){1,40}[A-Za-z0-9_.@-]*[A-Za-z0-9_-]|" +
        "(?<![A-Za-z0-9_.@-])(?:[A-Za-z0-9_.@-]+/){2,40}[A-Za-z0-9_.@-]*[A-Za-z0-9_-]|" +
        "(?<![A-Za-z0-9_.@/-])(?:[A-Za-z0-9_.@-]+/){0,40}[A-Za-z0-9_-]+\\.(?:kts?|java|py|js|jsx|tsx?|go|rs|cs|cpp|h|rb|php|swift|sql|html|css|json|ya?ml|xml|toml|md|txt|csv|tsv|xlsx?|docx?|pdf|png|jpe?g|svg|sh|ps1|bat|gradle|ini|env|log)(?![A-Za-z0-9_])"),
    FactKind.MONEY to Regex("[$€₽₴£]\\s?\\d(?:[\\d\\u00A0\\u202F .,]{0,18}\\d)?|(?<![\\d.,])\\d(?:[\\d\\u00A0\\u202F .,]{0,18}\\d)?\\s?(?:тыс\\.?|млн|млрд|k|m)?\\s?(?:$CURRENCY)", RegexOption.IGNORE_CASE),
    FactKind.DATE to Regex("\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[./]\\d{1,2}[./]\\d{2,4}|\\d{1,2}\\s(?:$MONTHS)\\p{L}*(?:\\s\\d{4})?|(?:$MONTHS)[a-z]*\\s\\d{1,2}(?:,?\\s\\d{4})?", RegexOption.IGNORE_CASE),
    FactKind.NUMBER to Regex("(?<![\\p{L}\\d_])(?:\\d{1,3}(?:[ \\u00A0\\u202F]\\d{3}){1,5}(?!\\d)|\\d+(?:[.,:]\\d+){0,20})(?:[-–]\\d+(?:[.,]\\d+)?)?(?:\\s?%|\\s(?!(?:$JOINING)(?!\\p{L}))\\p{L}{2,})?", RegexOption.IGNORE_CASE)
)
/** List markers and step labels are layout: a rewrite may renumber them. */
private val enumeration = Regex("^\\s*(?:[-*•]\\s*)?\\d{1,3}[.)](?=\\s)|(?<!\\p{L})(?:шаг|этап|вариант|пример|крок|етап|варіант|приклад|step|phase|variant|option|example)\\s+\\d{1,3}",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
const val MAX_FACTS = 80

fun extractFacts(text: String): List<Fact> {
    val rest = StringBuilder(enumeration.replace(text) { " ".repeat(it.value.length) })
    val found = mutableListOf<Pair<Int, Fact>>()
    for ((kind, pattern) in factPatterns) {
        pattern.findAll(rest.toString()).toList().forEach { match ->
            found += match.range.first to Fact(kind, match.value.trim())
            for (index in match.range) if (rest[index] != '\n') rest.setCharAt(index, ' ')
        }
    }
    return found.sortedBy { it.first }.map { it.second }
        // Marker syntax is a gap, not a fact, and an example of it must not count as lost data.
        .filterNot { it.kind == FactKind.QUOTE && it.text.trim('"', '«', '»', '“', '”').isBlank() }
        .distinctBy { it.kind to it.text.lowercase() }.take(MAX_FACTS)
}

private val thousands = Regex("(?<![\\d.,])\\d{1,3}(?:[ \\u00A0\\u202F,]\\d{3}){1,5}(?!\\d)")
private val numberToken = Regex("\\d+(?:[.,]\\d+){0,20}")
private val numberWords = mapOf(
    "1" to "один|одн|one|single|перв|перш", "2" to "два|две|дві|двух|двум|двох|two|both", "3" to "три|трех|трёх|трем|трьох|three",
    "4" to "четыр|чотир|four", "5" to "пять|пяти|п['’]ят|five", "6" to "шест|шіст|six", "7" to "семь|семи|сім|seven",
    "8" to "восем|восьм|вісім|eight", "9" to "девят|дев['’]ят|nine", "10" to "десят|ten(?!\\p{L})", "12" to "двенадцат|дванадцят|twelve"
).mapValues { Regex("(?<!\\p{L})(?:${it.value})", RegexOption.IGNORE_CASE) }

/** "10 000" is one number, "15 256" in "iPhone 15 256 GB" is two: [numbers] joins the groups, [digits] keeps them as written. */
private fun numbers(text: String): Set<String> =
    numberToken.findAll(thousands.replace(text) { match -> match.value.filter(Char::isDigit) })
        .map { it.value.replace(',', '.').trimStart('0').ifEmpty { "0" } }.toSet()
private fun digits(text: String): Set<String> = Regex("\\d+").findAll(text).map { it.value }.toSet()

private fun flat(text: String) = text.lowercase().replace('“', '"').replace('”', '"').replace('«', '"').replace('»', '"')
    .replace('’', '\'').replace('ё', 'е').replace(Regex("\\s+"), " ")

/** Searches for facts in one text; the text is normalized once for all of them. */
class FactIndex(private val text: String) {
    private val flat = flat(text)
    private val numbers = numbers(text)
    private val digits = digits(text)

    fun keeps(fact: Fact): Boolean = when (fact.kind) {
        FactKind.LINK, FactKind.EMAIL, FactKind.PATH -> flat(fact.text) in flat
        FactKind.VARIABLE -> flat(fact.text).filterNot { it == ' ' } in flat.replace(" ", "")
        FactKind.CODE -> flat(fact.text.trim('`')) in flat
        FactKind.QUOTE -> flat(fact.text).trim('"').trimEnd('.', ',', '!', '?').trim() in flat
        FactKind.MONEY, FactKind.DATE, FactKind.NUMBER -> numbers(fact.text).all { number ->
            number in numbers || numberWords[number]?.containsMatchIn(text) == true
        } || (' ' in fact.text.trim() && digits(fact.text).let { it.size > 1 && digits.containsAll(it) })
    }
}

/** Facts of [source] that [result] no longer contains. */
fun lostFacts(source: String, result: String): List<Fact> {
    val facts = extractFacts(source)
    if (facts.isEmpty()) return emptyList()
    val index = FactIndex(result)
    return facts.filterNot(index::keeps)
}

private val ukrainianLetters = Regex("[іїєґІЇЄҐ]")
private val russianLetters = Regex("[ыэъёЫЭЪЁ]")
private val russianWords = Regex("${WORD_START}(?:что|как|это|или|нужно|чтобы|мне|и|с|из|если|только)$WORD_END", RegexOption.IGNORE_CASE)
private val ukrainianWords = Regex("${WORD_START}(?:що|як|це|або|потрібно|мені|щоб|й|з|із|не більше|без жаргону)$WORD_END", RegexOption.IGNORE_CASE)

/** The language the text is written in, or null when there are no letters to judge by. */
fun detectLanguage(text: String): Language? {
    val sample = text.take(6000)
    val cyrillic = sample.count { it in 'Ѐ'..'ӿ' }
    val latin = sample.count { it in 'a'..'z' || it in 'A'..'Z' }
    if (cyrillic + latin < 3) return null
    // Code, links and product names are Latin inside Russian text, so a third of Cyrillic decides.
    if (cyrillic * 3 < latin) return Language.EN
    val uk = ukrainianLetters.findAll(sample).count() * 2 + ukrainianWords.findAll(sample).count()
    val ru = russianLetters.findAll(sample).count() * 2 + russianWords.findAll(sample).count()
    return if (uk > ru) Language.UK else Language.RU
}

/** The language of the request itself: code, logs or a foreign text attached to it do not decide. */
fun taskLanguage(text: String): Language? = detectLanguage(splitMaterial(text).first) ?: detectLanguage(text)

// Phrases

/** What a phrase of the task is for. The order is the order of classification. */
enum class ClauseRole { GOAL, CHECK, EXAMPLE, LIMIT, FORMAT, LENGTH, TONE, AUDIENCE, INPUT, CONTEXT, REQUIREMENT }
data class Clause(val role: ClauseRole, val text: String)

private fun starts(words: String) = Regex("^(?:$words)", RegexOption.IGNORE_CASE)
private fun has(words: String) = Regex("(?<![\\p{L}\\p{N}_])(?:$words)", RegexOption.IGNORE_CASE)

private const val UNITS = "слов|симв|знак|предлож|абзац|строк|страниц|пункт|тезис|минут|слайд|слів|речен|рядк|сторін|хвилин|words?|char|sentences?|paragraphs?|lines?|pages?|bullets?|points?|minutes?|slides?"
private val lengthPattern = has("(?:до|не (?:более|больше|длиннее|менее|меньше)|не (?:більше|менше|довше)|максимум|минимум|мінімум|около|примерно|приблизно|up to|at most|at least|under|about|around|max(?:imum)?|min(?:imum)?|within)?\\s*\\d[\\d\\s–-]{0,15}(?:$UNITS)|кратко|коротко|лаконично|стисло|briefly|concise|short answer|подробно|докладно|in detail")
private val formatPattern = has("формат|в виде|у вигляді|таблиц|json|csv|yaml|xml|html|markdown|чек-?лист|списком|маркированн|маркован|нумерованн|нумерован|as a (?:table|list|checklist)|table|bullet(?:ed)? list|checklist|in the form of|output:|верни |поверни |return only|return a")
private val tonePattern = has("тон(?:ом|е|у)?(?!\\p{L})|в (?:дружелюб|делов|официальн|неформальн|разговорн|живом|строгом|научн)|у (?:дружн|ділов|офіційн|неформальн|розмовн)|стил(?:ь|е|ем|і)(?!\\p{L})|дружелюбно|вежливо|официально|неформально|ввічливо|дружньо|офіційно|tone|friendly|formal(?:ly)?|informal(?:ly)?|casual(?:ly)?|polite(?:ly)?|playful")
private const val PEOPLE = "дет|школьник|студент|новичк|начинающ|руковод|клиент|покупател|менеджер|разработчик|программист|специалист|взросл|пенсионер|родител|подростк|пользовател|читател|инвестор|сотрудник|коллег|врач|пациент|учител|" +
    "діт|учн|початківц|керівник|клієнт|покупц|розробник|програміст|фахівц|доросл|батьк|підлітк|користувач|читач|співробітник|колег|лікар|вчител|" +
    "kids|children|students?|beginners?|managers?|customers?|clients?|developers?|specialists?|experts?|adults|parents|teens|users|readers|investors?|employees|colleagues?|doctors|patients|teachers|non-technical|executives?"
private val audiencePattern = has("аудитори|целевая аудитория|цільова аудиторія|audience|readers:|для (?:\\p{L}+ )?(?:$PEOPLE)|for (?:[a-z-]+ )?(?:$PEOPLE)")
private val limitPattern = has("без (?!этого|того|цього)|не (?:используй|использ|добавляй|пиши|упоминай|трогай|меняй|изменяй|выдумывай|придумывай|удаляй|нужно|надо|должн|предлагай|повторяй|копируй|задавай|включай|" +
    "використовуй|додавай|згадуй|чіпай|змінюй|вигадуй|видаляй|треба|потрібно|має|пропонуй|повторюй|став)|нельзя|запрещ|избегай|исключи|кроме|никогда|уникай|заборон|не можна|крім|ніколи|виключи|" +
    "don['’]?t|do not|never|avoid|without|exclude|except|no (?:jargon|emoji|emojis|slang|links|code|ads)|must not|should not")
private val checkPattern = has("проверь|проверка|убедись|критери|готово,? (?:когда|если)|перевір|переконайся|критері|готово,? коли|make sure|ensure|verify|double-check|acceptance|success criteria|done when")
private val examplePattern = has("например:|пример(?:ы)?:|вот пример|образец|наприклад:|приклад(?:и)?:|зразок|example(?:s)?:|for example:|for instance:|sample:")
private val inputPattern = has("на входе|входные данные|исходные данные|дано|данные (?:в|из|лежат|хранятся)|файл с|вхідні дані|на вході|дані (?:в|у|з)|файл із|input(?:s)?(?::| is| are)|given|the data (?:is|comes)|attached")
private val contextPattern = has("у меня|у нас|мы |я |наш[аиеу]?(?!\\p{L})|мой|моя|моё|мои|сейчас|компания|контекст|проект |ситуация|раньше|ранее|" +
    "у мене|ми |наш[аіеу]?(?!\\p{L})|мій|моя|моє|мої|зараз|компанія|проєкт |ситуація|раніше|i am|i['’]m|i have|we |our |my |currently|context|background|the company|the project")
private val requirementPattern = has("должн|нужно|надо|обязательно|добавь|укажи|включи|используй|сохрани|учти|важно|упомяни|сделай|опиши|предложи|повинн|має |мають|потрібно|треба|обов['’]?язково|додай|вкажи|використовуй|збережи|врахуй|важливо|згадай|зроби|" +
    "must|should|need(?:s)? to|include|add|use|keep|mention|important|required|make|describe")

fun classify(phrase: String): ClauseRole = when {
    examplePattern.containsMatchIn(phrase) -> ClauseRole.EXAMPLE
    checkPattern.containsMatchIn(phrase) -> ClauseRole.CHECK
    phrase.length < 90 && lengthPattern.containsMatchIn(phrase) -> ClauseRole.LENGTH
    limitPattern.containsMatchIn(phrase) -> ClauseRole.LIMIT
    formatPattern.containsMatchIn(phrase) && phrase.length < 200 -> ClauseRole.FORMAT
    tonePattern.containsMatchIn(phrase) && phrase.length < 120 -> ClauseRole.TONE
    requirementPattern.containsMatchIn(phrase) -> ClauseRole.REQUIREMENT
    inputPattern.containsMatchIn(phrase) -> ClauseRole.INPUT
    audiencePattern.containsMatchIn(phrase) && phrase.length < 120 -> ClauseRole.AUDIENCE
    contextPattern.containsMatchIn(phrase) -> ClauseRole.CONTEXT
    else -> ClauseRole.REQUIREMENT
}

private val labels = listOf(
    ClauseRole.GOAL to "задача|цель|завдання|мета|task|goal|objective",
    ClauseRole.CONTEXT to "контекст|ситуация|ситуація|фон|context|background",
    ClauseRole.INPUT to "данные|входные данные|исходные данные|дані|вхідні дані|input|inputs|data",
    ClauseRole.REQUIREMENT to "требования|требование|условия|вимоги|умови|requirements?|conditions?",
    ClauseRole.LIMIT to "ограничения|запреты|нельзя|обмеження|заборони|constraints?|limits?|avoid",
    ClauseRole.FORMAT to "формат|формат ответа|формат результата|вывод|формат відповіді|формат результату|output|output format|format",
    ClauseRole.LENGTH to "длина|объ[её]м|размер|довжина|обсяг|розмір|length|size",
    ClauseRole.TONE to "тон|стиль|tone|style|voice",
    ClauseRole.AUDIENCE to "аудитория|для кого|читатели|аудиторія|читачі|audience|readers?|users?",
    ClauseRole.CHECK to "критерии|проверка|готово|критерії|перевірка|criteria|checks?|done when",
    ClauseRole.EXAMPLE to "пример|примеры|приклад|приклади|examples?"
).map { (role, words) -> role to Regex("^(?:$words)\\s*[:—-]\\s+(?=\\S)", RegexOption.IGNORE_CASE) }

private val greeting = Regex("^(?:привет(?:ствую)?|здравствуй(?:те)?|добр(?:ый|ое|ого) (?:день|вечер|утро|дня)|спасибо(?: заранее| большое)?|заранее (?:большое )?спасибо|привіт|вітаю|доброго (?:дня|вечора)|дякую(?: наперед)?|" +
    "hello(?: there)?|hi(?: there)?|hey|good (?:morning|afternoon|evening)|thanks(?: in advance)?|thank you(?: in advance)?)(?![\\p{L}\\p{N}_])\\s*([!,.]*)\\s*", RegexOption.IGNORE_CASE)
/** A greeting is dropped only when something separate follows: "Hello World program" and "Спасибо за покупку" are content. */
private fun dropGreeting(sentence: String): String {
    val match = greeting.find(sentence) ?: return sentence
    val rest = sentence.substring(match.range.last + 1)
    return if (rest.isBlank() || match.groupValues[1].isNotEmpty() || startsWithVerb(rest) || leadIn.containsMatchIn(rest)) rest else sentence
}
private val leadIn = Regex("^(?:(?:мне|нам) (?:нужно|надо|необходимо)|(?:я )?(?:хочу|хотел(?:а)? бы)(?=\\s+\\p{L}+(?:ть|ти|чь)(?!\\p{L}))|помоги(?:те)?(?: мне| нам)?|можешь(?: ли)?(?: ты)?|" +
    "(?:мені|нам) (?:потрібно|треба)|(?:я )?(?:хочу|хотів би|хотіла б)(?=\\s+\\p{L}+ти(?!\\p{L}))|допоможи(?: мені)?|чи можеш(?: ти)?|" +
    "(?:can|could|would) you|i (?:need|want|would like) (?:you )?to|help me(?: to)?|i['’]d like (?:you )?to)\\s*,?\\s+", RegexOption.IGNORE_CASE)

/** Polite and empty phrases that do not change what a model does. Longer variants come first. */
private const val FILLER = "не мог(?:ла)? бы ты|не могли бы вы|будь(?:те)? добр(?:ы|а)?|если (?:тебе|вам) не (?:сложно|трудно)|пожалуйста|плиз|очень прошу|" +
    "чи не міг би ти|чи не могли б ви|будь ласка|якщо (?:тобі|вам) не важко|дуже прошу|" +
    "would you mind|if you don['’]?t mind|could you|please|kindly"
/** Filler only when set apart: "Укажи, если можно вернуть товар" and "check if possible duplicates exist" are requirements. */
private const val FILLER_APART = "если можно|якщо можна|if possible"
private const val APART = "(?=\\s*[,.!?;]|\\s*$)"
private val filler = Regex("(?<![\\p{L}\\p{N}_])(?:$FILLER|(?:$FILLER_APART)$APART)(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)
private val fillerInside = Regex("\\s*,\\s*(?:$FILLER|$FILLER_APART)\\s*,\\s*(?=[\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
private val subordinate = Regex("(?:почему|что|чтобы|как|какой|какая|какие|где|когда|который|которая|которые|если|чому|що|щоб|як|який|яка|які|де|коли|котрий|якщо)(?!\\p{L})", RegexOption.IGNORE_CASE)
private val fillerLast = Regex("\\s*,\\s*(?:$FILLER|$FILLER_APART)$APART", RegexOption.IGNORE_CASE)
private val fillerFirst = Regex("(?<![\\p{L}\\p{N}_])(?:(?:$FILLER|(?:$FILLER_APART)$APART)(?![\\p{L}\\p{N}_])\\s*,?\\s*)+(\\S*)", RegexOption.IGNORE_CASE)

/** Names of variables, files, commands and products: their first letter is part of the name. */
private val identifier = Regex("^[\"'(«“]*(?:\\S*(?:[_\\\\/@$(]|[.:]\\S)|\\p{Ll}+\\p{Lu}|\\p{L}+\\d|(?:npm|npx|yarn|pnpm|git|pip|docker|kubectl|curl|adb|ssh|sudo|cd|ls)(?:\\s|$))")

fun String.capitalized(): String {
    val index = indexOfFirst { it.isLetter() }
    if (index < 0 || (index > 0 && take(index).any { !it.isWhitespace() && it !in "«\"“(*_-•" }) || identifier.containsMatchIn(substring(index))) return this
    return substring(0, index) + this[index].uppercaseChar() + substring(index + 1)
}

/** Applies [change] outside fenced code, inline code and quotes, where the user's text must stay literal. */
internal fun String.outsideCode(change: (String) -> String): String {
    val literal = Regex("(?ms)^[ \\t]*(```|~~~).*?(?:^[ \\t]*\\1[^\\n]*$|\\z)|`[^`\\n]+`|«[^»\\n]*»|“[^”\\n]*”|\"[^\"\\n]*\"")
    return buildString {
        var cursor = 0
        for (match in literal.findAll(this@outsideCode)) {
            append(change(this@outsideCode.substring(cursor, match.range.first)))
            append(match.value)
            cursor = match.range.last + 1
        }
        append(change(this@outsideCode.substring(cursor)))
    }
}

/** Drops polite filler and keeps the sentence readable: commas around it go too, a sentence it opened gets a new capital. */
fun stripFiller(text: String): String = text.outsideCode { part ->
    part.split('\n').joinToString("\n") { line ->
        if (!filler.containsMatchIn(line)) line else {
            val margin = line.takeWhile { it.isWhitespace() }
            // Commas on both sides belong to the filler; a single one is dropped with it as well.
            val inner = fillerLast.replace(fillerInside.replace(line.trimStart()) { match ->
                // "объясни, пожалуйста, почему" needs one of the two commas back.
                if (subordinate.find(line.trimStart(), match.range.last + 1)?.range?.first == match.range.last + 1) ", " else " "
            }, "")
            val clean = fillerFirst.replace(inner) { match ->
                if (match.value.first().isUpperCase()) match.groupValues[1].capitalized() else match.groupValues[1]
            }
            // The space before a mark goes only where the mark ends a word: ".env" and ".NET" keep theirs.
            margin + clean.replace(Regex(" {2,}"), " ").replace(Regex("\\s+([,.!?;:])(?=\\s|$)"), "$1")
        }
    }
}

private val abbreviation = Regex("(?:^|[\\s(])(?:т\\.\\s?е|т\\.\\s?д|т\\.\\s?п|т\\.\\s?к|др|пр|г|гг|руб|тыс|стр|рис|им|ул|напр|див|см|обл|кв|тел|млн|млрд|мин|сек|англ|рос|укр|вул|грн|e\\.g|i\\.e|etc|vs|mr|mrs|dr|no|fig)\\.$", RegexOption.IGNORE_CASE)
private val sentenceEnd = Regex("(?<=[.!?…])\\s+(?=[\\p{L}\\p{N}\"«“(\\[])|;\\s+")

private fun sentences(line: String): List<String> {
    val result = mutableListOf<String>()
    for (piece in line.split(sentenceEnd)) {
        val last = result.lastOrNull()
        if (last != null && abbreviation.containsMatchIn(last)) result[result.lastIndex] = "$last $piece" else result += piece
    }
    return result.map { it.trim() }.filter { it.isNotEmpty() }
}

/** Splits on commas that are not inside brackets, quotes or a number. */
private fun commaParts(sentence: String): List<String> {
    val parts = mutableListOf<String>()
    val part = StringBuilder()
    var depth = 0
    var quoted = false
    sentence.forEachIndexed { index, char ->
        when (char) {
            '(', '[', '{', '«', '“' -> depth++
            ')', ']', '}', '»', '”' -> depth = maxOf(0, depth - 1)
            '"', '`' -> quoted = !quoted
        }
        if (char == ',' && depth == 0 && !quoted && sentence.getOrNull(index + 1)?.isWhitespace() == true) {
            parts += part.toString().trim(); part.clear()
        } else part.append(char)
    }
    parts += part.toString().trim()
    return parts.filter { it.isNotEmpty() }
}

/** A comma part that stands on its own: "до 120 слов", "без жаргона", "в дружелюбном тоне". */
private val attribute = starts("без |\\p{L}[^,]{1,40} не (?:трога|меня|измен|удаля|чіпа|зміню|видаля)|до \\d|не (?:более|больше|длиннее|менее|меньше|більше|менше|довше|использ|добавл|упомина|пиш|використ|додав|згаду)|в (?:формате|виде|\\p{L}+ (?:тоне|стиле))|у (?:форматі|вигляді|\\p{L}+ (?:тоні|стилі))|" +
    "на (?:русск|англ|украин|рос|укр)|объ[её]м|обсяг|тон |стиль|формат|\\d[\\d–-]*\\s(?:$UNITS)|кратко|коротко|подробно|стисло|докладно|максимум|минимум|мінімум|для (?:\\p{L}+ )?(?:$PEOPLE)|аудитори|" +
    "without |no |up to \\d|under \\d|at most|at least|in (?:a |an )?\\p{L}+ (?:tone|style)|in (?:json|markdown|english|russian|ukrainian)|as a |in detail|briefly|for (?:[a-z-]+ )?(?:$PEOPLE)|friendly|formal|max")

private val materialLead = has("ниже|следующ|вот (?:текст|код|данные|письмо|статья|лог)|нижче|ось (?:текст|код|дані|лист)|below|following|here is|here['’]s|текст:|код:|данные:|дані:|text:|code:|data:|лог:|log:|ошибка:|помилка:|error:")
private val fencedBlock = Regex("(?ms)^[ \\t]*(```|~~~).*?(?:^[ \\t]*\\1[^\\n]*$|\\z)")

data class TaskAnalysis(
    val source: String,
    val language: Language,
    val intent: Intent,
    val goal: String,
    val clauses: List<Clause>,
    /** Text, code or data the task works on; it is kept literally. */
    val materials: List<String>,
    val facts: List<Fact>,
    /** Things this kind of task usually needs and the text does not say, most important first. */
    val missing: List<Slot>
) {
    fun of(vararg roles: ClauseRole) = clauses.filter { it.role in roles }.map { it.text }
    val simple: Boolean get() = clauses.isEmpty() && materials.isEmpty() && goal.length < 140
}

private val codeCall = Regex("(?<![A-Za-z0-9_.])[A-Za-z_][A-Za-z0-9_.]*\\([^()]*(?:\\)|$)|(?:^|\\s)(?:[-+*/|&!<>=]=|=|=>|->|&&|\\|\\||:=)(?:\\s|$)")
private val codeEdge = Regex("[{}]\\s*$|^\\s*[})\\]]+[;,]?\\s*$|^\\s*\"[^\"]+\"\\s*:|^\\s*(?:#include|import|package|using|from|return|break|continue|throw|@[A-Za-z]+)(?![A-Za-z]).*[;>)]\\s*$|" +
    "^\\s*(?:def|class|fun|func|function|fn|if|elif|else|for|while|try|except|with)(?![A-Za-z])[^.!?]*[:{]\\s*$|\\)\\s*;\\s*$")
private val codeComment = Regex("^\\s*(?://|/\\*|\\*/|#(?!#)\\s|--\\s)")
private fun looksLikeCode(line: String): Boolean {
    // A very long line is data, not a statement; it is also the only slow case.
    if (line.length > 2_000 || "{{" in line || Regex("^\\s*(?:[-*•]|\\d+[.)])\\s").containsMatchIn(line)) return false
    val bare = line.replace(Regex("\"[^\"]*\"|'[^']*'|(?://|#).*$"), "\"\"")
    return bare.none { it in 'Ѐ'..'ӿ' } && (codeEdge.containsMatchIn(line) || codeCall.containsMatchIn(line))
}

/**
 * Finds code pasted without a fence. Its lines must stay literal and in order, so a run of them is one block:
 * two code lines in a row, or a single one right after a line that ends with a colon.
 */
internal fun codeRuns(text: String): List<IntRange> {
    val lines = text.lines()
    val runs = mutableListOf<IntRange>()
    var fenced = false
    var index = 0
    while (index < lines.size) {
        val trimmed = lines[index].trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) fenced = !fenced
        if (fenced || !looksLikeCode(lines[index])) { index++; continue }
        var last = index
        var strong = 1
        var next = index + 1
        while (next < lines.size) {
            val line = lines[next]
            when {
                line.trimStart().startsWith("```") -> break
                looksLikeCode(line) -> { strong++; last = next }
                line.isBlank() -> Unit
                line.startsWith("  ") || line.startsWith("\t") || codeComment.containsMatchIn(line) -> last = next
                else -> break
            }
            next++
        }
        if (strong > 1 || lines.take(index).lastOrNull { it.isNotBlank() }?.trimEnd()?.endsWith(":") == true) runs += index..last
        index = last + 1
    }
    return runs
}

/** Separates the material (code, a fenced block, a quote or everything after "the text below:") from the instruction. */
internal fun splitMaterial(source: String): Pair<String, List<String>> {
    val materials = mutableListOf<String>()
    val lines = source.lines()
    val code = codeRuns(source)
    val text = if (code.isEmpty()) source else {
        code.forEach { run -> materials += lines.slice(run).joinToString("\n").trimEnd() }
        lines.filterIndexed { index, _ -> code.none { index in it } }.joinToString("\n")
    }
    var instruction = fencedBlock.replace(text) { materials += it.value.trim(); "\n" }
    val (head, tail) = splitTail(instruction)
    if (tail.isNotEmpty()) { materials += tail.trim(); instruction = head }
    return instruction.trim() to materials
}

/** Cuts the text after a line like "the text below:"; the second part is the user's material and stays literal. */
internal fun splitTail(text: String): Pair<String, String> {
    val lines = text.lines()
    val lead = lines.indexOfFirst { line ->
        val trimmed = line.trim()
        trimmed.endsWith(":") && trimmed.length < 200 && materialLead.containsMatchIn(trimmed)
    }
    val tail = lines.drop(lead + 1).joinToString("\n")
    // A short tail or a list after the colon is a set of requirements more often than a text to work on.
    if (lead < 0 || tail.trim().length < 80 || tail.lines().any { Regex("^\\s*(?:[-*•]|\\d+[.)])\\s").containsMatchIn(it) }) return text to ""
    return lines.take(lead + 1).joinToString("\n") to tail
}

private fun tidyPhrase(text: String, bullet: Boolean = false) = text.trim().trimEnd(';', ',').replace(Regex("^(?:и|а также|та|а також|and|also)\\s+(?=(?:без|не|до|в|у|without|no|in)\\s)", RegexOption.IGNORE_CASE), "").trim()
    // A Latin list item is often a field, a command or a value, and its case may matter.
    .let { if (bullet && it.firstOrNull { char -> char.isLetter() }?.let { char -> char in 'a'..'z' } == true) it else it.capitalized() }

/** [forced] replaces the detected kind of work when the user picked one. */
fun analyzeTask(text: String, target: String = "", fallback: Language = Language.RU, forced: Intent? = null): TaskAnalysis {
    val (raw, materials) = splitMaterial(text.trim())
    val language = detectLanguage(raw) ?: detectLanguage(text) ?: fallback
    val instruction = stripFiller(raw)
    var goal = ""
    val clauses = mutableListOf<Clause>()
    for (source in instruction.lines()) {
        val bullet = Regex("^\\s*(?:[-*•–]|\\d{1,3}[.)])\\s+").find(source)
        var line = source.substring(bullet?.value?.length ?: 0).trim().replace(Regex("^#{1,6}\\s+"), "")
        if (line.isEmpty()) continue
        val named = labels.firstOrNull { it.second.containsMatchIn(line) }
        if (named != null) line = named.second.replaceFirst(line, "")
        for (sentence in if (bullet != null) listOf(line) else sentences(line)) {
            var phrase = dropGreeting(sentence).trim()
            if (phrase.isEmpty()) continue
            when {
                named != null && named.first != ClauseRole.GOAL -> clauses += Clause(named.first, tidyPhrase(phrase, bullet != null))
                goal.isEmpty() && (named != null || (bullet == null && isTask(phrase))) -> {
                    phrase = leadIn.replaceFirst(phrase, "")
                    val (attributes, core) = commaParts(phrase).withIndex().partition { (index, part) -> index > 0 && attribute.containsMatchIn(part) }
                    goal = tidyPhrase(core.joinToString(", ") { it.value }).trimEnd('.', ':', ' ')
                    attributes.forEach { (_, part) -> clauses += Clause(classify(part), tidyPhrase(part).trimEnd('.')) }
                }
                else -> clauses += Clause(classify(phrase), tidyPhrase(phrase, bullet != null))
            }
        }
    }
    if (goal.isEmpty()) {
        // No phrase looks like the task itself, so the first one is the best statement of it.
        val first = clauses.firstOrNull { it.role == ClauseRole.REQUIREMENT } ?: clauses.firstOrNull()
        goal = first?.text?.trimEnd('.', ':').orEmpty()
        clauses.remove(first)
    }
    val intent = forced ?: detectIntent(goal, instruction, target)
    val facts = extractFacts(text)
    val scope = instruction + "\n" + materials.joinToString("\n") { it.take(400) }
    val missing = intent.recipe.slots.filter { slot ->
        when (slot) {
            Slot.MATERIAL -> materials.isEmpty() && facts.none { it.kind == FactKind.LINK || it.kind == FactKind.PATH } &&
                facts.none { it.kind == FactKind.QUOTE && it.text.length > 25 }
            Slot.DETAILS -> goal.length + clauses.sumOf { it.text.length } < 90 && materials.isEmpty() &&
                facts.none { it.kind in setOf(FactKind.DATE, FactKind.MONEY, FactKind.LINK, FactKind.QUOTE) }
            else -> !slot.known.containsMatchIn(scope)
        }
    }
    return TaskAnalysis(text, language, intent, goal, clauses.filter { it.text.isNotBlank() }.distinctBy { it.text.lowercase() }, materials, facts, missing)
}

/** The first phrase that asks for something; background sentences before it stay context. */
private fun isTask(phrase: String): Boolean =
    startsWithVerb(leadIn.replaceFirst(phrase, "")) || leadIn.containsMatchIn(phrase) ||
        classify(phrase) !in setOf(ClauseRole.CONTEXT, ClauseRole.INPUT, ClauseRole.EXAMPLE)

private val verb = starts("(?:напиш|состав|сдела|созда|нарису|проанализир|сравни|переведи|объясни|придумай|подготов|разработ|реализ|исправ|найди|проверь|улучш|сократ|перепиш|отредактир|опиш|предлож|собери|посчита|выдел|извлек|классифицир|расскаж|сформулир|спроектир|оптимизир|автоматизир|помоги|дай |оцени|выбери|подбери|изучи|исследу|преобразу|добав|ускор|помен|смени|удали|обнови|определи|укажи|прочитай|запусти|сгенерир|визуализир|прокомментир|дополни|разбер|замени|реши|докажи|выпиши|сверста|продума|посовет|порекоменд|научи|сыграй|представь|сохрани|верни|покажи|рассчита|поменя|организу|спланир|настро|построй|обобщи|резюмир|перескаж|веди|отвечай|" +
    "склад|зроби|створ|намалю|проаналіз|порівняй|переклад|поясни|вигадай|підготу|розроб|реаліз|випра|знайди|перевір|поліпш|покращ|скороти|перепиш|відредаг|опиши|запропону|збери|порахуй|виділи|витягни|класифік|розкаж|сформулю|спроєкту|оптиміз|автоматиз|оціни|обери|вибери|підбери|вивчи|дослід|перетвор|дод(?:ай|ати)|прискор|зміни|видали|онови|познач|прочитай|запусти|згенеру|заміни|розв|доведи|випиши|порадь|навчи|зіграй|уяви|збережи|поверни|покажи|розрахуй|організ|сплану|налашту|побуду|узагальн|" +
    "write|create|make|build|draw|analy[sz]e|compare|translate|explain|come up|prepare|develop|implement|fix|find|check|improve|shorten|rewrite|edit|describe|suggest|collect|calculate|extract|classify|tell|design|optimi[sz]e|automate|help|give|evaluate|choose|pick|research|convert|add|organi[sz]e|plan|set up|summari[sz]e|review|generate|draft|list|act as|answer|refactor|teach|brainstorm|proofread|speed up|change|remove|update|show|solve|read|run|replace|recommend|return|play|save|pick|prove)|\\p{L}+(?:ть|ться|чь)(?!\\p{L})")

fun startsWithVerb(phrase: String): Boolean = verb.containsMatchIn(phrase.trimStart('«', '"', '*', ' '))
