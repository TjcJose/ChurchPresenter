package org.churchpresenter.server

import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.churchpresenter.settings.utils.Constants

/** The type a discovery beacon carries; an app filters on it so other LAN traffic is ignored. */
const val DISCOVERY_TYPE = "churchpresenter"

/**
 * Advertises this desk on the LAN and answers discovery queries, so an app can find the companion
 * server without typing an address.
 *
 * The desk joins the discovery multicast group and answers `churchpresenter_query` datagrams with a
 * unicast reply; it also announces itself into the group every few seconds so a client that starts
 * later still hears it. The desk is only advertised while the server is running and client playback
 * is enabled -- there is nothing for a client to drive otherwise.
 */
internal class CompanionDiscovery(private val server: CompanionServer) {
    private val started = AtomicBoolean(false)
    private var job: Job? = null
    private var socket: MulticastSocket? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        job = server.scope.launch(Dispatchers.IO) {
            val group = InetAddress.getByName(Constants.SERVER_DISCOVERY_GROUP)
            val joined = runCatching {
                MulticastSocket(Constants.SERVER_DISCOVERY_PORT).apply {
                    reuseAddress = true
                    soTimeout = 100
                    joinGroup(group)
                }
            }.getOrNull()
            socket = joined
            if (joined == null) return@launch
            while (isActive) {
                if (server.isRunning.value && server.clientPlaybackEnabled) {
                    answerQueries(joined)
                    announce(group)
                }
                delay(5_000)
            }
        }
    }

    fun stop() {
        started.set(false)
        job?.cancel()
        job = null
        runCatching { socket?.leaveGroup(InetAddress.getByName(Constants.SERVER_DISCOVERY_GROUP)) }
        socket?.close()
        socket = null
    }

    /** Answers a `churchpresenter_query` datagram with one unicast reply naming this desk. */
    private fun answerQueries(socket: MulticastSocket) {
        runCatching {
            val buffer = ByteArray(512)
            val packet = DatagramPacket(buffer, buffer.size)
            while (true) {
                socket.receive(packet)
                val query = String(packet.data, packet.offset, packet.length).trim()
                if (query.contains("churchpresenter_query")) {
                    val bytes = presencePayload().toByteArray()
                    socket.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
                }
            }
        }
    }

    /** Sends the announcement into the group, so a client that just started hears this desk. */
    private fun announce(group: InetAddress) {
        runCatching {
            val bytes = presencePayload().toByteArray()
            socket?.send(DatagramPacket(bytes, bytes.size, group, Constants.SERVER_DISCOVERY_PORT))
        }
    }

    private fun presencePayload(): String =
        """{"type":"$DISCOVERY_TYPE","host":"${localIpAddress()}","port":${server.currentPort},"name":"ChurchPresenter","playback":true}"""
}
