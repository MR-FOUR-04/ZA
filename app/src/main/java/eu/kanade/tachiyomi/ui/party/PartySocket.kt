package eu.kanade.tachiyomi.ui.party

import eu.kanade.tachiyomi.data.backend.VersePartyApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.math.min
import kotlin.random.Random

/** One server WS event: {seq, serverTs, actorId, type, payload}. */
data class PartySocketEvent(
    val seq: Long,
    val serverTs: Long,
    val actorId: String?,
    val type: String,
    val payload: JsonObject,
)

/**
 * Party WebSocket transport (GET /party/:code/ws, Bearer).
 *
 * Reconnects with exponential backoff 0.5s -> 30s cap, +-20%
 * jitter. The backend does not replay missed events on the
 * socket; the manager runs one state poll after each connect
 * to recover them via its cursors. OkHttp protocol ping is
 * 20s (client built in [VersePartyApi]); an app-level ping every
 * 10s measures RTT and feeds a min-RTT clock-offset filter:
 * offset = serverTs - midpoint(t0, t1), keeping the offset of
 * the lowest-RTT sample in the last 10 — the sample least
 * distorted by queueing delay. Guests extrapolate host position
 * with deviceNow + offset, which is what makes sub-second
 * (120/600ms band) correction meaningful.
 *
 * The manager owns fallback policy: after 3 consecutive failed
 * attempts it pauses this socket, polls HTTP, and retries WS
 * after 1 minute. Parsing is tolerant: unknown fields/types are
 * ignored, payload defaults to empty.
 */
