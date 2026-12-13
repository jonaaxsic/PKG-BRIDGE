package com.jonaaxsic.pkgbridge

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.util.Log
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong

/**
 * Servidor local del modo Relay.
 *
 * Vive fuera de la Activity a proposito: Android puede recrear o destruir la pantalla sin que
 * la PS4 deje de descargar. Solo se apaga al completar la tarea, al cancelar, al desconectar o
 * tras 10 minutos sin peticiones. Mientras esta activo mantiene un wake lock parcial y un WiFi
 * lock de alto rendimiento para que la radio no se duerma con la pantalla apagada.
 */
class RelayServer(
    private val context: Context,
    private val pkg: Pkg,
    private val ps4: String,
    private val fallbackUa: String,
    private val cookies: (String) -> String?
) {

    @Volatile
    var active = false
        private set

    @Volatile
    var url = ""
        private set

    /** Avisos para la UI. La Activity lo registra mientras esta viva y lo limpia en onDestroy. */
    @Volatile
    var observer: ((String, Boolean) -> Unit)? = null

    @Volatile
    var bytesServed = 0L
        private set

    @Volatile
    var reconnections = 0
        private set

    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var idleThread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val slots = Semaphore(MAX_SLOTS)
    private val served = AtomicLong(0)
    private val reconnects = AtomicLong(0)
    @Volatile private var lastRequestAt = 0L
    @Volatile private var lastNoticeAt = 0L

    /** Abre el servidor en la interfaz que usa el telefono para llegar a la PS4. */
    fun start(): String {
        if (active) return url
        val local = Socket().use { socket ->
            socket.connect(InetSocketAddress(ps4, RELAY_PORT), CONNECT_TIMEOUT_MS)
            socket.localAddress
        }
        val token = RelayGuard.newToken()
        val bound = ServerSocket(0, BACKLOG, local)
        server = bound
        url = "http://${local.hostAddress}:${bound.localPort}${RelayGuard.pathFor(token)}"
        active = true
        lastRequestAt = System.currentTimeMillis()
        acquireLocks()
        acceptThread = Thread({ acceptLoop(bound, token) }, "relay-accept").apply {
            isDaemon = true
            start()
        }
        idleThread = Thread({ idleLoop() }, "relay-idle").apply {
            isDaemon = true
            start()
        }
        return url
    }

    /** Cierra el servidor y libera los locks. Seguro desde cualquier hilo. */
    fun stop() {
        if (!active && server == null) return
        active = false
        try {
            server?.close()
        } catch (e: Exception) {
            // El socket ya estaba cerrado.
        }
        server = null
        acceptThread?.interrupt()
        acceptThread = null
        idleThread?.interrupt()
        idleThread = null
        releaseLocks()
        if (ConnState.relaySession === this) ConnState.relaySession = null
    }

    private fun acceptLoop(bound: ServerSocket, token: String) {
        while (active && !bound.isClosed) {
            val client = try {
                bound.accept()
            } catch (e: Exception) {
                break
            }
            lastRequestAt = System.currentTimeMillis()
            // BGFT puede abrir varios rangos a la vez. Si supera el cupo se cierra la conexion
            // extra: es mejor que dejar hilos colgados ocupando un slot para siempre.
            if (!slots.tryAcquire()) {
                try {
                    client.close()
                } catch (e: Exception) {
                    // Nada que hacer.
                }
                continue
            }
            Thread({
                try {
                    serve(client, token)
                } catch (e: Exception) {
                    Log.w(TAG, "Relay: ${e.message}")
                } finally {
                    slots.release()
                }
            }, "relay-slot").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun serve(client: Socket, token: String) {
        client.use { socket ->
            socket.soTimeout = CLIENT_TIMEOUT_MS
            val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val requestLine = reader.readLine() ?: return
            var rangeHeader: String? = null
            var headers = 0
            while (headers < MAX_HEADERS) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                headers += 1
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(':').trim()
                }
            }

            val out = socket.getOutputStream()
            if (!RelayGuard.accepts(requestLine, socket.inetAddress.hostAddress, ps4, token)) {
                writeHeader(out, "403 Forbidden", 0)
                return
            }

            val total = pkg.size
            if (total <= 0) {
                writeHeader(out, "502 Bad Gateway", 0)
                return
            }

            val spec = RelayRanges.parse(rangeHeader, total)
            if (spec is RangeSpec.Unsatisfiable) {
                writeHeader(
                    out,
                    "416 Range Not Satisfiable",
                    0,
                    "Content-Range: bytes */$total\r\n"
                )
                return
            }
            val partial = spec as? RangeSpec.Partial
            val range = partial?.range ?: ByteRange(0, total - 1)

            if (requestLine.startsWith("HEAD")) {
                if (partial != null) {
                    writeHeader(out, "206 Partial Content", range.length, contentRange(range, total))
                } else {
                    writeHeader(out, "200 OK", total)
                }
                return
            }

            if (partial != null) {
                writeHeader(out, "206 Partial Content", range.length, contentRange(range, total))
            } else {
                writeHeader(out, "200 OK", total)
            }

            var lastReported = 0L
            val copy = RelayCopy(
                range = range,
                open = { from -> openUpstream(from) },
                onReconnect = { sent, attempt ->
                    reconnections = reconnects.incrementAndGet().toInt()
                    notice(
                        "Relay: el origen se corto a los ${megabytes(sent)} MB. " +
                            "Reanudando (intento $attempt)…"
                    )
                },
                onProgress = { sent ->
                    val delta = sent - lastReported
                    lastReported = sent
                    if (delta > 0) bytesServed = served.addAndGet(delta)
                }
            )
            val result = copy.copy(out)
            if (!result.complete && !result.clientGone) {
                val message = if (result.resumeUnsupported) {
                    "Relay: el servidor del enlace no permite reanudar. " +
                        "La PS4 pedira la descarga desde el inicio."
                } else {
                    "Relay: la copia se corto a los ${megabytes(result.sent)} MB. " +
                        "La PS4 reintentara la descarga."
                }
                notice(message, error = true)
            }
            Log.i(
                TAG,
                "Relay: ${result.sent} bytes, ${result.reconnections} reconexiones, " +
                    "completo=${result.complete}"
            )
        }
    }

    /**
     * Abre el origen en el byte exacto. Si el enlace resuelto caduco, reintenta con el original.
     * Cuando se reanuda exige que el `Content-Range` empiece donde se pidio.
     */
    private fun openUpstream(from: Long): HttpURLConnection {
        val range = if (from > 0) "bytes=$from-" else null
        var connection = PkgNet.open(
            pkg.url,
            range,
            pkg.referer,
            pkg.ua ?: fallbackUa,
            cookies = cookies
        )
        var code = connection.responseCode
        if ((code != 200 && code != 206) || PkgNet.isChallenge(connection, code)) {
            connection.disconnect()
            if (pkg.origin == pkg.url) {
                throw IOException("El servidor del enlace respondio $code.")
            }
            connection = PkgNet.open(
                pkg.origin,
                range,
                pkg.referer,
                pkg.ua ?: fallbackUa,
                cookies = cookies
            )
            code = connection.responseCode
        }
        if ((code != 200 && code != 206) || PkgNet.isChallenge(connection, code)) {
            connection.disconnect()
            throw IOException("El servidor del enlace rechazo la descarga ($code).")
        }
        if (from > 0 && code == 206) {
            val start = connection.getHeaderField("Content-Range")
                ?.substringAfter("bytes ", "")
                ?.substringBefore('-')
                ?.trim()
                ?.toLongOrNull()
            if (start != null && start != from) {
                connection.disconnect()
                throw IOException("El origen devolvio el rango $start en vez de $from.")
            }
        }
        return connection
    }

    private fun idleLoop() {
        while (active) {
            try {
                Thread.sleep(IDLE_CHECK_MS)
            } catch (e: InterruptedException) {
                return
            }
            if (!active) return
            val idle = System.currentTimeMillis() - lastRequestAt
            if (slots.availablePermits() == MAX_SLOTS && idle > IDLE_STOP_MS) {
                Log.i(TAG, "Relay: sin peticiones durante 10 minutos; se cierra.")
                stop()
                return
            }
        }
    }

    private fun writeHeader(out: OutputStream, status: String, length: Long, extra: String = "") {
        val text = "HTTP/1.1 $status\r\nContent-Type: application/octet-stream\r\n" +
            "Accept-Ranges: bytes\r\nContent-Length: $length\r\n${extra}Connection: close\r\n\r\n"
        out.write(text.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun contentRange(range: ByteRange, total: Long): String =
        "Content-Range: bytes ${range.start}-${range.end}/$total\r\n"

    private fun notice(text: String, error: Boolean = false) {
        Log.i(TAG, text)
        val now = System.currentTimeMillis()
        if (!error && now - lastNoticeAt < NOTICE_INTERVAL_MS) return
        lastNoticeAt = now
        observer?.invoke(text, error)
    }

    private fun acquireLocks() {
        if (wakeLock == null) {
            try {
                val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, LOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo tomar el wake lock: ${e.message}")
            }
        }
        if (wifiLock == null) {
            try {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                val lock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, LOCK_TAG)
                lock.setReferenceCounted(false)
                lock.acquire()
                wifiLock = lock
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo tomar el WiFi lock: ${e.message}")
            }
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (e: Exception) {
            // Ya liberado.
        }
        wakeLock = null
        try {
            wifiLock?.takeIf { it.isHeld }?.release()
        } catch (e: Exception) {
            // Ya liberado.
        }
        wifiLock = null
    }

    private fun megabytes(bytes: Long): Long = bytes / 1048576L

    companion object {
        private const val TAG = "PKG-BRIDGE"
        private const val RELAY_PORT = 12800
        private const val CONNECT_TIMEOUT_MS = 3000
        private const val BACKLOG = 8
        private const val MAX_SLOTS = 6
        private const val MAX_HEADERS = 40
        private const val CLIENT_TIMEOUT_MS = 15_000
        private const val IDLE_CHECK_MS = 60_000L
        private const val IDLE_STOP_MS = 10 * 60_000L
        private const val NOTICE_INTERVAL_MS = 3000L
        private const val LOCK_TAG = "pkgbridge:relay"
    }
}
