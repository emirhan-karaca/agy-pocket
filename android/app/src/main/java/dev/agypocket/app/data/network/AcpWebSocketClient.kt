package dev.agypocket.app.data.network

import dev.agypocket.app.data.model.ConnectionConfig
import dev.agypocket.app.data.model.ConnectionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class AcpWebSocketClient(
    private val scope: CoroutineScope,
    private val getLastSeq: () -> Long,
    private val onStatusChange: (ConnectionStatus, String?) -> Unit,
    private val onFrame: (ParsedBridgeFrame) -> Unit
) {
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val lock = Any()

    @Volatile
    private var activeConfig: ConnectionConfig? = null

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var currentStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED

    private val shouldStayConnected = AtomicBoolean(false)
    private val reconnectAttempt = AtomicInteger(0)
    private var reconnectJob: Job? = null
    private var heartbeatJob: Job? = null

    fun connect(config: ConnectionConfig, forceRestart: Boolean = false) {
        if (!config.isConfigured) {
            updateStatus(ConnectionStatus.DISCONNECTED, "Bağlantı yapılandırılmadı")
            return
        }
        synchronized(lock) {
            if (!forceRestart &&
                activeConfig == config &&
                webSocket != null &&
                (currentStatus == ConnectionStatus.CONNECTED || currentStatus == ConnectionStatus.CONNECTING)
            ) {
                // Already connected or connecting to the exact same bridge; avoid churn.
                return
            }
            activeConfig = config
            shouldStayConnected.set(true)
            reconnectAttempt.set(0)
            reconnectJob?.cancel()
            reconnectJob = null
            openSocketLocked(config, isReconnect = false)
        }
    }

    fun disconnect() {
        val old: WebSocket?
        synchronized(lock) {
            shouldStayConnected.set(false)
            reconnectJob?.cancel()
            reconnectJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            old = webSocket
            webSocket = null
        }
        old?.close(1000, "User disconnected")
        updateStatus(ConnectionStatus.DISCONNECTED, null)
    }

    fun send(text: String): Boolean {
        return webSocket?.send(text) ?: false
    }

    private fun openSocketLocked(config: ConnectionConfig, isReconnect: Boolean) {
        val previous = webSocket
        webSocket = null
        // Canceling `previous` fires onFailure/onClosed asynchronously; the `ws !== webSocket`
        // guard inside the listener guarantees stale sockets NEVER trigger a reconnect loop.
        previous?.cancel()

        updateStatus(
            if (isReconnect) ConnectionStatus.RECONNECTING else ConnectionStatus.CONNECTING,
            null
        )

        val url = config.wsUrl(getLastSeq())
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${config.token}")
            .build()

        val created = okHttp.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) {
                    ws.cancel()
                    return
                }
                reconnectAttempt.set(0)
                updateStatus(ConnectionStatus.CONNECTED, null)
                startHeartbeat()
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (ws !== webSocket) return
                val frame = AcpJsonRpc.parseFrame(text)
                onFrame(frame)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                ws.close(code, reason)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                synchronized(lock) {
                    if (ws !== webSocket) return
                    webSocket = null
                    heartbeatJob?.cancel()
                    heartbeatJob = null
                }
                if (shouldStayConnected.get()) {
                    scheduleReconnect("Köprü bağlantısı kapandı")
                } else {
                    updateStatus(ConnectionStatus.DISCONNECTED, null)
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                synchronized(lock) {
                    if (ws !== webSocket) return
                    webSocket = null
                    heartbeatJob?.cancel()
                    heartbeatJob = null
                }
                val httpCode = response?.code
                if (httpCode == 401 || httpCode == 403) {
                    shouldStayConnected.set(false)
                    updateStatus(
                        ConnectionStatus.AUTH_ERROR,
                        "Eşleştirme anahtarı geçersiz. Yeniden eşleştirin."
                    )
                    return
                }
                if (shouldStayConnected.get()) {
                    scheduleReconnect("Köprüye ulaşılamıyor")
                } else {
                    updateStatus(ConnectionStatus.ERROR, t.message)
                }
            }
        })
        webSocket = created
    }

    private fun updateStatus(status: ConnectionStatus, detail: String?) {
        currentStatus = status
        onStatusChange(status, detail)
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && shouldStayConnected.get()) {
                delay(30_000)
                send(AcpJsonRpc.buildPing())
            }
        }
    }

    private fun scheduleReconnect(reason: String) {
        val cfg = activeConfig ?: return
        val attempt = reconnectAttempt.incrementAndGet()
        val delayMs = (2000L shl (attempt - 1).coerceAtMost(3)).coerceAtMost(15_000L)
        updateStatus(ConnectionStatus.RECONNECTING, reason)
        synchronized(lock) {
            reconnectJob?.cancel()
            reconnectJob = scope.launch {
                delay(delayMs)
                synchronized(lock) {
                    if (shouldStayConnected.get() && webSocket == null) {
                        openSocketLocked(cfg, isReconnect = true)
                    }
                }
            }
        }
    }
}
