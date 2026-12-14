package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Identificacion de la fuente por etiqueta del nombre y, si no hay etiqueta, por host.
 * La etiqueta solo informa al usuario: `PkgNet.inspect` sigue decidiendo por la firma binaria.
 */
class SourcePolicyTest {

    @Test
    fun `the file tag identifies superpsx`() {
        assertEquals(SourcePolicy.SUPERPSX, SourcePolicy.sourceFor(null, "[SUPER-PSX] God of War.pkg"))
        assertEquals(SourcePolicy.SUPERPSX, SourcePolicy.sourceFor("https://stor3.zeppla.online/x", "[SUPERPSX] GOW.pkg"))
    }

    @Test
    fun `the pspkg tag identifies pspkg even in an encoded url`() {
        assertEquals(SourcePolicy.PSPKG, SourcePolicy.sourceFor(null, "GTA.IV.[PS4.PORT] [PSPKG.com].rar"))
        assertEquals(
            SourcePolicy.PSPKG,
            SourcePolicy.sourceFor(
                "https://stor12.zeppla.online/abc/GTA.IV.%5BPSPKG.com%5D.rar?token=1"
            )
        )
    }

    @Test
    fun `without a tag the host is the fallback`() {
        assertEquals(SourcePolicy.SUPERPSX, SourcePolicy.sourceFor("https://www.superpsx.com/juego/"))
        assertEquals(SourcePolicy.PSPKG, SourcePolicy.sourceFor("https://pspkg.com/ps4/juego-1.html"))
        assertNull(SourcePolicy.sourceFor("https://drive.google.com/file/d/abc"))
        assertNull(SourcePolicy.sourceFor(null))
    }

    @Test
    fun `tags are case insensitive and never change the binary validation`() {
        assertEquals(SourcePolicy.PSPKG, SourcePolicy.sourceFor(null, "[pspkg] juego.pkg"))
        assertEquals(SourcePolicy.SUPERPSX, SourcePolicy.sourceFor(null, "[superpsx] juego.pkg"))
        assertNull(SourcePolicy.sourceFor("https://example.com/x", "juego.pkg"))
    }
}
