package dev.agypocket.app

import dev.agypocket.app.util.PairingUriParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingUriParserTest {

    @Test
    fun parsesValidAvfPairingUri() {
        val token = "a".repeat(64)
        val uri = "agypocket://pair?host=127.0.0.1&port=18420&token=$token&name=Pixel-9-AVF"
        val res = PairingUriParser.parse(uri)
        assertTrue(res.isSuccess)
        val cfg = res.getOrThrow()
        assertEquals("127.0.0.1", cfg.host)
        assertEquals(18420, cfg.port)
        assertEquals(token, cfg.token)
        assertEquals("Pixel-9-AVF", cfg.deviceName)
    }

    @Test
    fun rejectsWrongSchemeOrShortToken() {
        assertTrue(PairingUriParser.parse("https://example.com/?token=12345678901234567890").isFailure)
        assertTrue(PairingUriParser.parse("agypocket://pair?host=127.0.0.1&port=18420&token=short").isFailure)
        assertTrue(PairingUriParser.parse("agypocket://pair?host=127.0.0.1&port=99999&token=${"b".repeat(32)}").isFailure)
    }
}
