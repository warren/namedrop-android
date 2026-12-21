package io.github.warren.namedrop.link

import android.net.Network
import android.system.Os
import android.system.OsConstants
import io.github.warren.namedrop.AppLog
import java.io.FileDescriptor
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.UUID

/**
 * Multicasts [MdnsPacket.announce] to ff02::fb on one interface. iOS drops mDNS responses that
 * don't come from port 5353, so we share that port with the system's own mDNS socket.
 */
class MdnsAnnouncer(network: Network, private val ifName: String) : AutoCloseable {

    private val fd: FileDescriptor = Os.socket(OsConstants.AF_INET6, OsConstants.SOCK_DGRAM, OsConstants.IPPROTO_UDP)
    private val ifIndex: Int
    private val group: Inet6Address

    init {
        try {
            Os.setsockoptInt(fd, OsConstants.SOL_SOCKET, OsConstants.SO_REUSEADDR, 1)
            Os.setsockoptInt(fd, OsConstants.SOL_SOCKET, SO_REUSEPORT, 1)
            network.bindSocket(fd)
            Os.bind(fd, InetAddress.getByName("::"), MDNS_PORT)
            ifIndex = NetworkInterface.getByName(ifName)?.index ?: error("$ifName has no index")
            Os.setsockoptInt(fd, OsConstants.IPPROTO_IPV6, OsConstants.IPV6_MULTICAST_IF, ifIndex)
            Os.setsockoptInt(fd, OsConstants.IPPROTO_IPV6, OsConstants.IPV6_MULTICAST_HOPS, 255)
            group = Inet6Address.getByAddress(null, MDNS_GROUP, ifIndex)
        } catch (e: Exception) {
            Os.close(fd)
            throw e
        }
    }

    /** Sends one announcement (or goodbye) for [listener]; returns the address announced. */
    fun send(listener: UUID, goodbye: Boolean = false): Inet6Address? {
        // Re-read every time: mosey0's address changes when it flaps.
        val address = linkLocal(ifName) ?: return null
        val packet = MdnsPacket.announce(listener, address, goodbye)
        Os.sendto(fd, packet, 0, packet.size, 0, group, MDNS_PORT)
        return address
    }

    override fun close() {
        runCatching { Os.close(fd) }.onFailure { AppLog.e("closing mDNS socket", it) }
    }

    companion object {
        private const val MDNS_PORT = 5353
        private val MDNS_GROUP = InetAddress.getByName("ff02::fb").address

        /** Linux SO_REUSEPORT; android.system.OsConstants doesn't expose it. */
        private const val SO_REUSEPORT = 15

        /** The interface's IPv6 link-local address, without a scope (the AAAA record has none). */
        fun linkLocal(ifName: String): Inet6Address? =
            NetworkInterface.getByName(ifName)?.inetAddresses?.toList()
                ?.filterIsInstance<Inet6Address>()?.firstOrNull { it.isLinkLocalAddress }
                ?.let { Inet6Address.getByAddress(null, it.address, null as NetworkInterface?) }
    }
}
