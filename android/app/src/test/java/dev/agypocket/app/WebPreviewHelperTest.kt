package dev.agypocket.app

import dev.agypocket.app.util.WebPreviewHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPreviewHelperTest {

    @Test
    fun extractsAndPrioritizesLocalDevUrlsWithWildcardRewrite() {
        val sample = """
            Docs: https://developer.android.com/compose.
            VITE v6.0.0 ready in 210 ms
            ➜  Local:   http://0.0.0.0:5173/app,
            ➜  Fallback: http://localhost:3000/
        """.trimIndent()

        val urls = WebPreviewHelper.extractPreviewUrls(sample)
        assertEquals(3, urls.size)
        // Local dev servers come first and 0.0.0.0 is rewritten to 127.0.0.1
        assertEquals("http://127.0.0.1:5173/app", urls[0])
        assertEquals("http://localhost:3000/", urls[1])
        assertEquals("https://developer.android.com/compose", urls[2])
        assertTrue(WebPreviewHelper.isLocalDevUrl(urls[0]))
        assertFalse(WebPreviewHelper.isLocalDevUrl(urls[2]))
    }

    @Test
    fun normalizesValidUserUrlsAndBlocksDangerousSchemes() {
        assertEquals("http://localhost:3000", WebPreviewHelper.normalizeUserUrl("localhost:3000"))
        assertEquals("http://127.0.0.1:8080/test", WebPreviewHelper.normalizeUserUrl("0.0.0.0:8080/test"))
        assertEquals("https://example.com", WebPreviewHelper.normalizeUserUrl("example.com"))

        assertNull(WebPreviewHelper.normalizeUserUrl("javascript:alert(1)"))
        assertNull(WebPreviewHelper.normalizeUserUrl("file:///etc/passwd"))
        assertNull(WebPreviewHelper.normalizeUserUrl("intent://scan/#Intent;end"))
        assertNull(WebPreviewHelper.normalizeUserUrl("content://dev.agypocket.app.fileprovider/apk_cache/a.apk"))
    }
}
