package io.github.warren.namedrop.link

import android.net.Network
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import io.github.warren.namedrop.quietly
import java.net.DatagramPacket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.UUID

/**
 * Reader role: finds `<peer UUID>._asquic._udp.local` on mosey0 (PROTOCOL.md 4.4). Joins the mDNS
 * group on port 5353 (shared with the system's mDNS and our announcer), asks once a second, and
 * reads every response until one names the peer's listener.
 */
class MdnsBrowser(network: Network, private val ifName: String) : AutoCloseable {

    class Found(val address: Inet6Address, val port: Int)

    private val iface: NetworkInterface = NetworkInterface.getByName(ifName) ?: error("no interface $ifName")
    private val group = InetSocketAddress(InetAddress.getByName("ff02::fb"), MDNS_PORT)
    private val socket = MulticastSocket(null as java.net.SocketAddress?).apply {
        try {
            reuseAddress = true
            // Port 5353 is already taken by the system's mDNS: every user must set SO_REUSEPORT.
            ParcelFileDescriptor.fromDatagramSocket(this).use {
                Os.setsockoptInt(it.fileDescriptor, OsConstants.SOL_SOCKET, SO_REUSEPORT, 1)
            }
            network.bindSocket(this)
            bind(InetSocketAddress(MDNS_PORT))
            networkInterface = iface
            joinGroup(group, iface)
            soTimeout = RECEIVE_SLICE_MS
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /**
     * Looks for [peer] until [deadline] (uptime-style ms from [now]) or until [keepGoing] says the
     * link changed. Returns its scoped address and port, or null.
     */
    fun find(peer: UUID, deadline: Long, now: () -> Long, keepGoing: () -> Boolean): Found? {
        val instance = "${peer.toString().uppercase(Locale.US)}._asquic._udp.local"
        val query = MdnsPacket.query(instance)
        val buf = ByteArray(9000)
        var srvPort: Int? = null
        var srvTarget: String? = null
        var srvFrom: InetAddress? = null
        val addresses = HashMap<String, ByteArray>()
        var nextQuery = 0L
        while (now() < deadline && keepGoing()) {
            if (now() >= nextQuery) {
                socket.send(DatagramPacket(query, query.size, group))
                nextQuery = now() + QUERY_EVERY_MS
            }
            val packet = DatagramPacket(buf, buf.size)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                continue
            }
            for (a in MdnsPacket.parse(buf.copyOf(packet.length))) {
                if (a.address != null) addresses[a.name.lowercase(Locale.US)] = a.address
                if (a.srvPort != null && a.name.equals(instance, ignoreCase = true)) {
                    srvPort = a.srvPort
                    srvTarget = a.srvTarget
                    srvFrom = packet.address
                }
            }
            val port = srvPort ?: continue
            // Prefer the AAAA for the SRV target; the response's source is the same host anyway.
            val raw = srvTarget?.let { addresses[it.lowercase(Locale.US)] } ?: srvFrom?.address ?: continue
            return Found(Inet6Address.getByAddress(null, raw, iface), port)
        }
        return null
    }

    override fun close() {
        quietly { socket.leaveGroup(group, iface) }
        socket.close()
    }

    private companion object {
        const val MDNS_PORT = 5353
        const val SO_REUSEPORT = 15
        const val QUERY_EVERY_MS = 1_000L
        const val RECEIVE_SLICE_MS = 250
    }
}
