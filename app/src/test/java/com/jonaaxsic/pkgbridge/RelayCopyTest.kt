package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Pruebas del motor de copia del Relay (spec S15).
 *
 * Fijan lo que antes rompia la descarga: cuando el origen corta, `RelayCopy` reabre con
 * `Range: bytes=<enviado>-` y continua en el mismo socket, sin que la PS4 vea un cuerpo
 * truncado (CE-32918-3). Tambien cubren los rangos de BGFT y el origen que ignora Range.
 */
class RelayCopyTest {

    private fun body(size: Int): ByteArray =
        ByteArray(size) { (it % 251).toByte() }

    @Test
    fun `parses the ranges bgft sends`() {
        assertEquals(RangeSpec.Full, RelayRanges.parse(null, 1000))
        assertEquals(RangeSpec.Full, RelayRanges.parse("bytes=0-99,200-299", 1000))
        assertEquals(RangeSpec.Full, RelayRanges.parse("items=0-99", 1000))
        assertEquals(
            RangeSpec.Partial(ByteRange(100, 999)),
            RelayRanges.parse("bytes=100-", 1000)
        )
        assertEquals(
            RangeSpec.Partial(ByteRange(100, 299)),
            RelayRanges.parse("bytes=100-299", 1000)
        )
        // Un final mayor que el archivo se recorta al ultimo byte real.
        assertEquals(
            RangeSpec.Partial(ByteRange(900, 999)),
            RelayRanges.parse("bytes=900-5000", 1000)
        )
        // Sufijo: bytes=-100 son los ultimos 100 bytes.
        assertEquals(
            RangeSpec.Partial(ByteRange(900, 999)),
            RelayRanges.parse("bytes=-100", 1000)
        )
        assertEquals(RangeSpec.Unsatisfiable, RelayRanges.parse("bytes=1000-", 1000))
        assertEquals(RangeSpec.Unsatisfiable, RelayRanges.parse("bytes=500-100", 1000))
        assertEquals(RangeSpec.Unsatisfiable, RelayRanges.parse("bytes=-0", 1000))
        assertEquals(RangeSpec.Unsatisfiable, RelayRanges.parse(null, 0))
    }

    @Test
    fun `copies a range without reconnecting`() {
        val data = body(1000)
        RangeServer(data).use { server ->
            val out = ByteArrayOutputStream()
            val result = copy(server, ByteRange(100, 299), out)

            assertTrue(result.complete)
            assertEquals(200L, result.sent)
            assertEquals(0, result.reconnections)
            assertArrayEquals(data.copyOfRange(100, 300), out.toByteArray())
            assertEquals(listOf("bytes=100-"), server.ranges)
        }
    }

    @Test
    fun `resumes from the exact byte after the origin cuts`() {
        val data = body(4000)
        RangeServer(data, cutFirstAfter = 1500).use { server ->
            val out = ByteArrayOutputStream()
            val result = copy(server, ByteRange(0, 3999), out)

            assertTrue(result.complete)
            assertEquals(4000L, result.sent)
            assertEquals(1, result.reconnections)
            assertArrayEquals(data, out.toByteArray())
            // El segundo pedido empieza justo donde se corto el primero.
            assertEquals(listOf(null, "bytes=1500-"), server.ranges)
        }
    }

    @Test
    fun `resumes a partial range where the origin cut`() {
        val data = body(2000)
        RangeServer(data, cutFirstAfter = 300).use { server ->
            val out = ByteArrayOutputStream()
            val result = copy(server, ByteRange(700, 1499), out)

            assertTrue(result.complete)
            assertEquals(800L, result.sent)
            assertEquals(1, result.reconnections)
            assertArrayEquals(data.copyOfRange(700, 1500), out.toByteArray())
            // Arranco en 700 y se corto a los 300 bytes: reabre en 1000.
            assertEquals(listOf("bytes=700-", "bytes=1000-"), server.ranges)
        }
    }

    @Test
    fun `gives up after the attempt limit and reports the cut`() {
        val data = body(3000)
        RangeServer(data, cutFirstAfter = 100).use { server ->
            val out = ByteArrayOutputStream()
            server.cutEveryRequest = true
            val result = copy(server, ByteRange(0, 2999), out, maxAttempts = 3)

            assertFalse(result.complete)
            assertFalse(result.clientGone)
            assertEquals(300L, result.sent)
            assertEquals(2, result.reconnections)
            assertEquals(300, out.size())
        }
    }

