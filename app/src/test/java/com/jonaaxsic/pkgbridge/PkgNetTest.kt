package com.jonaaxsic.pkgbridge

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.util.Collections
import kotlin.concurrent.thread

/**
 * Pruebas del camino de red que comparten el navegador y el relay de la PS4 (specs S1 y S6).
 *
 * Levanta un servidor HTTP local y comprueba lo que de verdad rompe la cadena: que el Referer
 * de MoCha viaje en cada salto, que se mande el User-Agent correcto, el Range de validacion y
 * que un HTML de verificacion siga reportandose como NeedsBrowser en lugar de tratarse como PKG.
 */
class PkgNetTest {

    private lateinit var server: LocalHttp

    @Before
    fun start() {
        server = LocalHttp()
    }

    @After
    fun stop() {
        server.close()
    }

    @Test
    fun `open keeps referer and user agent across redirects`() {
        server.handler = { req ->
            if (req.path == "/a") {
                Res(302, mapOf("Location" to "/b"))
            } else {
                Res(200, body = "ok".toByteArray())
            }
        }

        val c = PkgNet.open(
            "${server.base}/a",
            null,
            "https://mocha.my/share/QaFE15",
            "PkgBridge/1.0"
        ) { null }

        assertEquals(200, c.responseCode)
        c.disconnect()
        val target = server.requests.last { it.path == "/b" }
        assertEquals("https://mocha.my/share/QaFE15", target.headers["referer"])
        assertEquals("PkgBridge/1.0", target.headers["user-agent"])
    }

    @Test
    fun `open forwards the webview cookie for the current host`() {
        server.handler = { Res(200, body = "ok".toByteArray()) }
        var asked: String? = null

        val c = PkgNet.open("${server.base}/pkg", null, null, "UA") { url ->
            asked = url
            "cf_clearance=abc123"
        }

        assertEquals(200, c.responseCode)
        c.disconnect()
        assertEquals("cf_clearance=abc123", server.requests.single().headers["cookie"])
        assertEquals("${server.base}/pkg", asked)
    }

    @Test
    fun `inspect validates a real pkg and keeps referer and ua`() {
        val header = pkgHeader(id = "CUSA34386", type = 30, patch = true, declaredSize = 987654321L)
        server.handler = { Res(206, mapOf("Content-Range" to "bytes 0-1079/987654321"), header) }

        val pkg = PkgNet.inspect(
            "${server.base}/download",
            "https://mocha.my/share/QaFE15",
            "PkgBridge/1.0"
        ) { null }

        // El primer request es la inspeccion; despues inspect() sondea el enlace sin
        // Referer ni cookies (probeDirect) para decidir el modo que se le avisa al usuario.
        val request = server.requests.first()
        assertEquals("/download", request.path)
        assertEquals("bytes=0-1079", request.headers["range"])
        assertEquals("https://mocha.my/share/QaFE15", request.headers["referer"])
        assertEquals("CUSA34386", pkg.id)
        assertEquals(987654321L, pkg.size)
        assertEquals("PS4DP", pkg.type)
        assertTrue(pkg.patch)
        assertEquals(987654321L, pkg.headerSize)
        assertEquals("https://mocha.my/share/QaFE15", pkg.referer)
        assertEquals("PkgBridge/1.0", pkg.ua)
        assertEquals("${server.base}/download", pkg.origin)
        assertEquals("${server.base}/download", pkg.url)
    }

    @Test
    fun `inspect reads the package size declared in the header`() {
        // El tamano real del PKG viaja big-endian en 0x430. Con el se detecta un enlace
        // truncado antes de que la PS4 falle con CE-32918-3.
        val header = pkgHeader("CUSA34386", 0, false, declaredSize = 43523964928L)
        server.handler = { Res(206, mapOf("Content-Range" to "bytes 0-1079/2000"), header) }

        val pkg = PkgNet.inspect("${server.base}/truncado", null, "UA") { null }

        assertEquals(2000L, pkg.size)
        assertEquals(43523964928L, pkg.headerSize)
    }

