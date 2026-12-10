package com.example.ps4pkgmanager

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.DataInputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer

class Pkg(val url: String, val id: String, val size: Long, val type: String, val patch: Boolean)

class NeedsBrowser : Exception()

private enum class Conn { OFF, BUSY, ON }

private enum class Tone { INFO, OK, ERROR }

class MainActivity : Activity() {

    // Vistas
    private lateinit var root: View
    private lateinit var scroll: ScrollView
    private lateinit var etIp: EditText
    private lateinit var etUrl: EditText
    private lateinit var btnConnect: View
    private lateinit var btnSend: View
    private lateinit var btnPaste: View
    private lateinit var ivConnect: ImageView
    private lateinit var tvConnect: TextView
    private lateinit var tvPill: TextView
    private lateinit var dot: View
    private lateinit var tvIpLine: TextView
    private lateinit var tvLink: TextView
    private lateinit var progress: ProgressBar
    private lateinit var statusBox: View
    private lateinit var ivStatus: ImageView
    private lateinit var tvStatus: TextView

    // Estado
    @Volatile private var run = 0          // identifica el envío vigente
    @Volatile private var connGen = 0      // identifica el intento de conexión vigente
    @Volatile private var checking = false // true mientras se comprueba el PKG
    private var conn = Conn.OFF
    private var host = ""                  // IP de la consola conectada
    private var sending = false
    private var relay: ServerSocket? = null
    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = findViewById(R.id.root)
        scroll = findViewById(R.id.scroll)
        etIp = findViewById(R.id.etIp)
        etUrl = findViewById(R.id.etUrl)
        btnConnect = findViewById(R.id.btnConnect)
        btnSend = findViewById(R.id.btnSend)
        btnPaste = findViewById(R.id.btnPaste)
        ivConnect = findViewById(R.id.ivConnect)
        tvConnect = findViewById(R.id.tvConnect)
        tvPill = findViewById(R.id.tvPill)
        dot = findViewById(R.id.dot)
        tvIpLine = findViewById(R.id.tvIpLine)
        tvLink = findViewById(R.id.tvLink)
        progress = findViewById(R.id.progress)
        statusBox = findViewById(R.id.statusBox)
        ivStatus = findViewById(R.id.ivStatus)
        tvStatus = findViewById(R.id.tvStatus)

        applyInsets(root, scroll)

        etIp.setText(getPreferences(MODE_PRIVATE).getString("ip", DEFAULT_IP))

        btnConnect.setOnClickListener {
            when (conn) {
                Conn.OFF -> connect()
                Conn.ON -> disconnect()
                Conn.BUSY -> Unit
            }
        }
        btnPaste.setOnClickListener { paste() }
        btnSend.setOnClickListener { send() }

