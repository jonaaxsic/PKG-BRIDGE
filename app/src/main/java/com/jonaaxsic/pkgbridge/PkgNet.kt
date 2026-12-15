package com.jonaaxsic.pkgbridge

import java.io.DataInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Logica de red del puente, sin dependencias de Android para poder probarla en la JVM.
 *
 * El WebView y el relay comparten estas reglas: mismo User-Agent, mismas cookies y el mismo
 * Referer de la pagina que entrego la descarga. Una regresion aqui rompe el envio a la PS4,
 * por eso `PkgNetTest` la fija con un servidor HTTP local.
 */
/** Modo real de la transferencia: directo a la PS4 o a traves del puente del telefono. */
enum class TransferMode { DIRECT, RELAY }

/**
 * Contenedor que la PS4 no puede instalar. La app solo transfiere PKG: cuando el enlace entrega
 * un RAR, ZIP o 7z se descarta antes de encolarlo y se avisa al usuario con el nombre real.
 */
class UnsupportedContainer(
    val kind: String,
    val fileName: String?
) : Exception(
    buildString {
        append("Este archivo es un $kind")
        if (!fileName.isNullOrBlank()) append(" ($fileName)")
        append(". La PS4 no instala archivos $kind, así que la app no puede procesarlo. ")
        append("Descarga un PKG o extrae el $kind en tu PC.")
    }
)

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
     * URL que se entrega a la PS4 en modo directo. La consola valida la extension de la URL
     * completa: si no termina en `.pkg` responde CE-32942 ("The extension of the URL...").
     * Una URL firmada `.../juego.pkg?token=...&expires=...` no termina en `.pkg`, asi que se
     * agrega el fragmento `#game.pkg`: los clientes HTTP no lo envian al servidor, pero la URL
     * que ve la consola si termina en `.pkg`. En V0.9 el relay ocultaba esto sirviendo siempre
     * `http://<celular>:<puerto>/game.pkg`.
     */
    fun ps4DirectUrl(link: String): String {
        val sinFragmento = link.substringBefore('#')
        return if (sinFragmento.endsWith(".pkg", ignoreCase = true)) {
            sinFragmento
        } else {
            "$sinFragmento#game.pkg"
        }
    }

    /**
     * La consola valida la extension del path de la URL, no el fragmento ni la query: si el path
     * no termina en `.pkg`, BGFT rechaza la descarga con 0x80990033/CE-32942 aunque el archivo
     * sea un PKG valido (probado contra la consola real con un enlace de S3 presignado sin
     * extension). En ese caso el modo directo no sirve y el enlace debe ir por el relay, que
     * siempre sirve un path terminado en `.pkg`. El sondeo del archivo sigue siendo necesario.
     */
    fun directPathAllowed(link: String): Boolean {
        val path = link.substringBefore('#').substringBefore('?')
        return path.endsWith(".pkg", ignoreCase = true)
    }

    /**
     * Largo maximo de la URL que acepta el payload en modo directo: copia la URL en
     * `content_url[256]` (con terminador), asi que 255 caracteres es el limite util. Una URL
     * firmada mas larga (rootz/R2 mide ~979) llega truncada y BGFT responde 0x80990033.
     * Se mide sobre `ps4DirectUrl`, la cadena exacta que se entrega a la consola.
     */
    const val MAX_DIRECT_URL_LENGTH = 255

    fun directUrlTooLong(link: String): Boolean =
        ps4DirectUrl(link).length > MAX_DIRECT_URL_LENGTH

    /**
     * Modo que vera el usuario. Se deriva de la misma condicion que usa el envio real:
     * el sondeo sin Referer/cookies (lo que tendra la PS4), la extension del path y el largo.
     */
    fun modeFor(link: String, directProbe: Boolean): TransferMode =
        if (directProbe && directPathAllowed(link) && !directUrlTooLong(link)) {
            TransferMode.DIRECT
        } else {
            TransferMode.RELAY
        }

    /**
     * Caducidad de un enlace firmado, en segundos epoch. MoCha usa `expires=<epoch>`; las
     * firmas S3/R2 usan `X-Amz-Date` (UTC) + `X-Amz-Expires` (segundos). Null si no hay una
     * caducidad legible: muchos enlaces no caducan y no hay nada que avisar.
     */
    fun linkExpiryEpochSec(url: String): Long? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        val params = query.split('&').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).lowercase() to part.substring(i + 1)
        }.toMap()
        params["expires"]?.toLongOrNull()?.let { return it }
        val date = params["x-amz-date"] ?: return null
        val expiresIn = params["x-amz-expires"]?.toLongOrNull() ?: return null
        return try {
            LocalDateTime.parse(date, AMZ_DATE_FORMATTER).toEpochSecond(ZoneOffset.UTC) + expiresIn
        } catch (e: Exception) {
            null
        }
    }

    /** Etiqueta corta de caducidad relativa a [nowSec], o null si no hay caducidad. */
    fun expiryLabel(expiresAtSec: Long?, nowSec: Long): String? {
        if (expiresAtSec == null) return null
        val diff = expiresAtSec - nowSec
        return when {
            diff < 0 -> "El enlace ya caducó"
            diff < 3600 -> "Caduca en ${maxOf(1L, diff / 60)} min"
            diff < 86400 -> "Caduca en ${diff / 3600} h ${(diff % 3600) / 60} min"
            else -> {
                val days = diff / 86400
                if (days == 1L) "Caduca en 1 día" else "Caduca en $days días"
            }
        }
    }

    /** Esperas del header Retry-After (segundos), capadas para no colgar la preparacion. */
    fun retryAfterMs(header: String?, capMs: Long = 90_000L): Long {
        val sec = header?.trim()?.toLongOrNull() ?: return 0L
        if (sec <= 0) return 0L
        return minOf(sec * 1000, capMs)
    }

    /**
     * Aviso previo al envio para hosts cuyo enlace tiene un problema conocido que el usuario
     * debe saber antes de gastar el enlace: sesion (gofile), sin reanudacion (1fichier) o firma
     * demasiado larga para el modo directo (rootz/R2). Se revisan el enlace original y el final.
     */
    fun hostWarning(vararg urls: String?): String? {
        val hosts = urls.mapNotNull { u ->
            try {
                URI(u).host?.lowercase()
            } catch (e: Exception) {
                null
            }
        }
        fun anyHost(pred: (String) -> Boolean): Boolean = hosts.any(pred)
        return when {
            anyHost { it.contains("gofile") } ->
                "Gofile necesita tu sesión: se enviará por Relay. " +
                    "Si la sesión caduca a mitad de camino, abre el enlace de nuevo."
            anyHost { it.contains("1fichier") } ->
                "1fichier no permite reanudar la descarga: si se corta, empieza de cero. " +
                    "Puede tener una larga espera gratuita."
            anyHost { it.contains("rootz") || it.endsWith("r2.cloudflarestorage.com") } ->
                "Este enlace firmado es muy largo para el modo directo: se enviará por Relay."
            else -> null
        }
    }

    fun modeNotice(mode: TransferMode): String = if (mode == TransferMode.DIRECT) {
        "Modo directo: la PS4 descarga sola; podés cerrar la app."
    } else {
        "Modo Relay: mantené este dispositivo y la consola en la misma red hasta que termine."
    }

    /**
     * Referer para un enlace que llega sin pagina de origen (pegado a mano). Los sitios con
     * proteccion anti-hotlink (p. ej. AkiraBox) exigen un Referer de su propio dominio y
     * responden 403 sin el (evidencia L5); el origen del propio enlace es el Referer honesto:
     * nunca se simula otra pagina. Solo http(s); null si la URL no permite derivarlo.
     */
    fun originReferer(link: String): String? {
        return try {
            val uri = URI(link)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            if ((scheme != "http" && scheme != "https") || host.isNullOrBlank()) {
                null
            } else {
                val port = if (uri.port == -1) "" else ":${uri.port}"
                "$scheme://$host$port/"
            }
        } catch (e: Exception) {
            null
        }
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
        connectMs: Int = 15000,
        readMs: Int = 60000,
        cookies: (String) -> String? = { null }
    ): HttpURLConnection {
        var current = link
        for (hop in 0 until 8) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = connectMs
            c.readTimeout = readMs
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

    /**
     * Una pagina de verificacion se reconoce por su contenido (HTML o cabecera de Cloudflare),
     * no por el codigo: un 403/429/503 sin cuerpo HTML es un rechazo del servidor, no un captcha,
     * y merece un mensaje distinto ("enlace vencido o atado a la sesion").
     */
    fun isChallenge(c: HttpURLConnection, code: Int): Boolean {
        val type = c.contentType
        return (type != null && type.startsWith("text/html")) ||
            c.getHeaderField("cf-mitigated") != null
    }

    /**
     * Comprueba si el enlace final se puede descargar sin las cookies ni el Referer del WebView.
     * Es la condicion para que la PS4 descargue sola: si responde un PKG por rangos, el relay
     * del celular no hace falta. Cualquier duda (403, HTML, timeout) devuelve false y se usa
     * el puente de siempre.
     */
    fun probeDirect(url: String, agent: String): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val c = open(url, "bytes=0-127", null, agent, connectMs = 8000, readMs = 12000) { null }
            conn = c
            val code = c.responseCode
            if (code != 206 && code != 200) {
                false
            } else if (isChallenge(c, code)) {
                false
            } else {
                val head = ByteArray(4)
                DataInputStream(c.inputStream).readFully(head)
                head.contentEquals(byteArrayOf(0x7F, 0x43, 0x4E, 0x54))
            }
        } catch (e: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Lee los primeros 1080 bytes del enlace para validar que es un PKG.
     *
     * Ademas de la firma `CNT`, del content_id, del tipo y del flag patch, lee el tamano que
     * declara la cabecera PKG (uint64 big-endian en 0x430). Ese dato permite avisar cuando el
     * enlace no es el archivo completo (un cuerpo truncado nunca instala: CE-32918-3).
     */
    fun inspect(
        link: String,
        ref: String?,
        agent: String,
        retryAfterOnce: Boolean = true,
        cookies: (String) -> String? = { null }
    ): Pkg {
        val c = open(link, "bytes=0-1079", ref, agent, cookies = cookies)
        try {
            val code = c.responseCode
            // Un 404 es una URL inexistente o cortada al borrar: nunca debe abrir el navegador.
            if (code == 404 || code == 410) {
                throw IllegalStateException("El servidor respondió $code (${c.contentType}): la URL parece incompleta.")
            }
            if (isChallenge(c, code)) throw NeedsBrowser()
            if (code == 403) {
                throw IllegalStateException(
                    "El servidor rechazo el enlace (HTTP 403). Puede estar vencido o atado a la " +
                        "sesion del navegador: volve a la pagina y genera uno nuevo."
                )
            }
            if (code == 429 || code == 503) {
                // rootz limita por IP y pide la espera con Retry-After: se respeta UNA vez
                // (capada) y se reintenta; sin header o tras el reintento se informa y se corta.
                val waitMs = retryAfterMs(c.getHeaderField("Retry-After"))
                if (retryAfterOnce && waitMs > 0) {
                    try {
                        Thread.sleep(waitMs)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                    return inspect(link, ref, agent, retryAfterOnce = false, cookies = cookies)
                }
                val espera = if (waitMs > 0) " El servidor pide esperar ${waitMs / 1000} s." else ""
                throw IllegalStateException(
                    "El servidor esta limitando las descargas (HTTP $code). Espera un momento y reintenta.$espera"
                )
            }
            if (code != 206 && code != 200) {
                throw IllegalStateException("El servidor respondio $code (${c.contentType}).")
            }
            val stream = DataInputStream(c.inputStream)
            val magic = ByteArray(MAGIC_BYTES)
            stream.readFully(magic)
            // El tipo se decide por la firma real, no por el host ni por la extension del
            // nombre: la misma comprobacion vale para SuperPSX, PSPKG, Google Drive, MediaFire
            // o cualquier otra fuente. Un RAR/ZIP/7z se descarta antes de encolarlo.
            containerOf(magic)?.let { throw UnsupportedContainer(it, fileNameOf(c)) }
            val size = if (code == 206) {
                c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
            } else {
                c.getHeaderField("Content-Length")?.toLongOrNull()
            } ?: throw IllegalStateException("El servidor no informa el tamano.")
            val head = ByteArray(HEADER_BYTES)
            System.arraycopy(magic, 0, head, 0, magic.size)
            stream.readFully(head, magic.size, HEADER_BYTES - magic.size)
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
            val headerSize = bb.getLong(HEADER_SIZE_OFFSET).takeIf { it > 0 }
            // El sondeo se hace sin Referer ni cookies, igual que la PS4. En sitios con
            // anti-hotlink (AkiraBox) da 403 y el aviso debe decir Relay, que es el modo real.
            val finalUrl = c.url.toString()
            val direct = probeDirect(finalUrl, agent)
            return Pkg(
                finalUrl,
                link,
                id,
                size,
                pkgType,
                patch,
                ref,
                agent,
                modeFor(finalUrl, direct),
                headerSize,
                expiresAtSec = linkExpiryEpochSec(finalUrl),
                hostWarning = hostWarning(link, finalUrl)
            )
        } finally {
            c.disconnect()
        }
    }

    /**
     * Firma del contenedor cuando no es un PKG, o null si el archivo puede ser un PKG.
     * RAR 4 y 5 comparten los primeros 6 bytes; el septimo distingue la version y no hace falta.
     */
    private fun containerOf(magic: ByteArray): String? = when {
        magic.size >= 6 &&
            magic[0] == 0x52.toByte() && magic[1] == 0x61.toByte() &&
            magic[2] == 0x72.toByte() && magic[3] == 0x21.toByte() &&
            magic[4] == 0x1A.toByte() && magic[5] == 0x07.toByte() -> "RAR"
        magic.size >= 2 && magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte() -> "ZIP"
        magic.size >= 6 &&
            magic[0] == 0x37.toByte() && magic[1] == 0x7A.toByte() &&
            magic[2] == 0xBC.toByte() && magic[3] == 0xAF.toByte() &&
            magic[4] == 0x27.toByte() && magic[5] == 0x1C.toByte() -> "7z"
        else -> null
    }

    /**
     * Nombre real del archivo: `Content-Disposition` (incluido `filename*`) o el ultimo segmento
     * de la URL final, ya decodificado. Se usa para que el usuario sepa que archivo se descarto.
     */
    private fun fileNameOf(c: HttpURLConnection): String? {
        val disposition = c.getHeaderField("Content-Disposition")
        val fromHeader = disposition?.let { header ->
            val extended = Regex("filename\\*\\s*=\\s*[^']*''([^;]+)", RegexOption.IGNORE_CASE)
                .find(header)?.groupValues?.get(1)
            val plain = extended ?: Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
                .find(header)?.groupValues?.get(1)
            plain?.trim()?.trim('"')?.takeIf { it.isNotBlank() }
        }
        val raw = fromHeader
            ?: c.url?.path?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: return null
        return try {
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            raw
        }
    }

    private val AMZ_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")

    private const val HEADER_BYTES = 1080
    private const val HEADER_SIZE_OFFSET = 0x430
    private const val MAGIC_BYTES = 8
}