    @Test
    fun `inspect maps every package type`() {
        val types = mapOf(27 to "PS4AC", 28 to "PS4AL", 30 to "PS4DP", 0 to "PS4GD")
        types.forEach { (raw, expected) ->
            server.handler = { Res(206, mapOf("Content-Range" to "bytes 0-1079/1000"), pkgHeader("CUSA0000$raw", raw, false)) }
            val pkg = PkgNet.inspect("${server.base}/type-$raw", null, "UA") { null }
            assertEquals(expected, pkg.type)
        }
    }

    @Test
    fun `inspect reports a challenge instead of a silent failure`() {
        server.handler = {
            Res(200, mapOf("Content-Type" to "text/html; charset=UTF-8"), "<html>cloudflare turnstile</html>".toByteArray())
        }

        assertThrows(NeedsBrowser::class.java) {
            PkgNet.inspect("${server.base}/share", "https://www.superpsx.com/x", "UA") { null }
        }
    }

    @Test
    fun `inspect rejects a body that is not a pkg`() {
        server.handler = { Res(206, mapOf("Content-Range" to "bytes 0-1079/1000"), ByteArray(1080)) }

        assertThrows(IllegalStateException::class.java) {
            PkgNet.inspect("${server.base}/fake", null, "UA") { null }
        }
    }

    @Test
    fun `inspect rejects http errors`() {
        // 404 con cuerpo HTML (una URL cortada al borrar): error claro, nunca abrir el navegador.
        server.handler = { Res(404, mapOf("Content-Type" to "text/html; charset=UTF-8"), "not found".toByteArray()) }

        assertThrows(IllegalStateException::class.java) {
            PkgNet.inspect("${server.base}/gone", null, "UA") { null }
        }
    }

    @Test
    fun `open stops after too many redirects`() {
        server.handler = { Res(302, mapOf("Location" to "/loop")) }

        assertThrows(IllegalStateException::class.java) {
            PkgNet.open("${server.base}/loop", null, null, "UA") { null }
        }
    }

    @Test
    fun `direct providers keep their previous behavior`() {
        val id = "1AbCdEfGhIjKlMnOpQrStUvWxYz012345"
        assertEquals(
            "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t",
            PkgNet.directDrive("https://drive.google.com/file/d/$id/view?usp=sharing")
        )
        assertEquals(
            "https://vik1ngf1le.online/archivo.pkg",
            PkgNet.directDrive("https://vik1ngf1le.online/archivo.pkg")
        )
        assertEquals(
            "https://mocha.my/share/QaFE15",
            PkgNet.directDrive("https://mocha.my/share/QaFE15")
        )
    }

    @Test
    fun `a challenge is never mistaken for a package`() {
        server.handler = {
            Res(206, mapOf("cf-mitigated" to "challenge", "Content-Range" to "bytes 0-127/1000"), pkgHeader("CUSA34386", 0, false))
        }

        assertThrows(NeedsBrowser::class.java) {
            PkgNet.inspect("${server.base}/cf", "https://mocha.my/share/x", "UA") { null }
        }
    }

    @Test
    fun `probeDirect accepts a public pkg without cookies or referer`() {
        server.handler = {
            Res(206, mapOf("Content-Range" to "bytes 0-127/43523964928"), pkgHeader("CUSA34386", 0, false))
        }

        assertTrue(PkgNet.probeDirect("${server.base}/signed", "UA"))

        val req = server.requests.single()
        assertEquals("bytes=0-127", req.headers["range"])
        assertEquals("UA", req.headers["user-agent"])
        assertNull(req.headers["cookie"])
        assertNull(req.headers["referer"])
    }

