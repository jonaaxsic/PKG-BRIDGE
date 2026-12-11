package com.example.ps4pkgmanager

import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/**
 * Logica de red del puente, sin dependencias de Android para poder probarla en la JVM.
 *
 * El WebView y el relay comparten estas reglas: mismo User-Agent, mismas cookies y el mismo
 * Referer de la pagina que entrego la descarga. Una regresion aqui rompe el envio a la PS4,
 * por eso `PkgNetTest` la fija con un servidor HTTP local.
 */
object PkgNet {

    /** Convierte un enlace de vista de Google Drive en enlace de descarga directa. */
    fun directDrive(link: String): String {
        if (link.contains("drive.google.com") || link.contains("drive.usercontent.google.com")) {
            val id = Regex("(?:/d/|[?&]id=)([A-Za-z0-9_-]{20,})").find(link)?.groupValues?.get(1)
            if (id != null) {
                return "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"
            }
        }
        return link
    }

    /**
     * Abre el enlace como lo haria el navegador: mismo User-Agent, cookies del WebView (cf_clearance,
     * sesion) y Referer. Sigue las redirecciones a mano (incluido http<->https) y reenvia las cookies
     * que correspondan a cada salto.
     */
    fun open(
        link: String,
        range: String?,
        ref: String?,
        agent: String,
        cookies: (String) -> String? = { null }
    ): HttpURLConnection {
        var current = link
        for (hop in 0 until 8) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 60000
            c.setRequestProperty("User-Agent", agent)
            c.setRequestProperty("Accept", "*/*")
            c.setRequestProperty("Accept-Encoding", "identity")
            ref?.let { c.setRequestProperty("Referer", it) }
            cookies(current)?.let { c.setRequestProperty("Cookie", it) }
            if (range != null) c.setRequestProperty("Range", range)
            val code = c.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrEmpty()) throw IllegalStateException("Redireccion sin destino.")
                current = URL(URL(current), loc).toString()
                continue
            }
            return c
        }
        throw IllegalStateException("Demasiadas redirecciones.")
    }

    fun isChallenge(c: HttpURLConnection, code: Int): Boolean {
        val type = c.contentType
        return (type != null && type.startsWith("text/html")) ||
            c.getHeaderField("cf-mitigated") != null ||
            code == 403 || code == 429 || code == 503
    }

    /** Lee solo los primeros 128 bytes del enlace para validar que es un PKG. */
    fun inspect(
        link: String,
        ref: String?,
        agent: String,
        cookies: (String) -> String? = { null }
    ): Pkg {
        val c = open(link, "bytes=0-127", ref, agent, cookies)
        try {
            val code = c.responseCode
            if (isChallenge(c, code)) throw NeedsBrowser()
            if (code != 206 && code != 200) {
                throw IllegalStateException("El servidor respondio $code (${c.contentType}).")
            }
            val size = if (code == 206) {
                c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
            } else {
                c.getHeaderField("Content-Length")?.toLongOrNull()
            } ?: throw IllegalStateException("El servidor no informa el tamano.")
            val head = ByteArray(128)
            DataInputStream(c.inputStream).readFully(head)
            if (!head.copyOf(4).contentEquals(byteArrayOf(0x7F, 0x43, 0x4E, 0x54))) {
                throw IllegalStateException("El enlace no es un PKG.")
            }
            val bb = ByteBuffer.wrap(head)
            val pkgType = when (bb.getInt(116)) {
                27 -> "PS4AC"
                28 -> "PS4AL"
                30 -> "PS4DP"
                else -> "PS4GD"
            }
            val id = String(head, 64, 36, Charsets.US_ASCII).trimEnd('\u0000')
            val patch = (bb.getInt(120) and 0x60100000) != 0
            return Pkg(c.url.toString(), link, id, size, pkgType, patch, ref, agent)
        } finally {
            c.disconnect()
        }
    }
}
