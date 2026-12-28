package app.promptforge.studio

import org.junit.Assert.*
import org.junit.Test
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class FormatsTest {
    @Test fun neighbouringChangesFormOneBlock() {
        val blocks = diffBlocks(comparePrompts("Первая\nПоследняя", "Первая\nНовая\n\nЕщё одна\nПоследняя"))
        assertEquals(listOf(DiffType.SAME, DiffType.ADDED, DiffType.SAME), blocks.map { it.first().type })
        assertEquals(listOf("Новая", "Ещё одна"), blocks[1].map { it.new })
        assertTrue(diffBlocks(comparePrompts("", "")).isEmpty())
    }

    @Test fun jsonYamlAndXmlRoundTripUserPunctuation() {
        val source = "слово: \n<test>& \"value\""
        val json = PromptFiles.render(source, Format.JSON)
        val yaml = PromptFiles.render(source, Format.YAML)
        val xml = PromptFiles.render(source, Format.XML)
        assertEquals(source, wireJson.decodeFromString<Map<String, String>>(json)["prompt"])
        assertEquals(source, (Load(LoadSettings.builder().build()).loadFromString(yaml) as Map<*, *>)["prompt"])
        assertTrue(xml.contains("&lt;test&gt;&amp;"))
        PromptFiles.validate(xml, Format.XML)
    }

    @Test fun invalidMachineFormatsAndExternalXmlReferencesAreRejected() {
        listOf(Format.JSON to "{", Format.YAML to "same: 1\nsame: 2",
            Format.YAML to "a: &a [a]\nb: *a", Format.XML to "<text><unclosed></text>",
            Format.XML to "<!DOCTYPE text><text />").forEach { (format, text) ->
            assertEquals("format_invalid", runCatching { PromptFiles.validate(text, format) }.exceptionOrNull()?.message)
        }
    }

    @Test fun revisionAndArchiveRoundTrip() {
        val old = Prompt(title = "Task", original = "Idea", body = "Old", favorite = true)
        val saved = old.revise(old.title, "New", Format.MARKDOWN, "")
        assertEquals(Revision("Old", old.updated, Format.MARKDOWN), saved.revisions.single())
        assertEquals(1, saved.revise("Rename", "New", Format.MARKDOWN, "").revisions.size)
        val archive = Archive(prompts = listOf(saved), projects = listOf(Project(title = "Work")))
        assertEquals(archive, PromptFiles.decodeArchive(PromptFiles.encodeArchive(archive)))
        assertFalse(PromptFiles.encodeArchive(archive).contains("api_key", ignoreCase = true))
        assertTrue(runCatching { PromptFiles.decodeArchive("""{"prompt":"not an archive"}""") }.isFailure)
    }

    @Test fun importsUtf8WithBomAndRejectsOversizedFiles() {
        assertEquals("тест", PromptFiles.read("\uFEFFтест".byteInputStream()))
        assertEquals("file_limit", runCatching {
            PromptFiles.read(ByteArray(MAX_IMPORT_BYTES + 1).inputStream())
        }.exceptionOrNull()?.message)
    }

    @Test fun comparisonDistinguishesAddsChangesAndDeletions() {
        assertEquals(listOf(DiffType.SAME, DiffType.CHANGED, DiffType.SAME, DiffType.ADDED),
            comparePrompts("a\nold\nb", "a\nnew\nb\nc").map { it.type })
        assertEquals(DiffType.REMOVED, comparePrompts("x", "").single().type)
        assertEquals(DiffType.SAME, comparePrompts("", "").single().type)
    }

    @Test fun convertingGeneratedFormatsUnwrapsOnceAndPreservesForeignDocuments() {
        val content = "Use <inputs> & return a report.\r\nКритерии."
        for (format in listOf(Format.JSON, Format.YAML, Format.XML)) {
            val record = Prompt(title = "Task", body = PromptFiles.render(content, format), format = format)
            assertEquals(content, PromptFiles.export(record, Format.TEXT))
            if (format != Format.JSON) assertEquals(PromptFiles.render(content, Format.JSON), PromptFiles.export(record, Format.JSON))
        }
        val custom = Prompt(title = "Custom", body = """{"prompt":"text","extra":"retain"}""", format = Format.JSON)
        assertEquals(custom.body, PromptFiles.export(custom, Format.TEXT))
        assertEquals(Format.TEXT, PromptFiles.detect("json"))
    }

    @Test fun initialSaveCreatesNoBlankRevisionAndOlderRecordsStillDecode() {
        val initial = Prompt(title = "", body = "").revise("New", "Content", Format.TEXT, "")
        assertTrue(initial.revisions.isEmpty())
        val old = wireJson.decodeFromString<Prompt>("""{"title":"Old","body":"Prompt"}""")
        assertNull(old.generationOptions)
        assertTrue(wireJson.decodeFromString<GenerationOptions>("{}").tokenEfficient)
    }
}
