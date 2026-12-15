package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El mapa de errores de BGFT convierte codigos crudos de la consola en un mensaje accionable:
 * que paso y que tiene que hacer el usuario (borrar la descarga fallida, reintentar por Relay).
 * Nunca debe ofrecer reintento automatico: los errores conocidos se resuelven a mano.
 */
class BgftErrorTest {

    @Test
    fun `url invalida para BGFT sugiere relay`() {
        val info = BgftError.describe(0x80990033L)
        assertNotNull(info)
        assertTrue(info!!.manualRetry)
        assertTrue(info.action.contains("Relay"))
    }

    @Test
    fun `content id no coincide pide borrar la descarga fallida`() {
        val info = BgftError.describe(0x80990038L)
        assertNotNull(info)
        assertTrue(info!!.action.contains("Notificaciones"))
        assertTrue(info.action.contains("Descargas"))
    }

    @Test
    fun `descarga duplicada pide borrar la fallida`() {
        val info = BgftError.describe(0x80990015L)
        assertNotNull(info)
        assertTrue(info!!.action.contains("Notificaciones"))
    }

    @Test
    fun `http 403 sugiere abrir de nuevo y relay`() {
        val info = BgftError.describe(0x80991403L)
        assertNotNull(info)
        assertTrue(info!!.action.contains("Relay"))
        assertTrue(info.title.contains("403"))
    }

    @Test
    fun `cancelada por el usuario no es un error`() {
        assertTrue(BgftError.isUserCancelled(0x8099000bL))
        assertFalse(BgftError.isUserCancelled(0x80990038L))
    }

    @Test
    fun `un codigo desconocido no tiene descripcion`() {
        assertNull(BgftError.describe(0xDEADBEEFL))
        assertEquals("0xDEADBEEF", BgftError.hexLabel(0xDEADBEEFL))
    }
}
