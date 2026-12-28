package app.promptforge.studio

/**
 * A prompt as sections instead of a string. The offline engine composes, shortens and restyles this model,
 * so one task can become a Markdown prompt, tagged text for Claude or a one-paragraph brief without re-parsing.
 */
private fun t(ru: String, en: String, uk: String) = label(ru, en, uk)

enum class Part(val title: Label, val tag: String, internal val names: Regex) {
    TASK(t("Задача", "Task", "Завдання"), "task", part("задача|цель|миссия|что (?:нужно )?сделать|завдання|мета|місія|що (?:потрібно )?зробити|task|goal|objective|mission|purpose|instructions?")),
    ROLE(t("Роль", "Role", "Роль"), "role", part("роль|кто ты|хто ти|role|persona|identity")),
    CONTEXT(t("Контекст", "Context", "Контекст"), "context", part("контекст|ситуация|предыстория|о проекте|ситуація|передісторія|про проєкт|context|background|situation|about")),
    INPUT(t("Исходные данные", "Input", "Вихідні дані"), "input", part("(?:исходные |входные )?данные|вход|материалы?|(?:вихідні |вхідні )?дані|вхід|матеріали?|inputs?|input data|data|source|materials?")),
    REQUIREMENTS(t("Требования", "Requirements", "Вимоги"), "requirements", part("требовани[яе]|правила|условия|что учесть|вимог[аи]|умови|що врахувати|requirements?|rules|guidelines|conditions")),
    LIMITS(t("Ограничения", "Constraints", "Обмеження"), "constraints", part("ограничени[яе]|запреты|чего не делать|нельзя|границы|обмеження|заборони|чого не робити|межі|constraints?|restrictions?|limits?|boundaries|do not|don['’]?ts?|avoid")),
    STEPS(t("Порядок работы", "Steps", "Порядок роботи"), "steps", part("порядок (?:работы|действий)|шаги|этапы|алгоритм|план работы|порядок (?:роботи|дій)|кроки|етапи|steps|workflow|process|procedure|phases")),
    FORMAT(t("Формат ответа", "Output format", "Формат відповіді"), "output_format", part("формат(?: ответа| результата| вывода| відповіді| результату)?|результат|вывод|что выдать|вивід|що видати|output(?: format)?|format|response(?: format)?|deliverables?")),
    EXAMPLE(t("Пример", "Example", "Приклад"), "example", part("пример[ыа]?|образец|приклад[иі]?|зразок|examples?|samples?")),
    CHECKS(t("Критерии готовности", "Success criteria", "Критерії готовності"), "success_criteria", part("критери[ий](?: \\p{L}+)?|проверк[аи](?: \\p{L}+)*|самопроверка|готово,? когда|критері[їй](?: \\p{L}+)?|перевірк[аи](?: \\p{L}+)*|самоперевірка|success criteria|acceptance(?: criteria)?|checks?|checklist|verification|quality|definition of done|done when")),
    GAPS(t("Если данных не хватает", "If information is missing", "Якщо даних бракує"), "missing_data", part("если (?:данных |чего-то )?не хватает|если неясно|якщо (?:даних |чогось )?бракує|якщо неясно|if (?:information|data|something) is (?:missing|unclear)|fallback|unclear requests")),
    ASSUMPTIONS(t("Допущения (замените, если не подходит)", "Assumptions (change if they do not fit)", "Припущення (замініть, якщо не підходить)"), "assumptions", part("допущени[яе].*|припущення.*|assumptions.*")),
    OTHER(t("Дополнительно", "More", "Додатково"), "notes", Regex("(?!)"));

    companion object {
        fun of(heading: String): Part? {
            val name = heading.trim().trimEnd(':').trim().lowercase().replace('_', ' ')
            return entries.firstOrNull { it.names.matches(name) }
        }
    }
}
private fun part(names: String) = Regex("(?:$names)", RegexOption.IGNORE_CASE)

enum class Layout { PROSE, LIST, STEPS, RAW }
enum class DocStyle { MARKDOWN, TAGS, PLAIN }

/** [own] text came from the user and is never dropped or shortened; the rest is the engine's advice. */
data class DocItem(val text: String, val own: Boolean = true)
data class DocSection(val part: Part, val items: List<DocItem>, val layout: Layout = Layout.LIST, val title: String? = null)

