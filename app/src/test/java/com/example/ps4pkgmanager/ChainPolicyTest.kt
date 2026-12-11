package com.example.ps4pkgmanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fija las reglas de la cadena SuperPSX -> dll -> MoCha (specs S4 y S5 del documento de la
 * feature). Una regresion aqui permitiria abrir un enlace directo de MoCha o perder el Referer
 * real de la pagina que entrega la descarga.
 */
class ChainPolicyTest {

    @Test
    fun `superpsx hosts`() {
        assertTrue(ChainPolicy.isSuperpsxHost("https://www.superpsx.com/god-of-war-ragnarok-fake-pkg/"))
        assertTrue(ChainPolicy.isSuperpsxHost("https://superpsx.com"))
        assertTrue(ChainPolicy.isSuperpsxHost("HTTPS://WWW.SUPERPSX.COM/DLL-GOWRVPS4/"))
        assertFalse(ChainPolicy.isSuperpsxHost("https://superpsx.com.evil.example/x"))
        assertFalse(ChainPolicy.isSuperpsxHost("https://notsuperpsx.com/x"))
        assertFalse(ChainPolicy.isSuperpsxHost("about:blank"))
        assertFalse(ChainPolicy.isSuperpsxHost(null))
    }

    @Test
    fun `mocha hosts`() {
        assertTrue(ChainPolicy.isMochaHost("https://mocha.my/share/QaFE15tJmP4kT1QTJxIYedbrd5UrUgcK"))
        assertTrue(ChainPolicy.isMochaHost("https://mocha.my"))
        assertTrue(ChainPolicy.isMochaHost("https://cdn.mocha.my/download/abc"))
        assertFalse(ChainPolicy.isMochaHost("https://mocha.my.evil.example/x"))
        assertFalse(ChainPolicy.isMochaHost("https://notmocha.my/x"))
        assertFalse(ChainPolicy.isMochaHost("about:blank"))
        assertFalse(ChainPolicy.isMochaHost(null))
    }

    @Test
    fun `referer prefers the real chain page`() {
        assertEquals(
            "https://www.superpsx.com/dll-gowrvps4/",
            ChainPolicy.refererFor(
                "https://www.superpsx.com/dll-gowrvps4/",
                "https://www.superpsx.com/god-of-war-ragnarok-fake-pkg/"
            )
        )
        assertEquals(
            "https://mocha.my/share/QaFE15",
            ChainPolicy.refererFor("https://mocha.my/share/QaFE15", null)
        )
    }

    @Test
    fun `popup that only downloads keeps the chain referer`() {
        assertEquals(
            "https://mocha.my/share/QaFE15",
            ChainPolicy.refererFor("about:blank", "https://mocha.my/share/QaFE15")
        )
        assertEquals(
            "https://mocha.my/share/QaFE15",
            ChainPolicy.refererFor("https://example.com/ad", "https://mocha.my/share/QaFE15")
        )
        assertEquals(
            "https://www.superpsx.com/dll-gowrvps4/",
            ChainPolicy.refererFor("https://example.com/ad", "https://www.superpsx.com/dll-gowrvps4/")
        )
    }

    @Test
    fun `referer falls back to the current page and is null without context`() {
        assertEquals("https://example.com/page", ChainPolicy.refererFor("https://example.com/page", null))
        assertNull(ChainPolicy.refererFor("about:blank", "about:blank"))
        assertNull(ChainPolicy.refererFor(null, null))
    }
}
