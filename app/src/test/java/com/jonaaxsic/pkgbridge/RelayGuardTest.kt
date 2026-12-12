package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Control de acceso del relay. La IP esperada mas el token por transferencia son las dos
 * barreras: un dispositivo desconocido no debe poder descargar el PKG.
 */
class RelayGuardTest {

    @Test
    fun `the expected console with the exact token path is accepted`() {
        val token = "0123456789abcdef0123456789abcdef"
        assertTrue(
            RelayGuard.accepts(
                "GET /$token.pkg HTTP/1.1",
                "10.122.4.233",
                "10.122.4.233",
                token
            )
        )
    }

    @Test
    fun `another device is rejected even with the right path`() {
        val token = "0123456789abcdef0123456789abcdef"
        assertFalse(
            RelayGuard.accepts(
                "GET /$token.pkg HTTP/1.1",
                "10.122.4.99",
                "10.122.4.233",
                token
            )
        )
    }

    @Test
    fun `a wrong or missing token path is rejected`() {
        val token = "0123456789abcdef0123456789abcdef"
        assertFalse(
            RelayGuard.accepts(
                "GET /otro.pkg HTTP/1.1",
                "10.122.4.233",
                "10.122.4.233",
                token
            )
        )
        assertFalse(RelayGuard.accepts("GET / HTTP/1.1", "10.122.4.233", "10.122.4.233", token))
        assertFalse(RelayGuard.accepts(null, "10.122.4.233", "10.122.4.233", token))
    }

    @Test
    fun `the console request with bgft query parameters is accepted`() {
        // Peticion real de la PS4 al relay: BGFT agrega downloadId, du, threadId, etc.
        val token = "0123456789abcdef0123456789abcdef"
        assertTrue(
            RelayGuard.accepts(
                "GET /$token.pkg?downloadId=100000c8" +
                    "&du=00000000100000c800e322742ed0f5e8" +
                    "&threadId=0&serverIpAddr=10.122.4.85&r=000001e1&downloadType=om HTTP/1.1",
                "10.122.4.233",
                "10.122.4.233",
                token
            )
        )
        // Un token ajeno sigue rechazado aunque traiga query.
        assertFalse(
            RelayGuard.accepts(
                "GET /otro.pkg?downloadId=1 HTTP/1.1",
                "10.122.4.233",
                "10.122.4.233",
                token
            )
        )
    }

    @Test
    fun `the console can arrive as an ipv4 mapped ipv6 address`() {
        val token = "0123456789abcdef0123456789abcdef"
        assertTrue(
            RelayGuard.accepts(
                "GET /$token.pkg HTTP/1.1",
                "::ffff:10.122.4.233",
                "10.122.4.233",
                token
            )
        )
    }

    @Test
    fun `tokens are random and have a valid hex shape`() {
        val first = RelayGuard.newToken()
        val second = RelayGuard.newToken()
        assertNotEquals(first, second)
        assertTrue(RelayGuard.isValidToken(first))
        assertTrue(RelayGuard.isValidToken(second))
        assertFalse(RelayGuard.isValidToken("short"))
        assertFalse(RelayGuard.isValidToken("0123456789ABCDEF0123456789ABCDEF"))
    }

    @Test
    fun `pathFor builds the token path used by the request line`() {
        assertEquals("/abc.pkg", RelayGuard.pathFor("abc"))
    }
}
