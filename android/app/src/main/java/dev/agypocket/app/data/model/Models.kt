package dev.agypocket.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class ConnectionConfig(
    val host: String = "127.0.0.1",
    val port: Int = 18420,
    val token: String = "",
    val deviceName: String = "Android-AVF"
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && port in 1..65535 && token.isNotBlank()

    fun httpBaseUrl(): String = "http://$host:$port"

    fun wsUrl(lastSeq: Long): String = "ws://$host:$port/ws?last_seq=$lastSeq"
}

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    AUTH_ERROR,
    ERROR
}

data class BridgeStatusInfo(
    val acpRunning: Boolean = false,
    val mode: String = "unknown",
    val deviceName: String = "Android-AVF",
    val workspaceRoot: String = "",
    val bufferedFrom: Long = 0,
    val latestSeq: Long = 0,
    val uptimeSecs: Long = 0,
    val lastError: String? = null
)

data class ReplayStats(
    val lastSeq: Long = 0,
    val lastReplayedCount: Int = 0,
    val gapDetected: Boolean = false
)

@Serializable
data class WorkspaceInfo(
    val name: String,
    val path: String,
    @SerialName("is_git") val isGit: Boolean = false,
    val branch: String? = null
)

@Serializable
data class WorkspacesResponse(
    val workspaces: List<WorkspaceInfo> = emptyList()
)

@Serializable
data class FileEntry(
    val name: String,
    @SerialName("relative_path") val relativePath: String,
    @SerialName("is_dir") val isDir: Boolean,
    val size: Long = 0
)

@Serializable
data class FilesResponse(
    val workspace: String = "",
    val path: String = "",
    val entries: List<FileEntry> = emptyList()
)

@Serializable
data class FileContentResponse(
    @SerialName("relative_path") val relativePath: String = "",
    val size: Long = 0,
    val truncated: Boolean = false,
    @SerialName("is_binary") val isBinary: Boolean = false,
    val content: String = ""
)

@Serializable
data class GitFileStatus(
    val path: String,
    @SerialName("index_status") val indexStatus: String = " ",
    @SerialName("worktree_status") val worktreeStatus: String = " "
) {
    val badge: String
        get() {
            val raw = (indexStatus + worktreeStatus).trim()
            return if (raw.isEmpty()) "M" else raw
        }
}

@Serializable
data class GitStatusResponse(
    val workspace: String = "",
    @SerialName("is_git") val isGit: Boolean = false,
    val branch: String? = null,
    val files: List<GitFileStatus> = emptyList()
)

@Serializable
data class GitDiffResponse(
    val workspace: String = "",
    val file: String? = null,
    val diff: String = ""
)

@Serializable
data class AdbDeviceInfo(
    val serial: String,
    val state: String,
    val detail: String = ""
)

@Serializable
data class AdbStatusResponse(
    @SerialName("adb_available") val adbAvailable: Boolean = false,
    val connected: Boolean = false,
    val devices: List<AdbDeviceInfo> = emptyList(),
    @SerialName("java_available") val javaAvailable: Boolean = false,
    @SerialName("gradle_available") val gradleAvailable: Boolean = false,
    @SerialName("aapt2_available") val aapt2Available: Boolean = false,
    @SerialName("android_sdk_home") val androidSdkHome: String? = null,
    @SerialName("android_build_ready") val androidBuildReady: Boolean = false
)

@Serializable
data class AdbActionResponse(
    val ok: Boolean = false,
    val output: String = "",
    val error: String? = null,
    val devices: List<AdbDeviceInfo> = emptyList()
)

data class PermissionOption(
    val optionId: String,
    val name: String,
    val kind: String
)

