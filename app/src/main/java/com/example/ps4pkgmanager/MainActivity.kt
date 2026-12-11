package com.example.ps4pkgmanager

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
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
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer

class Pkg(
    val url: String,      // enlace ya resuelto (tras redirecciones)
    val origin: String,   // enlace original capturado, por si el resuelto caduca
    val id: String,
    val size: Long,
    val type: String,
    val patch: Boolean,
    val referer: String? = null,  // pagina real que entrego la descarga (MoCha, etc.)
    val ua: String? = null        // User-Agent con el que se capturo el enlace
)

class NeedsBrowser : Exception()

enum class Conn { OFF, BUSY, ON }

private enum class Tone { INFO, OK, ERROR }

/** Estado de una tarea ya enviada, confirmado contra la PS4. */
private enum class TaskState { NONE, ACTIVE, DONE }

private class TaskCheck(
    val state: TaskState,
    val taskId: Int = 0,
    val direct: Boolean = false
)

class MainActivity : Activity() {

    // Vistas
    private lateinit var root: View
    private lateinit var scroll: ScrollView
    private lateinit var etIp: EditText
    private lateinit var etUrl: EditText
    private lateinit var btnConnect: View
    private lateinit var btnSend: View
    private lateinit var btnPaste: View
    private lateinit var btnQueueAdd: View
    private lateinit var btnQueueClear: View
    private lateinit var tvQueueCount: TextView
    private lateinit var tvQueue: TextView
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
    private lateinit var btnBrowser: View
    private lateinit var tvVersion: TextView

    // Estado
    @Volatile private var run = 0          // identifica el envío vigente
    @Volatile private var connGen = 0      // identifica el intento de conexión vigente
    private var conn: Conn
        get() = ConnState.conn
        set(v) { ConnState.conn = v }
    private var host: String
        get() = ConnState.host
        set(v) { ConnState.host = v }
    private var sending = false
    private var relay: ServerSocket?
        get() = ConnState.relay
        set(v) { ConnState.relay = v }
    private var web: WebView? = null
    private val popups = mutableListOf<WebView>()   // pestañas de anuncios (ocultas)
    @Volatile private var referer: String? = null   // página desde la que se capturó la descarga
    private var captured = false                    // evita capturar la descarga dos veces
    private var validating = false                  // true mientras se comprueba un enlace descargado
    private var pendingDl: String? = null           // enlace capturado mientras se comprueba otro
    private var pendingMain = false
    private var pendingRef: String? = null
    private var resolved: Pkg?                            // PKG ya comprobado, listo para enviar
        get() = ConnState.resolved
        set(v) { ConnState.resolved = v }
    @Volatile private var resolving = false         // true mientras se prepara el enlace
    @Volatile private var resolveGen = 0            // identifica la preparación vigente
    @Volatile private var autoSend = false          // enviar en cuanto el enlace quede listo
    private val resolveRunnable = Runnable { resolve() }
    private var browser: BrowserScreen? = null      // navegador SuperPSX/MoCha (pantalla completa)
    private var mochaGuardShowing = false           // evita apilar el aviso de MoCha
    private var suppressResolve = false             // no re-preparar al escribir un enlace ya validado

