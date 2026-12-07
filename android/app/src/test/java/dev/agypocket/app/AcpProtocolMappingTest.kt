package dev.agypocket.app

import dev.agypocket.app.data.model.AdbActionResponse
import dev.agypocket.app.data.model.AdbStatusResponse
import dev.agypocket.app.data.network.AcpJsonRpc
import dev.agypocket.app.data.network.ParsedBridgeFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpProtocolMappingTest {

    @Test
    fun parsesReplayCompleteAndPermissionRequest() {
        val replayRaw = """
            {"seq":0,"ts":1765000000000,"kind":"replay_complete","payload":{"replayed_count":7,"latest_seq":42,"gap_detected":false}}
        """.trimIndent()
        val replay = AcpJsonRpc.parseFrame(replayRaw) as ParsedBridgeFrame.ReplayComplete
        assertEquals(7, replay.replayedCount)
        assertEquals(42L, replay.latestSeq)
        assertEquals(false, replay.gapDetected)

        val permRaw = """
            {
              "seq": 43,
              "ts": 1765000001000,
              "kind": "acp",
              "payload": {
                "jsonrpc": "2.0",
                "id": 10001,
                "method": "session/request_permission",
                "params": {
                  "sessionId": "sess-1",
                  "toolCall": {
                    "toolCallId": "tc-1",
                    "title": "Run shell command",
                    "rawInput": { "command": "cargo test" }
                  },
                  "options": [
                    { "optionId": "allow_once", "name": "Approve Once", "kind": "allow_once" },
                    { "optionId": "reject_once", "name": "Deny", "kind": "reject_once" }
                  ]
                }
              }
            }
        """.trimIndent()

        val acp = AcpJsonRpc.parseFrame(permRaw) as ParsedBridgeFrame.AcpMessage
        assertEquals(43L, acp.seq)
        val perm = AcpJsonRpc.parsePermissionRequest(acp.payload)
        assertNotNull(perm)
        assertEquals("10001", perm!!.requestId)
        assertTrue(perm.requestIdIsNumber)
        assertEquals("cargo test", perm.commandPreview)
        assertEquals(2, perm.options.size)

        val response = AcpJsonRpc.buildPermissionResponse(perm.requestId, perm.requestIdIsNumber, "allow_once")
        assertTrue(response.contains("\"id\":10001"))
        assertTrue(response.contains("\"optionId\":\"allow_once\""))
    }

    @Test
    fun parsesConfigOptionsForModelAndThinkingLevel() {
        val raw = """
            {
              "seq": 10,
              "ts": 1765000002000,
              "kind": "acp",
              "payload": {
                "jsonrpc": "2.0",
                "id": 2,
                "result": {
                  "sessionId": "sess-1",
                  "configOptions": [
                    {
                      "id": "model",
                      "name": "Model",
                      "category": "model",
                      "currentValue": "gemini-4-neon",
                      "options": [
                        { "value": "gemini-4-neon", "name": "Gemini 4 Neon" },
                        { "value": "gemini-4-hydrogen", "name": "Gemini 4 Hydrogen" }
                      ]
                    },
                    {
                      "id": "thought_level",
                      "name": "Thinking level",
                      "category": "thought_level",
                      "currentValue": "high",
                      "options": [
                        { "value": "low", "name": "Low" },
                        { "value": "high", "name": "High" },
                        { "value": "xhigh", "name": "Extra" }
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val acp = AcpJsonRpc.parseFrame(raw) as ParsedBridgeFrame.AcpMessage
        val resultObj = acp.payload["result"] as kotlinx.serialization.json.JsonObject
        val opts = AcpJsonRpc.parseConfigOptions(resultObj)
        assertEquals(2, opts.size)
        val modelOpt = opts.first { it.isModelOption }
        val thinkOpt = opts.first { it.isThinkingOption }
        assertEquals("Gemini 4 Neon", modelOpt.currentLabel)
        assertEquals("High", thinkOpt.currentLabel)

        val setReq = AcpJsonRpc.buildSetConfigOptionRequest(9, "sess-1", "thought_level", "xhigh")
        assertTrue(setReq.contains("\"method\":\"session/set_config_option\""))
        assertTrue(setReq.contains("\"configId\":\"thought_level\""))
        assertTrue(setReq.contains("\"value\":\"xhigh\""))
    }

    @Test
    fun initializeUsesClientCapabilitiesFalseAndSessionNewIncludesCwd() {
        val init = AcpJsonRpc.buildInitializeRequest(1)
        assertTrue(init.contains("\"clientCapabilities\""))
        assertTrue(init.contains("\"readTextFile\":false"))
        assertTrue(init.contains("\"terminal\":false"))

        val sess = AcpJsonRpc.buildSessionNewRequest(2, "/data/user/0/dev.agypocket.app/files/home/projects/default")
        assertTrue(sess.contains("\"cwd\":\"/data/user/0/dev.agypocket.app/files/home/projects/default\""))
    }

    @Test
    fun parsesAdbStatusAndActionResponses() {
        val statusRaw = """
            {
              "adb_available": true,
              "connected": true,
              "devices": [
                { "serial": "127.0.0.1:41235", "state": "device", "detail": "model:Pixel_9" }
              ],
              "java_available": true,
              "gradle_available": true,
              "aapt2_available": true,
              "android_sdk_home": "/home/user/android-sdk",
              "android_build_ready": true
            }
        """.trimIndent()
        val status = AcpJsonRpc.json.decodeFromString(AdbStatusResponse.serializer(), statusRaw)
        assertTrue(status.adbAvailable)
        assertTrue(status.connected)
        assertTrue(status.androidBuildReady)
        assertEquals(1, status.devices.size)
        assertEquals("127.0.0.1:41235", status.devices.first().serial)
        assertEquals("/home/user/android-sdk", status.androidSdkHome)

        val actionRaw = """
            {
              "ok": false,
              "output": "",
              "error": "Eslestirme kodu 6 haneli rakam olmalidir"
            }
        """.trimIndent()
        val action = AcpJsonRpc.json.decodeFromString(AdbActionResponse.serializer(), actionRaw)
        assertEquals(false, action.ok)
        assertEquals("Eslestirme kodu 6 haneli rakam olmalidir", action.error)
    }
}
