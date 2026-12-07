package dev.agypocket.app.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.agypocket.app.data.local.LocalAgyRuntime
import dev.agypocket.app.data.model.AdbStatusResponse
import dev.agypocket.app.data.model.AttachedImage
import dev.agypocket.app.data.model.BridgeStatusInfo
import dev.agypocket.app.data.model.ChatMessage
import dev.agypocket.app.data.model.ChatSessionSummary
import dev.agypocket.app.data.model.ConnectionConfig
import dev.agypocket.app.data.model.ConnectionStatus
import dev.agypocket.app.data.model.DebugLogEntry
import dev.agypocket.app.data.model.DefaultAntigravityOptions
import dev.agypocket.app.data.model.FileContentResponse
import dev.agypocket.app.data.model.FileEntry
import dev.agypocket.app.data.model.GitDiffResponse
import dev.agypocket.app.data.model.GitStatusResponse
import dev.agypocket.app.data.model.LocalPermissionPreset
import dev.agypocket.app.data.model.MessageRole
import dev.agypocket.app.data.model.PendingPermission
import dev.agypocket.app.data.model.ReplayStats
import dev.agypocket.app.data.model.SessionConfigOption
import dev.agypocket.app.data.model.StoredChatMessage
import dev.agypocket.app.data.model.StoredChatSession
import dev.agypocket.app.data.model.ToolCallItem
import dev.agypocket.app.data.model.WorkspaceInfo
import dev.agypocket.app.data.network.AcpJsonRpc
import dev.agypocket.app.data.network.AcpWebSocketClient
import dev.agypocket.app.data.network.BridgeApiClient
import dev.agypocket.app.data.network.HealthProbe
import dev.agypocket.app.data.network.ParsedBridgeFrame
import dev.agypocket.app.data.storage.ChatHistoryStore
import dev.agypocket.app.data.storage.SecureStore
import dev.agypocket.app.util.WebPreviewHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

enum class RuntimeMode {
    EMBEDDED,
    BRIDGE
}

