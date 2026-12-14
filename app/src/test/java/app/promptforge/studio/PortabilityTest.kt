package app.promptforge.studio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android compiles regular expressions with ICU, which accepts only the inline flags i, m, s, x and w.
 * The JVM also takes u and U, so a pattern with them passes every JVM test and crashes the app on start.
 */
class PortabilityTest {
    @Test fun sourcesUseOnlyInlineRegexFlagsThatAndroidAccepts() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "app/src/main/java") }.first { it.isDirectory }
        val inline = Regex("""\(\?[a-zA-Z]*[uUdc][a-zA-Z]*[):]""")
        val offenders = root.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().withIndex().filter { (_, line) -> inline.containsMatchIn(line) || "UNICODE_CHARACTER_CLASS" in line }
                .map { (index, line) -> "${file.name}:${index + 1}: ${line.trim()}" }
        }.toList()
        assertTrue("Inline regex flags ICU rejects:\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }
}
