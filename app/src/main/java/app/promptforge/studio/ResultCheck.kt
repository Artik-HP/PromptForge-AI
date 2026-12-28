package app.promptforge.studio

import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * Checks a model's answer on the device: models lose dates, add greetings, break separators and overrun limits.
 * Harmless damage is repaired here for free; the rest becomes the task of one repair request.
 */
enum class Flaw(val weight: Int, val title: Label, internal val order: String) {
    REFUSAL(100, label("модель отказалась отвечать", "the model refused", "модель відмовилася відповідати"),
        "The result is a refusal. Write the requested prompt; if a part is unsafe, replace only that part with a safe alternative."),
    PARTS(90, label("неверное число частей", "wrong number of parts", "неправильна кількість частин"),
        "The number of parts is wrong. Return exactly the required parts, separated only by lines containing ---."),
    LIMIT(80, label("превышен лимит символов", "over the character limit", "перевищено ліміт символів"),
        "The result is too long. Shorten wording and optional advice, keep every requirement and every mustKeep detail."),
    LANGUAGE(30, label("другой язык", "wrong language", "інша мова"), "The result is in the wrong language. Translate it, keep names, code, links and quotes unchanged."),
    LOST(8, label("потеряны данные", "details were lost", "втрачено дані"), "Details from the source are lost. Put every item of the lost list back where it belongs, unchanged."),
    FENCE(5, label("не закрыт блок кода", "a code block is not closed", "не закрито блок коду"), "A code block is not closed. Close it.")
}

/** What the local check found in a finished result; kept with the record. */
@Serializable
data class ResultCheck(
    val facts: Int = 0,
    val lost: List<String> = emptyList(),
    val flaws: List<Flaw> = emptyList(),
    /** One extra request fixed at least one flaw. */
    val repaired: Boolean = false,
    /** The model that answered when the chosen free one was unavailable. */
    val model: String = ""
) {
    internal val weight: Int get() = flaws.sumOf { if (it == Flaw.LOST) it.weight * lost.size.coerceAtLeast(1) else it.weight }
}

private const val MAX_CHECKED_SOURCE = 20_000

/** Details a rewritten prompt must keep. Repository snapshots are mostly file listings, so only a part of them belongs in the prompt. */
internal fun mustKeep(input: GenerationInput): List<Fact> =
    if (input.fragment || !input.options.mode.writesPrompt || input.options.mode == Mode.REPO || input.original.length > MAX_CHECKED_SOURCE) emptyList()
    else extractFacts(splitMaterial(input.original).let { (instruction, materials) ->
        // Long material is referenced, not copied, so only the instruction around it is binding.
        if (materials.sumOf { it.length } > 1500) instruction else input.original
    }).filterNot { it.kind == FactKind.QUOTE && detectLanguage(input.original) != input.options.outputLanguage }.take(40)

private val refusal = Regex("^(?:i['’]?m sorry|sorry,|i can(?:['’]t|not)|i['’]?m unable|извините|к сожалению, я не|я не могу|вибачте|на жаль, я не|я не можу)", RegexOption.IGNORE_CASE)

internal fun checkResult(input: GenerationInput, body: String, text: String): ResultCheck {
    val options = input.options
    val facts = mustKeep(input)
    val index = FactIndex(body)
    val lost = facts.filterNot(index::keeps).map { it.text }
    val parts = splitVariants(text).size
    val written = detectLanguage(text.replace(Regex("(?ms)```.*?(?:```|\\z)"), "").replace(Regex("https?://\\S+|\\{\\{[^}]*\\}\\}|\\[(?:PLACEHOLDER|CHOOSE)[^\\]]*]"), ""))
    val flaws = buildList {
        if (text.length < 600 && refusal.containsMatchIn(text.trim())) add(Flaw.REFUSAL)
        if (options.mode == Mode.VARIANTS && parts != options.variants || options.mode == Mode.CHAIN && parts !in 2..8) add(Flaw.PARTS)
        if (options.strict && body.characters() > options.maxChars) add(Flaw.LIMIT)
        // Image models work best in English, and short answers do not show their language reliably.
        if (written != null && written != options.outputLanguage && text.count(Char::isLetter) > 200 &&
            options.kind != PromptKind.IMAGE && options.target !in setOf("Midjourney", "Stable Diffusion", "Image AI")) add(Flaw.LANGUAGE)
        if (lost.isNotEmpty()) add(Flaw.LOST)
        if (text.lines().count { it.trimStart().startsWith("```") } % 2 == 1) add(Flaw.FENCE)
    }
    return ResultCheck(facts.size, lost, flaws)
}

