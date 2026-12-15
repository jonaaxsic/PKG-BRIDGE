package com.jonaaxsic.pkgbridge

/**
 * Mapa de errores de BGFT a un mensaje accionable en espanol.
 *
 * Los codigos llegan como enteros con signo desde el payload (p. ej. -2137456589), por eso las
 * claves son Long: 0x80990033 supera el rango de Int. Cada entrada dice que paso y que tiene que
 * hacer el usuario; los conocidos se reintentan a mano (borrar la descarga fallida o reabrir el
 * enlace), nunca solos, porque repetir el mismo envio solo consume el enlace otra vez.
 */
object BgftError {

    class Info(
        val title: String,
        val action: String,
        val manualRetry: Boolean
    )

    fun hexLabel(code: Long): String =
        "0x" + code.toString(16).uppercase().padStart(8, '0')

    /** 0x8099000b: la cancelo el usuario en la consola; no es un fallo del enlace. */
    fun isUserCancelled(code: Long): Boolean = code == 0x8099000bL

    fun describe(code: Long): Info? = when (code) {
        // CE-32942: la URL entregada a BGFT es invalida (truncada a 255 o sin .pkg en el path).
        0x80990033L -> Info(
            "La consola rechazó el enlace",
            "El enlace es demasiado largo para la descarga directa o no termina en .pkg. " +
                "Se enviará por Relay al reintentar.",
            manualRetry = true
        )
        // CE-32945-3: quedo una tarea fallida con el mismo content_id; no se puede desregistrar.
        0x80990038L -> Info(
            "Hay una descarga fallida de este juego",
            "Bórrala en Notificaciones → Descargas de la PS4 y vuelve a intentarlo.",
            manualRetry = true
        )
        // Ya existe una tarea para este content_id en la consola.
        0x80990015L -> Info(
            "La consola ya tiene una descarga de este juego",
            "Si aparece fallida, bórrala en Notificaciones → Descargas y vuelve a intentarlo.",
            manualRetry = true
        )
        // CE-40851-8: el servidor respondio HTTP 403 (firma rota o sesion caducada).
        0x80991403L -> Info(
            "El servidor rechazó el enlace (HTTP 403)",
            "El enlace caducó o necesita tu sesión. Ábrelo de nuevo y se enviará por Relay.",
            manualRetry = true
        )
        else -> null
    }
}
