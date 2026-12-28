package app.promptforge.studio

import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.common.FlowStyle
import org.snakeyaml.engine.v2.api.lowlevel.Parse
import org.snakeyaml.engine.v2.events.Event
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import org.xml.sax.InputSource
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

object PromptFiles {
    private val yamlSettings = LoadSettings.builder().setCodePointLimit(MAX_TEXT)
        .setMaxAliasesForCollections(0).setAllowDuplicateKeys(false).build()
    fun read(input: InputStream): String = input.use { stream ->
        val bytes = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val count = stream.read(chunk)
            if (count < 0) break
            require(bytes.size() + count <= MAX_IMPORT_BYTES) { "file_limit" }
            bytes.write(chunk, 0, count)
        }
        try {
            bytes.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        } catch (error: CharacterCodingException) {
            throw IllegalArgumentException("file_invalid", error)
        }
    }

    fun render(body: String, format: Format): String {
        val output = when (format) {
            Format.JSON -> fileJson.encodeToString(mapOf("prompt" to body))
            Format.YAML -> Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).build())
                .dumpToString(linkedMapOf("prompt" to body))
            Format.XML -> xmlEnvelope(body)
            else -> body
        }
        validate(output, format)
        return output
    }

    /** [strict] is off only for backups, so records saved by earlier versions stay restorable. */
    fun validate(text: String, format: Format, strict: Boolean = true) {
        requireTextSize(text)
        try {
            when (format) {
                Format.JSON -> parseObject(text).let { if (strict) requireJsonLiterals(it) }
                Format.YAML -> readYaml(text)
                Format.XML -> readXmlEnvelope(text)
                else -> Unit
            }
        } catch (error: Exception) {
            throw IllegalArgumentException("format_invalid", error)
        }
    }

    private val jsonNumber = Regex("-?(0|[1-9][0-9]*)([.][0-9]+)?([eE][+-]?[0-9]+)?")

    // The tree parser also accepts bare words as values, which other JSON readers reject.
    private fun requireJsonLiterals(element: JsonElement) {
        when (element) {
            is JsonObject -> element.values.forEach(::requireJsonLiterals)
            is JsonArray -> element.forEach(::requireJsonLiterals)
            is JsonPrimitive -> require(element.isString || element.content in setOf("true", "false", "null") ||
                jsonNumber.matches(element.content))
        }
    }

    private fun readYaml(text: String): Map<*, *> {
        var depth = 0
        for (event in Parse(yamlSettings).parseString(text)) {
            when (event.eventId) {
                Event.ID.MappingStart, Event.ID.SequenceStart -> require(++depth <= 64)
                Event.ID.MappingEnd, Event.ID.SequenceEnd -> depth--
                Event.ID.Alias -> error("format_invalid")
                else -> Unit
            }
        }
        return requireNotNull(Load(yamlSettings).loadFromString(text) as? Map<*, *>)
    }

    private fun readXmlEnvelope(text: String): String? {
        require(!text.contains("<!DOCTYPE", ignoreCase = true) && !text.contains("<!ENTITY", ignoreCase = true))
        val parser = javax.xml.parsers.SAXParserFactory.newInstance().newSAXParser()
        val body = StringBuilder()
        var isEnvelope = text.startsWith("<prompt>") && text.endsWith("</prompt>")
        val handler = object : DefaultHandler() {
            private var depth = 0
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                require(++depth <= 64)
                if (depth > 1) isEnvelope = false
            }
            override fun characters(chars: CharArray, start: Int, length: Int) {
                if (isEnvelope && depth == 1) body.append(chars, start, length)
            }
            override fun endElement(uri: String?, localName: String?, qName: String?) { depth-- }
            override fun resolveEntity(publicId: String?, systemId: String?) =
                throw IllegalArgumentException("format_invalid")
            override fun error(e: org.xml.sax.SAXParseException) { throw e }
            override fun fatalError(e: org.xml.sax.SAXParseException) { throw e }
        }
        parser.parse(InputSource(StringReader(text)), handler)
        return body.toString().takeIf { isEnvelope && xmlEnvelope(it) == text }
    }

    private fun xmlEnvelope(body: String): String =
        "<prompt>${body.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\r", "&#13;")}</prompt>"

    fun detect(name: String): Format = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> Format.JSON
        "yaml", "yml" -> Format.YAML
        "xml" -> Format.XML
        "md", "markdown" -> Format.MARKDOWN
        else -> Format.TEXT
    }

    fun export(prompt: Prompt, format: Format): String {
        if (prompt.format == format) return prompt.body.also { validate(it, format) }
        val body = prompt.body
        val payload = runCatching {
            requireTextSize(body)
            when (prompt.format) {
                Format.JSON -> parseObject(body).takeIf { it.keys == setOf("prompt") }
                    ?.get("prompt")?.let { (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content }
                Format.YAML -> readYaml(body).takeIf { it.keys == setOf("prompt") }?.get("prompt") as? String
                Format.XML -> readXmlEnvelope(body)
                else -> null
            }
        }.getOrNull()
        return render(payload ?: body, format)
    }

    fun encodeArchive(archive: Archive): String {
        val readable = fileJson.encodeToString(archive)
        if (readable.toByteArray().size <= MAX_IMPORT_BYTES) return readable
        // Indentation is optional; a compact copy may still fit the import limit.
        return wireJson.encodeToString(archive).also { require(it.toByteArray().size <= MAX_IMPORT_BYTES) { "file_limit" } }
    }
    fun decodeArchive(text: String): Archive {
        require(text.toByteArray().size <= MAX_IMPORT_BYTES) { "file_limit" }
        return try {
            readArchive(text)
        } catch (error: Exception) {
            throw IllegalArgumentException("backup_invalid", error)
        }
    }

    private fun readArchive(text: String): Archive {
        val root = parseObject(text)
        require(root.keys.containsAll(listOf("version", "prompts", "templates", "projects", "settings", "usage"))) { "backup_invalid" }
        val archive = wireJson.decodeFromString<Archive>(text)
        require(archive.version == 1) { "backup_invalid" }
        require(archive.prompts.distinctBy { it.id }.size == archive.prompts.size &&
            archive.templates.distinctBy { it.id }.size == archive.templates.size &&
            archive.projects.distinctBy { it.id }.size == archive.projects.size &&
            archive.categories.distinctBy { it.id }.size == archive.categories.size &&
            archive.usage.distinctBy { it.id }.size == archive.usage.size) { "backup_invalid" }
        archive.prompts.forEach {
            requireTextSize(it.original)
            validate(it.body, it.format, strict = false)
            require(it.revisions.size <= 20) { "backup_invalid" }
            it.revisions.forEach { revision -> requireTextSize(revision.body) }
        }
        archive.templates.forEach { requireTextSize(it.body) }
        archive.projects.forEach { requireTextSize(it.context); requireTextSize(it.instructions) }
        val providers = archive.settings.providers
        require(providers.count { it.openRouter } == 1 && providers.distinctBy { it.id }.size == providers.size &&
            providers.any { it.id == archive.settings.activeProvider }) { "backup_invalid" }
        providers.forEach(::validateProfile)
        return archive
    }
}

