package dev.agypocket.app.data.network

import dev.agypocket.app.data.model.AdbActionResponse
import dev.agypocket.app.data.model.AdbStatusResponse
import dev.agypocket.app.data.model.BridgeStatusInfo
import dev.agypocket.app.data.model.ConnectionConfig
import dev.agypocket.app.data.model.FileContentResponse
import dev.agypocket.app.data.model.FilesResponse
import dev.agypocket.app.data.model.GitDiffResponse
import dev.agypocket.app.data.model.GitStatusResponse
import dev.agypocket.app.data.model.WorkspacesResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class HealthProbe(
    val version: String,
    val deviceName: String,
    val mode: String,
    val acpRunning: Boolean,
    val pairingCodeActive: Boolean
)

class BridgeApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val fastProbeClient = OkHttpClient.Builder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(2000, TimeUnit.MILLISECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private val json = AcpJsonRpc.json
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun probeHealth(host: String, port: Int): Result<HealthProbe> =
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url("http://$host:$port/health")
                    .get()
                    .build()
                fastProbeClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IOException("HTTP ${resp.code}"))
                    }
                    val obj = json.parseToJsonElement(body).jsonObject
                    Result.success(
                        HealthProbe(
                            version = obj["version"]?.jsonPrimitive?.contentOrNull ?: "0.1.0",
                            deviceName = obj["device_name"]?.jsonPrimitive?.contentOrNull ?: "Android-AVF",
                            mode = obj["mode"]?.jsonPrimitive?.contentOrNull ?: "acp",
                            acpRunning = obj["acp_running"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
                            pairingCodeActive = obj["pairing_code_active"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
                        )
                    )
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun claimPairingCode(
        host: String,
        port: Int,
        code: String
    ): Result<ConnectionConfig> = withContext(Dispatchers.IO) {
        try {
            val payload = buildJsonObject { put("code", code.trim()) }.toString()
            val request = Request.Builder()
                .url("http://$host:$port/api/pair/claim")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val serverErr = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    return@withContext Result.failure(
                        IOException(serverErr ?: "HTTP ${resp.code}: Eşleştirme başarısız")
                    )
                }
                val obj = json.parseToJsonElement(body).jsonObject
                val token = obj["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (token.isBlank()) {
                    return@withContext Result.failure(IOException("Sunucu geçersiz token döndürdü"))
                }
                val name = obj["device_name"]?.jsonPrimitive?.contentOrNull ?: "Android-AVF"
                Result.success(
                    ConnectionConfig(
                        host = host,
                        port = port,
                        token = token,
                        deviceName = name
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateCliConfig(
        config: ConnectionConfig,
        model: String? = null,
        effort: String? = null,
        permissionPreset: String? = null,
        toolPermission: String? = null,
        agentMode: String? = null,
        allowNonWorkspaceAccess: Boolean? = null,
        enableTerminalSandbox: Boolean? = null,
        artifactReviewPolicy: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val payload = buildJsonObject {
                if (!model.isNullOrBlank()) put("model", model)
                if (!effort.isNullOrBlank()) put("effort", effort)
                if (!permissionPreset.isNullOrBlank()) put("permission_preset", permissionPreset)
                if (!toolPermission.isNullOrBlank()) put("tool_permission", toolPermission)
                if (agentMode != null) put("agent_mode", agentMode)
                if (allowNonWorkspaceAccess != null) put("allow_non_workspace_access", allowNonWorkspaceAccess)
                if (enableTerminalSandbox != null) put("enable_terminal_sandbox", enableTerminalSandbox)
                if (!artifactReviewPolicy.isNullOrBlank()) put("artifact_review_policy", artifactReviewPolicy)
            }.toString()
            val request = Request.Builder()
                .url("${config.httpBaseUrl()}/api/cli/config")
                .header("Authorization", "Bearer ${config.token}")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException("HTTP ${resp.code}"))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchStatus(config: ConnectionConfig): Result<BridgeStatusInfo> =
        executeGet(config, "/api/status") { body ->
            val obj = json.parseToJsonElement(body).jsonObject
            val logObj = obj["event_log"]?.jsonObject
            BridgeStatusInfo(
                acpRunning = obj["acp_running"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
                mode = obj["mode"]?.jsonPrimitive?.contentOrNull ?: "unknown",
                deviceName = obj["device_name"]?.jsonPrimitive?.contentOrNull ?: config.deviceName,
                workspaceRoot = obj["workspace_root"]?.jsonPrimitive?.contentOrNull ?: "",
                bufferedFrom = logObj?.get("buffered_from")?.jsonPrimitive?.longOrNull ?: 0L,
                latestSeq = logObj?.get("latest_seq")?.jsonPrimitive?.longOrNull ?: 0L,
                uptimeSecs = obj["uptime_secs"]?.jsonPrimitive?.longOrNull ?: 0L,
                lastError = obj["last_error"]?.jsonPrimitive?.contentOrNull
            )
        }

    suspend fun fetchWorkspaces(config: ConnectionConfig): Result<WorkspacesResponse> =
        executeGet(config, "/api/workspaces") { body ->
            json.decodeFromString(WorkspacesResponse.serializer(), body)
        }

    suspend fun fetchFiles(
        config: ConnectionConfig,
        workspace: String?,
        relativePath: String
    ): Result<FilesResponse> = executeGet(
        config = config,
        path = "/api/files",
        query = buildMap {
            if (!workspace.isNullOrBlank()) put("workspace", workspace)
            if (relativePath.isNotBlank()) put("path", relativePath)
        }
    ) { body ->
        json.decodeFromString(FilesResponse.serializer(), body)
    }

    suspend fun fetchFileContent(
        config: ConnectionConfig,
        workspace: String?,
        relativePath: String
    ): Result<FileContentResponse> = executeGet(
        config = config,
        path = "/api/file",
        query = buildMap {
            if (!workspace.isNullOrBlank()) put("workspace", workspace)
            put("path", relativePath)
        }
    ) { body ->
        json.decodeFromString(FileContentResponse.serializer(), body)
    }

    suspend fun fetchGitStatus(
        config: ConnectionConfig,
        workspace: String?
    ): Result<GitStatusResponse> = executeGet(
        config = config,
        path = "/api/git/status",
        query = buildMap {
            if (!workspace.isNullOrBlank()) put("workspace", workspace)
        }
    ) { body ->
        json.decodeFromString(GitStatusResponse.serializer(), body)
    }

    suspend fun fetchGitDiff(
        config: ConnectionConfig,
        workspace: String?,
        file: String? = null
    ): Result<GitDiffResponse> = executeGet(
        config = config,
        path = "/api/git/diff",
        query = buildMap {
            if (!workspace.isNullOrBlank()) put("workspace", workspace)
            if (!file.isNullOrBlank()) put("file", file)
        }
    ) { body ->
        json.decodeFromString(GitDiffResponse.serializer(), body)
    }

    suspend fun downloadFile(
        config: ConnectionConfig,
        workspace: String?,
        relativePath: String,
        destFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        try {
            destFile.parentFile?.mkdirs()
            val base = "${config.httpBaseUrl()}/api/file/download".toHttpUrlOrNull()
                ?: return@withContext Result.failure(IllegalArgumentException("Geçersiz URL"))
            val urlBuilder = base.newBuilder()
                .addQueryParameter("path", relativePath)
            if (!workspace.isNullOrBlank()) {
                urlBuilder.addQueryParameter("workspace", workspace)
            }
            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("Authorization", "Bearer ${config.token}")
                .get()
                .build()

            downloadClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    val serverErr = runCatching {
                        json.parseToJsonElement(errBody).jsonObject["error"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    return@withContext Result.failure(
                        IOException(serverErr ?: "HTTP ${resp.code}: Dosya indirilemedi")
                    )
                }
                val body = resp.body ?: return@withContext Result.failure(IOException("Boş yanıt"))
                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            Result.success(destFile)
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    suspend fun fetchAdbStatus(config: ConnectionConfig): Result<AdbStatusResponse> =
        executeGet(config, "/api/adb/status") { body ->
            json.decodeFromString(AdbStatusResponse.serializer(), body)
        }

    suspend fun pairWirelessAdb(
        config: ConnectionConfig,
        port: Int,
        code: String,
        host: String = "127.0.0.1"
    ): Result<AdbActionResponse> = executeAdbPost(
        config = config,
        path = "/api/adb/pair",
        payload = buildJsonObject {
            put("host", host.trim().ifBlank { "127.0.0.1" })
            put("port", port)
            put("code", code.trim())
        }.toString()
    )

    suspend fun connectWirelessAdb(
        config: ConnectionConfig,
        port: Int,
        host: String = "127.0.0.1"
    ): Result<AdbActionResponse> = executeAdbPost(
        config = config,
        path = "/api/adb/connect",
        payload = buildJsonObject {
            put("host", host.trim().ifBlank { "127.0.0.1" })
            put("port", port)
        }.toString()
    )

    suspend fun disconnectWirelessAdb(config: ConnectionConfig): Result<AdbActionResponse> =
        executeAdbPost(
            config = config,
            path = "/api/adb/disconnect",
            payload = "{}"
        )

    suspend fun fetchTestScreenshot(
        config: ConnectionConfig,
        destFile: File,
        live: Boolean = false
    ): Result<File> = withContext(Dispatchers.IO) {
        val tempFile = File(destFile.parentFile, "${destFile.name}.part")
        try {
            destFile.parentFile?.mkdirs()
            val base = "${config.httpBaseUrl()}/api/adb/screenshot".toHttpUrlOrNull()
                ?: return@withContext Result.failure(IllegalArgumentException("Geçersiz URL"))
            val url = base.newBuilder()
                .addQueryParameter("live", if (live) "true" else "false")
                .build()
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${config.token}")
                .get()
                .build()

            downloadClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    val serverErr = runCatching {
                        json.parseToJsonElement(errBody).jsonObject["error"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    return@withContext Result.failure(
                        IOException(serverErr ?: "HTTP ${resp.code}: Ekran görüntüsü alınamadı")
                    )
                }
                val body = resp.body ?: return@withContext Result.failure(IOException("Boş yanıt"))
                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            Result.success(destFile)
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    private suspend fun executeAdbPost(
        config: ConnectionConfig,
        path: String,
        payload: String
    ): Result<AdbActionResponse> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("${config.httpBaseUrl()}$path")
                .header("Authorization", "Bearer ${config.token}")
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            downloadClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val parsed = runCatching {
                    json.decodeFromString(AdbActionResponse.serializer(), body)
                }.getOrNull()
                if (parsed != null) {
                    Result.success(parsed)
                } else if (!resp.isSuccessful) {
                    Result.failure(IOException("HTTP ${resp.code}: ${body.take(200)}"))
                } else {
                    Result.failure(IOException("Geçersiz ADB sunucu yanıtı"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun <T> executeGet(
        config: ConnectionConfig,
        path: String,
        query: Map<String, String> = emptyMap(),
        parser: (String) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        try {
            val base = "${config.httpBaseUrl()}$path".toHttpUrlOrNull()
                ?: return@withContext Result.failure(IllegalArgumentException("Geçersiz URL"))
            val urlBuilder = base.newBuilder()
            query.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("Authorization", "Bearer ${config.token}")
                .get()
                .build()

            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("HTTP ${resp.code}: ${body.take(200)}")
                    )
                }
                Result.success(parser(body))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