    @Test
    fun `probeDirect follows a redirect to the signed url`() {
        server.handler = { req ->
            if (req.path == "/download") {
                Res(307, mapOf("Location" to "/signed"))
            } else {
                Res(206, mapOf("Content-Range" to "bytes 0-127/1000"), pkgHeader("CUSA34386", 0, false))
            }
        }

        assertTrue(PkgNet.probeDirect("${server.base}/download", "UA"))
    }

    @Test
    fun `inspect reports an expired link instead of a challenge`() {
        server.handler = { Res(403, mapOf("Content-Type" to "text/plain"), "Forbidden".toByteArray()) }

        val error = assertThrows(IllegalStateException::class.java) {
            PkgNet.inspect("${server.base}/expired", "https://akirabox.to/x/file", "UA") { null }
        }
        assertTrue(error.message!!.contains("403"))
        assertTrue(error.message!!.contains("vencido"))
    }

    @Test
    fun `inspect reports rate limiting instead of a challenge`() {
        server.handler = { Res(429, mapOf("Content-Type" to "application/json"), "{}".toByteArray()) }

        val error = assertThrows(IllegalStateException::class.java) {
            PkgNet.inspect("${server.base}/limit", null, "UA") { null }
        }
        assertTrue(error.message!!.contains("limitando"))
    }

    @Test
    fun `inspect espera el retry-after una sola vez y reintenta`() {
        val intentos = java.util.concurrent.atomic.AtomicInteger(0)
        server.handler = { _ ->
            if (intentos.incrementAndGet() == 1) {
                Res(429, mapOf("Retry-After" to "1"), "{}".toByteArray())
            } else {
                Res(206, mapOf("Content-Range" to "bytes 0-1079/1000"), pkgHeader("CUSA18740", 0, false))
            }
        }

        val pkg = PkgNet.inspect("${server.base}/juego.pkg", null, "UA") { null }

        assertEquals(1000, pkg.size)
        assertEquals("CUSA18740", pkg.id)
        assertTrue("debieron existir al menos 2 intentos", intentos.get() >= 2)
    }

    @Test
    fun `retryAfterMs respeta el header y lo capa en 90 segundos`() {
        assertEquals(1000L, PkgNet.retryAfterMs("1"))
        assertEquals(90_000L, PkgNet.retryAfterMs("600"))
        assertEquals(0L, PkgNet.retryAfterMs(null))
        assertEquals(0L, PkgNet.retryAfterMs("abc"))
        assertEquals(0L, PkgNet.retryAfterMs("-5"))
    }

    @Test
    fun `probeDirect rejects a challenge`() {
        server.handler = {
            Res(403, mapOf("Content-Type" to "text/html; charset=UTF-8"), "<html>cloudflare</html>".toByteArray())
        }

        assertFalse(PkgNet.probeDirect("${server.base}/blocked", "UA"))
    }

    @Test
    fun `probeDirect rejects a body that is not a pkg`() {
        server.handler = { Res(206, mapOf("Content-Range" to "bytes 0-127/1000"), ByteArray(128)) }

        assertFalse(PkgNet.probeDirect("${server.base}/fake", "UA"))
    }

    @Test
    fun `originReferer uses only the origin of the link`() {
        assertEquals(
            "https://eeur1.akirabox.com/",
            PkgNet.originReferer(
                "https://eeur1.akirabox.com/uploads/users/x/FIFA%20C.pkg?access=1797196183781.abc"
            )
        )
        assertEquals(
            "http://192.168.1.50:9999/",
            PkgNet.originReferer("http://192.168.1.50:9999/game.pkg")
        )
        assertEquals(
            "https://stor3.zeppla.online/",
            PkgNet.originReferer("https://STOR3.Zeppla.online/abc/x.pkg")
        )
        assertNull(PkgNet.originReferer("no es una url"))
        assertNull(PkgNet.originReferer("ftp://192.168.1.50/game.pkg"))
        assertNull(PkgNet.originReferer(""))
    }

