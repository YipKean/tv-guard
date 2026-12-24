package app.tvguard.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class LastErrorStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val store by lazy {
        LastErrorStore(folder.root.resolve("last-error.txt"), "0.1.0") { Instant.parse("2026-12-25T10:00:00Z") }
    }

    @Test
    fun `keeps only the newest error, with version, time and cause`() {
        store.record(IllegalStateException("first"))
        store.record(IllegalStateException("second", RuntimeException("the cause")))

        val text = store.read().orEmpty()
        assertEquals("TV Guard 0.1.0, 2026-12-25T10:00:00Z", text.lines().first())
        assertTrue("second" in text && "the cause" in text)
        assertFalse("first" in text)
    }

    @Test
    fun `is empty before an error and after clearing`() {
        assertNull(store.read())
        store.record(IllegalStateException("first"))
        store.clear()
        assertNull(store.read())
    }
}