    @Test
    fun `flags an origin that ignores Range on resume`() {
        val data = body(2000)
        RangeServer(data, cutFirstAfter = 500).use { server ->
            server.ignoreRangeFromRequest = 2
            val out = ByteArrayOutputStream()
            val result = copy(server, ByteRange(0, 1999), out, maxAttempts = 4)

            assertFalse(result.complete)
            assertTrue(result.resumeUnsupported)
            assertEquals(500L, result.sent)
        }
    }

    @Test
    fun `stops when the console closes the connection`() {
        val data = body(1000)
        RangeServer(data).use { server ->
            val failing = object : OutputStream() {
                override fun write(b: Int) = throw IOException("la PS4 cerro la conexion")
                override fun write(b: ByteArray, off: Int, len: Int) =
                    throw IOException("la PS4 cerro la conexion")
            }
            val result = copy(server, ByteRange(0, 999), failing, maxAttempts = 4)

            assertFalse(result.complete)
            assertTrue(result.clientGone)
            assertEquals(0, result.reconnections)
        }
    }

    private fun copy(
        server: RangeServer,
        range: ByteRange,
        out: OutputStream,
        maxAttempts: Int = 4
    ): CopyResult {
        val open: (Long) -> HttpURLConnection = { from ->
            val header = if (from > 0) "bytes=$from-" else null
            PkgNet.open(server.url, header, null, "PkgBridge-Test") { null }
        }
        return RelayCopy(
            range = range,
            open = open,
            maxAttempts = maxAttempts,
            pause = {}
        ).copy(out)
    }

    /** Servidor HTTP local que sirve un PKG por rangos y puede cortar la primera respuesta. */
    private class RangeServer(
        private val data: ByteArray,
        private val cutFirstAfter: Int? = null
    ) : Closeable {
        private val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val seen = Collections.synchronizedList(mutableListOf<String?>())
        private val count = AtomicInteger()

        @Volatile var cutEveryRequest = false
        @Volatile var ignoreRangeFromRequest = Int.MAX_VALUE

        val url = "http://127.0.0.1:${socket.localPort}/pkg"
        val ranges: List<String?> get() = synchronized(seen) { seen.toList() }

        private val worker = thread(isDaemon = true, name = "relay-copy-test-http") {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { client ->
                        val input = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                        input.readLine() ?: return@use
                        var range: String? = null
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) {
                                range = line.substringAfter(':').trim()
                            }
                        }
                        val request = count.incrementAndGet()
                        synchronized(seen) { seen.add(range) }
                        val shouldCut = (request == 1 && cutFirstAfter != null) || cutEveryRequest
                        val ignored = request >= ignoreRangeFromRequest
                        val start = if (range != null && !ignored) {
                            Regex("bytes=(\\d+)-").find(range)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        } else {
                            0
                        }
                        val out = client.getOutputStream()
                        if (ignored) {
                            out.write(
                                "HTTP/1.1 200 OK\r\nContent-Length: ${data.size}\r\n" +
                                    "Connection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
                            )
                            out.write(data)
                            out.flush()
                            return@use
                        }
                        val length = data.size - start
                        val head = "HTTP/1.1 206 Partial Content\r\n" +
                            "Content-Range: bytes $start-${data.size - 1}/${data.size}\r\n" +
                            "Content-Length: $length\r\nConnection: close\r\n\r\n"
                        out.write(head.toByteArray(Charsets.ISO_8859_1))
                        var pos = start
                        while (pos < data.size) {
                            val limit = if (shouldCut) {
                                start + (cutFirstAfter ?: 0) - pos
                            } else {
                                data.size - pos
                            }
                            if (limit <= 0) break
                            val n = minOf(4096, limit)
                            out.write(data, pos, n)
                            out.flush()
                            pos += n
                        }
                    }
                } catch (e: Exception) {
                    // El socket se cerro al terminar la prueba o al cortar a proposito.
                }
            }
        }

        override fun close() {
            socket.close()
        }
    }
}
