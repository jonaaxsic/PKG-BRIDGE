package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas del modo de transferencia que la app anuncia antes de enviar y de la comparacion de
 * versiones del comprobador de actualizaciones. El modo debe derivarse de la MISMA condicion
 * que usa el envio real (sondeo directo + extension .pkg del path), no de una copia aparte.
 */
class TransferModeTest {

    @Test
    fun `un pkg con extension y sondeo directo usa modo directo`() {
        assertEquals(
            TransferMode.DIRECT,
            PkgNet.modeFor("https://cdn.example.com/juego.pkg?token=abc", directProbe = true)
        )
    }

    @Test
    fun `una url firmada sin extension usa relay aunque el sondeo funcione`() {
        assertEquals(
            TransferMode.RELAY,
            PkgNet.modeFor("https://bucket.s3.amazonaws.com/archivo?X-Amz-Signature=abc", directProbe = true)
        )
    }

    @Test
    fun `un sondeo fallido usa relay aunque el path termine en pkg`() {
        assertEquals(
            TransferMode.RELAY,
            PkgNet.modeFor("https://akirabox.com/juego.pkg", directProbe = false)
        )
    }

    @Test
    fun `la extension se evalua sin query ni fragmento`() {
        assertTrue(PkgNet.directPathAllowed("https://cdn.example.com/juego.pkg?token=1#game.pkg"))
        assertEquals(
            TransferMode.DIRECT,
            PkgNet.modeFor("https://cdn.example.com/juego.pkg#game.pkg", directProbe = true)
        )
    }

    @Test
    fun `una url directa de mas de 255 caracteres va por relay`() {
        // El payload copia la URL en un buffer de 256 (content_url): mas larga llega truncada
        // y BGFT responde 0x80990033. La guarda mide la URL tal cual se entrega a la consola.
        val base = "https://files.example.com/juego.pkg?token="
        val pad = 255 - PkgNet.ps4DirectUrl(base).length
        val exacta = base + "a".repeat(pad)
        assertEquals(255, PkgNet.ps4DirectUrl(exacta).length)
        assertEquals(TransferMode.DIRECT, PkgNet.modeFor(exacta, directProbe = true))

        val larga = base + "a".repeat(pad + 1)
        assertEquals(256, PkgNet.ps4DirectUrl(larga).length)
        assertEquals(TransferMode.RELAY, PkgNet.modeFor(larga, directProbe = true))
        assertTrue(PkgNet.directUrlTooLong(larga))
    }

    @Test
    fun `la caducidad se lee de expires o de la firma de R2`() {
        assertEquals(
            1797389520L,
            PkgNet.linkExpiryEpochSec("https://stor3.zeppla.online/x/juego.pkg?token=abc&expires=1797389520")
        )
        val r2 = "https://bucket.r2.cloudflarestorage.com/u/juego.pkg" +
            "?X-Amz-Date=20261215T033105Z&X-Amz-Expires=86400&X-Amz-Signature=abc"
        val esperado = java.time.LocalDateTime.parse("20261215T033105Z",
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"))
            .toEpochSecond(java.time.ZoneOffset.UTC) + 86400
        assertEquals(esperado, PkgNet.linkExpiryEpochSec(r2))
        assertEquals(null, PkgNet.linkExpiryEpochSec("https://cdn.example.com/juego.pkg"))
        assertEquals(null, PkgNet.linkExpiryEpochSec("https://cdn.example.com/juego.pkg?expires=abc"))
    }

    @Test
    fun `la etiqueta de caducidad es relativa y en espanol`() {
        val ahora = 1_700_000_000L
        assertTrue(PkgNet.expiryLabel(ahora + 23 * 3600 + 40 * 60, ahora)!!.contains("23 h 40 min"))
        assertTrue(PkgNet.expiryLabel(ahora + 5 * 60, ahora)!!.contains("5 min"))
        assertTrue(PkgNet.expiryLabel(ahora + 2 * 86400L, ahora)!!.contains("2 días"))
        assertTrue(PkgNet.expiryLabel(ahora - 10, ahora)!!.contains("caducó"))
        assertEquals(null, PkgNet.expiryLabel(null, ahora))
    }

    @Test
    fun `cada host conocido avisa su problema antes de enviar`() {
        assertTrue(PkgNet.hostWarning("https://gofile.io/d/abc")!!.contains("Relay"))
        assertTrue(PkgNet.hostWarning("https://1fichier.com/?abc123")!!.contains("reanudar"))
        assertTrue(PkgNet.hostWarning("https://www.rootz.so/api/files/proxy-download/x")!!.contains("Relay"))
        assertTrue(
            PkgNet.hostWarning(
                "https://rootz.so/x",
                "https://bucket.r2.cloudflarestorage.com/u/juego.pkg?X-Amz-Signature=a"
            )!!.contains("Relay")
        )
        assertEquals(null, PkgNet.hostWarning("https://stor3.zeppla.online/x/juego.pkg?token=a"))
        assertEquals(null, PkgNet.hostWarning("http://192.168.1.50:9999/game.pkg"))
    }

    @Test
    fun `el aviso de relay pide mantener la misma red`() {
        assertTrue(PkgNet.modeNotice(TransferMode.RELAY).contains("misma red"))
        assertTrue(PkgNet.modeNotice(TransferMode.DIRECT).contains("directo", ignoreCase = true))
    }

    @Test
    fun `normaliza el prefijo v y el sufijo de prerelease`() {
        assertEquals("1.0.3", UpdateChecker.normalizeVersion("v1.0.3"))
        assertEquals("1.0.3", UpdateChecker.normalizeVersion("V1.0.3-rc1"))
        assertEquals("1.0.3", UpdateChecker.normalizeVersion("PKG-BRIDGE-V1.0.3"))
        assertEquals("", UpdateChecker.normalizeVersion(null))
    }

    @Test
    fun `compara versiones por segmento numerico`() {
        assertTrue(UpdateChecker.isNewer("1.0.10", "1.0.9"))
        assertTrue(UpdateChecker.isNewer("1.1", "1.0.9"))
        assertTrue(UpdateChecker.isNewer("v2.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewer("1.0.3", "1.0.3"))
        assertFalse(UpdateChecker.isNewer("1.0.2", "1.0.3"))
        assertFalse(UpdateChecker.isNewer("1.0.3-rc1", "1.0.3"))
    }
}
