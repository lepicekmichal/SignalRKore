package eu.lepicekmichal.signalrkore

import io.ktor.client.HttpClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class HttpHubConnectionBuilder(private val url: String) {

    /**
     * The transports the [eu.lepicekmichal.signalrkore.HubConnection] may use. They are tried in the order the server offers them,
     * falling back to the next one when a transport fails to start.
     */
    var transports: Set<TransportEnum> = TransportEnum.entries.toSet()

    /**
     * The [HttpClient] to be used by the [eu.lepicekmichal.signalrkore.HubConnection]
     */
    var httpClient: HttpClient? = null

    /**
     * The [HubProtocol] to be used by the [eu.lepicekmichal.signalrkore.HubConnection]. Defaults to [JsonHubProtocol];
     * set `JsonHubProtocol(json)` to encode payloads with a custom Json instance.
     */
    lateinit var protocol: HubProtocol

    /**
     * Boolean indicating if the [eu.lepicekmichal.signalrkore.HubConnection] should skip the negotiate step
     */
    var skipNegotiate: Boolean = false

    /**
     * The access token provider to be used by the [eu.lepicekmichal.signalrkore.HubConnection].
     * Called for every connection attempt, and by Server-Sent Events and Long Polling before every HTTP request.
     */
    var accessTokenProvider: (suspend () -> String)? = null

    /**
     * The duration that the [eu.lepicekmichal.signalrkore.HubConnection] should wait for a Handshake Response from the server
     */
    var handshakeResponseTimeout: Duration = 10.seconds

    /**
     * A Map representing the collection of Headers that the [eu.lepicekmichal.signalrkore.HubConnection] should send.
     */
    var headers: MutableMap<String, String> = HashMap()

    /**
     * Custom logger using [eu.lepicekmichal.signalrkore.Logger].
     */
    var logger: Logger = Logger { _, _, _ -> }

    /**
     * Defines whether and how to automatically reconnect on close
     */
    var automaticReconnect: AutomaticReconnect = AutomaticReconnect.Inactive

    /**
     * Sets serverTimeout for the HubConnection
     * defaults to 30 seconds
     */
    var serverTimeout: Duration = DEFAULT_SERVER_TIMEOUT.milliseconds

    /**
     * Sets keepAliveInternval for the HubConnection
     * defaults to 15 seconds
     */
    var keepAliveInterval: Duration = DEFAULT_KEEP_ALIVE_INTERVAL.milliseconds

    /**
     * @return A new instance of [eu.lepicekmichal.signalrkore.HubConnection].
     */
    fun build(): HubConnection = HubConnection(
        url = url,
        skipNegotiate = skipNegotiate,
        automaticReconnect = automaticReconnect,
        httpClient = httpClient,
        protocol = if (::protocol.isInitialized) protocol else JsonHubProtocol(),
        handshakeResponseTimeout = handshakeResponseTimeout,
        headers = headers,
        accessTokenProvider = accessTokenProvider,
        transports = transports,
        logger = logger,
        serverTimeout = serverTimeout,
        keepAliveInterval = keepAliveInterval,
    )

    companion object {
        private const val DEFAULT_SERVER_TIMEOUT = 30 * 1000L
        private const val DEFAULT_KEEP_ALIVE_INTERVAL = 15 * 1000L
    }
}