class PartySocket(
    private val api: VersePartyApi,
    private val scope: CoroutineScope,
    private val json: Json,
    private val onEvent: (PartySocketEvent) -> Unit,
) {
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _consecutiveFailures = MutableStateFlow(0)
    val consecutiveFailures: StateFlow<Int> = _consecutiveFailures.asStateFlow()

    private val _rttMs = MutableStateFlow<Long?>(null)
    val rttMs: StateFlow<Long?> = _rttMs.asStateFlow()

    /** serverClock - deviceClock estimate (min-RTT filtered). */
    private val _clockOffsetMs = MutableStateFlow(0L)
    val clockOffsetMs: StateFlow<Long> = _clockOffsetMs.asStateFlow()

    private var job: Job? = null
    private var socket: WebSocket? = null
    private var code: String? = null
    private var adultAllowed: Boolean = false
    private var lastSeqProvider: () -> Long = { 0L }
    private val clockSamples = ArrayDeque<Pair<Long, Long>>() // rtt to offset

    /** Device time the last app ping was sent. The backend pong
     * is {type:"pong", serverTs, payload:{}} with no t0 echo, so
     * RTT/offset must be measured against this local stamp. */
    @Volatile
    private var lastPingSentMs = 0L

    val isConnected: Boolean get() = _connected.value

    fun start(code: String, adultAllowed: Boolean, lastSeqProvider: () -> Long) {
        if (this.code == code && job?.isActive == true) {
            this.adultAllowed = adultAllowed
            this.lastSeqProvider = lastSeqProvider
            return
        }
        stop()
        this.code = code
        this.adultAllowed = adultAllowed
        this.lastSeqProvider = lastSeqProvider
        _consecutiveFailures.value = 0
        job = scope.launch { connectLoop(code) }
    }

    fun stop() {
        job?.cancel()
        job = null
        socket?.close(CLOSE_NORMAL, null)
        socket = null
        code = null
        _connected.value = false
    }

    /** Sends {type, payload}; false when not connected. */
    fun send(type: String, payload: JsonObject): Boolean {
        val ws = socket ?: return false
        if (!_connected.value) return false
        val envelope = buildJsonObject {
            put("type", type)
            put("payload", payload)
        }
        return ws.send(json.encodeToString(JsonObject.serializer(), envelope))
    }

    private suspend fun connectLoop(code: String) {
        var backoffMs = INITIAL_BACKOFF_MS
        while (true) {
            val closed = CompletableDeferred<Boolean>()
            val request = try {
                api.webSocketRequest(code, adultAllowed, lastSeqProvider())
            } catch (_: Exception) {
                null
            }
            if (request == null) {
                registerFailure()
                delay(jitter(backoffMs))
                backoffMs = min(backoffMs * 2, MAX_BACKOFF_MS)
                continue
            }
            var pingJob: Job? = null
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    socket = webSocket
                    _connected.value = true
                    _consecutiveFailures.value = 0
                    pingJob = scope.launch {
                        while (true) {
                            sendPing(webSocket)
                            delay(PING_INTERVAL_MS)
                        }
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleMessage(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(CLOSE_NORMAL, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    // 4403 = backend revalidation refused us
                    // (kicked / adult tier / room ended): terminal
                    // for this socket, never reconnect-hammer.
                    // The manager's poll surfaces the terminal UI.
                    if (!closed.isCompleted) {
                        closed.complete(
                            code == CLOSE_NORMAL || code == CLOSE_FORBIDDEN,
                        )
                    }
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    t: Throwable,
                    response: Response?,
                ) {
                    if (!closed.isCompleted) closed.complete(false)
                }
            }
            socket = api.webSocketClient.newWebSocket(request, listener)
            val cleanClose = try {
                closed.await()
            } finally {
                pingJob?.cancel()
                _connected.value = false
                socket = null
            }
            if (this.code != code) return
            if (cleanClose) {
                // Server-initiated clean close (room ended/kicked
                // surfaces via HTTP terminal handling): do not
                // hammer reconnects; manager restarts if needed.
                return
            }
            registerFailure()
            delay(jitter(backoffMs))
            backoffMs = min(backoffMs * 2, MAX_BACKOFF_MS)
        }
    }

    private fun registerFailure() {
        _consecutiveFailures.value += 1
    }

    private fun jitter(backoffMs: Long): Long {
        val spread = (backoffMs * 0.2).toLong()
        return backoffMs + Random.nextLong(-spread, spread + 1)
    }

    private fun sendPing(webSocket: WebSocket) {
        val t0 = System.currentTimeMillis()
        lastPingSentMs = t0
        val envelope = buildJsonObject {
            put("type", "ping")
            put("t0", t0)
            put("payload", buildJsonObject { put("t0", t0) })
        }
        webSocket.send(json.encodeToString(JsonObject.serializer(), envelope))
    }

    private fun handleMessage(text: String) {
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            return
        }
        val type = root["type"]?.jsonPrimitive?.contentOrNull ?: return
        val payload = root["payload"] as? JsonObject ?: JsonObject(emptyMap())
        val serverTs = root["serverTs"]?.jsonPrimitive?.longOrNull
            ?: payload["serverTs"]?.jsonPrimitive?.longOrNull
            ?: 0L
        if (type == "pong") {
            val t0 = payload["t0"]?.jsonPrimitive?.longOrNull
                ?: root["t0"]?.jsonPrimitive?.longOrNull
                ?: lastPingSentMs.takeIf { it > 0L }
            if (t0 != null && serverTs > 0L) {
                val t1 = System.currentTimeMillis()
                val rtt = (t1 - t0).coerceAtLeast(0L)
                val offset = serverTs - (t0 + t1) / 2
                clockSamples.addLast(rtt to offset)
                while (clockSamples.size > MAX_CLOCK_SAMPLES) {
                    clockSamples.removeFirst()
                }
                val best = clockSamples.minByOrNull { it.first }
                if (best != null) {
                    _rttMs.value = best.first
                    _clockOffsetMs.value = best.second
                }
            }
            return
        }
        onEvent(
            PartySocketEvent(
                seq = root["seq"]?.jsonPrimitive?.longOrNull ?: 0L,
                serverTs = serverTs,
                actorId = root["actorId"]?.jsonPrimitive?.contentOrNull,
                type = type,
                payload = payload,
            ),
        )
    }

    private companion object {
        const val CLOSE_NORMAL = 1000
        const val CLOSE_FORBIDDEN = 4403
        const val PING_INTERVAL_MS = 10_000L
        const val INITIAL_BACKOFF_MS = 500L
        const val MAX_BACKOFF_MS = 30_000L
        const val MAX_CLOCK_SAMPLES = 10
    }
}
