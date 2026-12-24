package app.tvguard

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Enforces the "App packages" table in Architecture.md. Change both together. */
class ArchitectureTest {
    private val allowedImports = mapOf(
        "device" to emptySet(),
        "threatdb" to emptySet(),
        "diagnostics" to emptySet(),
        "scan" to setOf("device", "threatdb"),
        "coordinator" to setOf("device", "threatdb", "scan"),
        "ui" to setOf("coordinator", "scan", "device", "threatdb", "diagnostics"),
    )
    private val packagesWithoutAndroid = setOf("threatdb", "scan", "coordinator", "diagnostics")

    private val sourceRoot = File("src/main/java/app/tvguard")
    private val filesByPackage = sourceRoot.walk().filter { it.extension == "kt" }
        .groupBy {
            it.relativeTo(sourceRoot).invariantSeparatorsPath.substringBeforeLast('/', missingDelimiterValue = "")
        }
        .minus("")

    @Test
    fun `every folder is in the table`() {
        assertEquals(allowedImports.keys, filesByPackage.keys)
    }

    @Test
    fun `only the app class sits beside the packages`() {
        assertEquals(listOf("TvGuardApp.kt"), sourceRoot.listFiles { file -> file.isFile }.orEmpty().map { it.name })
    }

    @Test
    fun `packages import only what the table allows`() {
        val violations = importsOf { it.startsWith("app.tvguard.") }.filter { (from, import) ->
            val target = import.removePrefix("app.tvguard.").substringBefore('.')
            target in allowedImports.keys && target != from && target !in allowedImports.getValue(from)
        }

        assertEquals(emptyList<Pair<String, String>>(), violations)
    }

    @Test
    fun `the logic has no Android code`() {
        val violations = importsOf { it.startsWith("android") }.filter { (from, _) -> from in packagesWithoutAndroid }

        assertEquals(emptyList<Pair<String, String>>(), violations)
    }

    private fun importsOf(matches: (String) -> Boolean): List<Pair<String, String>> =
        filesByPackage.flatMap { (from, files) ->
            files.flatMap { it.readLines() }
                .filter { it.startsWith("import ") }
                .map { it.removePrefix("import ").trim() }
                .filter(matches)
                .map { from to it }
        }
}
