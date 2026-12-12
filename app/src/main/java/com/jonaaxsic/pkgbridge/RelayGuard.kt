package com.jonaaxsic.pkgbridge

import java.security.SecureRandom

/**
 * Control de acceso del relay local. El servidor se enlaza a la interfaz que usa el telefono
 * para llegar a la PS4, exige un token aleatorio por transferencia y valida la IP remota.
 * El token y las cookies nunca se registran.
 */
object RelayGuard {

    private val random = SecureRandom()

    fun newToken(): String {
        val bytes = ByteArray(18)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun pathFor(token: String): String = "/$token.pkg"

    /** Acepta solo la petición del host PS4 esperado y con el path exacto del token. */
    fun accepts(requestLine: String?, remoteIp: String?, expectedIp: String, token: String): Boolean {
        if (normalizeIp(remoteIp) != normalizeIp(expectedIp)) return false
        val target = requestLine?.split(" ")?.getOrNull(1) ?: return false
        // BGFT agrega sus propios parametros a la URL (downloadId, r, threadId...): el path
        // se compara sin query ni fragmento.
        val path = target.substringBefore('?').substringBefore('#')
        return path == pathFor(token)
    }

    /** La IP puede llegar como IPv4 pura o como IPv4 mapeada en IPv6 (`::ffff:a.b.c.d`). */
    fun normalizeIp(value: String?): String? {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return null
        return text.removePrefix("::ffff:").removePrefix("::FFFF:").lowercase()
    }

    fun isValidToken(token: String): Boolean =
        token.length >= 16 && token.all { it.isDigit() || it in 'a'..'f' }
}
