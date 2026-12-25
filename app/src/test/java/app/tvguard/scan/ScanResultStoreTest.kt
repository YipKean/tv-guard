package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import app.tvguard.threatdb.Confidence
import app.tvguard.threatdb.Indicator
import app.tvguard.threatdb.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Instant

class ScanResultStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val recordedErrors = mutableListOf<Exception>()

    private val file: File get() = folder.root.resolve("scan-result.json")

    private val result = ScanResult(
        findings = listOf(
            Finding(
                InstalledPackage("org.example.bad", versionName = "2.0 \"beta\"", isSystemApp = true, 5_000_000_000),
                Indicator(
                    id = "bad",
                    packageName = "org.example.bad",
                    families = listOf("First family", "Second family"),
                    confidence = Confidence.HIGH,
                    note = "A note",
                    sources = listOf(
                        Source("one", "First source", "https://example.org/1"),
                        Source("two", "Second source", "https://example.org/2"),
                    ),
                ),
            ),
            Finding(
                InstalledPackage("org.example.shared", versionName = null, isSystemApp = false, versionCode = 1),
                Indicator("shared", "org.example.shared", listOf("Family"), Confidence.REVIEW, null, emptyList()),
            ),
        ),
        problem = ScanProblem.INVENTORY_FILTERED,
        inspectedPackageCount = 87,
        databaseVersion = 3,
        durationInMillis = 1234,
        finishedAt = Instant.parse("2026-12-25T10:00:00.123456789Z"),
    )

    @Test
    fun `keeps every part of a result after a restart`() {
        store().save(result)

        assertEquals(result, store().load())
    }

    @Test
    fun `keeps a result with nothing optional, in place of the one before`() {
        store().save(result)
        store().save(ScanResult())

        assertEquals(ScanResult(), store().load())
    }

    @Test
    fun `nothing saved yet is no result and no error`() {
        assertNull(store().load())
        assertTrue(recordedErrors.isEmpty())
    }

    @Test
    fun `refuses a test scan and keeps the real result`() {
        store().save(result)

        assertThrows(IllegalArgumentException::class.java) { store().save(ScanResult(isTest = true)) }
        assertEquals(result, store().load())
    }

    @Test
    fun `a damaged or unknown file is recorded and gives no result`() {
        store().save(result)
        val saved = file.readText()
        val damaged = listOf(
            "",
            saved.take(saved.length / 2),
            saved.replace("\"formatVersion\":1", "\"formatVersion\":2"),
            saved.replace("INVENTORY_FILTERED", "SOMETHING_NEW"),
        )

        damaged.forEach { content ->
            file.writeText(content)
            recordedErrors.clear()

            assertNull(store().load())
            assertTrue(recordedErrors.isNotEmpty())
        }
    }

    @Test
    fun `a failed write leaves the old result intact`() {
        store().save(result)
        // A folder where the temporary file goes makes the write fail.
        folder.newFolder("${file.name}.new")

        assertThrows(IOException::class.java) { store().save(ScanResult()) }
        assertEquals(result, store().load())
    }

    private fun store() = ScanResultStore(file, recordedErrors::add)
}
