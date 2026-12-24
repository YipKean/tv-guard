package app.tvguard

import app.tvguard.threatdb.TestList
import java.net.UnknownHostException
import java.security.PublicKey

/** The real app, but offline unless a test sets [download], and trusting the test key instead of the real one. */
class TestApp : TvGuardApp() {
    var download: () -> ByteArray = { throw UnknownHostException("offline in tests") }

    override fun downloadThreatDatabase(): ByteArray = download()

    override fun readSigningKey(): PublicKey = TestList.keys.public
}
