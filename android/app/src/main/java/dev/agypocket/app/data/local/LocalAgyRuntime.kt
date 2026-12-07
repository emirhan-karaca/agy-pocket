package dev.agypocket.app.data.local

import android.content.Context
import android.os.Build
import android.os.Environment
import dev.agypocket.app.data.model.FileContentResponse
import dev.agypocket.app.data.model.FileEntry
import dev.agypocket.app.data.model.LocalPermissionPreset
import dev.agypocket.app.data.model.WorkspaceInfo
import dev.agypocket.app.data.network.AcpJsonRpc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/**
 * Termux-free embedded runtime executing Google's official `android_arm64` Antigravity binary
 * extracted by Android PackageManager at `nativeLibraryDir/libagy.so`.
 *
 * Provides:
 * 1. Direct `libagy.so acp` JSON-RPC 2.0 stdin/stdout subprocess
 * 2. Interactive `libagy.so acp --login` in-app Google OAuth flow
 * 3. Built-in mini-terminal running `/system/bin/sh` with `agy` available on PATH/alias
 * 4. Native local workspace & file browser without needing an external bridge daemon
 */
class LocalAgyRuntime(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onAcpPayload: (JsonObject) -> Unit,
    private val onStateChanged: (running: Boolean, error: String?) -> Unit,
    private val onLog: (String) -> Unit
) {
    val homeDir: File = File(context.filesDir, "home").apply { mkdirs() }
    val projectsDir: File = File(homeDir, "projects").apply { mkdirs() }
    val defaultWorkspaceDir: File = File(projectsDir, "default").apply { mkdirs() }
    private val tmpDir: File = File(context.cacheDir, "tmp").apply { mkdirs() }
    private val xdgConfigDir: File = File(homeDir, ".config").apply { mkdirs() }
    private val xdgCacheDir: File = File(context.cacheDir, "xdg_cache").apply { mkdirs() }

    private val writeLock = Any()

    @Volatile
    private var acpProcess: Process? = null

    @Volatile
    private var acpWriter: BufferedWriter? = null

    private var stdoutJob: Job? = null
    private var stderrJob: Job? = null
    private var waitJob: Job? = null

    @Volatile
    private var loginProcess: Process? = null

    @Volatile
    private var loginWriter: BufferedWriter? = null

    private var loginJob: Job? = null

    fun agyBinaryFile(): File = File(context.applicationInfo.nativeLibraryDir, "libagy.so")

    fun isEmbeddedBinaryAvailable(): Boolean {
        val f = agyBinaryFile()
        return f.exists() && f.canExecute()
    }

    fun hasCachedCredentials(geminiApiKey: String?): Boolean {
        if (!geminiApiKey.isNullOrBlank()) return true
        val geminiDir = File(homeDir, ".gemini")
        if (!geminiDir.exists()) return false
        val files = geminiDir.walkTopDown().maxDepth(3).filter { it.isFile }.toList()
        return files.any {
            val n = it.name.lowercase()
            n.contains("cred") || n.contains("oauth") || n.contains("token") || n.contains("auth")
        }
    }

    fun buildEnvironment(geminiApiKey: String?): Map<String, String> = buildMap {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        put("HOME", homeDir.absolutePath)
        put("TMPDIR", tmpDir.absolutePath)
        put("XDG_CONFIG_HOME", xdgConfigDir.absolutePath)
        put("XDG_CACHE_HOME", xdgCacheDir.absolutePath)
        put("SHELL", "/system/bin/sh")
        put("TERM", "xterm-256color")
        put("NO_COLOR", "1")
        put("PATH", "$nativeDir:/system/bin:/system/xbin")
        val extStorage = Environment.getExternalStorageDirectory()
        if (extStorage != null) {
            put("EXTERNAL_STORAGE", extStorage.absolutePath)
        }
        val certDirs = listOf("/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts")
            .filter { File(it).isDirectory }
        if (certDirs.isNotEmpty()) {
            put("SSL_CERT_DIR", certDirs.first())
        }
        if (!geminiApiKey.isNullOrBlank()) {
            put("GEMINI_API_KEY", geminiApiKey)
        }
    }

    fun startAcp(
        workspacePath: String,
        geminiApiKey: String?,
        permissionPreset: LocalPermissionPreset = LocalPermissionPreset.DEFAULT,
        allowNonWorkspaceAccess: Boolean = permissionPreset.defaultAllowNonWorkspace
    ) {
        stopAcp()

        val bin = agyBinaryFile()
        if (!bin.exists()) {
            onStateChanged(false, "Dahili agy motoru bulunamadı (${bin.absolutePath})")
            return
        }

        val cwd = File(workspacePath).takeIf { it.isDirectory } ?: defaultWorkspaceDir
        cwd.mkdirs()

        // Ensure CLI settings reflect API key mode and chosen local permission preset
        syncSettingsJson(
            model = null,
            effort = null,
            useGeminiApiProvider = !geminiApiKey.isNullOrBlank(),
            permissionPreset = permissionPreset,
            allowNonWorkspaceAccess = allowNonWorkspaceAccess
        )

        try {
            val command = buildList {
                add(bin.absolutePath)
                add("acp")
                add("--disable-telemetry")
                if (permissionPreset.skipPermissionsFlag) {
                    add("--dangerously-skip-permissions")
                }
            }
            val pb = ProcessBuilder(command)
                .directory(cwd)
            pb.environment().putAll(buildEnvironment(geminiApiKey))

            onLog("[runtime] Başlatılıyor: ${command.drop(1).joinToString(" ")} (preset=${permissionPreset.id}, cwd=${cwd.absolutePath})")
            val proc = pb.start()
            acpProcess = proc
            acpWriter = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))

            onStateChanged(true, null)

            stdoutJob = scope.launch(Dispatchers.IO) {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            val trimmed = line.trim()
                            if (trimmed.isEmpty()) continue
                            try {
                                val elem = AcpJsonRpc.json.parseToJsonElement(trimmed)
                                val obj = elem as? JsonObject
                                if (obj != null) {
                                    onAcpPayload(obj)
                                } else {
                                    onLog("[stdout] $trimmed")
                                }
                            } catch (_: Exception) {
                                onLog("[stdout] $trimmed")
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (acpProcess === proc) {
                        onLog("[stdout-err] ${e.message}")
                    }
                }
            }

            stderrJob = scope.launch(Dispatchers.IO) {
                try {
                    BufferedReader(InputStreamReader(proc.errorStream, StandardCharsets.UTF_8)).use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            if (line.isNotBlank()) {
                                onLog("[stderr] $line")
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            waitJob = scope.launch(Dispatchers.IO) {
                val exitCode = try {
                    proc.waitFor()
                } catch (_: InterruptedException) {
                    return@launch
                }
                if (acpProcess === proc) {
                    acpProcess = null
                    acpWriter = null
                    onLog("[runtime] agy acp sonlandı (kod=$exitCode)")
                    onStateChanged(false, "Dahili agy motoru durdu (kod $exitCode)")
                }
            }
        } catch (e: Exception) {
            onLog("[runtime-err] Başlatılamadı: ${e.message}")
            onStateChanged(false, "Başlatılamadı: ${e.message}")
        }
    }

    fun sendJsonRpc(frame: String): Boolean {
        synchronized(writeLock) {
            val w = acpWriter ?: return false
            return try {
                w.write(frame)
                w.newLine()
                w.flush()
                true
            } catch (e: Exception) {
                onLog("[stdin-err] ${e.message}")
                false
            }
        }
    }

    fun stopAcp() {
        stdoutJob?.cancel()
        stderrJob?.cancel()
        waitJob?.cancel()
        synchronized(writeLock) {
            try {
                acpWriter?.close()
            } catch (_: Exception) {
            }
            acpWriter = null
        }
        acpProcess?.let { proc ->
            acpProcess = null
            try {
                proc.destroy()
            } catch (_: Exception) {
            }
        }
    }

    fun startInteractiveLogin(
        onOutputChunk: (String) -> Unit,
        onUrlDetected: (String) -> Unit,
        onFinished: (success: Boolean, exitCode: Int) -> Unit
    ) {
        cancelLogin()

        val bin = agyBinaryFile()
        if (!bin.exists()) {
            onOutputChunk("Hata: Dahili libagy.so bulunamadı.\n")
            onFinished(false, -1)
            return
        }

        val urlRegex = Regex("""https://[^\s"'<>)\]]+""")

        loginJob = scope.launch(Dispatchers.IO) {
            try {
                val pb = ProcessBuilder(bin.absolutePath, "acp", "--login")
                    .directory(defaultWorkspaceDir)
                    .redirectErrorStream(true)
                pb.environment().putAll(buildEnvironment(geminiApiKey = null))

                val proc = pb.start()
                loginProcess = proc
                loginWriter = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))

                val reader = InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)
                val buf = CharArray(512)
                val lineAccum = StringBuilder()

                while (isActive) {
                    val read = reader.read(buf)
                    if (read <= 0) break
                    val chunk = String(buf, 0, read)
                    onOutputChunk(chunk)
                    lineAccum.append(chunk)
                    val match = urlRegex.find(lineAccum.toString())
                    if (match != null) {
                        onUrlDetected(match.value)
                    }
                }

                val code = proc.waitFor()
                if (loginProcess === proc) {
                    loginProcess = null
                    loginWriter = null
                }
                onFinished(code == 0, code)
            } catch (e: Exception) {
                onOutputChunk("\nGiriş hatası: ${e.message}\n")
                onFinished(false, -1)
            }
        }
    }

    fun submitLoginCode(code: String): Boolean {
        val w = loginWriter ?: return false
        return try {
            w.write(code.trim())
            w.newLine()
            w.flush()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun cancelLogin() {
        loginJob?.cancel()
        loginJob = null
        try {
            loginWriter?.close()
        } catch (_: Exception) {
        }
        loginWriter = null
        try {
            loginProcess?.destroy()
        } catch (_: Exception) {
        }
        loginProcess = null
    }

    /**
     * Built-in Mini-Terminal runner executing commands via Android's native `/system/bin/sh`
     * with `agy` mapped directly to `libagy.so`.
     */
    suspend fun runShellCommand(
        command: String,
        workspacePath: String?,
        geminiApiKey: String?
    ): String = withContext(Dispatchers.IO) {
        val cwd = workspacePath?.let { File(it) }?.takeIf { it.isDirectory } ?: defaultWorkspaceDir
        val agyBin = agyBinaryFile().absolutePath
        // Define `agy()` shell function so user can type `agy --version`, `agy /help`, etc. naturally!
        val wrapped = "agy() { \"$agyBin\" \"\$@\"; }; $command"

        try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", wrapped)
                .directory(cwd)
                .redirectErrorStream(true)
            pb.environment().putAll(buildEnvironment(geminiApiKey))
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
            val code = proc.waitFor()
            if (out.isBlank()) "(çıkış kodu: $code)" else out.trimEnd()
        } catch (e: Exception) {
            "Hata: ${e.message}"
        }
    }

    fun syncSettingsJson(
        model: String? = null,
        effort: String? = null,
        useGeminiApiProvider: Boolean? = null,
        permissionPreset: LocalPermissionPreset? = null,
        allowNonWorkspaceAccess: Boolean? = null
    ) {
        try {
            val settingsFile = File(homeDir, ".gemini/antigravity-cli/settings.json")
            settingsFile.parentFile?.mkdirs()
            val existing: MutableMap<String, kotlinx.serialization.json.JsonElement> = if (settingsFile.exists()) {
                runCatching {
                    AcpJsonRpc.json.parseToJsonElement(settingsFile.readText()).jsonObject.toMutableMap()
                }.getOrDefault(mutableMapOf())
            } else {
                mutableMapOf()
            }

            if (permissionPreset != null && permissionPreset != LocalPermissionPreset.TURBO) {
                existing.remove("permissions")
            }

            val updated = buildJsonObject {
                existing.forEach { (k, v) -> put(k, v) }
                if (!model.isNullOrBlank()) put("model", model)
                if (!effort.isNullOrBlank()) put("effort", effort)
                if (useGeminiApiProvider != null) {
                    put("modelProvider", if (useGeminiApiProvider) "gemini" else "")
                }
                if (permissionPreset != null) {
                    put("toolPermission", permissionPreset.toolPermission)
                    put("agentMode", permissionPreset.agentMode)
                    put("enableTerminalSandbox", permissionPreset.enableSandbox)
                    put("artifactReviewPolicy", permissionPreset.artifactReviewPolicy)
                    if (permissionPreset == LocalPermissionPreset.TURBO) {
                        put(
                            "permissions",
                            buildJsonObject {
                                put(
                                    "allow",
                                    buildJsonArray {
                                        add(kotlinx.serialization.json.JsonPrimitive("command(*)"))
                                        add(kotlinx.serialization.json.JsonPrimitive("read_file(*)"))
                                        add(kotlinx.serialization.json.JsonPrimitive("write_file(*)"))
                                        add(kotlinx.serialization.json.JsonPrimitive("read_url(*)"))
                                        add(kotlinx.serialization.json.JsonPrimitive("execute_url(*)"))
                                        add(kotlinx.serialization.json.JsonPrimitive("mcp(*)"))
                                    }
                                )
                            }
                        )
                    }
                }
                if (allowNonWorkspaceAccess != null) {
                    put("allowNonWorkspaceAccess", allowNonWorkspaceAccess)
                }
            }
            settingsFile.writeText(updated.toString(), StandardCharsets.UTF_8)
        } catch (e: Exception) {
            onLog("[settings-err] ${e.message}")
        }
    }

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }

    // --- Native Local Workspace & File Explorer (No External Bridge Needed!) ---

    fun listWorkspaces(): List<WorkspaceInfo> {
        defaultWorkspaceDir.mkdirs()
        val dirs = projectsDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
        val list = dirs.map { dir ->
            WorkspaceInfo(
                name = dir.name,
                path = dir.absolutePath,
                isGit = File(dir, ".git").exists(),
                branch = readGitBranch(dir)
            )
        }.toMutableList()

        // Expose shared device storage as a workspace when All Files Access is granted
        if (hasAllFilesAccess()) {
            val sdcard = Environment.getExternalStorageDirectory()
            if (sdcard != null && sdcard.isDirectory && sdcard.canRead()) {
                list.add(
                    WorkspaceInfo(
                        name = "Dahili Depolama (/sdcard)",
                        path = sdcard.absolutePath,
                        isGit = File(sdcard, ".git").exists(),
                        branch = readGitBranch(sdcard)
                    )
                )
            }
        }
        return list
    }

    fun createWorkspace(name: String): WorkspaceInfo {
        val safe = name.trim().replace(Regex("[^a-zA-Z0-9._-]"), "-").ifBlank { "proje" }
        val dir = File(projectsDir, safe).apply { mkdirs() }
        return WorkspaceInfo(
            name = dir.name,
            path = dir.absolutePath,
            isGit = File(dir, ".git").exists(),
            branch = readGitBranch(dir)
        )
    }

    fun listFiles(workspacePath: String, relativeSubpath: String): List<FileEntry> {
        val root = File(workspacePath).canonicalFile
        val target = resolveConfined(root, relativeSubpath)
        if (!target.isDirectory) return emptyList()
        return target.listFiles()
            ?.filter { it.name != ".git" && it.name != "node_modules" && it.name != "target" }
            ?.map { f ->
                val rel = f.canonicalFile.relativeTo(root).path.replace('\\', '/')
                FileEntry(
                    name = f.name,
                    relativePath = rel,
                    isDir = f.isDirectory,
                    size = if (f.isDirectory) 0L else f.length()
                )
            }
            ?.sortedWith(compareByDescending<FileEntry> { it.isDir }.thenBy { it.name.lowercase() })
            .orEmpty()
    }

    fun readFilePreview(workspacePath: String, relativePath: String): FileContentResponse {
        val root = File(workspacePath).canonicalFile
        val target = resolveConfined(root, relativePath)
        val size = target.length()
        val maxBytes = 512 * 1024L
        val truncated = size > maxBytes
        val raw = target.inputStream().use { input ->
            val cap = minOf(size, maxBytes).toInt()
            val bytes = ByteArray(cap)
            var off = 0
            while (off < cap) {
                val n = input.read(bytes, off, cap - off)
                if (n <= 0) break
                off += n
            }
            bytes.copyOf(off)
        }
        val isBinary = raw.take(4096).any { it == 0.toByte() }
        val content = if (isBinary) "[İkili dosya: $size bayt]" else String(raw, StandardCharsets.UTF_8)
        return FileContentResponse(
            relativePath = relativePath,
            size = size,
            truncated = truncated,
            isBinary = isBinary,
            content = content
        )
    }

    fun resolveWorkspaceFile(workspacePath: String, relativePath: String): File {
        val root = File(workspacePath).canonicalFile
        return resolveConfined(root, relativePath)
    }

    private fun resolveConfined(canonicalRoot: File, relative: String): File {
        val clean = relative.trim().trimStart('/', '\\')
        val candidate = if (clean.isEmpty() || clean == ".") canonicalRoot else File(canonicalRoot, clean)
        val canonicalTarget = candidate.canonicalFile
        require(canonicalTarget.path.startsWith(canonicalRoot.path)) {
            "Dosya yolu çalışma alanı dışına çıkamaz"
        }
        return canonicalTarget
    }

    private fun readGitBranch(dir: File): String? {
        val head = File(dir, ".git/HEAD")
        if (!head.isFile) return null
        val text = runCatching { head.readText().trim() }.getOrNull() ?: return null
        return if (text.startsWith("ref: refs/heads/")) {
            text.removePrefix("ref: refs/heads/")
        } else {
            text.take(7)
        }
    }
}