fun parseObject(text: String): JsonObject {
    var depth = 0
    var inString = false
    var escape = false
    for (character in text) {
        if (inString) {
            if (escape) escape = false
            else if (character == '\\') escape = true
            else if (character == '"') inString = false
        } else when (character) {
            '"' -> inString = true
            '{', '[' -> require(++depth <= 64) { "format_invalid" }
            '}', ']' -> depth--
        }
    }
    return wireJson.parseToJsonElement(text).jsonObject
}

enum class DiffType { SAME, ADDED, REMOVED, CHANGED }
data class DiffLine(val type: DiffType, val old: String = "", val new: String = "")

/** Neighbouring lines of one type read as one block; blocks without any text say nothing to the reader. */
fun diffBlocks(lines: List<DiffLine>): List<List<DiffLine>> {
    val blocks = mutableListOf<MutableList<DiffLine>>()
    lines.forEach { line ->
        val blank = line.type != DiffType.CHANGED && line.old.isBlank() && line.new.isBlank()
        val last = blocks.lastOrNull()
        // An empty line does not split a block of added or removed text.
        if (blank && line.type != DiffType.SAME) return@forEach
        if (last != null && last.first().type == line.type && last.size < 60) last += line else blocks += mutableListOf(line)
    }
    return blocks.filter { block -> block.any { it.old.isNotBlank() || it.new.isNotBlank() } }
}

fun comparePrompts(before: String, after: String): List<DiffLine> {
    if (before == after) return listOf(DiffLine(DiffType.SAME, before, after))
    val old = if (before.isEmpty()) emptyList() else before.lines()
    val new = if (after.isEmpty()) emptyList() else after.lines()
    if ((old.size + 1L) * (new.size + 1L) > 180_000 || old.size + new.size > 3000) {
        val prefix = old.zip(new).takeWhile { (a, b) -> a == b }.size
        val suffix = old.drop(prefix).asReversed().zip(new.drop(prefix).asReversed()).takeWhile { (a, b) -> a == b }.size
        return buildList {
            if (prefix > 0) add(DiffLine(DiffType.SAME, old.take(prefix).joinToString("\n")))
            add(DiffLine(DiffType.CHANGED, old.subList(prefix, old.size - suffix).joinToString("\n"),
                new.subList(prefix, new.size - suffix).joinToString("\n")))
            if (suffix > 0) add(DiffLine(DiffType.SAME, old.takeLast(suffix).joinToString("\n")))
        }
    }
    val lengths = Array(old.size + 1) { IntArray(new.size + 1) }
    for (i in old.lastIndex downTo 0) for (j in new.lastIndex downTo 0) {
        lengths[i][j] = if (old[i] == new[j]) 1 + lengths[i + 1][j + 1]
        else maxOf(lengths[i + 1][j], lengths[i][j + 1])
    }
    var i = 0
    var j = 0
    return buildList {
        while (i < old.size || j < new.size) {
            if (i < old.size && j < new.size && old[i] == new[j]) {
                val line = old[i++]
                j++
                add(DiffLine(DiffType.SAME, line, line))
                continue
            }
            val removed = mutableListOf<String>()
            val added = mutableListOf<String>()
            while (i < old.size || j < new.size) {
                if (i < old.size && j < new.size && old[i] == new[j]) break
                if (i < old.size && (j == new.size || lengths[i + 1][j] >= lengths[i][j + 1])) removed += old[i++]
                else added += new[j++]
            }
            repeat(maxOf(removed.size, added.size)) { index ->
                val a = removed.getOrNull(index)
                val b = added.getOrNull(index)
                add(DiffLine(if (a == null) DiffType.ADDED else if (b == null) DiffType.REMOVED else DiffType.CHANGED,
                    a.orEmpty(), b.orEmpty()))
            }
        }
    }
}
