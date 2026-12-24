package app.tvguard

import app.tvguard.coordinator.UpdateStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The real app with its real key. Only the network is replaced, by the file that boxes will download. */
class PublishedListApp : TvGuardApp() {
    override fun downloadThreatDatabase(): ByteArray = File("../threat-db/threat-db.signed").readBytes()
}

@RunWith(RobolectricTestRunner::class)
@Config(application = PublishedListApp::class, sdk = [30])
class TvGuardAppTest {
    @Test
    fun `accepts the published list`() {
        val coordinator = (RuntimeEnvironment.getApplication() as TvGuardApp).updateCoordinator
        coordinator.startUpdate()

        val state = runBlocking {
            withTimeout(10_000) { coordinator.state.first { it.status != UpdateStatus.CHECKING } }
        }
        assertEquals(UpdateStatus.CURRENT, state.status)
    }
}
