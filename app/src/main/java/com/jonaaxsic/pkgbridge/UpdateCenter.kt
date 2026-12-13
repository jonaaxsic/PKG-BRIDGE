package com.jonaaxsic.pkgbridge

/**
 * Ultima comprobacion de actualizaciones compartida entre el chequeo silencioso del inicio y la
 * pantalla de Configuracion, para que el boton del pie use el mismo resultado sin repetir la
 * consulta. El cache vive en memoria: en arranque en frio Configuracion comprueba al abrirse.
 */
object UpdateCenter {

    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

    @Volatile
    private var cached: ReleaseInfo? = null

    @Volatile
    private var cachedAt: Long = 0L

    @Synchronized
    fun store(info: ReleaseInfo) {
        cached = info
        cachedAt = System.currentTimeMillis()
    }

    fun cached(maxAgeMs: Long = MAX_AGE_MS): ReleaseInfo? {
        val info = cached ?: return null
        if (System.currentTimeMillis() - cachedAt > maxAgeMs) return null
        return info
    }
}