private val thinking = Regex("(?s)^\\s*<(think|thinking|reasoning)>.*?</\\1>\\s*", RegexOption.IGNORE_CASE)
/** An introduction names the result and ends with a colon, or is a bare acknowledgement; "Вот данные магазина: …" is content. */
private val preamble = Regex("^(?:(?:(?:конечно|разумеется|готово|звісно|звичайно|sure|certainly|of course|absolutely)[^\\n]{0,40}?)?(?:вот|ось|here is|here['’]s|here are|here you go)(?![\\p{L}\\p{N}])" +
    "(?:[^\\n:]{0,120}(?:промпт|промт|вариант|верси|результат|варіант|версі|prompt|version|result|variant)[^\\n:]{0,60})?:|" +
    "(?:конечно|разумеется|готово|звісно|звичайно|sure|certainly|of course|absolutely)(?![\\p{L}\\p{N}])[^\\n]{0,60}[:!.])[ \\t]*\\n+", RegexOption.IGNORE_CASE)
private val epilogue = Regex("\\n+\\s*(?:---\\s*\\n+)?((?:надеюсь|если (?:нужно|хотите|хочешь),? (?:я )?(?:могу|изменю|доработаю)|дайте знать,? если|сподіваюся|якщо потрібно,? (?:я )?можу|дайте знати,? якщо|" +
    "i hope|hope this|let me know if|feel free to (?:ask|reach|tell|let)|if you(?:['’]d| would) like,? i can)[^\\n]{0,240})\\s*$", RegexOption.IGNORE_CASE)
/** Words of the user are never "decoration", and neither is a line with data in it. */
private fun decoration(line: String, source: String) = line.trim().let { it !in source && it.none { char -> char.isDigit() || char in "«»\"“”`" } }
private val looseSeparator = Regex("(?m)^[ \\t]*(?:\\\\?-{3,}|\\*{3,}|_{3,}|—{2,}|={3,})[ \\t]*\\r?$")
private val partHeading = Regex("^\\s{0,3}(?:#{1,4}\\s*|\\*\\*)(?:вариант|варіант|variant|option|шаг|крок|step)\\s*\\d+", RegexOption.IGNORE_CASE)

/** Removes what surrounds a good answer: hidden reasoning, greetings, offers of help and loose separators. */
internal fun cleanAnswer(raw: String, options: GenerationOptions, preserve: Boolean, source: String = ""): String {
    var text = thinking.replace(raw, "").trim()
    if (preserve) return text
    preamble.find(text)?.let { if (decoration(it.value, source)) text = text.substring(it.range.last + 1) }
    text = unwrap(text.trim())
    epilogue.find(text)?.let { if (decoration(it.groupValues[1], source)) text = text.substring(0, it.range.first).trim() }
    val wanted = when (options.mode) {
        Mode.VARIANTS -> options.variants..options.variants
        Mode.CHAIN -> 2..8
        else -> return text
    }
    if (splitVariants(text).size in wanted) return text
    val normalized = looseSeparator.replace(text, "---")
    if (splitVariants(normalized).size in wanted) return normalized
    // Headers alone also show where parts begin.
    val lines = text.lines().filterNot { looseSeparator.matches(it) }
    val starts = lines.indices.filter { partHeading.containsMatchIn(lines[it]) }
    if (starts.size !in wanted) return text
    return starts.mapIndexed { index, start -> lines.subList(start, starts.getOrElse(index + 1) { lines.size }).joinToString("\n").trim() }.joinToString("\n\n---\n\n")
}

internal fun unwrap(raw: String): String {
    val text = raw.trim()
    if (!text.startsWith("```") || !text.endsWith("```") || text.lines().count { it.startsWith("```") } != 2) return text
    return text.substringAfter('\n', text).removeSuffix("```").trim()
}

/** One line for the result card. */
fun ResultCheck.summary(language: Language): String = listOfNotNull(
    if (facts > 0) label("данные на месте: ${facts - lost.size} из $facts", "details kept: ${facts - lost.size} of $facts", "дані на місці: ${facts - lost.size} із $facts")[language] else null,
    if (repaired) label("исправлено дополнительным запросом", "fixed with an extra request", "виправлено додатковим запитом")[language] else null,
    flaws.filter { it != Flaw.LOST }.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.title[language] },
    if (lost.isNotEmpty()) label("потеряно", "lost", "втрачено")[language] + ": " + lost.take(5).joinToString(", ") else null,
    if (model.isNotEmpty()) label("ответила запасная модель", "a spare model answered", "відповіла запасна модель")[language] + ": $model" else null
).joinToString(" · ").replaceFirstChar { it.uppercase(Locale.ROOT) }
