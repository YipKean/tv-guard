package app.tvguard.threatdb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class ThreatDatabaseStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val recordedErrors = mutableListOf<Exception>()

    @Test
    fun `uses the bundled list until a newer one arrives, and keeps that after a restart`() {
        assertEquals(2, store().load().version)
        assertTrue(store().accept(signed(version = 3)))
        assertEquals(3, store().load().version)
    }

    @Test
    fun `the same list again is not an update`() {
        assertFalse(store().accept(signed(version = 2)))
    }

    @Test
    fun `refuses an older list, and the same version with other names`() {
        store().accept(signed(version = 4))

        assertRefused(signed(version = 3))
        assertRefused(TestList.signed(TestList.json(version = 4, "com.example.other")))
        assertEquals(4, store().load().version)
    }

    @Test
    fun `a refused download leaves the current list alone`() {
        store().accept(signed(version = 3))

        assertRefused(TestList.signed(TestList.json(version = 9), TestList.newKeys()))
        assertEquals(3, store().load().version)
    }

    @Test
    fun `a damaged stored list falls back to the bundled one, is recorded, and can be replaced`() {
        store().accept(signed(version = 3))
        folder.root.resolve("threat-db.signed").writeText("damaged")

        assertEquals(2, store().load().version)
        assertTrue(recordedErrors.isNotEmpty())
        assertTrue(store().accept(signed(version = 3)))
        assertEquals(3, store().load().version)
    }

    @Test
    fun `an app update with a newer bundled list wins over an old download`() {
        store().accept(signed(version = 3))

        assertEquals(5, store(bundledVersion = 5).load().version)
    }

    @Test
    fun `remembers the last check`() {
        val time = Instant.parse("2026-12-25T10:00:00Z")
        assertNull(store().lastCheckedAt())
        store().recordCheck(time.minusSeconds(60))
        store().recordCheck(time)

        assertEquals(time, store().lastCheckedAt())
    }

    private fun store(bundledVersion: Int = 2) = ThreatDatabaseStore(
        folder.root,
        { ThreatDatabaseParser.parse(TestList.json(bundledVersion)) },
        ThreatDatabaseVerifier(TestList.keys.public),
        recordedErrors::add,
    )

    private fun signed(version: Int) = TestList.signed(TestList.json(version))

    private fun assertRefused(file: ByteArray) {
        assertThrows(InvalidThreatDatabaseException::class.java) { store().accept(file) }
    }
}