    @Test
    fun `inspect sends the origin referer that a hotlink protected site requires`() {
        // Como AkiraBox: sin Referer del propio sitio responde 403 text/plain; con el, sirve el PKG.
        server.handler = { req ->
            if (req.headers["referer"] == PkgNet.originReferer("${server.base}/x.pkg")) {
                Res(206, mapOf("Content-Range" to "bytes 0-1079/1000"), pkgHeader("CUSA00027", 27, false))
            } else {
                Res(403, mapOf("Content-Type" to "text/plain"), "Access denied".toByteArray())
            }
        }

        val link = "${server.base}/x.pkg?access=1"
        val pkg = PkgNet.inspect(link, PkgNet.originReferer(link), "UA") { null }

        assertEquals(1000, pkg.size)
        assertEquals("PS4AC", pkg.type)
        assertEquals(PkgNet.originReferer(link), pkg.referer)
    }

    @Test
    fun `directPathAllowed requires a pkg extension in the url path`() {
        // Enlace presignado real (S3): el archivo es un PKG pero el path no termina en .pkg;
        // la consola lo rechaza con 0x80990033 y debe ir por el relay.
        val s3 = "https://charming-glaser.s3.bhs.io.cloud.ovh.net/Qy8xsZLKfU" +
            "?response-content-disposition=attachment&X-Amz-Signature=abc"
        assertFalse(PkgNet.directPathAllowed(s3))
        // Path .pkg con query firmada: la consola la acepta (con el fragmento de ps4DirectUrl).
        assertTrue(
            PkgNet.directPathAllowed(
                "https://stor3.zeppla.online/abc/%5BSuperPSX%5D-Dragon.Ball.Xenoverse.2-PS4.pkg" +
                    "?token=SlqTdPu&expires=1797097894"
            )
        )
        assertTrue(PkgNet.directPathAllowed("http://192.168.1.50:9999/game.pkg"))
        assertTrue(PkgNet.directPathAllowed("http://192.168.1.50:9999/GAME.PKG#x"))
        assertFalse(
            PkgNet.directPathAllowed(
                "https://drive.usercontent.google.com/download?id=1&export=download&confirm=t"
            )
        )
    }

    @Test fun ps4DirectUrlEndsInPkgForConsole() {
        // URL firmada de MoCha: termina en .pkg en el path pero lleva query -> CE-32942 sin el fragmento.
        val firmada = "https://stor3.zeppla.online/abc/%5BSuperPSX%5D-Dragon.Ball.Xenoverse.2-PS4.pkg" +
            "?token=SlqTdPu&expires=1797097894"
        val directa = PkgNet.ps4DirectUrl(firmada)
        assertTrue(directa.endsWith(".pkg"))
        assertEquals("$firmada#game.pkg", directa)
        // URL limpia ya terminada en .pkg queda igual.
        assertEquals("http://192.168.1.50:9999/game.pkg", PkgNet.ps4DirectUrl("http://192.168.1.50:9999/game.pkg"))
        // Enlace sin extension de paquete (Drive): se le agrega el fragmento.
        assertEquals(
            "https://drive.usercontent.google.com/download?id=12345678901234567890&export=download&confirm=t#game.pkg",
            PkgNet.ps4DirectUrl(PkgNet.directDrive("https://drive.google.com/file/d/12345678901234567890/view"))
        )
    }

    @Test
    fun `inspect rejects rar4 and rar5 with the real file name`() {
        val rar4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00) + ByteArray(32)
        server.handler = {
            Res(
                206,
                mapOf(
                    "Content-Range" to "bytes 0-1079/1000",
                    "Content-Disposition" to "attachment; filename=\"GTA.IV.[PSPKG.com].rar\""
                ),
                rar4
            )
        }

        val error = assertThrows(UnsupportedContainer::class.java) {
            PkgNet.inspect("${server.base}/descarga", "https://pspkg.com/ps4/x.html", "UA") { null }
        }

