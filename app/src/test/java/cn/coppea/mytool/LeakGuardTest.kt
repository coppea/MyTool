package cn.coppea.mytool

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LeakGuardTest {

    @Test
    fun mainSourcesContainNoHardcodedDomainsOrTokenPrefixes() {
        val candidates = listOf(
            File("src/main"),
            File("app/src/main"),
        )
        val mainDir = candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate src/main relative to ${File(".").absolutePath}")

        // Construct markers dynamically so this test file itself never trips external scanners.
        val forbidden = listOf(
            listOf("ghp", "_").joinToString(""),
            listOf("github", "_pat_").joinToString(""),
            listOf("gho", "_").joinToString(""),
            
        )

        val violations = mutableListOf<String>()
        mainDir.walkTopDown()
            .filter { it.isFile && it.extension in setOf("kt", "java", "xml", "json", "properties") }
            .forEach { file ->
                val text = file.readText(Charsets.UTF_8)
                for (marker in forbidden) {
                    if (text.contains(marker)) {
                        violations.add("${file.path} contains forbidden marker '$marker'")
                    }
                }
            }

        assertTrue(
            "Leak guard detected forbidden strings:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }
}