data class PromptDoc(val sections: List<DocSection>, val language: Language) {
    fun has(part: Part) = sections.any { it.part == part && it.items.isNotEmpty() }
    fun section(part: Part) = sections.firstOrNull { it.part == part }
    fun map(change: (DocSection) -> DocSection?) = copy(sections = sections.mapNotNull(change).filter { it.items.isNotEmpty() })
    /** Only what the user wrote, plus the parts named in [keep]. */
    fun own(vararg keep: Part) = map { section -> if (section.part in keep) section else section.copy(items = section.items.filter { it.own }) }
    fun without(vararg parts: Part) = map { section -> if (section.part !in parts) section else section.copy(items = section.items.filter { it.own }) }

    fun render(style: DocStyle = DocStyle.MARKDOWN): String {
        // Every section keeps its place, so the reader always meets the task first and the checks last.
        val ordered = sections.filter { it.items.isNotEmpty() }.sortedBy { it.part.ordinal }
        return ordered.mapIndexed { index, section ->
            val name = section.title ?: section.part.title[language]
            when (style) {
                DocStyle.MARKDOWN -> (if (index == 0) "# " else "## ") + name + "\n" + body(section)
                DocStyle.TAGS -> {
                    // A heading the engine does not know carries meaning, so it becomes the tag or the first line of the block.
                    val own = section.title?.takeIf { Part.of(it) == null }
                    val tag = own?.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_-]{1,40}")) } ?: section.part.tag
                    "<$tag>\n" + (if (own != null && tag != own) "$own\n" else "") + "${body(section)}\n</$tag>"
                }
                DocStyle.PLAIN -> name.trimEnd(':') + ":\n" + body(section)
            }
        }.joinToString("\n\n")
    }

    /** One paragraph for simple tasks and the brief variant. */
    fun brief(): String = sections.sortedBy { it.part.ordinal }.flatMap { section ->
        // User material keeps its line breaks and indents.
        if (section.layout == Layout.RAW) section.items.map { "\n\n" + it.text.trim('\n') + "\n\n" } else section.items.map { item ->
            val text = item.text.trim()
            val named = if (section.part == Part.FORMAT && !text.startsWith(section.part.title[language])) "${section.part.title[language]}: ${text.replaceFirstChar(Char::lowercaseChar)}" else text
            if (named.last() in ".!?…:") named else "$named."
        }
    }.fold("") { text, next -> if (text.isEmpty()) next.trimStart('\n') else if (text.endsWith("\n") || next.startsWith("\n")) text.trimEnd('\n') + "\n\n" + next.trimStart('\n') else "$text $next" }.trim('\n', ' ')

    private fun body(section: DocSection) = when (section.layout) {
        Layout.PROSE -> section.items.joinToString(" ") { it.text.trim().let { text -> if (text.last() in ".!?…:]»\"") text else "$text." } }
        Layout.RAW -> section.items.joinToString("\n\n") { it.text }
        Layout.LIST -> section.items.joinToString("\n") { "- " + it.text.trim().let { text -> if (text.endsWith(".") && text.indexOf('.') == text.lastIndex) text.dropLast(1) else text }.replace("\n", "\n  ") }
        Layout.STEPS -> section.items.mapIndexed { index, item -> "${index + 1}. ${item.text.trim()}" }.joinToString("\n")
    }
}

/** Keeps a user text literal inside the prompt: a fence longer than any fence in it. */
fun fenced(text: String): String {
    val trimmed = text.trim('\n')
    if (trimmed.trimStart().startsWith("```") || trimmed.trimStart().startsWith("~~~")) return trimmed
    val longest = Regex("`{3,}").findAll(trimmed).maxOfOrNull { it.value.length } ?: 2
    val fence = "`".repeat(maxOf(3, longest + 1))
    return "$fence\n$trimmed\n$fence"
}

private val markdownHeading = Regex("^\\s{0,3}#{1,6}\\s+(.+?)\\s*#*$")
private val boldHeading = Regex("^\\s*(?:\\*\\*|__)([^*_]{2,60}?):?(?:\\*\\*|__):?\\s*$")
private val tagHeading = Regex("^\\s*<([A-Za-z_][A-Za-z0-9_-]{1,40})>\\s*$")
private val labelHeading = Regex("^\\s*([\\p{L}][\\p{L} ]{1,40}):\\s*(.*)$")

enum class HeadingStyle { MARKDOWN, BOLD, TAGS, LABELS }
class ParsedPrompt(val doc: PromptDoc, val style: HeadingStyle, val level: Int)

