package dev.agypocket.app.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URI

/**
 * Extracts and validates web preview URLs (local dev servers and standard https/http sites)
 * from agent responses or terminal logs, and safely launches the external system browser.
 */
object WebPreviewHelper {

    private val urlRegex = Regex(
        pattern = """\bhttps?://[^\s<>"'`\)\]]+""",
        option = RegexOption.IGNORE_CASE
    )

    private val trailingPunctuation = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'', '>')

    /**
     * Extracts clean `http://` and `https://` URLs from text, rewriting `0.0.0.0` / `[::]`
     * dev-server bind hosts to `127.0.0.1` so they open immediately on-device.
     */
    fun extractPreviewUrls(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (match in urlRegex.findAll(text)) {
            var candidate = match.value.trimEnd(*trailingPunctuation)
            candidate = rewriteWildcardBindHost(candidate)
            if (isAllowedWebUrl(candidate)) {
                seen.add(candidate)
            }
        }
        // Prioritize local dev server URLs first so localhost previews appear front-and-center
        val local = seen.filter { isLocalDevUrl(it) }
        val remote = seen.filterNot { isLocalDevUrl(it) }
        return (local + remote).take(8)
    }

    /**
     * Normalizes user-entered address bar text into a safe `http://` or `https://` URL,
     * rejecting dangerous schemes (`javascript:`, `file:`, `intent:`, `content:`).
     */
    fun normalizeUserUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("javascript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("intent:") ||
            lower.startsWith("data:")
        ) {
            return null
        }

        val withScheme = when {
            lower.startsWith("http://") || lower.startsWith("https://") -> trimmed
            lower.startsWith("localhost") ||
                lower.startsWith("127.0.0.1") ||
                lower.startsWith("0.0.0.0") ||
                lower.startsWith("10.0.2.2") ||
                lower.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}(:\d+)?(/.*)?$""")) -> "http://$trimmed"
            else -> "https://$trimmed"
        }

        val rewritten = rewriteWildcardBindHost(withScheme)
        return rewritten.takeIf { isAllowedWebUrl(it) }
    }

    fun isAllowedWebUrl(url: String): Boolean {
        return try {
            val parsed = URI(url)
            val scheme = parsed.scheme?.lowercase() ?: return false
            (scheme == "http" || scheme == "https") && !parsed.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun isLocalDevUrl(url: String): Boolean {
        return try {
            val host = URI(url).host?.lowercase() ?: return false
            host == "localhost" ||
                host == "127.0.0.1" ||
                host == "10.0.2.2" ||
                host.startsWith("192.168.") ||
                host.startsWith("10.")
        } catch (_: Exception) {
            false
        }
    }

    private fun rewriteWildcardBindHost(url: String): String =
        url.replace(Regex("""^(https?://)(0\.0\.0\.0|\[::\]|\[0:0:0:0:0:0:0:0\])""", RegexOption.IGNORE_CASE), "$1127.0.0.1")

    fun openInExternalBrowser(context: Context, rawUrl: String): Result<Unit> {
        val safeUrl = normalizeUserUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Geçersiz veya izin verilmeyen web adresi"))
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }
    }
}
