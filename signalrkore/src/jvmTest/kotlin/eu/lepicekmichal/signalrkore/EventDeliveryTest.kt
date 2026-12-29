package eu.lepicekmichal.signalrkore

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.serializer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class EventDeliveryTest : HubTest() {

    private val busy = CompletableDeferred<Unit>()
    private val release = CompletableDeferred<Unit>()
    private val numbers = Channel<Int>(Channel.UNLIMITED)

    private fun event(number: Int) = """{"type":1,"target":"Event","arguments":[$number]}"""

    private suspend fun HubSession.answerInvokes() {
        while (true) sendMessage("""{"type":3,"invocationId":"${receiveMessage().invocationId}","result":42}""")
    }

    private fun startHubSendingOnFirstConnection(vararg messages: String): Int {
        val connections = AtomicInteger(0)
        return startHub {
            if (connections.incrementAndGet() == 1) sendMessage(*messages)
            else sendMessage(event(10))
            answerInvokes()
        }
    }

    private fun CoroutineScope.launchSlowHandler(connection: HubConnection) =
        launchCollecting(connection.on("Event", Int.serializer())) { (number) ->
            busy.complete(Unit)
            release.await()
            numbers.send(number)
        }

    private suspend fun HubConnection.get() = withTimeout(5.seconds) { invoke("Get", Int.serializer()) }

    private suspend fun nextNumbers(count: Int) = withTimeout(5.seconds) { List(count) { numbers.receive() } }

    @Test
    fun `invoke inside a handler completes when more events arrive`() = runBlocking<Unit> {
        val connection = connection(startHubSendingOnFirstConnection(event(1), event(2), event(3)))
        val job = launchCollecting(connection.on("Event", Int.serializer())) { (number) -> numbers.send(number + connection.get()) }

        connection.start()

        assertEquals(listOf(43, 44, 45), nextNumbers(3))
        job.cancel()
        connection.stop()
    }

    @Test
    fun `busy handler does not block result handlers`() = runBlocking<Unit> {
        val port = startHub {
            sendMessage(event(1), event(2), event(3))
            val get = receiveMessage()
            sendMessage("""{"type":1,"invocationId":"1","target":"Answer","arguments":[]}""")
            val answer = receiveMessage().getValue("result")
            sendMessage("""{"type":3,"invocationId":"${get.invocationId}","result":$answer}""")
            ignoreMessages()
        }
        val connection = connection(port)
        connection.on("Answer", Int.serializer()) { 42 }
        val job = launchCollecting(connection.on("Event", Int.serializer())) { (number) ->
            if (number == 1) numbers.send(connection.get())
        }

        connection.start()

        assertEquals(listOf(42), nextNumbers(1))
        job.cancel()
        connection.stop()
    }

    @Test
    fun `events are delivered in order to a slow handler`() = runBlocking<Unit> {
        val events = List(1_000) { event(it) }
        val connection = connection(startHubSendingOnFirstConnection(*events.toTypedArray()))
        val job = launchSlowHandler(connection)

        connection.start()
        connection.get()
        release.complete(Unit)

        assertEquals(List(1_000) { it }, nextNumbers(1_000))
        assertEquals(HubConnectionState.CONNECTED, connection.connectionState.value)
        job.cancel()
        connection.stop()
    }

    @Test
    fun `slow handler does not block other handlers of the same event`() = runBlocking<Unit> {
        val connection = connection(startHubSendingOnFirstConnection(event(1), event(2), event(3)))
        val slow = launchCollecting(connection.on("Event", Int.serializer())) { release.await() }
        val fast = launchCollecting(connection.on("Event", Int.serializer())) { numbers.send(it.arg1) }

        connection.start()

        assertEquals(listOf(1, 2, 3), nextNumbers(3))
        slow.cancel()
        fast.cancel()
        connection.stop()
    }

    @Test
    fun `cancelled slow handler receives nothing more`() = runBlocking<Unit> {
        val connection = connection(startHubSendingOnFirstConnection(event(1), event(2), event(3)))
        val job = launchSlowHandler(connection)

        connection.start()
        connection.get()
        withTimeout(5.seconds) {
            busy.await()
            job.cancelAndJoin()
        }
        release.complete(Unit)
        connection.get()

        assertTrue(numbers.tryReceive().isFailure)
        connection.stop()
    }

    @Test
    fun `handler does not receive events from before it was registered`() = runBlocking<Unit> {
        val port = startHub {
            sendMessage(event(1))
            repeat(2) { sendMessage("""{"type":3,"invocationId":"${receiveMessage().invocationId}","result":42}""", event(2)) }
            ignoreMessages()
        }
        val connection = connection(port)

        connection.start()
        connection.get()
        delay(100)
        val job = launchCollecting(connection.on("Event", Int.serializer())) { (number) -> numbers.send(number) }
        connection.get()

        assertEquals(listOf(2), nextNumbers(1))
        assertTrue(numbers.tryReceive().isFailure)
        job.cancel()
        connection.stop()
    }

    @Test
    fun `events received before server closes the connection are delivered`() = runBlocking<Unit> {
        val connection = connection(startHubSendingOnFirstConnection(event(1), event(2), event(3), """{"type":7}"""))
        val job = launchSlowHandler(connection)

        connection.start()
        connection.awaitState(HubConnectionState.DISCONNECTED)
        release.complete(Unit)

        assertEquals(listOf(1, 2, 3), nextNumbers(3))
        job.cancel()
    }

    @Test
    fun `undelivered events are dropped after stop`() = runBlocking<Unit> {
        val connection = connection(startHubSendingOnFirstConnection(event(1), event(2), event(3)))
        val job = launchSlowHandler(connection)

        connection.start()
        withTimeout(5.seconds) { busy.await() }
        connection.get()
        connection.stop()
        connection.start()
        connection.get()
        release.complete(Unit)

        assertEquals(listOf(1, 10), nextNumbers(2))
        job.cancel()
        connection.stop()
    }

    @Test
    fun `undelivered events are dropped after reconnect`() = runBlocking<Unit> {
        val port = startHubSendingOnFirstConnection(event(1), event(2), event(3), """{"type":7,"allowReconnect":true}""")
        val connection = connection(port) { automaticReconnect = AutomaticReconnect.Custom { _, _ -> 10L } }
        val job = launchSlowHandler(connection)

        connection.start()
        withTimeout(5.seconds) { busy.await() }
        connection.awaitState(HubConnectionState.RECONNECTING)
        connection.awaitState(HubConnectionState.CONNECTED)
        connection.get()
        release.complete(Unit)

        assertEquals(listOf(1, 10), nextNumbers(2))
        job.cancel()
        connection.stop()
    }
}