/** Reads sections of a ready prompt, or returns null when it has no recognizable structure. */
fun parsePrompt(text: String, language: Language): ParsedPrompt? {
    val sections = mutableListOf<DocSection>()
    val styles = mutableListOf<HeadingStyle>()
    val levels = mutableListOf<Int>()
    var part = Part.OTHER
    var title: String? = null
    /** A heading with nothing under it: the task itself at the top, or the parent of the headings that follow. */
    var parent: String? = null
    val body = mutableListOf<String>()
    var fenced = false
    fun close() {
        val content = body.joinToString("\n").trim('\n', ' ')
        val name = title
        when {
            content.isNotBlank() -> {
                val above = parent
                if (above != null && part != Part.OTHER) sections += DocSection(Part.OTHER, listOf(DocItem(above)), Layout.RAW)
                sections += DocSection(part, listOf(DocItem(content)), Layout.RAW, if (above != null && part == Part.OTHER) listOfNotNull(above, name).joinToString(" · ") else name)
                parent = null
            }
            name == null || part != Part.OTHER -> Unit
            sections.isEmpty() -> sections += DocSection(Part.TASK, listOf(DocItem(name)), Layout.RAW)
            else -> parent = listOfNotNull(parent, name).joinToString(" · ")
        }
        body.clear()
    }
    for (line in text.lines()) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) fenced = !fenced
        val markdown = markdownHeading.find(line)
        val bold = boldHeading.find(line)
        val tag = tagHeading.find(line)
        val label = labelHeading.find(line)?.takeIf { Part.of(it.groupValues[1]) != null }
        when {
            fenced -> body += line
            markdown != null || bold != null || tag != null -> {
                close()
                title = (markdown ?: bold ?: tag)!!.groupValues[1].trim().trimEnd(':')
                part = Part.of(title) ?: Part.OTHER
                if (tag != null && part == Part.OTHER) title = tag.groupValues[1]
                styles += if (markdown != null) HeadingStyle.MARKDOWN else if (bold != null) HeadingStyle.BOLD else HeadingStyle.TAGS
                if (markdown != null) levels += trimmed.takeWhile { it == '#' }.length
            }
            Regex("^\\s*</[A-Za-z_][A-Za-z0-9_-]*>\\s*$").matches(line) -> { close(); part = Part.OTHER; title = null }
            label != null -> {
                close()
                title = label.groupValues[1].trim()
                part = Part.of(title)!!
                styles += HeadingStyle.LABELS
                if (label.groupValues[2].isNotBlank()) body += label.groupValues[2].trim()
            }
            else -> body += line
        }
    }
    close()
    parent?.let { sections += DocSection(Part.OTHER, listOf(DocItem(it)), Layout.RAW) }
    if (styles.size < 2 || sections.isEmpty()) return null
    val style = styles.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
    // Text before the first heading states the task when no section does.
    val doc = PromptDoc(sections, language).let { doc ->
        val tasks = doc.sections.filter { it.part == Part.TASK }
        // "# Prompt name" above "## Task" is one section with two parts, not two tasks.
        if (tasks.size > 1 && doc.sections.first().let { it.part == Part.TASK && it.title == null }) doc.copy(sections =
            listOf(DocSection(Part.TASK, tasks.take(2).flatMap { it.items }, Layout.RAW, tasks[1].title)) + doc.sections.filterNot { it === tasks[0] || it === tasks[1] })
        else if (tasks.isNotEmpty()) doc else doc.copy(sections = doc.sections.mapIndexed { index, section ->
            if (index == 0 && section.part == Part.OTHER) section.copy(part = Part.TASK) else section
        })
    }
    return ParsedPrompt(doc, style, levels.lastOrNull() ?: 2)
}

/** Appends a section written in the same style as the headings the prompt already uses. */
fun appendSection(text: String, section: DocSection, language: Language): String {
    val parsed = parsePrompt(text, language)
    val doc = PromptDoc(listOf(section), language)
    val name = section.title ?: section.part.title[language]
    val body = doc.render(DocStyle.PLAIN).substringAfter('\n')
    val block = when (parsed?.style) {
        HeadingStyle.TAGS -> doc.render(DocStyle.TAGS)
        HeadingStyle.BOLD -> "**$name**\n$body"
        HeadingStyle.LABELS, null -> "$name:\n$body"
        HeadingStyle.MARKDOWN -> "#".repeat(parsed.level.coerceIn(2, 6)) + " $name\n$body"
    }
    return text.trimEnd() + "\n\n" + block
}