data class PendingPermission(
    val requestId: String,
    val requestIdIsNumber: Boolean,
    val sessionId: String,
    val toolCallId: String,
    val title: String,
    val commandPreview: String?,
    val options: List<PermissionOption>,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class ToolCallItem(
    val toolCallId: String,
    val title: String,
    val kind: String,
    val status: String,
    val inputPreview: String? = null,
    val outputPreview: String? = null
)

enum class MessageRole {
    USER,
    AGENT,
    SYSTEM
}

data class ChatMessage(
    val id: String,
    val role: MessageRole,
    val text: String,
    val thought: String = "",
    val toolCalls: List<ToolCallItem> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis(),
    val isStreaming: Boolean = false
)

data class DebugLogEntry(
    val id: Long,
    val text: String
)

data class AttachedImage(
    val fileName: String,
    val localPath: String,
    val sizeBytes: Long
)

data class ChatSessionSummary(
    val id: String,
    val title: String,
    val workspacePath: String,
    val updatedAtMs: Long,
    val messageCount: Int
)

@Serializable
data class StoredToolCallItem(
    val toolCallId: String,
    val title: String,
    val kind: String,
    val status: String,
    val inputPreview: String? = null,
    val outputPreview: String? = null
) {
    fun toDomain(): ToolCallItem = ToolCallItem(
        toolCallId = toolCallId,
        title = title,
        kind = kind,
        status = status,
        inputPreview = inputPreview,
        outputPreview = outputPreview
    )

    companion object {
        fun fromDomain(tc: ToolCallItem): StoredToolCallItem = StoredToolCallItem(
            toolCallId = tc.toolCallId,
            title = tc.title,
            kind = tc.kind,
            status = tc.status,
            inputPreview = tc.inputPreview,
            outputPreview = tc.outputPreview
        )
    }
}

@Serializable
data class StoredChatMessage(
    val id: String,
    val role: String,
    val text: String,
    val thought: String = "",
    val toolCalls: List<StoredToolCallItem> = emptyList(),
    val timestampMs: Long = 0L
) {
    fun toDomain(): ChatMessage = ChatMessage(
        id = id,
        role = runCatching { MessageRole.valueOf(role) }.getOrDefault(MessageRole.SYSTEM),
        text = text,
        thought = thought,
        toolCalls = toolCalls.map { it.toDomain() },
        timestampMs = timestampMs,
        isStreaming = false
    )

    companion object {
        fun fromDomain(msg: ChatMessage): StoredChatMessage = StoredChatMessage(
            id = msg.id,
            role = msg.role.name,
            text = msg.text,
            thought = msg.thought,
            toolCalls = msg.toolCalls.map { StoredToolCallItem.fromDomain(it) },
            timestampMs = msg.timestampMs
        )
    }
}

@Serializable
data class StoredChatSession(
    val id: String,
    val title: String,
    val workspacePath: String,
    val updatedAtMs: Long,
    val messages: List<StoredChatMessage> = emptyList()
) {
    fun toSummary(): ChatSessionSummary = ChatSessionSummary(
        id = id,
        title = title,
        workspacePath = workspacePath,
        updatedAtMs = updatedAtMs,
        messageCount = messages.size
    )
}

data class SessionConfigChoice(
    val value: String,
    val name: String,
    val description: String? = null
)

data class SessionConfigOption(
    val id: String,
    val name: String,
    val category: String? = null,
    val currentValue: String,
    val options: List<SessionConfigChoice>,
    val isLegacyModelOption: Boolean = false,
    val isFallback: Boolean = false
) {
    val currentLabel: String
        get() = options.firstOrNull { it.value == currentValue }?.name ?: currentValue

    val isModelOption: Boolean
        get() {
            val key = (category ?: id).lowercase()
            return key == "model" || id.equals("model", ignoreCase = true) ||
                name.contains("model", ignoreCase = true)
        }

    val isThinkingOption: Boolean
        get() {
            val key = (category ?: id).lowercase()
            return key.contains("thought") || key.contains("think") ||
                key.contains("effort") || key.contains("reason") ||
                name.contains("think", ignoreCase = true) ||
                name.contains("effort", ignoreCase = true)
        }
}

enum class LocalPermissionPreset(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String,
    val toolPermission: String,
    val agentMode: String,
    val enableSandbox: Boolean,
    val defaultAllowNonWorkspace: Boolean,
    val artifactReviewPolicy: String,
    val skipPermissionsFlag: Boolean
) {
    REQUEST_REVIEW(
        id = "request-review",
        label = "Onay İste",
        shortLabel = "Onay İste",
        description = "Dosya yazma, kabuk komutu, web ve MCP araçları için her seferinde onay ister.",
        toolPermission = "request-review",
        agentMode = "",
        enableSandbox = false,
        defaultAllowNonWorkspace = false,
        artifactReviewPolicy = "asks-for-review",
        skipPermissionsFlag = false
    ),
    DEFAULT(
        id = "default",
        label = "Varsayılan",
        shortLabel = "Varsayılan",
        description = "Çalışma alanı dosyalarına izin verir; hassas komut ve dış erişimlerde onay ister.",
        toolPermission = "proceed-in-sandbox",
        agentMode = "",
        enableSandbox = true,
        defaultAllowNonWorkspace = false,
        artifactReviewPolicy = "asks-for-review",
        skipPermissionsFlag = false
    ),
    AUTO(
        id = "auto",
        label = "Otomatik (Auto)",
        shortLabel = "Otomatik",
        description = "Çalışma alanı düzenlemelerini ve güvenli komutları otomatik onaylar; riskli işlemlerde sorar.",
        toolPermission = "proceed-in-sandbox",
        agentMode = "auto",
        enableSandbox = true,
        defaultAllowNonWorkspace = false,
        artifactReviewPolicy = "agent-decides",
        skipPermissionsFlag = false
    ),
    TURBO(
        id = "turbo",
        label = "Turbo (Tam Yetki)",
        shortLabel = "Turbo",
        description = "Tüm komutları, dosya okuma/yazma, web ve MCP araçlarını sormadan doğrudan çalıştırır.",
        toolPermission = "always-proceed",
        agentMode = "accept-edits",
        enableSandbox = false,
        defaultAllowNonWorkspace = true,
        artifactReviewPolicy = "always-proceed",
        skipPermissionsFlag = true
    );

    companion object {
        fun fromId(raw: String?): LocalPermissionPreset =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: DEFAULT
    }
}

object DefaultAntigravityOptions {
    fun defaultModelOption(selectedValue: String? = null): SessionConfigOption {
        val choices = listOf(
            SessionConfigChoice("gemini-4-neon", "Gemini 4 Neon", "En güçlü genel muhakeme modeli"),
            SessionConfigChoice("gemini-4-carbon", "Gemini 4 Carbon", "Kodlama ve karmaşık mimari planlama"),
            SessionConfigChoice("gemini-4-hydrogen", "Gemini 4 Hydrogen", "Hızlı ve verimli günlük model"),
            SessionConfigChoice("orchestrator", "Orchestrator", "Planlayıcı ve yürütücü hibrit mod"),
            SessionConfigChoice("claude-sonnet-5-5", "Claude Sonnet 5.5", "Hızlı ve dengeli düşünme modeli"),
            SessionConfigChoice("claude-opus-5-5", "Claude Opus 5.5", "Derin analiz ve zorlu görevler")
        )
        val current = selectedValue?.takeIf { it.isNotBlank() } ?: choices.first().value
        return SessionConfigOption(
            id = "model",
            name = "Model",
            category = "model",
            currentValue = current,
            options = choices,
            isFallback = true
        )
    }

    fun defaultThinkingOption(selectedValue: String? = null): SessionConfigOption {
        val choices = listOf(
            SessionConfigChoice("low", "Low", "Hızlı yanıt, hafif muhakeme"),
            SessionConfigChoice("medium", "Medium", "Günlük geliştirme için dengeli"),
            SessionConfigChoice("high", "High", "Karmaşık mimari ve derin hata ayıklama"),
            SessionConfigChoice("xhigh", "Extra", "Ekstra yüksek muhakeme derinliği"),
            SessionConfigChoice("max", "Max", "En yüksek düşünme bütçesi")
        )
        val current = selectedValue?.takeIf { it.isNotBlank() } ?: "medium"
        return SessionConfigOption(
            id = "thought_level",
            name = "Thinking level",
            category = "thought_level",
            currentValue = current,
            options = choices,
            isFallback = true
        )
    }
}

