package eu.lepicekmichal.signalrkore

import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.serializer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.seconds

class AccessTokenTest : HubTest() {

    private val httpTransports = listOf("LongPolling", "ServerSentEvents")

    private suspend fun HubConnection.echo() = withTimeout(5.seconds) { invoke("Echo", String.serializer()) }

    @Test
    fun `access token is requested before every http request`() = runBlocking<Unit> {
        httpTransports.forEach { transport ->
            val hub = HttpHub()
            val tokens = AtomicInteger(0)
            val connection = connection(startHttpHub(transport, hub)) {
                accessTokenProvider = { "token-${tokens.incrementAndGet()}" }
            }
            val answering = launch { hub.answerInvocations() }

            connection.start()
            repeat(3) { connection.echo() }
            withTimeout(5.seconds) { while (hub.requests.size < tokens.get() - 1) delay(10) }
            connection.stop()
            answering.cancel()

            val expected = (2..tokens.get()).map { "token-$it" }
            assertEquals(expected.sorted(), hub.requests.toList().map { it.accessToken.orEmpty() }.sorted(), transport)
            stopServer()
        }
    }

    @Test
    fun `access token from negotiate redirect is used until reconnect`() = runBlocking<Unit> {
        httpTransports.forEach { transport ->
            val hub = HttpHub()
            val tokens = AtomicInteger(0)
            val connection = connection(startHttpHub(transport, hub), path = "/redirecting") {
                accessTokenProvider = { "token-${tokens.incrementAndGet()}" }
                automaticReconnect = AutomaticReconnect.Custom { retries, _ -> if (retries == 0) 10L else null }
            }
            val answering = launch { hub.answerInvocations() }

            connection.start()
            repeat(3) { connection.echo() }
            assertEquals(1, tokens.get(), transport)
            assertEquals(setOf("redirected"), hub.requests.toList().map { it.accessToken }.toSet(), transport)

            hub.sendMessage("""{"type":7,"allowReconnect":true}""")
            withTimeout(5.seconds) { while (hub.redirects.size < 2) delay(10) }
            assertEquals(listOf("token-1", "token-2"), hub.redirects.toList().map { it.accessToken }, transport)

            connection.stop()
            answering.cancel()
            stopServer()
        }
    }

    @Test
    fun `access token provider failure while sending closes the connection`() = runBlocking<Unit> {
        httpTransports.forEach { transport ->
            val failing = AtomicBoolean(false)
            val connection = connection(startHttpHub(transport)) {
                accessTokenProvider = { if (failing.get()) throw IllegalStateException("no token") else "token" }
            }

            connection.start()
            failing.set(true)
            val ex = assertFailsWith<ConnectionClosedException>(transport) { connection.echo() }

            assertEquals("no token", ex.cause?.message, transport)
            connection.awaitState(HubConnectionState.DISCONNECTED)
            stopServer()
        }
    }

    @Test
    fun `access token provider failure while polling closes the connection`() = runBlocking<Unit> {
        listOf<suspend () -> String>(
            { throw IllegalStateException("no token") },
            { throw HttpRequestTimeoutException("http://localhost/token", 1L) },
            { withTimeout(1) { awaitCancellation() } },
        ).forEach { fail ->
            val hub = HttpHub()
            val failing = AtomicBoolean(false)
            val connection = connection(startHttpHub("LongPolling", hub)) {
                accessTokenProvider = { if (failing.get()) fail() else "token" }
            }

            connection.start()
            failing.set(true)
            hub.sendMessage("""{"type":6}""")

            connection.awaitState(HubConnectionState.DISCONNECTED)
            stopServer()
        }
    }

    @Test
    fun `access token provider failure while stopping does not fail stop`() = runBlocking<Unit> {
        val failing = AtomicBoolean(false)
        val connection = connection(startHttpHub("LongPolling")) {
            accessTokenProvider = { if (failing.get()) throw IllegalStateException("no token") else "token" }
        }

        connection.start()
        failing.set(true)
        connection.stop()

        assertEquals(HubConnectionState.DISCONNECTED, connection.connectionState.value)
        awaitLog { it.severity == Logger.Severity.WARNING && it.message.contains("Failed to stop transport") }
    }

    @Test
    fun `access token provider failure while polling triggers reconnect`() = runBlocking<Unit> {
        val hub = HttpHub()
        val failing = AtomicBoolean(false)
        val connection = connection(startHttpHub("LongPolling", hub)) {
            accessTokenProvider = { if (failing.get()) throw IllegalStateException("no token") else "token" }
            automaticReconnect = AutomaticReconnect.Custom { _, _ ->
                failing.set(false)
                10L
            }
        }

        connection.start()
        failing.set(true)
        hub.sendMessage("""{"type":6}""")

        withTimeout(5.seconds) { while (hub.negotiations.get() < 2) delay(10) }
        connection.stop()
    }
}
