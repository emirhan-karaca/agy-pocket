package dev.agypocket.app.util

import dev.agypocket.app.data.model.ConnectionConfig
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object PairingUriParser {
    /**
     * Parses `agypocket://pair?host=127.0.0.1&port=18420&token=<hex>&name=Android-AVF`.
     * Pure JVM implementation so unit tests run directly without Android framework mocks.
     */
    fun parse(raw: String): Result<ConnectionConfig> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Boş eşleştirme metni"))
        }

        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            return Result.failure(IllegalArgumentException("Geçersiz URI formatı: ${e.message}"))
        }

        if (!uri.scheme.equals("agypocket", ignoreCase = true) ||
            !uri.host.equals("pair", ignoreCase = true)
        ) {
            return Result.failure(IllegalArgumentException("agypocket://pair?... formatı bekleniyor"))
        }

        val params = parseQuery(uri.rawQuery ?: "")
        val host = params["host"]?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
        val port = params["port"]?.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Geçersiz veya eksik port"))
        if (port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Port 1–65535 aralığında olmalı"))
        }

        val token = params["token"]?.trim().orEmpty()
        if (token.length < 16) {
            return Result.failure(IllegalArgumentException("Geçersiz veya çok kısa eşleştirme token'ı"))
        }

        val name = params["name"]?.takeIf { it.isNotBlank() } ?: "Android-AVF"

        return Result.success(
            ConnectionConfig(
                host = host,
                port = port,
                token = token,
                deviceName = name
            )
        )
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            result[decode(key)] = decode(value)
        }
        return result
    }

    private fun decode(s: String): String =
        URLDecoder.decode(s, StandardCharsets.UTF_8.name())
}
