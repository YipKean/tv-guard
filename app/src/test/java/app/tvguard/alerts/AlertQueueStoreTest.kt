package app.tvguard.alerts

import app.tvguard.scan.Finding
import app.tvguard.scan.ScanProblem
import app.tvguard.threatdb.Confidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AlertQueueStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val errors = mutableListOf<Exception>()
    private val file get() = File(folder.root, "queue.json")
    private val bad = finding("com.example.bad")
    private val other = finding("com.example.other")

    @Test
    fun `a new finding waits until it is marked as sent, also after a restart`() {
        store().record(scanThatFound(bad, other))
        assertEquals(listOf(bad, other), store().waitingFor(Channel.DISCORD))

        store().markSent(Channel.DISCORD, listOf(bad))

        assertEquals(listOf(other), store().waitingFor(Channel.DISCORD))
        assertEquals(listOf(QueuedAlert(bad, setOf(Channel.DISCORD)), QueuedAlert(other)), store().read())
    }

    @Test
    fun `finding it again, with a newer list or app version, is no news`() {
        val store = storeThatSent(bad)

        store.record(scanThatFound(finding("com.example.bad", appVersion = "2.0"), databaseVersion = 9))

        assertEquals(emptyList<Any>(), store.waitingFor(Channel.DISCORD))
        assertEquals("2.0", store.read().single().finding.installedPackage.versionName)
    }

    @Test
    fun `another confidence or family is news`() {
        val changes = listOf(
            finding("com.example.bad", Confidence.REVIEW),
            finding("com.example.bad", families = listOf("Example", "Another")),
        )
        changes.forEach { changed ->
            val store = storeThatSent(bad)
            store.record(scanThatFound(changed))
            assertEquals(listOf(changed), store.waitingFor(Channel.DISCORD))
        }
    }

    @Test
    fun `a complete scan drops what is gone, and it is news when it comes back`() {
        val store = storeThatSent(bad)

        store.record(scanThatFound())
        assertEquals(emptyList<Any>(), store.read())

        store.record(scanThatFound(bad))
        assertEquals(listOf(bad), store.waitingFor(Channel.DISCORD))
    }

    @Test
    fun `a scan that missed something drops nothing`() {
        ScanProblem.entries.forEach { problem ->
            val store = storeThatSent(bad)
            store.record(scanThatFound(bad, other))

            store.record(scanThatFound(problem = problem))

            assertEquals(problem.name, listOf(bad, other), store.read().map { it.finding })
            assertEquals(problem.name, listOf(other), store.waitingFor(Channel.DISCORD))
        }
    }

    @Test
    fun `forgetting a channel makes everything wait again`() {
        val store = storeThatSent(bad)

        store.forget(Channel.DISCORD)

        assertEquals(listOf(bad), store.waitingFor(Channel.DISCORD))
    }

    @Test
    fun `an ordinary box leaves no file`() {
        store().record(scanThatFound())

        assertFalse(file.exists())
    }

    @Test
    fun `a damaged file is recorded and starts again`() {
        file.writeText("nonsense")

        assertEquals(emptyList<Any>(), store().read())
        assertEquals(1, errors.size)
    }

    @Test
    fun `what cannot be written still counts until the app closes`() {
        folder.newFolder("queue.json.new")
        val store = store()

        assertThrows(IOException::class.java) { store.record(scanThatFound(bad)) }
        assertEquals(listOf(bad), store.waitingFor(Channel.DISCORD))
        assertThrows(IOException::class.java) { store.markSent(Channel.DISCORD, listOf(bad)) }
        assertEquals(emptyList<Any>(), store.waitingFor(Channel.DISCORD))
    }

    private fun store() = AlertQueueStore(file, errors::add)

    private fun storeThatSent(finding: Finding) = store().apply {
        record(scanThatFound())
        record(scanThatFound(finding))
        markSent(Channel.DISCORD, listOf(finding))
    }
}
