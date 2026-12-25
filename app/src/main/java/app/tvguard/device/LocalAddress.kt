package app.tvguard.device

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** The address other devices on the home network can reach this box at. */
object LocalAddress {
    // Cable and Wi-Fi first. Others can be the box's own hotspot or a Wi-Fi Direct link.
    private val preferredNames = listOf("eth", "wlan")

    /** Null without a home network. A VPN does not count, because a phone cannot reach the box through it. */
    fun read(): InetAddress? = NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
        .sortedBy { network -> preferredNames.none { network.name.startsWith(it) } }
        .flatMap { it.inetAddresses.asSequence() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
}
