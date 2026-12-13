package com.jonaaxsic.pkgbridge

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import kotlin.math.max
import kotlin.math.min

/** Rango de bytes con extremos inclusivos, como los usa HTTP. */
data class ByteRange(val start: Long, val end: Long) {
    val length: Long get() = end - start + 1
}

/** Interpretacion del `Range` que pidio la PS4 sobre el PKG completo. */
sealed class RangeSpec {
    /** Sin Range (o Range invalido): se sirve el PKG completo. */
    object Full : RangeSpec()

    /** Un unico rango valido. */
    data class Partial(val range: ByteRange) : RangeSpec()

    /** El rango empieza mas alla del final: HTTP 416. */
    object Unsatisfiable : RangeSpec()
}

/**
 * Normaliza el `Range` de BGFT. Acepta `bytes=a-b`, `bytes=a-` y `bytes=-N`.
 *
 * Un header mal formado o multi-rango se sirve completo: es mas seguro que romper una descarga
 * de decenas de GB por un header raro. Un rango que empieza fuera del archivo es 416.
 */
object RelayRanges {

    fun parse(header: String?, total: Long): RangeSpec {
        if (total <= 0) return RangeSpec.Unsatisfiable
        if (header.isNullOrBlank()) return RangeSpec.Full
        val value = header.trim()
        if (!value.startsWith("bytes=", ignoreCase = true)) return RangeSpec.Full
        val spec = value.substringAfter('=').trim()
        if (spec.contains(',')) return RangeSpec.Full
        val parts = spec.split('-', limit = 2)
        if (parts.size != 2) return RangeSpec.Full
        val first = parts[0].trim()
        val second = parts[1].trim()

        if (first.isEmpty()) {
            // Sufijo: bytes=-N son los ultimos N bytes del archivo.
            val suffix = second.toLongOrNull() ?: return RangeSpec.Full
            if (suffix <= 0) return RangeSpec.Unsatisfiable
            val start = max(0, total - suffix)
            return RangeSpec.Partial(ByteRange(start, total - 1))
        }

        val start = first.toLongOrNull() ?: return RangeSpec.Full
        val requestedEnd = if (second.isEmpty()) total - 1 else second.toLongOrNull() ?: return RangeSpec.Full
        if (start < 0 || requestedEnd < start || start >= total) return RangeSpec.Unsatisfiable
        return RangeSpec.Partial(ByteRange(start, min(requestedEnd, total - 1)))
    }
}

/** Resultado de copiar un rango del origen al socket de la PS4. */
data class CopyResult(
    /** Bytes escritos a la PS4 dentro del rango pedido. */
    val sent: Long,
    /** Reintentos que reabrieron el origen. */
    val reconnections: Int,
    val complete: Boolean,
    /** La PS4 cerro la conexion: no tiene sentido reintentar. */
    val clientGone: Boolean = false,
    /** El origen ignora Range al reanudar y no hay forma de continuar. */
    val resumeUnsupported: Boolean = false
)

/**
 * Copia un rango del origen a la PS4 manteniendo la respuesta HTTP ya anunciada.
 *
 * Si el origen corta (WiFi, timeout, red), reabre con `Range: bytes=<enviado>-` y continua
 * escribiendo en el mismo socket. Ese es el fix de los cuerpos truncados que la PS4 reportaba
 * como CE-32918-3: mientras el origen permita rangos, la respuesta no se corta aunque la red
 * parpadee.
 *
 * Sin dependencias de Android: `RelayCopyTest` lo prueba con un servidor HTTP local.
 */
class RelayCopy(
    private val range: ByteRange,
    private val open: (Long) -> HttpURLConnection,
    private val maxAttempts: Int = DEFAULT_ATTEMPTS,
    private val readBuffer: Int = DEFAULT_BUFFER,
    private val onReconnect: (Long, Int) -> Unit = { _, _ -> },
    private val onProgress: (Long) -> Unit = {},
    private val pause: (Int) -> Unit = { attempt -> Thread.sleep(RETRY_MS * attempt) }
) {

    fun copy(out: OutputStream): CopyResult {
        var sent = 0L
        var reconnections = 0
        var attempt = 1
        val buffer = ByteArray(readBuffer)

        while (sent < range.length) {
            val from = range.start + sent
            var upstream: HttpURLConnection? = null
            var resumeUnsupported = false
            try {
                upstream = open(from)
                val code = upstream.responseCode
                if (code != 200 && code != 206) throw IOException("El origen respondio $code.")
                val input = upstream.inputStream
                if (code == 200 && from > 0) {
                    // En el primer intento se puede emular el rango saltando bytes. En una
                    // reanudacion, saltar decenas de GB otra vez no es una reanudacion: se falla
                    // claro para que la PS4 reinicie su propia peticion.
                    if (attempt > 1) {
                        resumeUnsupported = true
                        throw IOException("El origen ignora Range al reanudar.")
                    }
                    skip(input, from, buffer)
                }
                while (sent < range.length) {
                    val want = min(buffer.size.toLong(), range.length - sent).toInt()
                    val n = input.read(buffer, 0, want)
                    if (n < 0) break
                    if (n == 0) continue
                    val written = try {
                        out.write(buffer, 0, n)
                        true
                    } catch (e: IOException) {
                        false
                    }
                    if (!written) {
                        return CopyResult(sent, reconnections, complete = false, clientGone = true)
                    }
                    sent += n
                    onProgress(sent)
                }
            } catch (e: IOException) {
                // El origen corto o no respondio: se reintenta desde el byte exacto.
            } catch (e: Exception) {
                // open() fallo (DNS, TLS, red): mismo tratamiento.
            } finally {
                upstream?.disconnect()
            }

            if (sent >= range.length) {
                return CopyResult(sent, reconnections, complete = true)
            }
            if (resumeUnsupported) {
                return CopyResult(sent, reconnections, complete = false, resumeUnsupported = true)
            }

            attempt += 1
            if (attempt > maxAttempts) {
                return CopyResult(sent, reconnections, complete = false)
            }
            reconnections += 1
            onReconnect(sent, reconnections)
            try {
                pause(reconnections)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return CopyResult(sent, reconnections, complete = false)
            }
        }

        return CopyResult(sent, reconnections, complete = sent >= range.length)
    }

    private fun skip(input: InputStream, count: Long, buffer: ByteArray) {
        var left = count
        while (left > 0) {
            val n = input.read(buffer, 0, min(buffer.size.toLong(), left).toInt())
            if (n < 0) throw IOException("El origen termino antes de la reanudacion.")
            left -= n
        }
    }

    companion object {
        private const val DEFAULT_ATTEMPTS = 4
        private const val DEFAULT_BUFFER = 64 * 1024
        private const val RETRY_MS = 400L
    }
}
