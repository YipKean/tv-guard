package app.tvguard

import app.tvguard.alerts.Channel
import app.tvguard.alerts.SendResult
import app.tvguard.threatdb.TestList
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.PublicKey
import java.util.Collections
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class SentAlert(val channel: Channel, val secret: String, val text: String)

/** The real app, but offline unless a test sets [download], and with test keys instead of the real ones. */
class TestApp : TvGuardApp() {
    var download: () -> ByteArray = { throw UnknownHostException("offline in tests") }
    var localAddress: InetAddress? = InetAddress.getLoopbackAddress()
    val sentAlerts: MutableList<SentAlert> = Collections.synchronizedList(mutableListOf())
    var answerToAlerts = SendResult.SENT

    private val alertKey = KeyGenerator.getInstance("AES").generateKey()

    override fun downloadThreatDatabase(): ByteArray = download()

    override fun readSigningKey(): PublicKey = TestList.keys.public

    override fun loadAlertKey(): SecretKey = alertKey

    override fun readLocalAddress(): InetAddress? = localAddress

    override fun sendAlert(channel: Channel, secret: String, text: String): SendResult {
        sentAlerts += SentAlert(channel, secret, text)
        return answerToAlerts
    }
}