    /** Mismo User-Agent en el WebView y en las descargas: cf_clearance de Cloudflare va atado a él. */
    private val ua: String by lazy {
        WebSettings.getDefaultUserAgent(this)
            .replace("; wv", "")
            .replace(Regex(" Version/\\d+\\.\\d+"), "")
    }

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
        btnQueueAdd = findViewById(R.id.btnQueueAdd)
        btnQueueClear = findViewById(R.id.btnQueueClear)
        tvQueueCount = findViewById(R.id.tvQueueCount)
        tvQueue = findViewById(R.id.tvQueue)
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
        btnBrowser = findViewById(R.id.btnBrowser)
        tvVersion = findViewById(R.id.tvVersion)
        tvVersion.text = "PKG BRIDGE V" + (packageManager.getPackageInfo(packageName, 0).versionName ?: "")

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
        btnBrowser.setOnClickListener { openBrowser() }
        btnQueueAdd.setOnClickListener { enqueueCurrent() }
        btnQueueClear.setOnClickListener {
            ConnState.queue.clear()
            renderQueue()
            say("Cola vaciada.")
        }
        etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun afterTextChanged(e: Editable?) {}
            override fun onTextChanged(t: CharSequence?, start: Int, before: Int, count: Int) {
                // Enlaces ya validados (capturados por el navegador) no se vuelven a preparar.
                if (suppressResolve) return
                // Cualquier cambio invalida el enlace ya preparado
                resolveGen += 1
                resolved = null
                resolving = false
                autoSend = false
                etUrl.removeCallbacks(resolveRunnable)
                refreshSend()
                // Se prepara solo si el texto es un enlace, sin mirar count/before: importa que la
                // URL este completa, no como llego. Cualquier cambio reprograma con debounce de
                // 600 ms, asi teclear o pegar sobre texto viejo siempre termina preparando.
                val text = t?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    // Campo limpio: no preparar nada ni abrir el navegador con una URL cortada.
                    progress.visibility = View.GONE
                    say("Campo limpio. Pega la URL del PKG o entra por el navegador.")
                } else if (text.startsWith("http") && text.length >= 10) {
                    say("Preparando el enlace…")
                    etUrl.postDelayed(resolveRunnable, 600)
                } else if (text.isNotEmpty()) {
                    say("Pega el enlace del PKG.")
                }
            }
        })
        etUrl.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { resolve(); true } else false
        }
        btnSend.setOnClickListener { send() }

        render()
        say("Ingresa la IP del payload de tu PS4, activa el PayLoader en GoldHEN y toca Conectar.")
        renderQueue()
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
                tvLink.text = "Ingresa la IP del payload de la PS4."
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
        browser?.refreshConn()
        refreshSend()
    }

    private fun refreshSend() {
        val on = conn == Conn.ON && !sending && !resolving &&
            (resolved != null || ConnState.queue.isNotEmpty())
        btnSend.isEnabled = on
        btnSend.alpha = if (on) 1f else 0.6f
    }

    private fun setSending(value: Boolean) {
        sending = value
        refreshSend()
    }

    private fun enqueueCurrent() {
        val link = etUrl.text.toString().trim()
        if (!link.startsWith("http")) {
            say("Pega primero el enlace del PKG.", Tone.ERROR)
            return
        }
        if (BrowserScreen.isMochaHost(link)) {
            offerSuperpsx()
            return
        }
        if (ConnState.queue.contains(link)) {
            say("Ese enlace ya está en la cola.")
            return
        }
        ConnState.queue.add(link)
        ConnState.persist(this)
        renderQueue()
        say("PKG añadido a la cola. Orden: base, update y DLC.", Tone.OK)
    }

    private fun renderQueue() {
        if (!::tvQueueCount.isInitialized) return
        val items = ConnState.queue
        tvQueueCount.text = if (items.isEmpty()) "Cola: vacía" else "Cola: ${items.size} PKG"
        tvQueue.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        tvQueue.text = items.mapIndexed { index, link ->
            "${index + 1}. ${link.substringAfter("//").take(42)}"
        }.joinToString("\n")
    }

    /**
     * Termina el elemento actual de la cola y pasa automáticamente al siguiente:
     * se retira el primero de la cola (el que ya se envió), el campo pasa a la siguiente
     * URL pendiente, se prepara sola (debounce del watcher); autoSend hace que se
     * envíe automáticamente al terminar la preparación.
     */
    private fun advanceQueue() {
        runOnUiThread {
            val current = etUrl.text.toString().trim()
            if (current.isNotEmpty() && ConnState.queue.contains(current)) {
                ConnState.queue.remove(current)
            }
            ConnState.persist(this)
            renderQueue()
            val next = ConnState.queue.firstOrNull()
            if (next == null) return@runOnUiThread
            etUrl.setText(next)
            etUrl.setSelection(next.length)
            autoSend = true
            say("Siguiente PKG de la cola: preparando el enlace…", Tone.OK)
        }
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
            browser?.note(text, tone == Tone.ERROR)
        }
    }

    private fun updateProgress(pct: Int) {
        runOnUiThread {
            progress.visibility = View.VISIBLE
            progress.progress = pct
            browser?.showProgress(pct)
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
            // Preparar aqui mismo: no depender del watcher ni de su condicion, para que Pegar
            // siempre produzca una accion visible aunque el campo ya tuviera una URL.
            etUrl.removeCallbacks(resolveRunnable)
            resolve()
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
                Console.loadPayload(this, target)
                runOnUiThread {
                    if (gen == connGen) {
                        host = target
                        conn = Conn.ON
                        KeepAliveService.start(this)
                        render()
                        if (resolved != null) say("Conectado. El enlace está listo: toca Enviar a PS4.", Tone.OK)
                        else say("Listo. Conectado y preparado.", Tone.OK)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (gen == connGen) {
                        conn = Conn.OFF
                        render()
                        say(
                            "No se pudo conectar con $target.\n${e.message ?: e.javaClass.simpleName}\n" +
                                "Activa el PayLoader (puerto 9090) de GoldHEN y usa la IP del payload de esa consola.",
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
        autoSend = false
        KeepAliveService.stop(this)
        relay?.close()
        relay = null
        ConnState.clear()
        ConnState.persist(this)
        sending = false
        progress.visibility = View.GONE
        progress.progress = 0
        browser?.showProgress(null)
        render()
        say("Desconectado. Escribe la IP de otra consola y toca Conectar, o vuelve a conectar esta.")
    }

    // ───────────────────────── Envío (siempre en modo puente) ─────────────────────────

    /**
     * Devuelve true si el resultado de `resolve()` quedó obsoerto (otro cambio de texto o una
     * preparación más reciente tomó el control). En ese caso deja el estado coherente: sin esto
     * el botón se quedaba deshabilitado y el mensaje en "Preparando el enlace…" para siempre.
     */
    private fun discardIfStale(gen: Int): Boolean {
        if (gen == resolveGen) return false
        resolving = false
        autoSend = false
        refreshSend()
        return true
    }

    /** Paso 1: resuelve el enlace (verificación, anuncios, redirecciones) y comprueba que sea un PKG. */
    private fun resolve(fromBrowser: Boolean = false, linkOverride: String? = null) {
        val link = linkOverride ?: directDrive(etUrl.text.toString().trim())
        if (!link.startsWith("http")) {
            autoSend = false
            say("Pega el enlace del PKG.", Tone.ERROR)
            return
        }
        // MoCha no es un punto de entrada: solo entrega el archivo dentro de la cadena de SuperPSX.
        if (!fromBrowser && BrowserScreen.isMochaHost(link)) {
            resolveGen += 1
            resolving = false
            autoSend = false
            resolved = null
            refreshSend()
            progress.visibility = View.GONE
            say("MoCha solo entrega el archivo cuando vienes desde SuperPSX. Entra por la ficha del juego en el navegador.", Tone.ERROR)
            offerSuperpsx()
            return
        }
        if (!fromBrowser) referer = null
        resolveGen += 1
        val gen = resolveGen
        resolving = true
        resolved = null
        refreshSend()
        progress.visibility = View.GONE
        say("Preparando el enlace…")
        Thread {
            try {
                val pkg = inspect(link)
                runOnUiThread {
                    if (discardIfStale(gen)) return@runOnUiThread
                    resolving = false
                    resolved = pkg
                    refreshSend()
                    val mb = pkg.size / 1048576
                    if (autoSend && conn == Conn.ON) {
                        autoSend = false
                        send()
                    } else {
                        autoSend = false
                        say(
                            "Enlace listo: ${pkg.id} ($mb MB)\n" +
                                (if (conn == Conn.ON) "Toca Enviar a PS4." else "Conecta con la PS4 y toca Enviar a PS4."),
                            Tone.OK
                        )
                    }
                }
            } catch (e: NeedsBrowser) {
                runOnUiThread {
                    if (discardIfStale(gen)) return@runOnUiThread
                    resolving = false
                    refreshSend()
                    // El campo pudo borrarse o cambiar mientras se preparaba: no abrir el
                    // navegador con una URL vieja o cortada (eso cargaba un 404).
                    if (!fromBrowser && directDrive(etUrl.text.toString().trim()) != link) {
                        return@runOnUiThread
                    }
                    if (fromBrowser) {
                        autoSend = false
                        say(
                            "El enlace capturado sigue pidiendo verificación (Cloudflare o sesión vencida). " +
                                "Pega el enlace otra vez y completa la verificación en la página.",
                            Tone.ERROR
                        )
                    } else if (BrowserScreen.isSuperpsxHost(link)) {
                        // Las páginas de SuperPSX se abren en el navegador de la cadena, con pestañas.
                        autoSend = false
                        say("Es una página de SuperPSX. Continúa en el navegador…")
                        openBrowser(link)
                    } else {
                        browse(link)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (discardIfStale(gen)) return@runOnUiThread
                    resolving = false
                    autoSend = false
                    refreshSend()
                    say("No se pudo preparar el enlace.\n${e.message ?: e.javaClass.simpleName}", Tone.ERROR)
                }
            }
        }.start()
    }

    /** Paso 2: manda a la PS4 el PKG ya preparado. */
    private fun send() {
        if (conn != Conn.ON) {
            say("Primero conecta con la PS4.", Tone.ERROR)
            return
        }
        if (sending) {
            say("Ya hay una transferencia en curso. Espera a que termine.", Tone.ERROR)
            return
        }
        val pkg = resolved
        if (pkg == null) {
            // Cola pendiente y sin enlace en el campo: empieza por el primero de la cola
            if (ConnState.queue.isNotEmpty() && etUrl.text.toString().trim().isEmpty()) {
                val link = ConnState.queue.removeAt(0)
                ConnState.persist(this)
                renderQueue()
                autoSend = true
                resolve(linkOverride = link)
                return
            }
            // Aún no está preparado: se prepara y se envía solo al terminar
            if (!resolving) {
                autoSend = true
                resolve()
            } else {
                autoSend = true
                say("Preparando el enlace… se enviará en cuanto esté listo.")
            }
            return
        }
        val target = host
        val taskKey = ConnState.taskKey(target, pkg.id, pkg.size)
        // Solo bloquea aqui el envio que aun no termino de registrarse. Un ACCEPTED guardado se
        // confirma contra la PS4 mas abajo: si la consola ya no la conoce, se puede reenviar.
        val existing = ConnState.task(taskKey)
        if (existing != null && existing.status == "SUBMITTING" &&
            System.currentTimeMillis() - existing.updatedAt < 120_000
        ) {
            say("${pkg.id}\nLa PS4 ya tiene esta descarga en curso. No se envía de nuevo.", Tone.INFO)
            return
        }
        setSending(true)
        progress.visibility = View.GONE
        progress.progress = 0
        run += 1
        val mine = run

        Thread {
            try {
                say("Conectando con la PS4…")
                Console.loadPayload(this, target)
                val check = checkTask(taskKey, target)
                if (check.state == TaskState.DONE) {
                    say("${pkg.id}\nLa descarga ya había terminado en la PS4.", Tone.OK)
                    runOnUiThread { setSending(false) }
                    advanceQueue()
                    return@Thread
                }
                if (check.state == TaskState.ACTIVE) {
                    say("${pkg.id}\nLa PS4 ya tiene esta descarga en curso. Reanudando el progreso…", Tone.INFO)
                    runOnUiThread { setSending(false) }
                    if (check.taskId > 0) {
                        watch(target, check.taskId, pkg.id, mine, taskKey, check.direct)
                    }
                    return@Thread
                }
                say("Comprobando si el enlace puede descargarse solo…")
                val direct = PkgNet.probeDirect(pkg.url, pkg.ua ?: ua)
                val urlToSend = if (direct) {
                    relay?.close()
                    relay = null
                    // La consola exige que la URL termine en .pkg (CE-32942): se entrega la
                    // URL directa con el fragmento que la deja terminada en .pkg.
                    PkgNet.ps4DirectUrl(pkg.url)
                } else {
                    startRelay(pkg, target)
                }
                ConnState.markTask(taskKey, "SUBMITTING", direct = direct)
                ConnState.persist(this)
                val body = JSONObject()
                    .put("url", urlToSend)
                    .put("content_id", pkg.id)
                    .put("size", pkg.size.toString())
                    .put("package_type", pkg.type)
                    .put("patch", if (pkg.patch) "1" else "0")
                val taskId = post(target, "install", body).getInt("task_id")
                ConnState.markTask(taskKey, "ACCEPTED", taskId, direct)
                ConnState.persist(this)
                val message = if (direct) {
                    "${pkg.id}\nLa PS4 aceptó la descarga autónoma. Puedes cerrar la app: la consola sigue sola."
                } else {
                    "${pkg.id}\nLa PS4 aceptó la descarga. Este enlace requiere el puente: mantén la app abierta hasta que termine."
                }
                say(message, Tone.OK)
                runOnUiThread { setSending(false) }
                watch(target, taskId, pkg.id, mine, taskKey, direct)
            } catch (e: Exception) {
                if (isAlreadyQueued(e)) {
                    ConnState.markTask(taskKey, "ACCEPTED")
                    ConnState.persist(this)
                    say("${pkg.id}\nLa PS4 ya tiene esta descarga en cola. No hace falta enviarla otra vez.", Tone.OK)
                } else if (mine == run) {
                    ConnState.markTask(taskKey, "FAILED")
                    ConnState.persist(this)
                    say(
                        "${e.javaClass.simpleName}: ${e.message}\nRevisa las notificaciones de la PS4 antes de reintentar.",
                        Tone.ERROR
                    )
                }
            } finally {
                runOnUiThread { if (mine == run) setSending(false) }
            }
        }.start()
    }

    /** Convierte un enlace de vista de Google Drive en enlace de descarga directa. */
    private fun directDrive(link: String): String = PkgNet.directDrive(link)

    private fun cookiesFor(url: String): String? = try {
        CookieManager.getInstance().getCookie(url)
    } catch (e: Exception) {
        null
    }

    /**
     * Abre el enlace como lo haría el navegador: mismo User-Agent, cookies del WebView (cf_clearance,
     * sesión) y Referer. Sigue las redirecciones a mano (incluido http<->https) y reenvía las cookies
     * que correspondan a cada salto.
     */
    private fun open(
        link: String,
        range: String?,
        ref: String? = referer,
        agent: String = ua
    ): HttpURLConnection = PkgNet.open(link, range, ref, agent) { cookiesFor(it) }

    private fun isChallenge(c: HttpURLConnection, code: Int): Boolean = PkgNet.isChallenge(c, code)

    /** Lee solo los primeros 128 bytes del enlace para validar que es un PKG. */
    private fun inspect(link: String, ref: String? = referer, agent: String = ua): Pkg =
        PkgNet.inspect(link, ref, agent) { cookiesFor(it) }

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

    /**
     * Consulta el avance cada 3 s hasta que la PS4 termina de descargar.
     *
     * En modo directo el telefono puede salir de la red: la PS4 sigue bajando sola y el unico
     * efecto es que ya no podemos leer el progreso. Eso no es un fallo, asi que se avisa y se
     * deja la tarea como ACCEPTED. En modo puente, perder la red si es un fallo real.
     */
    private fun watch(ip: String, taskId: Int, id: String, mine: Int, key: String, direct: Boolean) {
        var completed = false
        while (mine == run && !isDestroyed) {
            Thread.sleep(3000)
            val p = try {
                post(ip, "get_task_progress", JSONObject().put("task_id", taskId))
            } catch (e: IOException) {
                if (direct) {
                    say(
                        "$id\nLa PS4 sigue descargando sola. Vuelve a la misma red para ver el progreso.",
                        Tone.INFO
                    )
                    return
                }
                throw e
            }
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
                completed = true
                break
            }
        }
        if (completed) {
            ConnState.markTask(key, "COMPLETED", taskId)
            ConnState.persist(this)
            advanceQueue()
        }
    }

    /**
     * Confirma contra la PS4 el estado de la tarea registrada. Si la consola ya no la conoce,
     * la marca FAILED y deja reenviar; si terminó, la marca COMPLETED. Ante una duda de red no
     * reenvía para no duplicar el install.
     */
    private fun checkTask(key: String, target: String): TaskCheck {
        val t = ConnState.task(key) ?: return TaskCheck(TaskState.NONE)
        if (t.status != "ACCEPTED" || t.taskId <= 0) return TaskCheck(TaskState.NONE)
        return try {
            val p = post(target, "get_task_progress", JSONObject().put("task_id", t.taskId))
            if (p.optLong("error") != 0L) {
                ConnState.markTask(key, "FAILED", t.taskId)
                ConnState.persist(this)
                TaskCheck(TaskState.NONE)
            } else {
                val total = p.optLong("length_total")
                val done = p.optLong("transferred_total")
                if (total > 0 && done >= total) {
                    ConnState.markTask(key, "COMPLETED", t.taskId)
                    ConnState.persist(this)
                    TaskCheck(TaskState.DONE, t.taskId, t.direct)
                } else {
                    TaskCheck(TaskState.ACTIVE, t.taskId, t.direct)
                }
            }
        } catch (e: Exception) {
            TaskCheck(TaskState.ACTIVE, t.taskId, t.direct)
        }
    }

    /** El payload responde en espanol cuando el PKG ya esta instalado o en cola. */
    private fun isAlreadyQueued(e: Exception): Boolean {
        val text = (e.message ?: "").lowercase()
        return text.contains("ya instalado") || text.contains("en cola")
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
                var c = open(pkg.url, range, pkg.referer, pkg.ua ?: ua)
                upstream = c
                var code = c.responseCode
                if ((code != 200 && code != 206 || isChallenge(c, code)) && pkg.origin != pkg.url) {
                    // El enlace resuelto pudo caducar: se vuelve a resolver desde el original
                    c.disconnect()
                    c = open(pkg.origin, range, pkg.referer, pkg.ua ?: ua)
                    upstream = c
                    code = c.responseCode
                }
                val type = c.contentType
                val html = type != null && type.startsWith("text/html")
                if ((code == 200 || code == 206) && !html) {
                    if (range != null && code == 200) {
                        // El servidor ignora Range: se emula saltando bytes
                        val m = Regex("bytes=(\\d*)-(\\d*)").find(range)
                        val a = m?.groupValues?.get(1)?.toLongOrNull()
                        val b = m?.groupValues?.get(2)?.toLongOrNull()
                        val start = if (a != null) a else pkg.size - (b ?: pkg.size)
                        val end = if (a != null) minOf(b ?: (pkg.size - 1), pkg.size - 1) else pkg.size - 1
                        val input = c.inputStream
                        var left = start
                        while (left > 0) {
                            val n = input.skip(left)
                            if (n <= 0) break
                            left -= n
                        }
                        val len = end - start + 1
                        header(out, "206 Partial Content", len, "Content-Range: bytes $start-$end/${pkg.size}\r\n")
                        val buf = ByteArray(65536)
                        var remaining = len
                        while (remaining > 0) {
                            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                            if (n < 0) break
                            out.write(buf, 0, n)
                            remaining -= n
                        }
                    } else {
                        val contentRange = c.getHeaderField("Content-Range")
                        val length = c.getHeaderField("Content-Length")?.toLongOrNull() ?: pkg.size
                        header(
                            out,
                            if (code == 206) "206 Partial Content" else "200 OK",
                            length,
                            if (contentRange != null) "Content-Range: $contentRange\r\n" else ""
                        )
                        c.inputStream.copyTo(out, 65536)
                    }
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

    /** Prepara un WebView que se comporta como Chrome (sin "wv"), con cookies de terceros para Turnstile. */
    private fun newWeb(): WebView {
        val w = WebView(this)
        // Fondo transparente: los sitios oscuros (mocha.my, vik1ngf1le.online) pintan su propio
        // tema; el fondo blanco del WebView se ve como flash antes de cargar la página.
        w.setBackgroundColor(Color.TRANSPARENT)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.userAgentString = ua
        w.settings.setSupportMultipleWindows(true)
        w.settings.javaScriptCanOpenWindowsAutomatically = true
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(w, true)
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Bloquea intent://, market://, etc. que usan los anuncios para sacar al usuario de la app
                val scheme = request.url.scheme ?: return true
                if (scheme != "http" && scheme != "https" && scheme != "about" && scheme != "blob") return true
                // MoCha solo se entrega dentro de la cadena de SuperPSX; aqui no se inventa Referer.
                if (request.isForMainFrame &&
                    BrowserScreen.isMochaHost(request.url.toString()) &&
                    !BrowserScreen.isSuperpsxHost(view.url)
                ) {
                    say("MoCha solo entrega el archivo dentro del navegador de SuperPSX.", Tone.ERROR)
                    return true
                }
                return false
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            // "Se abre en pestaña nueva": los anuncios y, al final, la descarga llegan por aquí
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val popup = newWeb()
                popups.add(popup)
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                popup.postDelayed({ dropPopup(popup) }, 20000)
                return true
            }

            override fun onCloseWindow(window: WebView) = dropPopup(window)
        }
        w.setDownloadListener { dl, _, _, _, _ ->
            // Los anuncios también "descargan": solo un enlace con cabecera PKG cierra la página
            tryCapture(dl, w === web, w.url)
        }
        return w
    }

    private fun dropPopup(p: WebView) {
        if (popups.remove(p)) p.post { p.destroy() }
    }

    /**
     * Comprueba que un enlace descargado sea de verdad un PKG antes de cerrar la página: los anuncios
     * de la cadena también disparan descargas y esas se ignoran, sin salir del navegador. Solo un PKG
     * válido cierra la página y sigue con la preparación. El Referer es la página que lo entregó.
     */
    private fun tryCapture(dl: String, fromMain: Boolean, ref: String?) {
        if (captured) return
        if (!dl.startsWith("http")) {
            if (fromMain) say("Esta página no entrega un enlace que la PS4 pueda abrir.", Tone.ERROR)
            return
        }
        if (validating) {
            pendingDl = dl
            pendingMain = fromMain
            pendingRef = ref
            return
        }
        validating = true
        if (ref != null) referer = ref
        Thread {
            val ok = try { inspect(dl); true } catch (e: Exception) { false }
            runOnUiThread {
                validating = false
                if (ok) {
                    captured = true
                    closeWeb()
                    resolve(fromBrowser = true, linkOverride = dl)
                } else {
                    if (fromMain) say(
                        "Ese enlace no era el PKG (o pidió verificación). Toca Descargar otra vez.",
                        Tone.ERROR
                    )
                    val next = pendingDl
                    val nextMain = pendingMain
                    val nextRef = pendingRef
                    pendingDl = null
                    pendingMain = false
                    pendingRef = null
                    if (next != null) tryCapture(next, nextMain, nextRef)
                }
            }
        }.start()
    }

    /** Una URL solo abre el navegador si es http(s) completa y con host; si no, es un resto al borrar. */
    private fun isUsableUrl(link: String): Boolean {
        if (!link.startsWith("http")) return false
        return try {
            URL(link).host.isNotEmpty()
        } catch (e: Exception) {
            false
        }
    }

    /** Abre la página para capturar el enlace de descarga real; no guarda nada en el celular. */
    private fun browse(link: String) {
        if (!isUsableUrl(link)) {
            say("Enlace no válido. Pega la URL completa del PKG.", Tone.ERROR)
            return
        }
        say("Es una página. Completa la verificación si aparece y toca Descargar. Si abre anuncios, vuelve a tocar Descargar hasta que empiece la descarga.")
        captured = false
        referer = link
        val w = newWeb()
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
        popups.toList().forEach { dropPopup(it) }
    }

    // ───────────────────────── Navegador SuperPSX / MoCha ─────────────────────────

    /**
     * Abre la pantalla de navegador dedicada a la cadena SuperPSX -> dll -> MoCha.
     * La forma principal (pegar un enlace) no cambia: esto es una entrada adicional.
     */
    private fun openBrowser(url: String = BrowserScreen.SUPERPSX_HOME) {
        if (!isUsableUrl(url)) {
            say("Enlace no válido. Pega la URL completa del PKG.", Tone.ERROR)
            return
        }
        currentFocus?.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(root.windowToken, 0)
        val current = browser
        if (current != null && current.isOpen) {
            current.load(url)
            return
        }
        val created = BrowserScreen(
            activity = this,
            ua = ua,
            mainRoot = root,
            validate = { link, ref, agent -> inspect(link, ref, agent) },
            onPkg = { pkg -> acceptBrowserPkg(pkg) }
        )
        browser = created
        created.open(url)
    }

    /** Un PKG capturado en el navegador entra al mismo estado y al mismo envio de siempre. */
    private fun acceptBrowserPkg(pkg: Pkg) {
        runOnUiThread {
            resolveGen += 1
            resolving = false
            autoSend = false
            etUrl.removeCallbacks(resolveRunnable)
            resolved = pkg
            suppressResolve = true
            etUrl.setText(pkg.origin)
            etUrl.setSelection(etUrl.text.length)
            suppressResolve = false
            refreshSend()
            browser?.close()
            browser = null
            val mb = pkg.size / 1048576
            when {
                conn == Conn.ON && !sending -> {
                    say("PKG detectado: ${pkg.id} ($mb MB). Enviando al puente…", Tone.OK)
                    send()
                }
                sending -> say(
                    "PKG listo: ${pkg.id} ($mb MB). Espera a que termine la transferencia actual y toca Enviar a PS4.",
                    Tone.OK
                )
                else -> say("PKG listo: ${pkg.id} ($mb MB). Conecta con la PS4 y toca Enviar a PS4.", Tone.OK)
            }
        }
    }

    /** Explica por que MoCha no se abre directo y ofrece entrar por SuperPSX. */
    private fun offerSuperpsx() {
        if (mochaGuardShowing || isFinishing) return
        mochaGuardShowing = true
        showAppDialog(
            context = this,
            title = BrowserScreen.GUARD_TITLE,
            messageLines = listOf(BrowserScreen.GUARD_MESSAGE),
            positiveLabel = "Abrir navegador",
            negativeLabel = "Cancelar",
            onPositive = {
                mochaGuardShowing = false
                openBrowser()
            },
            onNegative = { mochaGuardShowing = false },
            onCancel = { mochaGuardShowing = false }
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (browser?.handleBack() == true) return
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
        browser?.close()
        browser = null
        closeWeb()
        shared(intent)
    }

    override fun onDestroy() {
        // El relay (ServerSocket local) se desconecta al destruir la Activity. El payload
        // que ya está en la PS4 sigue su curso porque la descarga no depende de la app.
        relay?.close()
        relay = null
        browser?.destroy()
        browser = null
        run += 1
        connGen += 1
        resolveGen += 1
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        ConnState.url = etUrl.text.toString().trim()
        ConnState.persist(this)
        // Conserva cf_clearance y demas cookies de la verificacion para el relay.
        try {
            CookieManager.getInstance().flush()
        } catch (e: Exception) {
            // El WebView pudo destruirse antes; las cookies siguen en el proceso.
        }
    }

    override fun onResume() {
        super.onResume()
        if (ConnState.restore(this)) {
            if (etIp.text.toString().trim().isEmpty()) etIp.setText(host)
            if (etUrl.text.toString().trim().isEmpty() && ConnState.url.isNotEmpty()) {
                // Un PKG ya capturado (con su Referer) no debe volver a prepararse al restaurar.
                suppressResolve = resolved != null
                etUrl.setText(ConnState.url)
                suppressResolve = false
            }
            // El servicio verifica que 12800 siga vivo y recarga el payload si se cayó.
            KeepAliveService.start(this)
            render()
            renderQueue()
            say("Conectado con $host.")
        }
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
