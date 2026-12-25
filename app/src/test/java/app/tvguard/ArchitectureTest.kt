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
        "settings" to emptySet(),
        "scan" to setOf("device", "threatdb"),
        "alerts" to setOf("scan", "settings"),
        "coordinator" to setOf("device", "threatdb", "scan", "settings", "alerts"),
        "ui" to setOf("coordinator", "scan", "device", "threatdb", "diagnostics", "settings"),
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
    fun `every screen is in the language the owner chose`() {
        val others = filesByPackage.getValue("ui").filter { ": Activity()" in it.readText() }.map { it.name }

        assertEquals(listOf("LocalizedActivity.kt"), others)
    }

    @Test
    fun `the logic has no Android code`() {
        // Android starts a job through a worker class, so in coordinator/ those files alone may use it.
        val logic = filesByPackage.filterKeys { it in packagesWithoutAndroid }.mapValues { (from, files) ->
            files.filterNot { from == "coordinator" && it.name.endsWith("Worker.kt") }
        }

        val violations = importsOf(logic) { it.startsWith("android") }

        assertEquals(emptyList<Pair<String, String>>(), violations)
    }

    private fun importsOf(
        files: Map<String, List<File>> = filesByPackage,
        matches: (String) -> Boolean,
    ): List<Pair<String, String>> = files.flatMap { (from, sources) ->
        sources.flatMap { it.readLines() }
            .filter { it.startsWith("import ") }
            .map { it.removePrefix("import ").trim() }
            .filter(matches)
            .map { from to it }
    }
}
