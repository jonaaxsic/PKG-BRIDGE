package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reglas de la pagina de inicio configurable. Fijan lo que el usuario espera: SuperPSX por
 * defecto, Google como busqueda cuando se elige Google, y cualquier URL propia normalizada.
 */
class HomePagePolicyTest {

    @Test
    fun `blank input is not a usable home page`() {
        assertNull(HomePagePolicy.normalize(""))
        assertNull(HomePagePolicy.normalize("   "))
        assertFalse(HomePagePolicy.isUsable(null))
        assertFalse(HomePagePolicy.isUsable(""))
    }

    @Test
    fun `http and https keep their scheme and bare hosts gain https`() {
        assertEquals("https://www.superpsx.com/", HomePagePolicy.normalize("https://www.superpsx.com/"))
        assertEquals("http://192.168.1.10:8080/", HomePagePolicy.normalize("http://192.168.1.10:8080/"))
        assertEquals("https://www.google.com", HomePagePolicy.normalize("www.google.com"))
    }

    @Test
    fun `a value without a host is rejected`() {
        assertNull(HomePagePolicy.normalize("https://"))
        assertNull(HomePagePolicy.normalize("solo texto"))
    }

    @Test
    fun `words search with the selected provider`() {
        assertEquals(
            "https://www.google.com/search?q=gta+5",
            HomePagePolicy.searchUrl(HomePagePolicy.GOOGLE_HOME, "gta 5")
        )
        assertEquals(
            "https://www.superpsx.com/?s=gta+5",
            HomePagePolicy.searchUrl(HomePagePolicy.DEFAULT_HOME, "gta 5")
        )
    }

    @Test
    fun `a typed domain navigates directly and a full url passes through`() {
        assertEquals("https://www.superpsx.com", HomePagePolicy.searchUrl(HomePagePolicy.DEFAULT_HOME, "www.superpsx.com"))
        assertEquals(
            "https://mocha.my/dl/abc",
            HomePagePolicy.searchUrl(HomePagePolicy.DEFAULT_HOME, "https://mocha.my/dl/abc")
        )
    }

    @Test
    fun `pspkg is a selectable source with its own search`() {
        assertEquals(
            "https://pspkg.com/ps4/?search=gta+5",
            HomePagePolicy.searchUrl(HomePagePolicy.PSPKG_HOME, "gta 5")
        )
        assertTrue(HomePagePolicy.isPspkgHost("https://pspkg.com/ps4/"))
        assertTrue(HomePagePolicy.isPspkgHost("https://www.pspkg.com/ps4/x"))
        assertFalse(HomePagePolicy.isPspkgHost("https://notpspkg.com/x"))
        assertFalse(HomePagePolicy.isPspkgHost(null))
    }

    @Test
    fun `source names cover the three presets`() {
        assertEquals("SuperPSX", HomePagePolicy.sourceName(HomePagePolicy.DEFAULT_HOME))
        assertEquals("PSPKG", HomePagePolicy.sourceName(HomePagePolicy.PSPKG_HOME))
        assertEquals("Google", HomePagePolicy.sourceName(HomePagePolicy.GOOGLE_HOME))
        assertEquals("Personalizada", HomePagePolicy.sourceName("https://example.com/x"))
    }

    @Test
    fun `google detection covers subdomains only`() {
        assertTrue(HomePagePolicy.isGoogle("https://www.google.com/"))
        assertTrue(HomePagePolicy.isGoogle("https://google.com/search"))
        assertFalse(HomePagePolicy.isGoogle("https://www.superpsx.com/"))
        assertFalse(HomePagePolicy.isGoogle("https://notgoogle.com/"))
        assertFalse(HomePagePolicy.isGoogle(null))
    }
}
