package dev.agypocket.app.data.storage

import android.content.Context
import dev.agypocket.app.data.model.StoredChatSession
import dev.agypocket.app.data.network.AcpJsonRpc
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Persists recent chat sessions atomically under `filesDir/chat_history/sessions.json`
 * so conversations survive process death and can be resumed from the Drawer.
 */
class ChatHistoryStore(context: Context) {
    private val historyDir = File(context.applicationContext.filesDir, "chat_history").apply { mkdirs() }
    private val sessionsFile = File(historyDir, "sessions.json")
    private val lock = Any()
    private val listSerializer = ListSerializer(StoredChatSession.serializer())

    fun loadAll(): List<StoredChatSession> = synchronized(lock) {
        if (!sessionsFile.isFile) return emptyList()
        runCatching {
            val raw = sessionsFile.readText(StandardCharsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            AcpJsonRpc.json.decodeFromString(listSerializer, raw)
                .sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    fun upsertSession(session: StoredChatSession): List<StoredChatSession> = synchronized(lock) {
        val current = loadAll().filterNot { it.id == session.id }.toMutableList()
        val capped = session.copy(messages = session.messages.takeLast(MAX_MESSAGES_PER_SESSION))
        current.add(0, capped)
        val trimmed = current.sortedByDescending { it.updatedAtMs }.take(MAX_SESSIONS)
        persistLocked(trimmed)
        trimmed
    }

    fun deleteSession(sessionId: String): List<StoredChatSession> = synchronized(lock) {
        val next = loadAll().filterNot { it.id == sessionId }
        persistLocked(next)
        next
    }

    fun clearAll() = synchronized(lock) {
        runCatching { sessionsFile.delete() }
    }

    private fun persistLocked(sessions: List<StoredChatSession>) {
        runCatching {
            historyDir.mkdirs()
            val encoded = AcpJsonRpc.json.encodeToString(listSerializer, sessions)
            val tmp = File(historyDir, "sessions.json.tmp")
            tmp.writeText(encoded, StandardCharsets.UTF_8)
            if (sessionsFile.exists()) sessionsFile.delete()
            if (!tmp.renameTo(sessionsFile)) {
                tmp.copyTo(sessionsFile, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        private const val MAX_SESSIONS = 40
        private const val MAX_MESSAGES_PER_SESSION = 200
    }
}