class AgentRepository(
    context: Context,
    private val store: SecureStore,
    private val api: BridgeApiClient = BridgeApiClient()
) {
    private val appContext = context.applicationContext
    private val historyStore = ChatHistoryStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rpcIdCounter = AtomicLong(1)
    private val debugLogIdCounter = AtomicLong(1)

    // Streaming delta batching (~40ms) to avoid re-parsing Markdown on every single token
    private val streamLock = Any()
    private val pendingTextDelta = StringBuilder()
    private val pendingThoughtDelta = StringBuilder()
    private var streamFlushJob: Job? = null

    private val localRuntime: LocalAgyRuntime = LocalAgyRuntime(
        context = appContext,
        scope = scope,
        onAcpPayload = ::handleAcpPayload,
        onStateChanged = { running, err ->
            if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
                _bridgeStatus.update {
                    it.copy(
                        acpRunning = running,
                        mode = "dahili",
                        deviceName = "Dahili Antigravity",
                        workspaceRoot = localRuntime.projectsDir.absolutePath,
                        lastError = err
                    )
                }
                if (running) {
                    _connectionStatus.value = ConnectionStatus.CONNECTED
                    _statusDetail.value = null
                    onTransportConnected()
                } else {
                    _connectionStatus.value = if (err != null) ConnectionStatus.ERROR else ConnectionStatus.DISCONNECTED
                    _statusDetail.value = err
                }
            }
        },
        onLog = { line ->
            appendDebugLog(line)
        }
    )

    val isEmbeddedBinaryAvailable: Boolean
        get() = localRuntime.isEmbeddedBinaryAvailable()

    private val initialMode: RuntimeMode = when (store.loadRuntimeMode()) {
        "BRIDGE" -> RuntimeMode.BRIDGE
        "EMBEDDED" -> if (localRuntime.isEmbeddedBinaryAvailable()) RuntimeMode.EMBEDDED else RuntimeMode.BRIDGE
        else -> if (localRuntime.isEmbeddedBinaryAvailable()) RuntimeMode.EMBEDDED else RuntimeMode.BRIDGE
    }

    private val _runtimeMode = MutableStateFlow(initialMode)
    val runtimeMode: StateFlow<RuntimeMode> = _runtimeMode.asStateFlow()

    private val _embeddedOnboarded = MutableStateFlow(
        store.isEmbeddedOnboarded() || localRuntime.hasCachedCredentials(store.loadGeminiApiKey())
    )
    val embeddedOnboarded: StateFlow<Boolean> = _embeddedOnboarded.asStateFlow()

    private val _authRequired = MutableStateFlow(false)
    val authRequired: StateFlow<Boolean> = _authRequired.asStateFlow()

    private val _config = MutableStateFlow(store.loadConfig())
    val config: StateFlow<ConnectionConfig> = _config.asStateFlow()

    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _statusDetail = MutableStateFlow<String?>(null)
    val statusDetail: StateFlow<String?> = _statusDetail.asStateFlow()

    private val _bridgeStatus = MutableStateFlow(BridgeStatusInfo())
    val bridgeStatus: StateFlow<BridgeStatusInfo> = _bridgeStatus.asStateFlow()

    private val _replayStats = MutableStateFlow(ReplayStats(lastSeq = store.loadLastSeq()))
    val replayStats: StateFlow<ReplayStats> = _replayStats.asStateFlow()

    private val _workspaces = MutableStateFlow<List<WorkspaceInfo>>(emptyList())
    val workspaces: StateFlow<List<WorkspaceInfo>> = _workspaces.asStateFlow()

    private val _selectedWorkspace = MutableStateFlow(
        store.loadSelectedWorkspace() ?: localRuntime.defaultWorkspaceDir.absolutePath
    )
    val selectedWorkspace: StateFlow<String?> = _selectedWorkspace.asStateFlow()

    private val _sessionId = MutableStateFlow<String?>(null)
    val sessionId: StateFlow<String?> = _sessionId.asStateFlow()

    private val _configOptions = MutableStateFlow(
        listOf(
            DefaultAntigravityOptions.defaultModelOption(store.loadPreferredModel()),
            DefaultAntigravityOptions.defaultThinkingOption(store.loadPreferredThinking())
        )
    )
    val configOptions: StateFlow<List<SessionConfigOption>> = _configOptions.asStateFlow()

    private val initialPermissionPreset = LocalPermissionPreset.fromId(store.loadPermissionPreset())
    private val _permissionPreset = MutableStateFlow(initialPermissionPreset)
    val permissionPreset: StateFlow<LocalPermissionPreset> = _permissionPreset.asStateFlow()

    private val _allowNonWorkspaceAccess = MutableStateFlow(
        store.loadAllowNonWorkspaceAccess() ?: initialPermissionPreset.defaultAllowNonWorkspace
    )
    val allowNonWorkspaceAccess: StateFlow<Boolean> = _allowNonWorkspaceAccess.asStateFlow()

    private val _isTurnActive = MutableStateFlow(false)
    val isTurnActive: StateFlow<Boolean> = _isTurnActive.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _activeHistoryId = MutableStateFlow(UUID.randomUUID().toString())
    val activeHistoryId: StateFlow<String> = _activeHistoryId.asStateFlow()

    private val _savedSessions = MutableStateFlow<List<ChatSessionSummary>>(emptyList())
    val savedSessions: StateFlow<List<ChatSessionSummary>> = _savedSessions.asStateFlow()

    private val _pendingAttachments = MutableStateFlow<List<AttachedImage>>(emptyList())
    val pendingAttachments: StateFlow<List<AttachedImage>> = _pendingAttachments.asStateFlow()

    // Built-in Web Preview Browser & auto-detected dev-server URLs
    private val _detectedWebUrls = MutableStateFlow<List<String>>(emptyList())
    val detectedWebUrls: StateFlow<List<String>> = _detectedWebUrls.asStateFlow()

    private val _webPreviewUrl = MutableStateFlow("http://127.0.0.1:3000")
    val webPreviewUrl: StateFlow<String> = _webPreviewUrl.asStateFlow()

    private val _webPreviewHtml = MutableStateFlow<Pair<String, String>?>(null)
    val webPreviewHtml: StateFlow<Pair<String, String>?> = _webPreviewHtml.asStateFlow()

    private val _pendingPermissions = MutableStateFlow<List<PendingPermission>>(emptyList())
    val pendingPermissions: StateFlow<List<PendingPermission>> = _pendingPermissions.asStateFlow()

    private val _gitStatus = MutableStateFlow<GitStatusResponse?>(null)
    val gitStatus: StateFlow<GitStatusResponse?> = _gitStatus.asStateFlow()

    private val _gitDiff = MutableStateFlow<GitDiffResponse?>(null)
    val gitDiff: StateFlow<GitDiffResponse?> = _gitDiff.asStateFlow()

    private val _currentDirPath = MutableStateFlow("")
    val currentDirPath: StateFlow<String> = _currentDirPath.asStateFlow()

    private val _fileEntries = MutableStateFlow<List<FileEntry>>(emptyList())
    val fileEntries: StateFlow<List<FileEntry>> = _fileEntries.asStateFlow()

    private val _openFile = MutableStateFlow<FileContentResponse?>(null)
    val openFile: StateFlow<FileContentResponse?> = _openFile.asStateFlow()

    private val _explorerError = MutableStateFlow<String?>(null)
    val explorerError: StateFlow<String?> = _explorerError.asStateFlow()

    private val _apkInstallingPath = MutableStateFlow<String?>(null)
    val apkInstallingPath: StateFlow<String?> = _apkInstallingPath.asStateFlow()

    // On-device Android SDK & Self-ADB state (Bridge mode: Termux / AVF Debian)
    private val _adbStatus = MutableStateFlow<AdbStatusResponse?>(null)
    val adbStatus: StateFlow<AdbStatusResponse?> = _adbStatus.asStateFlow()

    private val _adbBusy = MutableStateFlow(false)
    val adbBusy: StateFlow<Boolean> = _adbBusy.asStateFlow()

    private val _adbMessage = MutableStateFlow<String?>(null)
    val adbMessage: StateFlow<String?> = _adbMessage.asStateFlow()

    // In-app Google Login (`libagy.so acp --login`) live state
    private val _loginOutput = MutableStateFlow("")
    val loginOutput: StateFlow<String> = _loginOutput.asStateFlow()

    private val _detectedLoginUrl = MutableStateFlow<String?>(null)
    val detectedLoginUrl: StateFlow<String?> = _detectedLoginUrl.asStateFlow()

    private val _isLoginRunning = MutableStateFlow(false)
    val isLoginRunning: StateFlow<Boolean> = _isLoginRunning.asStateFlow()

    // Built-in Mini-Terminal + live ACP debug logs
    private val _terminalOutput = MutableStateFlow("AgyPocket Dahili Terminal hazır. 'agy --version' veya herhangi bir kabuk komutu yazabilirsiniz.\n")
    val terminalOutput: StateFlow<String> = _terminalOutput.asStateFlow()

    private val _debugLogs = MutableStateFlow<List<DebugLogEntry>>(emptyList())
    val debugLogs: StateFlow<List<DebugLogEntry>> = _debugLogs.asStateFlow()

    init {
        scope.launch {
            _savedSessions.value = historyStore.loadAll().map { it.toSummary() }
        }
    }

    @Volatile
    private var initRequestId: Long = -1L

    @Volatile
    private var sessionNewRequestId: Long = -1L

    @Volatile
    private var activePromptRequestId: Long = -1L

    @Volatile
    private var lastConfigSetRequestId: Long = -1L

    private val wsClient = AcpWebSocketClient(
        scope = scope,
        getLastSeq = { _replayStats.value.lastSeq },
        onStatusChange = { status, detail ->
            if (_runtimeMode.value == RuntimeMode.BRIDGE) {
                _connectionStatus.value = status
                _statusDetail.value = detail
                if (status == ConnectionStatus.CONNECTED) {
                    onTransportConnected()
                }
            }
        },
        onFrame = ::handleBridgeFrame
    )

    fun isReadyForMainApp(): Boolean = when (_runtimeMode.value) {
        RuntimeMode.EMBEDDED -> _embeddedOnboarded.value && isEmbeddedBinaryAvailable
        RuntimeMode.BRIDGE -> _config.value.isConfigured
    }

    fun switchToEmbeddedMode() {
        wsClient.disconnect()
        _runtimeMode.value = RuntimeMode.EMBEDDED
        store.saveRuntimeMode("EMBEDDED")
        if (_selectedWorkspace.value.isNullOrBlank() ||
            !java.io.File(_selectedWorkspace.value.orEmpty()).isDirectory
        ) {
            val def = localRuntime.defaultWorkspaceDir.absolutePath
            _selectedWorkspace.value = def
            store.saveSelectedWorkspace(def)
        }
        _workspaces.value = localRuntime.listWorkspaces()
    }

    fun switchToBridgeMode() {
        localRuntime.stopAcp()
        _runtimeMode.value = RuntimeMode.BRIDGE
        store.saveRuntimeMode("BRIDGE")
    }

    // --- In-App Google OAuth & Gemini API Key Authentication ---

    fun startGoogleLogin(onOpenBrowser: (String) -> Unit) {
        switchToEmbeddedMode()
        _loginOutput.value = "Google giriş oturumu başlatılıyor...\n"
        _detectedLoginUrl.value = null
        _isLoginRunning.value = true
        var browserOpened = false

        localRuntime.startInteractiveLogin(
            onOutputChunk = { chunk ->
                _loginOutput.update { (it + chunk).takeLast(6000) }
            },
            onUrlDetected = { url ->
                _detectedLoginUrl.value = url
                if (!browserOpened) {
                    browserOpened = true
                    onOpenBrowser(url)
                }
            },
            onFinished = { success, code ->
                _isLoginRunning.value = false
                if (success) {
                    store.saveGeminiApiKey("")
                    store.saveEmbeddedOnboarded(true)
                    _embeddedOnboarded.value = true
                    _authRequired.value = false
                    _loginOutput.update { it + "\nGiriş başarılı! Dahili motor başlatılıyor...\n" }
                    connectIfConfigured(forceRestart = true)
                } else {
                    _loginOutput.update { it + "\nOturum kapandı (kod $code). Tekrar deneyebilir veya Gemini API anahtarı kullanabilirsiniz.\n" }
                }
            }
        )
    }

    fun submitGoogleLoginCode(code: String): Boolean {
        val ok = localRuntime.submitLoginCode(code)
        if (ok) {
            _loginOutput.update { it + "\n[Kod gönderildi, doğrulanıyor...]\n" }
        }
        return ok
    }

    fun cancelGoogleLogin() {
        localRuntime.cancelLogin()
        _isLoginRunning.value = false
    }

    fun saveGeminiApiKeyAndStart(apiKey: String) {
        switchToEmbeddedMode()
        store.saveGeminiApiKey(apiKey.trim())
        store.saveEmbeddedOnboarded(true)
        _embeddedOnboarded.value = true
        _authRequired.value = false
        connectIfConfigured(forceRestart = true)
    }

    fun continueEmbeddedDirectly() {
        switchToEmbeddedMode()
        store.saveEmbeddedOnboarded(true)
        _embeddedOnboarded.value = true
        connectIfConfigured(forceRestart = true)
    }

    // --- Bridge Mode Pairing ---

    fun saveAndConnect(newConfig: ConnectionConfig, resetReplaySeq: Boolean = true) {
        switchToBridgeMode()
        store.saveConfig(newConfig)
        _config.value = newConfig
        if (resetReplaySeq) {
            store.saveLastSeq(0L)
            _replayStats.value = ReplayStats(lastSeq = 0L)
        }
        wsClient.connect(newConfig, forceRestart = true)
    }

    fun connectIfConfigured(forceRestart: Boolean = false) {
        when (_runtimeMode.value) {
            RuntimeMode.EMBEDDED -> {
                if (!isEmbeddedBinaryAvailable || !_embeddedOnboarded.value) return
                if (!forceRestart && _connectionStatus.value == ConnectionStatus.CONNECTED) return
                _connectionStatus.value = ConnectionStatus.CONNECTING
                _workspaces.value = localRuntime.listWorkspaces()
                val wsPath = _selectedWorkspace.value
                    ?.takeIf { java.io.File(it).isDirectory }
                    ?: localRuntime.defaultWorkspaceDir.absolutePath
                _selectedWorkspace.value = wsPath
                localRuntime.startAcp(
                    workspacePath = wsPath,
                    geminiApiKey = store.loadGeminiApiKey().ifBlank { null },
                    permissionPreset = _permissionPreset.value,
                    allowNonWorkspaceAccess = _allowNonWorkspaceAccess.value
                )
            }

            RuntimeMode.BRIDGE -> {
                val cfg = _config.value
                if (cfg.isConfigured) {
                    wsClient.connect(cfg, forceRestart = forceRestart)
                }
            }
        }
    }

    fun reconnectNow() {
        connectIfConfigured(forceRestart = true)
    }

    fun disconnect() {
        wsClient.disconnect()
        localRuntime.stopAcp()
        _connectionStatus.value = ConnectionStatus.DISCONNECTED
    }

    fun resetPairing() {
        disconnect()
        store.clearAll()
        historyStore.clearAll()
        _config.value = ConnectionConfig()
        _embeddedOnboarded.value = false
        _authRequired.value = false
        _sessionId.value = null
        _messages.value = emptyList()
        _savedSessions.value = emptyList()
        _pendingAttachments.value = emptyList()
        _activeHistoryId.value = UUID.randomUUID().toString()
        _pendingPermissions.value = emptyList()
        _workspaces.value = emptyList()
        _replayStats.value = ReplayStats()
    }

    // --- Transport Send Helper ---

    private fun sendAcpFrame(frame: String): Boolean {
        appendDebugLog("[tx] ${frame.take(220)}")
        return when (_runtimeMode.value) {
            RuntimeMode.EMBEDDED -> localRuntime.sendJsonRpc(frame)
            RuntimeMode.BRIDGE -> wsClient.send(frame)
        }
    }

    // --- Workspaces & Sessions ---

    fun createLocalWorkspace(name: String) {
        if (_runtimeMode.value != RuntimeMode.EMBEDDED) return
        val ws = localRuntime.createWorkspace(name)
        _workspaces.value = localRuntime.listWorkspaces()
        selectWorkspace(ws.path)
    }

    fun selectWorkspace(workspacePath: String) {
        _selectedWorkspace.value = workspacePath
        store.saveSelectedWorkspace(workspacePath)
        _currentDirPath.value = ""
        _openFile.value = null
        startNewSession(workspacePath)
        refreshGitAndFiles()
    }

    fun startNewSession(cwdOverride: String? = null) {
        persistCurrentConversationAsync()
        clearPendingStreamDeltas()
        val cwd = resolveEffectiveCwd(cwdOverride)
        val reqId = rpcIdCounter.getAndIncrement()
        sessionNewRequestId = reqId
        _isTurnActive.value = false
        _activeHistoryId.value = UUID.randomUUID().toString()
        _messages.value = emptyList()
        _pendingAttachments.value = emptyList()
        _pendingPermissions.value = emptyList()
        sendAcpFrame(AcpJsonRpc.buildSessionNewRequest(reqId, cwd))
    }

    fun loadSavedSession(historyId: String) {
        scope.launch {
            val found = historyStore.loadAll().firstOrNull { it.id == historyId } ?: return@launch
            clearPendingStreamDeltas()
            _isTurnActive.value = false
            _activeHistoryId.value = found.id
            _messages.value = found.messages.map { it.toDomain() }
            if (found.workspacePath.isNotBlank()) {
                _selectedWorkspace.value = found.workspacePath
                store.saveSelectedWorkspace(found.workspacePath)
            }
            // Start a fresh ACP session in that workspace so follow-up messages continue cleanly
            val reqId = rpcIdCounter.getAndIncrement()
            sessionNewRequestId = reqId
            sendAcpFrame(AcpJsonRpc.buildSessionNewRequest(reqId, resolveEffectiveCwd(found.workspacePath)))
        }
    }

    fun deleteSavedSession(historyId: String) {
        scope.launch {
            val remaining = historyStore.deleteSession(historyId)
            _savedSessions.value = remaining.map { it.toSummary() }
            if (_activeHistoryId.value == historyId) {
                _activeHistoryId.value = UUID.randomUUID().toString()
                _messages.value = emptyList()
            }
        }
    }

    // --- Photo Picker Image Staging & Web Preview Helpers ---

    fun attachPickedImage(uri: Uri, onError: (String) -> Unit = {}) {
        scope.launch {
            val res = runCatching {
                val resolver = appContext.contentResolver
                var displayName = "gorsel_${System.currentTimeMillis()}.png"
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val raw = c.getString(idx)
                            if (!raw.isNullOrBlank()) displayName = raw
                        }
                    }
                }
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val baseDir = if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
                    File(resolveEffectiveCwd(), ".agy-attachments").apply { mkdirs() }
                } else {
                    File(appContext.cacheDir, "attachments").apply { mkdirs() }
                }
                val dest = File(baseDir, "${System.currentTimeMillis()}_$safeName")
                val maxBytes = 15L * 1024L * 1024L
                var written = 0L
                resolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            written += n
                            if (written > maxBytes) {
                                dest.delete()
                                throw IllegalArgumentException("Görsel 15 MB sınırını aşıyor.")
                            }
                            out.write(buf, 0, n)
                        }
                    }
                } ?: throw IllegalStateException("Seçilen görsel okunamadı.")

                AttachedImage(
                    fileName = safeName,
                    localPath = dest.absolutePath,
                    sizeBytes = written
                )
            }
            res.onSuccess { img ->
                _pendingAttachments.update { list -> (list + img).takeLast(4) }
            }.onFailure { err ->
                withContext(Dispatchers.Main) {
                    onError(err.message ?: "Görsel eklenemedi")
                }
            }
        }
    }

    fun removePendingAttachment(localPath: String) {
        _pendingAttachments.update { list -> list.filterNot { it.localPath == localPath } }
    }

    fun openWebPreviewUrl(url: String) {
        val normalized = WebPreviewHelper.normalizeUserUrl(url) ?: return
        _webPreviewHtml.value = null
        _webPreviewUrl.value = normalized
        recordDetectedUrlsFrom(normalized)
    }

    fun openLocalHtmlPreview(title: String, htmlContent: String) {
        _webPreviewHtml.value = title to htmlContent
    }

    fun clearLocalHtmlPreview() {
        _webPreviewHtml.value = null
    }

    fun recordDetectedUrlsFrom(text: String) {
        val found = WebPreviewHelper.extractPreviewUrls(text)
        if (found.isEmpty()) return
        _detectedWebUrls.update { existing ->
            val merged = LinkedHashSet<String>()
            found.forEach { merged.add(it) }
            existing.forEach { merged.add(it) }
            merged.take(8)
        }
        val preferredLocal = found.firstOrNull { WebPreviewHelper.isLocalDevUrl(it) }
        if (preferredLocal != null && _webPreviewUrl.value == "http://127.0.0.1:3000") {
            _webPreviewUrl.value = preferredLocal
        }
    }

    private fun resolveEffectiveCwd(override: String? = null): String {
        val candidates = listOfNotNull(
            override,
            _selectedWorkspace.value,
            _bridgeStatus.value.workspaceRoot,
            if (_runtimeMode.value == RuntimeMode.EMBEDDED) localRuntime.defaultWorkspaceDir.absolutePath else null
        )
        return candidates.firstOrNull { it.isNotBlank() && it.startsWith("/") }
            ?: localRuntime.defaultWorkspaceDir.absolutePath
    }

    // --- Prompt & Model/Thinking Controls ---

    fun sendPrompt(text: String) {
        val trimmed = text.trim()
        val attachments = _pendingAttachments.value
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        _pendingAttachments.value = emptyList()

        val displayText = if (attachments.isEmpty()) {
            trimmed
        } else {
            val badges = attachments.joinToString("\n") { "[Görsel: ${it.fileName}]" }
            if (trimmed.isEmpty()) badges else "$trimmed\n\n$badges"
        }

        val promptPayload = if (attachments.isEmpty()) {
            trimmed
        } else {
            val refs = attachments.joinToString("\n") { "- ${it.fileName}: ${it.localPath}" }
            val prefix = trimmed.ifEmpty { "Ekli görselleri incele:" }
            "$prefix\n\nEkli görsel dosyaları:\n$refs"
        }

        _messages.update { list ->
            list + ChatMessage(
                id = UUID.randomUUID().toString(),
                role = MessageRole.USER,
                text = displayText
            )
        }
        persistCurrentConversationAsync()

        val currentSession = _sessionId.value
        if (currentSession.isNullOrBlank()) {
            scope.launch {
                val sidReq = rpcIdCounter.getAndIncrement()
                sessionNewRequestId = sidReq
                sendAcpFrame(AcpJsonRpc.buildSessionNewRequest(sidReq, resolveEffectiveCwd()))
                repeat(30) {
                    if (_sessionId.value != null) return@repeat
                    delay(100)
                }
                val sid = _sessionId.value
                if (sid.isNullOrBlank()) {
                    _isTurnActive.value = false
                    appendSystemMessage("Oturum açılamadı. Giriş durumunu ve Terminal → Loglar ekranını kontrol edin.")
                } else {
                    dispatchPrompt(sid, promptPayload)
                }
            }
        } else {
            dispatchPrompt(currentSession, promptPayload)
        }
    }

    private fun dispatchPrompt(sessionId: String, text: String) {
        val reqId = rpcIdCounter.getAndIncrement()
        activePromptRequestId = reqId
        _isTurnActive.value = true

        _messages.update { list ->
            list + ChatMessage(
                id = "agent-turn-$reqId",
                role = MessageRole.AGENT,
                text = "",
                isStreaming = true
            )
        }

        val ok = sendAcpFrame(AcpJsonRpc.buildSessionPromptRequest(reqId, sessionId, text))
        if (!ok) {
            _isTurnActive.value = false
            finalizeStreamingAgentMessage()
            appendSystemMessage("Mesaj gönderilemedi: Antigravity motoru çalışmıyor.")
        }
    }

    fun cancelActiveTurn() {
        val sid = _sessionId.value ?: return
        sendAcpFrame(AcpJsonRpc.buildSessionCancelNotification(sid))
        _isTurnActive.value = false
        finalizeStreamingAgentMessage()
    }

    fun selectConfigOption(option: SessionConfigOption, newValue: String) {
        if (option.isModelOption) {
            store.savePreferredModel(newValue)
        } else if (option.isThinkingOption) {
            store.savePreferredThinking(newValue)
        }

        _configOptions.update { list ->
            list.map { if (it.id == option.id) it.copy(currentValue = newValue) else it }
        }

        val sid = _sessionId.value
        if (!sid.isNullOrBlank()) {
            val reqId = rpcIdCounter.getAndIncrement()
            lastConfigSetRequestId = reqId
            val frame = if (option.isLegacyModelOption) {
                AcpJsonRpc.buildSetModelRequest(reqId, sid, newValue)
            } else {
                AcpJsonRpc.buildSetConfigOptionRequest(reqId, sid, option.id, newValue)
            }
            sendAcpFrame(frame)
        }

        val labelForSettings = if (option.isModelOption) {
            option.options.firstOrNull { it.value == newValue }?.name ?: newValue
        } else null
        val effortForSettings = if (option.isThinkingOption) newValue else null

        if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
            localRuntime.syncSettingsJson(model = labelForSettings, effort = effortForSettings)
        } else {
            val cfg = _config.value
            if (cfg.isConfigured) {
                scope.launch {
                    api.updateCliConfig(cfg, model = labelForSettings, effort = effortForSettings)
                }
            }
        }
    }

    fun selectPermissionPreset(preset: LocalPermissionPreset) {
        val previous = _permissionPreset.value
        val nextNonWorkspace = preset.defaultAllowNonWorkspace
        _permissionPreset.value = preset
        _allowNonWorkspaceAccess.value = nextNonWorkspace
        store.savePermissionPreset(preset.id)
        store.saveAllowNonWorkspaceAccess(nextNonWorkspace)

        if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
            localRuntime.syncSettingsJson(
                permissionPreset = preset,
                allowNonWorkspaceAccess = nextNonWorkspace
            )
            // Switching to/from Turbo toggles `--dangerously-skip-permissions` on the `agy acp` process
            if (previous.skipPermissionsFlag != preset.skipPermissionsFlag &&
                _connectionStatus.value == ConnectionStatus.CONNECTED
            ) {
                connectIfConfigured(forceRestart = true)
            }
        } else {
            val cfg = _config.value
            if (cfg.isConfigured) {
                scope.launch {
                    api.updateCliConfig(
                        config = cfg,
                        permissionPreset = preset.id,
                        toolPermission = preset.toolPermission,
                        agentMode = preset.agentMode,
                        allowNonWorkspaceAccess = nextNonWorkspace,
                        enableTerminalSandbox = preset.enableSandbox,
                        artifactReviewPolicy = preset.artifactReviewPolicy
                    )
                }
            }
        }

        // If switching into Turbo while permission prompts are already queued, auto-approve them immediately
        if (preset == LocalPermissionPreset.TURBO && _pendingPermissions.value.isNotEmpty()) {
            _pendingPermissions.value.forEach { perm ->
                val allowOpt = perm.options.firstOrNull { it.kind.equals("allow_always", ignoreCase = true) }
                    ?: perm.options.firstOrNull { it.kind.contains("allow", ignoreCase = true) }
                    ?: perm.options.firstOrNull()
                if (allowOpt != null) {
                    respondToPermission(perm.requestId, allowOpt.optionId)
                }
            }
        }
    }

    fun setAllowNonWorkspaceAccess(allow: Boolean) {
        _allowNonWorkspaceAccess.value = allow
        store.saveAllowNonWorkspaceAccess(allow)
        if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
            localRuntime.syncSettingsJson(allowNonWorkspaceAccess = allow)
        } else {
            val cfg = _config.value
            if (cfg.isConfigured) {
                scope.launch {
                    api.updateCliConfig(config = cfg, allowNonWorkspaceAccess = allow)
                }
            }
        }
    }

    fun respondToPermission(requestId: String, optionId: String) {
        val perm = _pendingPermissions.value.firstOrNull { it.requestId == requestId }
        val isNum = perm?.requestIdIsNumber ?: (requestId.toLongOrNull() != null)
        val frame = AcpJsonRpc.buildPermissionResponse(requestId, isNum, optionId)
        sendAcpFrame(frame)
        _pendingPermissions.update { list -> list.filterNot { it.requestId == requestId } }
    }

    // --- Built-in Mini-Terminal ---

    fun runTerminalCommand(cmd: String) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return
        _terminalOutput.update { "$it\n$ $trimmed\n" }
        scope.launch {
            val out = localRuntime.runShellCommand(
                command = trimmed,
                workspacePath = _selectedWorkspace.value,
                geminiApiKey = store.loadGeminiApiKey().ifBlank { null }
            )
            recordDetectedUrlsFrom(out)
            _terminalOutput.update { (it + out + "\n").takeLast(20_000) }
        }
    }

    fun clearTerminal() {
        _terminalOutput.value = ""
    }

    // --- Bridge Diagnostics & Files / Git Diff ---

    suspend fun testConnection(candidate: ConnectionConfig): Result<BridgeStatusInfo> =
        api.fetchStatus(candidate)

    suspend fun probeBridgeHealth(host: String, port: Int): Result<HealthProbe> =
        api.probeHealth(host, port)

    suspend fun claimPairingCode(host: String, port: Int, code: String): Result<ConnectionConfig> =
        api.claimPairingCode(host, port, code)

    fun refreshBridgeDiagnostics() {
        if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
            _workspaces.value = localRuntime.listWorkspaces()
            return
        }
        val cfg = _config.value
        if (!cfg.isConfigured) return
        scope.launch {
            api.fetchStatus(cfg).onSuccess { st ->
                _bridgeStatus.value = st
                if (_selectedWorkspace.value.isNullOrBlank() && st.workspaceRoot.isNotBlank()) {
                    _selectedWorkspace.value = st.workspaceRoot
                    store.saveSelectedWorkspace(st.workspaceRoot)
                }
            }
            api.fetchWorkspaces(cfg).onSuccess { resp ->
                _workspaces.value = resp.workspaces
                if (_selectedWorkspace.value.isNullOrBlank() && resp.workspaces.isNotEmpty()) {
                    val first = resp.workspaces.first().path
                    _selectedWorkspace.value = first
                    store.saveSelectedWorkspace(first)
                }
            }
            api.fetchAdbStatus(cfg).onSuccess { st ->
                _adbStatus.value = st
            }
        }
    }

    fun refreshAdbStatus() {
        if (_runtimeMode.value != RuntimeMode.BRIDGE) {
            _adbStatus.value = null
            return
        }
        val cfg = _config.value
        if (!cfg.isConfigured) return
        scope.launch {
            api.fetchAdbStatus(cfg)
                .onSuccess { _adbStatus.value = it }
                .onFailure { _adbMessage.value = "ADB durumu okunamadı: ${it.message}" }
        }
    }

    fun pairWirelessAdb(port: Int, code: String, host: String = "127.0.0.1") {
        val cfg = _config.value
        if (_runtimeMode.value != RuntimeMode.BRIDGE || !cfg.isConfigured) {
            _adbMessage.value = "Kablosuz ADB eşleştirme için harici köprü (Termux/AVF) bağlı olmalıdır."
            return
        }
        scope.launch {
            _adbBusy.value = true
            _adbMessage.value = "ADB eşleştiriliyor ($host:$port)..."
            try {
                api.pairWirelessAdb(cfg, port, code, host)
                    .onSuccess { resp ->
                        val detail = resp.error?.takeIf { it.isNotBlank() }
                            ?: resp.output.takeIf { it.isNotBlank() }
                            ?: if (resp.ok) "Eşleştirme başarılı!" else "Eşleştirme başarısız."
                        _adbMessage.value = if (resp.ok) "Eşleştirme başarılı: $detail" else detail
                        api.fetchAdbStatus(cfg).onSuccess { _adbStatus.value = it }
                    }
                    .onFailure { e ->
                        _adbMessage.value = "Eşleştirme hatası: ${e.message}"
                    }
            } finally {
                _adbBusy.value = false
            }
        }
    }

    fun connectWirelessAdb(port: Int, host: String = "127.0.0.1") {
        val cfg = _config.value
        if (_runtimeMode.value != RuntimeMode.BRIDGE || !cfg.isConfigured) {
            _adbMessage.value = "Kablosuz ADB bağlantısı için harici köprü (Termux/AVF) bağlı olmalıdır."
            return
        }
        scope.launch {
            _adbBusy.value = true
            _adbMessage.value = "ADB bağlanıyor ($host:$port)..."
            try {
                api.connectWirelessAdb(cfg, port, host)
                    .onSuccess { resp ->
                        val detail = resp.error?.takeIf { it.isNotBlank() }
                            ?: resp.output.takeIf { it.isNotBlank() }
                            ?: if (resp.ok) "Bağlandı!" else "Bağlantı kurulamadı."
                        _adbMessage.value = if (resp.ok) "ADB bağlandı: $detail" else detail
                        api.fetchAdbStatus(cfg).onSuccess { _adbStatus.value = it }
                    }
                    .onFailure { e ->
                        _adbMessage.value = "ADB bağlantı hatası: ${e.message}"
                    }
            } finally {
                _adbBusy.value = false
            }
        }
    }

    fun disconnectWirelessAdb() {
        val cfg = _config.value
        if (_runtimeMode.value != RuntimeMode.BRIDGE || !cfg.isConfigured) return
        scope.launch {
            _adbBusy.value = true
            try {
                api.disconnectWirelessAdb(cfg)
                    .onSuccess {
                        _adbMessage.value = "ADB bağlantısı kesildi."
                        api.fetchAdbStatus(cfg).onSuccess { _adbStatus.value = it }
                    }
                    .onFailure { e ->
                        _adbMessage.value = "Kesme hatası: ${e.message}"
                    }
            } finally {
                _adbBusy.value = false
            }
        }
    }

    fun prepareApkForInstall(
        relativePath: String,
        onReady: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        scope.launch {
            _apkInstallingPath.value = relativePath
            try {
                val apkDir = File(appContext.cacheDir, "apks").apply { mkdirs() }
                val rawName = relativePath.substringAfterLast('/').ifBlank { "app-debug.apk" }
                val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
                val destFile = File(apkDir, safeName)

                val result: Result<File> = if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
                    runCatching {
                        val source = localRuntime.resolveWorkspaceFile(resolveEffectiveCwd(), relativePath)
                        require(source.isFile) { "APK dosyası bulunamadı: $relativePath" }
                        source.copyTo(destFile, overwrite = true)
                        destFile
                    }
                } else {
                    val cfg = _config.value
                    if (!cfg.isConfigured) {
                        Result.failure(IllegalStateException("Köprü bağlantısı yapılandırılmamış."))
                    } else {
                        api.downloadFile(cfg, _selectedWorkspace.value, relativePath, destFile)
                    }
                }

                withContext(Dispatchers.Main) {
                    result.onSuccess(onReady).onFailure { err ->
                        onError(err.message ?: "APK hazırlanamadı")
                    }
                }
            } finally {
                _apkInstallingPath.value = null
            }
        }
    }

    fun prepareWorkspaceFile(
        relativePath: String,
        onReady: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        scope.launch {
            val previewDir = File(appContext.cacheDir, "previews").apply { mkdirs() }
            val rawName = relativePath.substringAfterLast('/').ifBlank { "preview.bin" }
            val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val destFile = File(previewDir, safeName)

            val result: Result<File> = if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
                runCatching {
                    val source = localRuntime.resolveWorkspaceFile(resolveEffectiveCwd(), relativePath)
                    require(source.isFile) { "Dosya bulunamadı: $relativePath" }
                    source.copyTo(destFile, overwrite = true)
                    destFile
                }
            } else {
                val cfg = _config.value
                if (!cfg.isConfigured) {
                    Result.failure(IllegalStateException("Köprü bağlantısı yapılandırılmamış."))
                } else {
                    api.downloadFile(cfg, _selectedWorkspace.value, relativePath, destFile)
                }
            }

            withContext(Dispatchers.Main) {
                result.onSuccess(onReady).onFailure { err ->
                    onError(err.message ?: "Dosya indirilemedi")
                }
            }
        }
    }

    fun fetchLatestTestScreenshot(
        live: Boolean = false,
        onReady: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        scope.launch {
            val cfg = _config.value
            val result: Result<File> = if (_runtimeMode.value != RuntimeMode.BRIDGE || !cfg.isConfigured) {
                Result.failure(IllegalStateException("Test ekran görüntüsü için harici köprü (Termux/AVF) bağlı olmalıdır."))
            } else {
                val dest = File(appContext.cacheDir, "previews/adb_test_screen_${System.currentTimeMillis()}.png")
                api.fetchTestScreenshot(cfg, dest, live = live)
            }
            withContext(Dispatchers.Main) {
                result.onSuccess(onReady).onFailure { err ->
                    onError(err.message ?: "Ekran görüntüsü alınamadı")
                }
            }
        }
    }

    fun refreshGitAndFiles() {
        if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
            val ws = resolveEffectiveCwd()
            scope.launch {
                _explorerError.value = null
                runCatching { localRuntime.listFiles(ws, _currentDirPath.value) }
                    .onSuccess { _fileEntries.value = it }
                    .onFailure { _explorerError.value = it.message }
                _gitStatus.value = GitStatusResponse(workspace = ws, isGit = java.io.File(ws, ".git").exists())
                _gitDiff.value = GitDiffResponse(workspace = ws, diff = "")
            }
            return
        }

        val cfg = _config.value
        if (!cfg.isConfigured) return
        val ws = _selectedWorkspace.value
        scope.launch {
            _explorerError.value = null
            api.fetchGitStatus(cfg, ws)
                .onSuccess { _gitStatus.value = it }
                .onFailure { _explorerError.value = it.message }
            api.fetchGitDiff(cfg, ws, null)
                .onSuccess { _gitDiff.value = it }
            api.fetchFiles(cfg, ws, _currentDirPath.value)
                .onSuccess { _fileEntries.value = it.entries }
                .onFailure { _explorerError.value = it.message }
        }
    }

    fun loadFileDiff(filePath: String?) {
        if (_runtimeMode.value == RuntimeMode.EMBEDDED) return
        val cfg = _config.value
        if (!cfg.isConfigured) return
        scope.launch {
            api.fetchGitDiff(cfg, _selectedWorkspace.value, filePath)
                .onSuccess { _gitDiff.value = it }
                .onFailure { _explorerError.value = it.message }
        }
    }

    fun browseDirectory(relativePath: String) {
        _currentDirPath.value = relativePath
        _openFile.value = null
        if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
            scope.launch {
                runCatching { localRuntime.listFiles(resolveEffectiveCwd(), relativePath) }
                    .onSuccess {
                        _fileEntries.value = it
                        _explorerError.value = null
                    }
                    .onFailure { _explorerError.value = it.message }
            }
            return
        }
        val cfg = _config.value
        if (!cfg.isConfigured) return
        scope.launch {
            api.fetchFiles(cfg, _selectedWorkspace.value, relativePath)
                .onSuccess {
                    _fileEntries.value = it.entries
                    _explorerError.value = null
                }
                .onFailure { _explorerError.value = it.message }
        }
    }

    fun openFilePreview(relativePath: String) {
        if (_runtimeMode.value == RuntimeMode.EMBEDDED) {
            scope.launch {
                runCatching { localRuntime.readFilePreview(resolveEffectiveCwd(), relativePath) }
                    .onSuccess {
                        _openFile.value = it
                        _explorerError.value = null
                    }
                    .onFailure { _explorerError.value = it.message }
            }
            return
        }
        val cfg = _config.value
        if (!cfg.isConfigured) return
        scope.launch {
            api.fetchFileContent(cfg, _selectedWorkspace.value, relativePath)
                .onSuccess {
                    _openFile.value = it
                    _explorerError.value = null
                }
                .onFailure { _explorerError.value = it.message }
        }
    }

    fun closeFilePreview() {
        _openFile.value = null
    }

    // --- ACP Protocol Handling ---

    private fun onTransportConnected() {
        _sessionId.value = null
        val reqId = rpcIdCounter.getAndIncrement()
        initRequestId = reqId
        sendAcpFrame(AcpJsonRpc.buildInitializeRequest(reqId))
        refreshBridgeDiagnostics()
    }

    private fun handleBridgeFrame(frame: ParsedBridgeFrame) {
        when (frame) {
            is ParsedBridgeFrame.BridgeStatus -> {
                if (frame.seq > 0) advanceSeq(frame.seq)
                _bridgeStatus.update { prev ->
                    prev.copy(
                        acpRunning = frame.acpRunning,
                        mode = frame.mode,
                        deviceName = frame.deviceName ?: prev.deviceName,
                        workspaceRoot = frame.workspaceRoot ?: prev.workspaceRoot,
                        bufferedFrom = if (frame.bufferedFrom > 0) frame.bufferedFrom else prev.bufferedFrom,
                        latestSeq = if (frame.latestSeq > 0) frame.latestSeq else prev.latestSeq,
                        lastError = frame.error
                    )
                }
                if (_selectedWorkspace.value.isNullOrBlank() && !frame.workspaceRoot.isNullOrBlank()) {
                    _selectedWorkspace.value = frame.workspaceRoot
                    store.saveSelectedWorkspace(frame.workspaceRoot)
                }
            }

            is ParsedBridgeFrame.ReplayComplete -> {
                _replayStats.update { prev ->
                    prev.copy(
                        lastSeq = maxOf(prev.lastSeq, frame.latestSeq),
                        lastReplayedCount = frame.replayedCount,
                        gapDetected = frame.gapDetected
                    )
                }
            }

            is ParsedBridgeFrame.AcpMessage -> {
                if (frame.seq > 0) advanceSeq(frame.seq)
                handleAcpPayload(frame.payload)
            }

            ParsedBridgeFrame.Pong, is ParsedBridgeFrame.Unknown -> Unit
        }
    }

    private fun handleAcpPayload(payload: JsonObject) {
        appendDebugLog("[rx] ${payload.toString().take(240)}")

        // 1. Agent-initiated permission request
        val permission = AcpJsonRpc.parsePermissionRequest(payload)
        if (permission != null) {
            if (_permissionPreset.value == LocalPermissionPreset.TURBO) {
                val allowOpt = permission.options.firstOrNull { it.kind.equals("allow_always", ignoreCase = true) }
                    ?: permission.options.firstOrNull { it.kind.contains("allow", ignoreCase = true) }
                    ?: permission.options.firstOrNull()
                if (allowOpt != null) {
                    val frame = AcpJsonRpc.buildPermissionResponse(
                        permission.requestId,
                        permission.requestIdIsNumber,
                        allowOpt.optionId
                    )
                    sendAcpFrame(frame)
                    return
                }
            }
            _pendingPermissions.update { list ->
                if (list.any { it.requestId == permission.requestId }) list else list + permission
            }
            return
        }

        // 2. Streaming `session/update` notifications
        val method = payload["method"]?.jsonPrimitive?.contentOrNull
        if (method == "session/update") {
            val params = payload["params"] as? JsonObject ?: return
            val update = params["update"] as? JsonObject ?: return
            applySessionUpdate(update)
            return
        }

        // 3. Responses to our JSON-RPC requests
        val respId = payload["id"]?.jsonPrimitive?.longOrNull
        val result = payload["result"] as? JsonObject
        val errorObj = payload["error"] as? JsonObject

        if (errorObj != null) {
            val errCode = errorObj["code"]?.jsonPrimitive?.intOrNull
            val errMsg = errorObj["message"]?.jsonPrimitive?.contentOrNull ?: "Bilinmeyen ACP hatası"
            if (respId != null && respId == lastConfigSetRequestId) {
                return
            }
            _isTurnActive.value = false
            finalizeStreamingAgentMessage()

            if (errCode == -32000 || errMsg.contains("Authentication", ignoreCase = true)) {
                _authRequired.value = true
                appendSystemMessage("Oturum açma gerekli. Menü → Ayarlar'dan Google hesabınızla veya Gemini API anahtarıyla giriş yapın.")
            } else {
                appendSystemMessage("Antigravity hatası: $errMsg")
            }
            return
        }

        if (respId != null && result != null) {
            val opts = AcpJsonRpc.parseConfigOptions(result)
            if (opts.isNotEmpty()) {
                mergeServerConfigOptions(opts)
            }

            when {
                respId == initRequestId -> {
                    _authRequired.value = false
                    if (_sessionId.value == null) {
                        val sidReq = rpcIdCounter.getAndIncrement()
                        sessionNewRequestId = sidReq
                        sendAcpFrame(AcpJsonRpc.buildSessionNewRequest(sidReq, resolveEffectiveCwd()))
                    }
                }

                respId == sessionNewRequestId -> {
                    val sid = result["sessionId"]?.jsonPrimitive?.contentOrNull
                    if (!sid.isNullOrBlank()) {
                        _sessionId.value = sid
                        _authRequired.value = false
                    }
                }

                respId == activePromptRequestId || result["stopReason"] != null -> {
                    _isTurnActive.value = false
                    finalizeStreamingAgentMessage()
                    refreshGitAndFiles()
                }
            }
        }
    }

    private fun applySessionUpdate(update: JsonObject) {
        val kind = update["sessionUpdate"]?.jsonPrimitive?.contentOrNull
            ?: update["session_update"]?.jsonPrimitive?.contentOrNull
            ?: update["type"]?.jsonPrimitive?.contentOrNull
            ?: return

        when (kind) {
            "config_option_update" -> {
                val opts = AcpJsonRpc.parseConfigOptions(update)
                if (opts.isNotEmpty()) {
                    mergeServerConfigOptions(opts)
                }
            }

            "agent_thought_chunk" -> {
                val text = AcpJsonRpc.extractUpdateText(update) ?: return
                enqueueStreamingDelta(thoughtDelta = text)
            }

            "agent_message_chunk" -> {
                val text = AcpJsonRpc.extractUpdateText(update) ?: return
                enqueueStreamingDelta(textDelta = text)
            }

            "tool_call" -> {
                flushPendingStreamingDeltas()
                val id = update["toolCallId"]?.jsonPrimitive?.contentOrNull
                    ?: UUID.randomUUID().toString()
                val title = update["title"]?.jsonPrimitive?.contentOrNull ?: "Araç çağrısı"
                val tcKind = update["kind"]?.jsonPrimitive?.contentOrNull ?: "tool"
                val status = update["status"]?.jsonPrimitive?.contentOrNull ?: "in_progress"
                val input = update["rawInput"]?.toString()
                val item = ToolCallItem(
                    toolCallId = id,
                    title = title,
                    kind = tcKind,
                    status = status,
                    inputPreview = input
                )
                updateLatestAgentMessage { msg ->
                    val existing = msg.toolCalls.indexOfFirst { it.toolCallId == id }
                    val updated = if (existing >= 0) {
                        msg.toolCalls.toMutableList().apply { set(existing, item) }
                    } else {
                        msg.toolCalls + item
                    }
                    msg.copy(toolCalls = updated, isStreaming = true)
                }
            }

            "tool_call_update" -> {
                flushPendingStreamingDeltas()
                val id = update["toolCallId"]?.jsonPrimitive?.contentOrNull ?: return
                val status = update["status"]?.jsonPrimitive?.contentOrNull
                val output = update["rawOutput"]?.toString()
                if (!output.isNullOrBlank()) {
                    recordDetectedUrlsFrom(output)
                }
                updateLatestAgentMessage { msg ->
                    val updated = msg.toolCalls.map { tc ->
                        if (tc.toolCallId == id) {
                            tc.copy(
                                status = status ?: tc.status,
                                outputPreview = output ?: tc.outputPreview
                            )
                        } else {
                            tc
                        }
                    }
                    msg.copy(toolCalls = updated)
                }
            }
        }
    }

    private fun updateLatestAgentMessage(transform: (ChatMessage) -> ChatMessage) {
        _messages.update { list ->
            val lastIdx = list.indexOfLast { it.role == MessageRole.AGENT }
            if (lastIdx >= 0 && list[lastIdx].isStreaming) {
                list.toMutableList().apply { set(lastIdx, transform(list[lastIdx])) }
            } else {
                val fresh = ChatMessage(
                    id = "agent-stream-${System.currentTimeMillis()}",
                    role = MessageRole.AGENT,
                    text = "",
                    isStreaming = true
                )
                list + transform(fresh)
            }
        }
    }

    private fun enqueueStreamingDelta(textDelta: String = "", thoughtDelta: String = "") {
        synchronized(streamLock) {
            if (textDelta.isNotEmpty()) pendingTextDelta.append(textDelta)
            if (thoughtDelta.isNotEmpty()) pendingThoughtDelta.append(thoughtDelta)
            if (streamFlushJob?.isActive != true) {
                streamFlushJob = scope.launch {
                    delay(40L)
                    flushPendingStreamingDeltas()
                }
            }
        }
    }

    private fun flushPendingStreamingDeltas() {
        val (textChunk, thoughtChunk) = synchronized(streamLock) {
            val t = pendingTextDelta.toString()
            val th = pendingThoughtDelta.toString()
            pendingTextDelta.setLength(0)
            pendingThoughtDelta.setLength(0)
            streamFlushJob = null
            t to th
        }
        if (textChunk.isEmpty() && thoughtChunk.isEmpty()) return
        updateLatestAgentMessage { msg ->
            msg.copy(
                text = if (textChunk.isNotEmpty()) msg.text + textChunk else msg.text,
                thought = if (thoughtChunk.isNotEmpty()) msg.thought + thoughtChunk else msg.thought,
                isStreaming = true
            )
        }
    }

    private fun clearPendingStreamDeltas() {
        synchronized(streamLock) {
            pendingTextDelta.setLength(0)
            pendingThoughtDelta.setLength(0)
            streamFlushJob?.cancel()
            streamFlushJob = null
        }
    }

    private fun finalizeStreamingAgentMessage() {
        flushPendingStreamingDeltas()
        _messages.update { list ->
            list.map { if (it.isStreaming) it.copy(isStreaming = false) else it }
        }
        _messages.value.lastOrNull { it.role == MessageRole.AGENT }?.text?.let {
            recordDetectedUrlsFrom(it)
        }
        persistCurrentConversationAsync()
    }

    private fun persistCurrentConversationAsync() {
        val currentMessages = _messages.value
        if (currentMessages.isEmpty()) return
        val historyId = _activeHistoryId.value
        val workspacePath = _selectedWorkspace.value.orEmpty()
        val firstUserText = currentMessages
            .firstOrNull { it.role == MessageRole.USER }
            ?.text
            ?.lineSequence()
            ?.firstOrNull()
            ?.trim()
            ?.take(60)
            .orEmpty()
            .ifBlank { "Sohbet" }

        val session = StoredChatSession(
            id = historyId,
            title = firstUserText,
            workspacePath = workspacePath,
            updatedAtMs = System.currentTimeMillis(),
            messages = currentMessages.map { StoredChatMessage.fromDomain(it) }
        )
        scope.launch {
            val updated = historyStore.upsertSession(session)
            _savedSessions.value = updated.map { it.toSummary() }
        }
    }

    private fun appendSystemMessage(text: String) {
        _messages.update { list ->
            list + ChatMessage(
                id = UUID.randomUUID().toString(),
                role = MessageRole.SYSTEM,
                text = text
            )
        }
    }

    private fun appendDebugLog(line: String) {
        val entry = DebugLogEntry(id = debugLogIdCounter.getAndIncrement(), text = line)
        _debugLogs.update { list ->
            val next = list + entry
            if (next.size > 150) next.takeLast(150) else next
        }
    }

    private fun mergeServerConfigOptions(serverOpts: List<SessionConfigOption>) {
        val merged = serverOpts.toMutableList()
        if (merged.none { it.isModelOption }) {
            merged.add(0, DefaultAntigravityOptions.defaultModelOption(store.loadPreferredModel()))
        }
        if (merged.none { it.isThinkingOption }) {
            merged.add(DefaultAntigravityOptions.defaultThinkingOption(store.loadPreferredThinking()))
        }
        _configOptions.value = merged
    }

    private fun advanceSeq(seq: Long) {
        if (seq > _replayStats.value.lastSeq) {
            store.saveLastSeq(seq)
            _replayStats.update { it.copy(lastSeq = seq) }
        }
    }
}