        render()
        say("Ingresa la IP de tu PS4, activa el PayLoader en GoldHEN y toca Conectar.")
        shared(intent)
    }

    // ───────────────────────── Interfaz ─────────────────────────

    /** Pinta el estado de conexión: píldora, botón, campo de IP y botón de envío. */
    private fun render() {
        val color: Int
        when (conn) {
            Conn.OFF -> {
                color = getColor(R.color.off)
                tvPill.text = "Desconectado"
                tvIpLine.text = "Sin conexión"
                tvLink.text = "Cada consola tiene su propia IP: escríbela y conecta."
                tvConnect.text = "Conectar"
                ivConnect.setImageResource(R.drawable.ic_plug)
                btnConnect.setBackgroundResource(R.drawable.bg_btn_primary)
            }
            Conn.BUSY -> {
                color = getColor(R.color.warn)
                tvPill.text = "Conectando…"
                tvIpLine.text = "IP: ${etIp.text.toString().trim()}"
                tvLink.text = "Cargando el payload en la consola…"
                tvConnect.text = "Conectando…"
                ivConnect.setImageResource(R.drawable.ic_plug)
                btnConnect.setBackgroundResource(R.drawable.bg_btn_primary)
            }
            Conn.ON -> {
                color = getColor(R.color.ok)
                tvPill.text = "Conectado"
                tvIpLine.text = "IP: $host"
                tvLink.text = "Payload activo en el puerto 12800."
                tvConnect.text = "Desconectar"
                ivConnect.setImageResource(R.drawable.ic_close)
                btnConnect.setBackgroundResource(R.drawable.bg_btn_danger)
            }
        }
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
        btnConnect.isEnabled = conn != Conn.BUSY
        btnConnect.alpha = if (conn == Conn.BUSY) 0.6f else 1f
        etIp.isEnabled = conn == Conn.OFF
        etIp.alpha = if (conn == Conn.OFF) 1f else 0.7f
        refreshSend()
    }

    private fun refreshSend() {
        val on = conn == Conn.ON && !sending
        btnSend.isEnabled = on
        btnSend.alpha = if (on) 1f else 0.6f
    }

    private fun setSending(value: Boolean) {
        sending = value
        refreshSend()
    }

    /** Muestra un mensaje en el cuadro de estado (se puede llamar desde cualquier hilo). */
    private fun say(text: String, tone: Tone = Tone.INFO) {
        runOnUiThread {
            tvStatus.text = text
            val bg: Int
            val tint: Int
            when (tone) {
                Tone.INFO -> { bg = R.drawable.bg_status_info; tint = R.color.accent }
                Tone.OK -> { bg = R.drawable.bg_status_ok; tint = R.color.ok }
                Tone.ERROR -> { bg = R.drawable.bg_status_error; tint = R.color.err }
            }
            statusBox.setBackgroundResource(bg)
            ivStatus.setColorFilter(getColor(tint))
        }
    }

    private fun updateProgress(pct: Int) {
        runOnUiThread {
            progress.visibility = View.VISIBLE
            progress.progress = pct
        }
    }

    private fun paste() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val text = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(this)?.toString()?.trim()
        } else null
        if (text.isNullOrEmpty()) {
            say("El portapapeles está vacío.")
        } else {
            etUrl.setText(text)
            etUrl.setSelection(text.length)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyInsets(source: View, target: View) {
        source.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                target.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                target.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom
                )
            }
            insets
        }
    }

    // ───────────────────────── Conexión ─────────────────────────

    private fun validIp(s: String): Boolean {
        val parts = s.split('.')
        if (parts.size != 4) return false
        return parts.all { p -> p.isNotEmpty() && p.length <= 3 && (p.toIntOrNull() ?: 256) in 0..255 }
    }

    /** Conecta con la consola cuya IP está escrita: carga el payload si hace falta. */
    private fun connect() {
        val target = etIp.text.toString().trim()
        if (!validIp(target)) {
            say("La IP no es válida. Ejemplo: 192.168.1.20", Tone.ERROR)
            return
        }
        getPreferences(MODE_PRIVATE).edit().putString("ip", target).apply()
        conn = Conn.BUSY
        render()
        say("Conectando con $target…")
        connGen += 1
        val gen = connGen
        Thread {
            try {
                loadPayload(target)
                runOnUiThread {
                    if (gen == connGen) {
                        host = target
                        conn = Conn.ON
                        render()
                        say("Listo. Conectado y preparado.", Tone.OK)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen == connGen) {
                        conn = Conn.OFF
                        render()
                        say(
                            "No se pudo conectar con $target.\n${e.message ?: e.javaClass.simpleName}\n" +
                                "Activa el PayLoader (puerto 9090) de GoldHEN en esa consola.",
                            Tone.ERROR
                        )
                    }
                }
            }
        }.start()
    }

    /** Corta la conexión y cualquier envío en curso; deja la IP libre para otra consola. */
    private fun disconnect() {
        connGen += 1
        run += 1
        checking = false
        relay?.close()
        relay = null
        host = ""
        conn = Conn.OFF
        sending = false
        progress.visibility = View.GONE
        progress.progress = 0
        render()
        say("Desconectado. Escribe la IP de otra consola y toca Conectar, o vuelve a conectar esta.")
    }

    // ───────────────────────── Envío (siempre en modo puente) ─────────────────────────

    private fun send() {
        if (conn != Conn.ON) {
            say("Primero conecta con la PS4.", Tone.ERROR)
            return
        }
        val link = directDrive(etUrl.text.toString().trim())
        if (link.isEmpty()) {
            say("Pega el enlace del PKG.", Tone.ERROR)
            return
        }
        val target = host
        setSending(true)
        progress.visibility = View.GONE
        progress.progress = 0
        run += 1
        val mine = run
        checking = true
        tvStatus.postDelayed({
            if (mine == run && checking) {
                run += 1
                checking = false
                setSending(false)
                say("El servidor del enlace no respondió en 40 s. Nada se envió a la PS4.", Tone.ERROR)
            }
        }, 40000)

        Thread {
            try {
                say("Comprobando el PKG…")
                val pkg = try {
                    inspect(link)
                } catch (e: NeedsBrowser) {
                    checking = false
                    runOnUiThread { if (mine == run) browse(link) }
                    return@Thread
                }
                checking = false
                if (mine != run) return@Thread

                say("Conectando con la PS4…")
                loadPayload(target)
                // El modo puente es el único modo: la PS4 descarga a través del celular, sin guardarse en él
                val relayUrl = startRelay(pkg, target)
                val body = JSONObject()
                    .put("url", relayUrl)
                    .put("content_id", pkg.id)
                    .put("size", pkg.size.toString())
                    .put("package_type", pkg.type)
                    .put("patch", if (pkg.patch) "1" else "0")
                val taskId = post(target, "install", body).getInt("task_id")
                say("${pkg.id}\nLa PS4 aceptó la descarga. Deja la app abierta hasta que termine.", Tone.OK)
                runOnUiThread { setSending(false) }
                watch(target, taskId, pkg.id, mine)
            } catch (e: Exception) {
                if (mine == run) {
                    say(
                        "${e.javaClass.simpleName}: ${e.message}\nRevisa las notificaciones de la PS4 antes de reintentar.",
                        Tone.ERROR
                    )
                }
            } finally {
                checking = false
                runOnUiThread { if (mine == run) setSending(false) }
            }
        }.start()
    }

    /** Convierte un enlace de vista de Google Drive en enlace de descarga directa. */
    private fun directDrive(link: String): String {
        if (link.contains("drive.google.com") || link.contains("drive.usercontent.google.com")) {
            val id = Regex("(?:/d/|[?&]id=)([A-Za-z0-9_-]{20,})").find(link)?.groupValues?.get(1)
            if (id != null) {
                return "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"
            }
        }
        return link
    }

    /** Lee solo los primeros 128 bytes del enlace para validar que es un PKG. */
    private fun inspect(link: String): Pkg {
        val c = URL(link).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.setRequestProperty("Range", "bytes=0-127")
            c.setRequestProperty("Accept-Encoding", "identity")
            val code = c.responseCode
            val type = c.contentType
            if (type != null && type.startsWith("text/html")) throw NeedsBrowser()
            if (code != 206) {
                throw IllegalStateException("El servidor respondió $code; ($type); hace falta descarga por rangos (206).")
            }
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
            val finalUrl = c.url.toString()
            if (finalUrl.length > 1000) throw IllegalStateException("El enlace es demasiado largo para el payload.")
            val size = c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()
                ?: throw IllegalStateException("El servidor no informa el tamaño.")
            val id = String(head, 64, 36, Charsets.US_ASCII).trimEnd('\u0000')
            val patch = (bb.getInt(120) and 0x60100000) != 0
            return Pkg(finalUrl, id, size, pkgType, patch)
        } finally {
            c.disconnect()
        }
    }

    private fun isOpen(ip: String, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), 1500) }
        true
    } catch (e: Exception) {
        false
    }

    /** Envía el payload por el PayLoader (9090) si el servidor 12800 todavía no escucha. */
    private fun loadPayload(ip: String) {
        if (isOpen(ip, 12800)) return
        val bytes = assets.open("rpi_payload.bin").use { it.readBytes() }
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, 9090), 5000)
            val out = s.getOutputStream()
            out.write(bytes)
            out.flush()
        }
        for (i in 0 until 10) {
            Thread.sleep(1000)
            if (isOpen(ip, 12800)) return
        }
        throw IllegalStateException("El payload no respondió en el puerto 12800.")
    }

    private fun post(ip: String, path: String, body: JSONObject): JSONObject {
        val c = URL("http://$ip:12800/api/$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5000
            c.readTimeout = 60000
            c.doOutput = true
            val bytes = body.toString().replace("\\/", "/").toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val text = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(text)
            if (json.optString("status") != "success") {
                throw IllegalStateException("La PS4 rechazó la solicitud: $text")
            }
            return json
        } finally {
            c.disconnect()
        }
    }

    /** Consulta el avance cada 3 s hasta que la PS4 termina de descargar. */
    private fun watch(ip: String, taskId: Int, id: String, mine: Int) {
        while (mine == run && !isDestroyed) {
            Thread.sleep(3000)
            val p = post(ip, "get_task_progress", JSONObject().put("task_id", taskId))
            if (p.optLong("error") != 0L) {
                throw IllegalStateException("La PS4 informa el error ${p.optLong("error")}")
            }
            val total = p.optLong("length_total")
            val done = p.optLong("transferred_total")
            if (total > 0 && mine == run) {
                val pct = (100L * done / total).toInt()
                say("$id\nDescargando: $pct %")
                updateProgress(pct)
            }
            if (total > 0 && done >= total) {
                updateProgress(100)
                say("Descarga completa. Confirma la instalación en la PS4.", Tone.OK)
                break
            }
        }
    }

    // ───────────────────────── Modo puente (relay) ─────────────────────────

    /** Abre un servidor local y devuelve la URL con la que la PS4 descargará a través del celular. */
    private fun startRelay(pkg: Pkg, ps4: String): String {
        relay?.close()
        val server = ServerSocket(0)
        relay = server
        Thread {
            while (!server.isClosed) {
                try {
                    val client = server.accept()
                    Thread { serve(client, pkg) }.start()
                } catch (e: Exception) {
                    break
                }
            }
        }.start()
        // La dirección que ve la PS4 es la del interfaz que usa el celular para llegar a ella
        val local = Socket().use { s ->
            s.connect(InetSocketAddress(ps4, 12800), 3000)
            s.localAddress.hostAddress
        }
        return "http://$local:${server.localPort}/game.pkg"
    }

    private fun header(out: OutputStream, status: String, length: Long, extra: String = "") {
        val text = "HTTP/1.1 $status\r\nContent-Type: application/octet-stream\r\nAccept-Ranges: bytes\r\n" +
            "Content-Length: $length\r\n${extra}Connection: close\r\n\r\n"
        out.write(text.toByteArray(Charsets.UTF_8))
    }

    /** Atiende una petición de la PS4 reenviando los bytes desde el enlace original, sin guardar nada. */
    private fun serve(client: Socket, pkg: Pkg) {
        var upstream: HttpURLConnection? = null
        try {
            client.use { s ->
                val reader = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val first = reader.readLine() ?: return
                var range: String? = null
                while (true) {
                    val line = reader.readLine()
                    if (line.isNullOrEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
                }
                val out = s.getOutputStream()
                if (first.startsWith("HEAD")) {
                    header(out, "200 OK", pkg.size)
                    return
                }
                val c = URL(pkg.url).openConnection() as HttpURLConnection
                upstream = c
                c.connectTimeout = 15000
                c.readTimeout = 60000
                c.setRequestProperty("Accept-Encoding", "identity")
                if (range != null) c.setRequestProperty("Range", range)
                val code = c.responseCode
                val type = c.contentType
                val html = type != null && type.startsWith("text/html")
                if ((code == 200 || code == 206) && !html) {
                    val contentRange = c.getHeaderField("Content-Range")
                    val length = c.getHeaderField("Content-Length")?.toLongOrNull() ?: pkg.size
                    header(
                        out,
                        if (code == 206) "206 Partial Content" else "200 OK",
                        length,
                        if (contentRange != null) "Content-Range: $contentRange\r\n" else ""
                    )
                    c.inputStream.copyTo(out, 65536)
                } else {
                    say("El servidor del enlace rechazó la descarga ($code).", Tone.ERROR)
                    header(out, "502 Bad Gateway", 0)
                }
            }
        } catch (e: Exception) {
            // La PS4 puede cerrar la conexión en cualquier momento; no es un error
        } finally {
            upstream?.disconnect()
        }
    }

    // ───────────────────────── Navegador para enlaces de página ─────────────────────────

    /** Abre la página para capturar el enlace de descarga real; no guarda nada en el celular. */
    private fun browse(link: String) {
        say("Es una página. Toca Descargar para capturar el enlace.")
        val w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.webViewClient = WebViewClient()
        w.setDownloadListener { dl, _, _, _, _ ->
            closeWeb()
            if (!dl.startsWith("http")) {
                say("Esta página no entrega un enlace que la PS4 pueda abrir.", Tone.ERROR)
            } else {
                etUrl.setText(dl)
                send()
            }
        }
        w.loadUrl(link)
        web = w

        val dp = resources.displayMetrics.density
        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.setBackgroundColor(getColor(R.color.bg_dark))

        val close = TextView(this)
        close.text = "Cerrar página (si queda en blanco)"
        close.setTextColor(getColor(R.color.text_primary))
        close.textSize = 16f
        close.gravity = android.view.Gravity.CENTER
        close.setBackgroundResource(R.drawable.bg_btn_primary)
        close.isClickable = true
        close.setOnClickListener { closeWeb() }
        val closeParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (52 * dp).toInt())
        closeParams.setMargins((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
        column.addView(close, closeParams)
        column.addView(w, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        applyInsets(column, column)
        setContentView(column)
    }

    private fun closeWeb() {
        val w = web ?: return
        web = null
        setContentView(root) // vuelve al formulario, que conserva lo escrito
        w.post { w.destroy() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        if (w != null) {
            if (w.canGoBack()) w.goBack() else closeWeb()
        } else {
            super.onBackPressed()
        }
    }

    // ───────────────────────── Ciclo de vida ─────────────────────────

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeWeb()
        shared(intent)
    }

    override fun onDestroy() {
        relay?.close()
        run += 1
        connGen += 1
        super.onDestroy()
    }

    private fun shared(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val found = Regex("https?://\\S+").find(text) ?: return
        etUrl.setText(found.value)
    }

    companion object {
        private const val DEFAULT_IP = "10.252.223.233"
    }
}
