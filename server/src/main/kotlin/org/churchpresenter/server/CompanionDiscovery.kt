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

/** Startup announcement burst delays in ms, mirroring LocalSend's announcement delays: an
 *  announcement is sent right away and repeated, so a client that just joined the network hears
 *  the desk even if a single datagram is lost. */
val DISCOVERY_BURST_DELAYS_MS: List<Long> = listOf(0L, 100L, 500L, 2_000L)

/** How long the desk announces at the fast rate after startup (3 minutes). */
const val DISCOVERY_FAST_WINDOW_MS: Long = 180_000L

/** Announcement interval during the fast window, so a freshly started desk is found quickly. */
const val DISCOVERY_FAST_INTERVAL_MS: Long = 1_000L

/** Announcement interval after the fast window, so a quiet LAN is not chatted on. */
const val DISCOVERY_STEADY_INTERVAL_MS: Long = 5_000L

/** The interval before the next announcement, given the ms elapsed since startup. */
fun announceIntervalMs(elapsedMs: Long): Long =
    if (elapsedMs < DISCOVERY_FAST_WINDOW_MS) DISCOVERY_FAST_INTERVAL_MS else DISCOVERY_STEADY_INTERVAL_MS

/**
 * Advertises this desk on the LAN and answers discovery queries, so an app can find the companion
 * server without typing an address.
 *
 * The desk joins the discovery multicast group and answers `churchpresenter_query` datagrams with a
 * unicast reply; it also announces itself into the group so a client that starts later still hears
 * it. Timeliness follows LocalSend's discovery model: a burst of announcements right after startup
 * and a fast interval for the first few minutes, dropping to a steady interval afterwards. Queries
 * are answered immediately as they arrive. The desk is only advertised while the server is running
 * and client playback is enabled -- there is nothing for a client to drive otherwise.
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
                    joinGroup(group)
                }
            }.getOrNull()
            socket = joined
            if (joined == null) return@launch

            // Answer queries as they arrive for as long as the socket is open. The listener runs on
            // its own thread so a slow client does not delay announcements; it returns when the
            // socket is closed on stop.
            launch(Dispatchers.IO) { answerQueries(joined) }

            val startedAt = System.currentTimeMillis()
            for (delayMs in DISCOVERY_BURST_DELAYS_MS) {
                delay(delayMs)
                if (advertising()) announce(group)
            }
            while (isActive) {
                delay(announceIntervalMs(System.currentTimeMillis() - startedAt))
                if (advertising()) announce(group)
            }
        }
    }

    fun stop() {
        started.set(false)
        runCatching { socket?.leaveGroup(InetAddress.getByName(Constants.SERVER_DISCOVERY_GROUP)) }
        socket?.close()
        job?.cancel()
        job = null
        socket = null
    }

    /** Answers a `churchpresenter_query` datagram with one unicast reply naming this desk. */
    private fun answerQueries(socket: MulticastSocket) {
        val buffer = ByteArray(512)
        val packet = DatagramPacket(buffer, buffer.size)
        while (true) {
            try {
                socket.receive(packet)
            } catch (_: Exception) {
                // The socket is closed on stop; the listener then returns.
                return
            }
            val query = String(packet.data, packet.offset, packet.length).trim()
            if (query.contains("churchpresenter_query") && advertising()) {
                val bytes = presencePayload().toByteArray()
                socket.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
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

    /** Whether there is anything for a client to drive: the server runs and serves client casting. */
    private fun advertising(): Boolean = server.isRunning.value && server.clientPlaybackEnabled

    private fun presencePayload(): String =
        """{"type":"$DISCOVERY_TYPE","host":"${localIpAddress()}","port":${server.currentPort},""" +
            """"name":"ChurchPresenter","playback":true}"""
}
