package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reglas del actualizador: el boton solo existe para una version estrictamente nueva con APK,
 * y una descarga guardada deja de mostrarse cuando la version instalada ya la alcanzo.
 */
class UpdateCheckerTest {

    @Test
    fun `only a strictly newer version offers an update`() {
        assertTrue(UpdateChecker.shouldOfferUpdate("1.0.3", "1.0.4", true))
        assertFalse(UpdateChecker.shouldOfferUpdate("1.0.3", "1.0.3", true))
        assertFalse(UpdateChecker.shouldOfferUpdate("1.0.3", "1.0.2", true))
    }

    @Test
    fun `no update is offered without an apk or release version`() {
        assertFalse(UpdateChecker.shouldOfferUpdate("1.0.3", "1.0.4", false))
        assertFalse(UpdateChecker.shouldOfferUpdate("1.0.3", null, true))
    }

    @Test
    fun `a saved download is kept only while it is newer than the installed version`() {
        assertTrue(UpdateChecker.shouldKeepDownload("1.0.3", "1.0.4"))
        assertFalse(UpdateChecker.shouldKeepDownload("1.0.3", "1.0.3"))
        assertFalse(UpdateChecker.shouldKeepDownload("1.0.3", null))
    }

    @Test
    fun `versions compare numerically by segment`() {
        assertTrue(UpdateChecker.isNewer("1.0.10", "1.0.9"))
        assertFalse(UpdateChecker.isNewer("1.0.3", "1.0.3"))
    }

    @Test
    fun `download progress is a bounded percentage`() {
        assertEquals(0, ReleaseDownloader.progressPercent(0, 0))
        assertEquals(0, ReleaseDownloader.progressPercent(10, 0))
        assertEquals(50, ReleaseDownloader.progressPercent(50, 100))
        assertEquals(100, ReleaseDownloader.progressPercent(100, 100))
        assertEquals(100, ReleaseDownloader.progressPercent(150, 100))
    }
}
