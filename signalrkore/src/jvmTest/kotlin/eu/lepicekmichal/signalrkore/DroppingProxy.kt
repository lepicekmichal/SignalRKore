package eu.lepicekmichal.signalrkore

import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class DroppingProxy(private val targetPort: Int, private val dropAfter: String) : Closeable {

    private val loopback = InetAddress.getByName("127.0.0.1")
    private val server = ServerSocket(0, 50, loopback)
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val dropped = AtomicBoolean(false)

    val port: Int = server.localPort

    init {
        inBackground {
            while (true) {
                val client = server.accept().also { sockets += it }
                val target = Socket(loopback, targetPort).also { sockets += it }
                inBackground { target.use { forward(client, target) } }
                inBackground { forward(target, client) { dropAfter in it && dropped.compareAndSet(false, true) } }
            }
        }
    }

    private fun forward(from: Socket, to: Socket, endAfter: (String) -> Boolean = { false }) {
        val buffer = ByteArray(8192)
        while (true) {
            val count = from.getInputStream().read(buffer)
            if (count == -1) break
            to.getOutputStream().write(buffer, 0, count)
            if (endAfter(String(buffer, 0, count, Charsets.ISO_8859_1))) break
        }
        to.shutdownOutput()
    }

    private fun inBackground(block: () -> Unit) {
        thread(isDaemon = true) {
            try {
                block()
            } catch (_: IOException) {
            }
        }
    }

    override fun close() {
        server.close()
        sockets.forEach { it.close() }
    }
}