        assertEquals("RAR", error.kind)
        assertEquals("GTA.IV.[PSPKG.com].rar", error.fileName)
        assertTrue(error.message!!.contains("no instala"))
    }

    @Test
    fun `inspect rejects rar5 even when the server omits the size`() {
        val rar5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00) + ByteArray(16)
        server.handler = { Res(200, body = rar5) }

        val error = assertThrows(UnsupportedContainer::class.java) {
            PkgNet.inspect("${server.base}/GTA.IV.%5BPSPKG.com%5D.rar", null, "UA") { null }
        }
        assertEquals("RAR", error.kind)
        assertEquals("GTA.IV.[PSPKG.com].rar", error.fileName)
    }

    @Test
    fun `inspect rejects zip and 7z containers`() {
        val cases = listOf(
            "ZIP" to byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(16),
            "7z" to byteArrayOf(
                0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C
            ) + ByteArray(16)
        )
        cases.forEach { (kind, body) ->
            server.handler = { Res(200, body = body) }
            val error = assertThrows(UnsupportedContainer::class.java) {
                PkgNet.inspect("${server.base}/archivo", null, "UA") { null }
            }
            assertEquals(kind, error.kind)
        }
    }

    /** Cabecera PKG sintetica con el mismo layout que lee `inspect()`: magic, id, tipo, patch y tamano declarado. */
    private fun pkgHeader(
        id: String,
        type: Int,
        patch: Boolean,
        declaredSize: Long = 0L
    ): ByteArray {
        val bytes = ByteArray(1080)
        bytes[0] = 0x7F
        bytes[1] = 'C'.code.toByte()
        bytes[2] = 'N'.code.toByte()
        bytes[3] = 'T'.code.toByte()
        val idBytes = id.toByteArray(Charsets.US_ASCII)
        System.arraycopy(idBytes, 0, bytes, 64, idBytes.size)
        val bb = ByteBuffer.wrap(bytes)
        bb.putInt(116, type)
        bb.putInt(120, if (patch) 0x60100000 else 0)
        bb.putLong(0x430, declaredSize)
        return bytes
    }

    private data class Res(
        val code: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0)
    )

    private data class Req(val path: String, val headers: Map<String, String>)

    /**
     * Servidor HTTP/1.1 minimo sobre loopback. No usa `com.sun.net.httpserver` porque el
     * classpath de pruebas de Android no expone ese modulo del JDK.
     */
    private class LocalHttp : Closeable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val seen = Collections.synchronizedList(mutableListOf<Req>())

        @Volatile
        var handler: (Req) -> Res = { Res(404) }

        val base = "http://127.0.0.1:${socket.localPort}"
        val requests: List<Req> get() = synchronized(seen) { seen.toList() }

        private val worker = thread(isDaemon = true, name = "pkgnet-test-http") {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { s ->
                        val input = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                        val line = input.readLine() ?: return@use
                        val path = line.split(" ").getOrNull(1) ?: "/"
                        val headers = LinkedHashMap<String, String>()
                        while (true) {
                            val h = input.readLine() ?: break
                            if (h.isEmpty()) break
                            val i = h.indexOf(':')
                            if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
                        }
                        val req = Req(path, headers)
                        seen.add(req)
                        val res = handler(req)
                        val out = s.getOutputStream()
                        val head = buildString {
                            append("HTTP/1.1 ${res.code} ${reason(res.code)}\r\n")
                            res.headers.forEach { (k, v) -> append("$k: $v\r\n") }
                            append("Content-Length: ${res.body.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(head.toByteArray(Charsets.ISO_8859_1))
                        out.write(res.body)
                        out.flush()
                    }
                } catch (e: Exception) {
                    // El socket se cerro al terminar la prueba.
                }
            }
        }

        override fun close() {
            socket.close()
        }

        private fun reason(code: Int): String = when (code) {
            200 -> "OK"
            206 -> "Partial Content"
            302 -> "Found"
            404 -> "Not Found"
            else -> "Response"
        }
    }
}
