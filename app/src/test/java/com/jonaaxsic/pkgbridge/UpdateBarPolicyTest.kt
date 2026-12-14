package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas de la regla del aviso flotante de actualizacion: solo aparece con una version nueva
 * que tenga APK, se puede descartar por version y nunca mientras hay una transferencia,
 * el navegador o el proceso de busqueda ocupado.
 */
class UpdateBarPolicyTest {

    @Test
    fun muestraConVersionNuevaYApk() {
        assertTrue(
            UpdateBarPolicy.shouldShow(
                current = "1.0.5",
                latest = "1.0.6",
                hasApk = true,
                dismissedVersion = null,
                busy = false
            )
        )
    }

    @Test
    fun noMuestraCuandoYaEstanAlDia() {
        assertFalse(
            UpdateBarPolicy.shouldShow(
                current = "1.0.6",
                latest = "1.0.6",
                hasApk = true,
                dismissedVersion = null,
                busy = false
            )
        )
    }

    @Test
    fun noMuestraCuandoLaVersionEstaDescartada() {
        assertFalse(
            UpdateBarPolicy.shouldShow(
                current = "1.0.5",
                latest = "1.0.6",
                hasApk = true,
                dismissedVersion = "1.0.6",
                busy = false
            )
        )
    }

    @Test
    fun muestraDeNuevoSiApareceOtraVersion() {
        assertTrue(
            UpdateBarPolicy.shouldShow(
                current = "1.0.5",
                latest = "1.0.7",
                hasApk = true,
                dismissedVersion = "1.0.6",
                busy = false
            )
        )
    }

    @Test
    fun noMuestraSinApk() {
        assertFalse(
            UpdateBarPolicy.shouldShow(
                current = "1.0.5",
                latest = "1.0.6",
                hasApk = false,
                dismissedVersion = null,
                busy = false
            )
        )
    }

    @Test
    fun noMuestraMientrasHayTrabajo() {
        assertFalse(
            UpdateBarPolicy.shouldShow(
                current = "1.0.5",
                latest = "1.0.6",
                hasApk = true,
                dismissedVersion = null,
                busy = true
            )
        )
    }
}
