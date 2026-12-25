package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import app.tvguard.device.InventoryReading
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.concurrent.thread

class AppHistoryStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val recordedErrors = mutableListOf<Exception>()

    // Times with nanoseconds: a time that loses digits on disk could never be marked as seen.
    private val first = Instant.parse("2026-12-25T10:00:00.123456789Z")
    private val second = first.plusSeconds(60)
    private val third = first.plusSeconds(120)

    private val file: File get() = folder.root.resolve("app-history.json")

    @Test
    fun `the first complete reading only sets the starting point`() {
        val history = store().record(reading(app("org.example.already")), first)

        assertEquals(AppHistory(first, emptyList()), history)
        assertEquals(history, store().read())
    }

    @Test
    fun `later readings add their changes after a restart and keep the starting point`() {
        store().record(reading(app("org.example.old")), first)
        store().record(reading(app("org.example.old", code = 2)), second)
        val history = store().record(reading(app("org.example.old", code = 2), app("org.example.new")), third)

        assertEquals(first, history.trackedSince)
        assertEquals(
            listOf(AppChangeKind.UPDATED to second, AppChangeKind.INSTALLED to third),
            history.unseenChanges.map { it.kind to it.foundAt },
        )
        assertEquals(history, store().read())
    }

    @Test
    fun `an app installed and removed before the owner looked stays as two entries`() {
        store().record(reading(), first)
        store().record(reading(app("org.example.brief")), second)
        val history = store().record(reading(), third)

        assertEquals(
            listOf(AppChangeKind.INSTALLED, AppChangeKind.REMOVED),
            history.unseenChanges.map { it.kind },
        )
        assertEquals(listOf("org.example.brief", "org.example.brief"), history.unseenChanges.map { it.packageName })
    }

    @Test
    fun `a filtered, empty, or broken list never becomes the starting point`() {
        partialReadings().forEach { assertEquals(AppHistory(null, emptyList()), store().record(it, first)) }

        assertFalse(file.exists())
    }

    @Test
    fun `a filtered, empty, or broken list changes nothing`() {
        store().record(reading(app("org.example.kept")), first)
        val history = store().record(reading(app("org.example.kept"), app("org.example.new")), second)
        val saved = file.readBytes()

        partialReadings().forEach { assertEquals(history, store().record(it, third)) }

        assertArrayEquals(saved, file.readBytes())
    }

    @Test
    fun `keeps only the newest unseen changes`() {
        val many = Array(AppHistoryStore.MAX_UNSEEN_CHANGES) { app("org.example.app$it") }
        store().record(reading(), first)
        store().record(reading(*many), second)
        val history = store().record(reading(*many, app("org.example.latest")), third)

        assertEquals(AppHistoryStore.MAX_UNSEEN_CHANGES, history.unseenChanges.size)
        assertEquals("org.example.latest", history.unseenChanges.last().packageName)
        assertEquals(history, store().read())
    }

    @Test
    fun `marking changes as seen keeps one found while the owner was reading`() {
        store().record(reading(), first)
        val onScreen = store().record(reading(app("org.example.shown")), second).unseenChanges
        store().record(reading(app("org.example.shown"), app("org.example.meanwhile")), third)

        val history = store().markSeen(onScreen)

        assertEquals(listOf("org.example.meanwhile"), history.unseenChanges.map { it.packageName })
        assertEquals(first, history.trackedSince)
        assertEquals(history, store().read())
    }

    @Test
    fun `no change is lost when one thread records while another marks changes as seen`() {
        val store = store()
        store.record(reading(), first)
        val seen = mutableSetOf<AppChange>()

        val recorder = thread {
            repeat(50) { store.record(reading(app("org.example.app$it")), first.plusSeconds(it + 1L)) }
        }
        while (recorder.isAlive) {
            val shown = store.read().unseenChanges
            seen += shown
            store.markSeen(shown)
        }
        recorder.join()
        seen += store.read().unseenChanges

        // 50 installs, and the removal of the app before for all but the first.
        assertEquals(99, seen.size)
    }

    @Test
    fun `a damaged or unknown file is recorded, and the next reading sets a new starting point`() {
        store().record(reading(), first)
        val otherFormat = file.readText().replace("\"formatVersion\":1", "\"formatVersion\":2")

        listOf("", "{\"formatVersion\":1,\"trackedSince\"", otherFormat).forEach { content ->
            file.writeText(content)
            recordedErrors.clear()

            assertEquals(AppHistory(null, emptyList()), store().read())
            assertTrue(recordedErrors.isNotEmpty())
            assertEquals(AppHistory(second, emptyList()), store().record(reading(app("org.example.new")), second))
        }
    }

    @Test
    fun `a failed write leaves the old file intact, and the change is found next time`() {
        store().record(reading(), first)
        val saved = file.readBytes()
        // A folder where the temporary file goes makes the write fail.
        val blocker = folder.newFolder("${file.name}.new")

        assertThrows(IOException::class.java) { store().record(reading(app("org.example.new")), second) }
        assertArrayEquals(saved, file.readBytes())

        blocker.delete()
        val history = store().record(reading(app("org.example.new")), third)
        assertEquals(listOf("org.example.new"), history.unseenChanges.map { it.packageName })
    }

    private fun store() = AppHistoryStore(file, recordedErrors::add)

    private fun partialReadings() = listOf(
        reading(app("org.example.other")).copy(isFiltered = true),
        InventoryReading(emptyList(), OWN_PACKAGE, isFiltered = false),
        InventoryReading(listOf(app("org.example.other")), OWN_PACKAGE, isFiltered = false),
    )

    private fun reading(vararg apps: InstalledPackage) =
        InventoryReading(apps.toList() + app(OWN_PACKAGE), OWN_PACKAGE, isFiltered = false)

    private fun app(name: String, code: Long = 1) =
        InstalledPackage(name, versionName = "1.0", isSystemApp = false, versionCode = code)

    private companion object {
        const val OWN_PACKAGE = "app.tvguard"
    }
}
