package dev.agypocket.app.data.network

import dev.agypocket.app.data.model.PermissionOption
import dev.agypocket.app.data.model.PendingPermission
import dev.agypocket.app.data.model.SessionConfigChoice
import dev.agypocket.app.data.model.SessionConfigOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

sealed class ParsedBridgeFrame {
    data class BridgeStatus(
        val seq: Long,
        val acpRunning: Boolean,
        val mode: String,
        val deviceName: String?,
        val workspaceRoot: String?,
        val bufferedFrom: Long,
        val latestSeq: Long,
        val error: String?
    ) : ParsedBridgeFrame()

    data class ReplayComplete(
        val replayedCount: Int,
        val latestSeq: Long,
        val gapDetected: Boolean
    ) : ParsedBridgeFrame()

    data class AcpMessage(
        val seq: Long,
        val payload: JsonObject
    ) : ParsedBridgeFrame()

    data object Pong : ParsedBridgeFrame()
    data class Unknown(val raw: String) : ParsedBridgeFrame()
}

object AcpJsonRpc {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun buildInitializeRequest(id: Long): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "initialize")
        put("params", buildJsonObject {
            put("protocolVersion", 1)
            put("clientInfo", buildJsonObject {
                put("name", "AgyPocket")
                put("title", "AgyPocket")
                put("version", "0.2.0")
            })
            // Set fs/terminal to false so agy acp executes tools locally with its own engine
            // instead of blocking while waiting for client-side fs/terminal RPC callbacks.
            put("clientCapabilities", buildJsonObject {
                put("fs", buildJsonObject {
                    put("readTextFile", false)
                    put("writeTextFile", false)
                })
                put("terminal", false)
            })
        })
    }.toString()

    fun buildSessionNewRequest(id: Long, cwd: String): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "session/new")
        put("params", buildJsonObject {
            put("cwd", cwd)
            put("mcpServers", buildJsonArray {})
        })
    }.toString()

    fun buildAuthenticateRequest(id: Long, methodId: String): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "authenticate")
        put("params", buildJsonObject {
            put("methodId", methodId)
        })
    }.toString()

    fun buildSessionPromptRequest(id: Long, sessionId: String, text: String): String =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", "session/prompt")
            put("params", buildJsonObject {
                put("sessionId", sessionId)
                put("prompt", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", text)
                    })
                })
            })
        }.toString()

    fun buildSessionCancelNotification(sessionId: String): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("method", "session/cancel")
        put("params", buildJsonObject {
            put("sessionId", sessionId)
        })
    }.toString()

    fun buildSetConfigOptionRequest(
        id: Long,
        sessionId: String,
        configId: String,
        value: String
    ): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "session/set_config_option")
        put("params", buildJsonObject {
            put("sessionId", sessionId)
            put("configId", configId)
            put("value", value)
        })
    }.toString()

    fun buildSetModelRequest(
        id: Long,
        sessionId: String,
        modelId: String
    ): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("method", "session/set_model")
        put("params", buildJsonObject {
            put("sessionId", sessionId)
            put("modelId", modelId)
        })
    }.toString()

    fun buildPermissionResponse(
        requestId: String,
        requestIdIsNumber: Boolean,
        optionId: String
    ): String = buildJsonObject {
        put("jsonrpc", "2.0")
        val idElem: JsonElement = if (requestIdIsNumber) {
            requestId.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(requestId)
        } else {
            JsonPrimitive(requestId)
        }
        put("id", idElem)
        put("result", buildJsonObject {
            put("outcome", buildJsonObject {
                put("outcome", "selected")
                put("optionId", optionId)
            })
        })
    }.toString()

    fun buildPing(): String = """{"type":"ping"}"""

    fun parseFrame(raw: String): ParsedBridgeFrame {
        val obj = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            return ParsedBridgeFrame.Unknown(raw)
        }

        if (obj["type"]?.jsonPrimitive?.contentOrNull == "pong") {
            return ParsedBridgeFrame.Pong
        }

        val seq = obj["seq"]?.jsonPrimitive?.longOrNull ?: 0L
        val kind = obj["kind"]?.jsonPrimitive?.contentOrNull
        val payload = obj["payload"] as? JsonObject ?: return ParsedBridgeFrame.Unknown(raw)

        return when (kind) {
            "bridge_status" -> ParsedBridgeFrame.BridgeStatus(
                seq = seq,
                acpRunning = payload["acp_running"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
                mode = payload["mode"]?.jsonPrimitive?.contentOrNull ?: "unknown",
                deviceName = payload["device_name"]?.jsonPrimitive?.contentOrNull,
                workspaceRoot = payload["workspace_root"]?.jsonPrimitive?.contentOrNull,
                bufferedFrom = payload["buffered_from"]?.jsonPrimitive?.longOrNull ?: 0L,
                latestSeq = payload["latest_seq"]?.jsonPrimitive?.longOrNull ?: 0L,
                error = payload["error"]?.jsonPrimitive?.contentOrNull
            )

            "replay_complete" -> ParsedBridgeFrame.ReplayComplete(
                replayedCount = payload["replayed_count"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0,
                latestSeq = payload["latest_seq"]?.jsonPrimitive?.longOrNull ?: 0L,
                gapDetected = payload["gap_detected"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
            )

            "acp" -> ParsedBridgeFrame.AcpMessage(seq = seq, payload = payload)

            else -> ParsedBridgeFrame.Unknown(raw)
        }
    }

    fun parsePermissionRequest(payload: JsonObject): PendingPermission? {
        if (payload["method"]?.jsonPrimitive?.contentOrNull != "session/request_permission") {
            return null
        }
        val idPrim = payload["id"]?.jsonPrimitive ?: return null
        val isNum = !idPrim.isString
        val idStr = idPrim.content
        val params = payload["params"] as? JsonObject ?: return null
        val sessionId = params["sessionId"]?.jsonPrimitive?.contentOrNull ?: ""
        val toolCall = params["toolCall"] as? JsonObject
        val toolCallId = toolCall?.get("toolCallId")?.jsonPrimitive?.contentOrNull ?: ""
        val title = toolCall?.get("title")?.jsonPrimitive?.contentOrNull ?: "Ajan izin istiyor"
        val rawInput = toolCall?.get("rawInput") as? JsonObject
        val commandPreview = rawInput?.get("command")?.jsonPrimitive?.contentOrNull
            ?: rawInput?.toString()

        val options = params["options"]?.jsonArray?.mapNotNull { elem ->
            val optObj = elem as? JsonObject ?: return@mapNotNull null
            val optId = optObj["optionId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = optObj["name"]?.jsonPrimitive?.contentOrNull ?: optId
            val kind = optObj["kind"]?.jsonPrimitive?.contentOrNull ?: optId
            PermissionOption(optionId = optId, name = name, kind = kind)
        }.orEmpty().ifEmpty {
            listOf(
                PermissionOption("allow_once", "Onayla", "allow_once"),
                PermissionOption("reject_once", "Reddet", "reject_once")
            )
        }

        return PendingPermission(
            requestId = idStr,
            requestIdIsNumber = isNum,
            sessionId = sessionId,
            toolCallId = toolCallId,
            title = title,
            commandPreview = commandPreview,
            options = options
        )
    }

    /**
     * Parses ACP `configOptions` (supporting flat or grouped options) and falls back to
     * legacy `models` (`currentModelId` + `availableModels`) if present.
     */
    fun parseConfigOptions(container: JsonObject): List<SessionConfigOption> {
        val parsed = mutableListOf<SessionConfigOption>()

        val rawOptions = (container["configOptions"] as? JsonArray)
            ?: (container["config_options"] as? JsonArray)
        if (rawOptions != null) {
            for (elem in rawOptions) {
                val optObj = elem as? JsonObject ?: continue
                val id = optObj["id"]?.jsonPrimitive?.contentOrNull
                    ?: optObj["configId"]?.jsonPrimitive?.contentOrNull
                    ?: continue
                val name = optObj["name"]?.jsonPrimitive?.contentOrNull ?: id
                val category = optObj["category"]?.jsonPrimitive?.contentOrNull
                val currentValue = optObj["currentValue"]?.jsonPrimitive?.contentOrNull
                    ?: optObj["current_value"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                val choices = parseChoices(optObj["options"] as? JsonArray)
                if (choices.isNotEmpty()) {
                    parsed.add(
                        SessionConfigOption(
                            id = id,
                            name = name,
                            category = category,
                            currentValue = currentValue.ifBlank { choices.first().value },
                            options = choices
                        )
                    )
                }
            }
        }

        // Legacy ACP `models` object fallback if no model configOption was advertised
        if (parsed.none { it.isModelOption }) {
            val modelsObj = container["models"] as? JsonObject
            val avail = (modelsObj?.get("availableModels") as? JsonArray)
                ?: (modelsObj?.get("available_models") as? JsonArray)
            if (avail != null) {
                val choices = avail.mapNotNull { elem ->
                    val m = elem as? JsonObject ?: return@mapNotNull null
                    val id = m["modelId"]?.jsonPrimitive?.contentOrNull
                        ?: m["model_id"]?.jsonPrimitive?.contentOrNull
                        ?: m["id"]?.jsonPrimitive?.contentOrNull
                        ?: return@mapNotNull null
                    val name = m["name"]?.jsonPrimitive?.contentOrNull ?: id
                    val desc = m["description"]?.jsonPrimitive?.contentOrNull
                    SessionConfigChoice(value = id, name = name, description = desc)
                }
                if (choices.isNotEmpty()) {
                    val cur = modelsObj?.get("currentModelId")?.jsonPrimitive?.contentOrNull
                        ?: modelsObj?.get("current_model_id")?.jsonPrimitive?.contentOrNull
                        ?: choices.first().value
                    parsed.add(
                        0,
                        SessionConfigOption(
                            id = "model",
                            name = "Model",
                            category = "model",
                            currentValue = cur,
                            options = choices,
                            isLegacyModelOption = true
                        )
                    )
                }
            }
        }

        return parsed
    }

    private fun parseChoices(arr: JsonArray?): List<SessionConfigChoice> {
        if (arr == null) return emptyList()
        val out = mutableListOf<SessionConfigChoice>()
        for (elem in arr) {
            val obj = elem as? JsonObject ?: continue
            // Grouped option shape: { "group": "...", "name": "...", "options": [ ... ] }
            val nested = obj["options"] as? JsonArray
            if (nested != null) {
                out.addAll(parseChoices(nested))
                continue
            }
            val value = obj["value"]?.jsonPrimitive?.contentOrNull ?: continue
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: value
            val desc = obj["description"]?.jsonPrimitive?.contentOrNull
            out.add(SessionConfigChoice(value = value, name = name, description = desc))
        }
        return out
    }

    /**
     * Extracts text content robustly from `session/update` chunks regardless of whether
     * `content` is a single object (`{"type":"text","text":"..."}`), an array of blocks,
     * or a direct string field (`text` / `delta`).
     */
    fun extractUpdateText(update: JsonObject): String? {
        val contentElem = update["content"]
        when (contentElem) {
            is JsonObject -> {
                contentElem["text"]?.jsonPrimitive?.contentOrNull?.let { return it }
            }
            is JsonArray -> {
                val joined = contentElem.mapNotNull { item ->
                    (item as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                }.joinToString("")
                if (joined.isNotEmpty()) return joined
            }
            is JsonPrimitive -> {
                contentElem.contentOrNull?.let { return it }
            }
            else -> {}
        }
        return update["text"]?.jsonPrimitive?.contentOrNull
            ?: update["delta"]?.jsonPrimitive?.contentOrNull
    }
}
