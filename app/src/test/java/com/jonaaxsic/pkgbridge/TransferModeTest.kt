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
