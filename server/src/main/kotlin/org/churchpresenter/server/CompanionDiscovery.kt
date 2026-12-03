package org.churchpresenter.server

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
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
 * A small UDP beacon is sent every couple of seconds to the broadcast address and a listening
 * socket answers `churchpresenter_query` datagrams with a unicast reply, so an app that asks gets
 * an answer at once. The desk is only advertised while the server is running and client playback is
 * enabled -- there is nothing for a client to drive otherwise.
 */
internal class CompanionDiscovery(private val server: CompanionServer) {
    private val started = AtomicBoolean(false)
    private var job: Job? = null
    private var listener: DatagramSocket? = null

    fun start() {
        if (!started.compareAndSet(false, true)) return
        job = server.scope.launch(Dispatchers.IO) {
            val listen = runCatching {
                DatagramSocket(Constants.SERVER_DISCOVERY_PORT).apply { reuseAddress = true }
            }.getOrNull()
            listener = listen
            while (isActive) {
                if (server.isRunning.value && server.clientPlaybackEnabled) {
                    listen?.let { answerQueries(it) }
                    broadcastPresence()
                }
                delay(2_000)
            }
        }
    }

    fun stop() {
        started.set(false)
        job?.cancel()
        job = null
        listener?.close()
        listener = null
    }

    /** Answers a `churchpresenter_query` datagram with one unicast reply naming this desk. */
    private fun answerQueries(listener: DatagramSocket) {
        runCatching {
            val buffer = ByteArray(512)
            val packet = DatagramPacket(buffer, buffer.size)
            listener.soTimeout = 50
            while (true) {
                listener.receive(packet)
                val query = String(packet.data, packet.offset, packet.length).trim()
                if (query.contains("churchpresenter_query")) {
                    val bytes = presencePayload().toByteArray()
                    listener.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
                }
            }
        }
    }

    private fun broadcastPresence() {
        runCatching {
            DatagramSocket().use { out ->
                out.broadcast = true
                val bytes = presencePayload().toByteArray()
                out.send(
                    DatagramPacket(
                        bytes,
                        bytes.size,
                        InetAddress.getByName("255.255.255.255"),
                        Constants.SERVER_DISCOVERY_PORT,
                    ),
                )
            }
        }
    }

    private fun presencePayload(): String =
        """{"type":"$DISCOVERY_TYPE","host":"${localIpAddress()}","port":${server.currentPort},"name":"ChurchPresenter","playback":true}"""
}
