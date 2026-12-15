package com.jonaaxsic.pkgbridge

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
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
import java.util.concurrent.Semaphore
import kotlin.math.abs

class Pkg(
    val url: String,      // enlace ya resuelto (tras redirecciones)
    val origin: String,   // enlace original capturado, por si el resuelto caduca
    val id: String,
    val size: Long,
    val type: String,
    val patch: Boolean,
    val referer: String? = null,  // pagina real que entrego la descarga (MoCha, etc.)
    val ua: String? = null,       // User-Agent con el que se capturo el enlace
    var mode: TransferMode = TransferMode.RELAY,  // modo real que se avisa al usuario
    val headerSize: Long? = null,  // tamano declarado en la cabecera PKG (0x430), si se pudo leer
    val expiresAtSec: Long? = null,  // caducidad del enlace firmado (epoch s), si trae una
    val hostWarning: String? = null  // aviso previo del host (sesion, sin reanudar, firma larga)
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
    private lateinit var btnRetry: View
    private lateinit var btnBrowser: View
    private lateinit var btnTransfers: View
    private lateinit var btnSettings: View
    private lateinit var settingsBadge: View
    private lateinit var tvMode: View
    private lateinit var tvModeText: TextView
    private lateinit var ivMode: ImageView
    private lateinit var progressBlock: View
    private lateinit var tvPercent: TextView
    private lateinit var tvProgressDetail: TextView
    private lateinit var banner: View
    private lateinit var tvBanner: TextView
    private lateinit var ivBanner: ImageView
    private lateinit var splash: View
    private lateinit var tvSplashCheck: TextView
    private lateinit var updateBar: View
    private lateinit var tvUpdateBarTitle: TextView
    private lateinit var tvUpdateBarVersion: TextView
    private lateinit var updateBarSpacer: View
    private lateinit var transferCard: View
    private var settings: SettingsScreen? = null
    private val bannerHide = Runnable { banner.visibility = View.GONE }
    private var lastStatsDone = 0L
    private var lastStatsAt = 0L
    private lateinit var prefs: BrowserPreferences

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
    private var updateInfo: ReleaseInfo? = null   // ultima version vista en el arranque
    private var updateBarHandled = false          // ya se inicio la descarga en esta sesion
    private var startupCheckFinished = false
    private var startupCheckTimedOut = false
    private var splashMinShown = false
    private var splashClosed = false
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
    private var browser: BrowserScreen? = null      // navegador libre con pestañas (SuperPSX/PSPKG)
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
        btnRetry = findViewById(R.id.btnRetry)
        btnBrowser = findViewById(R.id.btnBrowser)
        btnTransfers = findViewById(R.id.btnTransfers)
        btnSettings = findViewById(R.id.btnSettings)
        settingsBadge = findViewById(R.id.settingsBadge)
        tvMode = findViewById(R.id.tvMode)
        tvModeText = findViewById(R.id.tvModeText)
        ivMode = findViewById(R.id.ivMode)
        progressBlock = findViewById(R.id.progressBlock)
        tvPercent = findViewById(R.id.tvPercent)
        tvProgressDetail = findViewById(R.id.tvProgressDetail)
        banner = findViewById(R.id.banner)
        tvBanner = findViewById(R.id.tvBanner)
        ivBanner = findViewById(R.id.ivBanner)
        splash = findViewById(R.id.splash)
        tvSplashCheck = findViewById(R.id.tvSplashCheck)
        updateBar = findViewById(R.id.updateBar)
        tvUpdateBarTitle = findViewById(R.id.tvUpdateBarTitle)
        tvUpdateBarVersion = findViewById(R.id.tvUpdateBarVersion)
        updateBarSpacer = findViewById(R.id.updateBarSpacer)
        transferCard = findViewById(R.id.transferCard)
        prefs = BrowserPreferences(this)
        settings = SettingsScreen(
            activity = this,
            view = findViewById(R.id.screenSettings),
            prefs = prefs,
            onMessage = { text -> showInfoBanner(text) }
        )

        // Campo URL: el teclado no debe taparlo y el texto completo debe poder seleccionarse
        // para borrarlo de una vez (URL de copiar y pegar). El toque simple coloca el cursor;
        // el doble toque selecciona todo.
        etUrl.setSelectAllOnFocus(true)
        // Doble toque = seleccionar toda la URL para borrarla de una vez. Se detecta en
        // ACTION_UP y se consume solo ese evento: el primer toque y el resto de la edicion
        // normal (colocar cursor, seleccionar una palabra) siguen funcionando.
        val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout()
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var lastUpAt = 0L
        var lastUpX = 0f
        var lastUpY = 0f
        etUrl.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val isDoubleTap = event.eventTime - lastUpAt <= doubleTapTimeout &&
                    abs(event.x - lastUpX) <= slop &&
                    abs(event.y - lastUpY) <= slop
                if (isDoubleTap) {
                    lastUpAt = 0L
                    etUrl.selectAll()
                    v.performClick()
                    return@setOnTouchListener true
                }
                lastUpAt = event.eventTime
                lastUpX = event.x
                lastUpY = event.y
            }
            false
        }
        etUrl.setOnFocusChangeListener { _, focused ->
            if (focused) {
                // adjustResize achica la ventana; este desplazamiento deja el campo visible
                // arriba del teclado cuando termina de abrirse.
                etUrl.postDelayed({
                    etUrl.requestRectangleOnScreen(
                        Rect(0, 0, etUrl.width, etUrl.height),
                        true
                    )
                }, 250)
            }
        }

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
        btnTransfers.setOnClickListener {
            scroll.smoothScrollTo(0, transferCard.top)
        }
        btnSettings.setOnClickListener {
            settingsBadge.visibility = View.GONE
            settings?.open()
        }
        findViewById<View>(R.id.btnUpdateBarAction).setOnClickListener { startUpdateFromBar() }
        findViewById<View>(R.id.btnUpdateBarClose).setOnClickListener { dismissUpdateBar() }
        findViewById<View>(R.id.btnBannerClose).setOnClickListener { hideBanner() }
        btnQueueAdd.setOnClickListener { enqueueCurrent() }
        btnQueueClear.setOnClickListener {
            ConnState.queue.clear()
            ConnState.persist(this)
            renderQueue()
            say("Cola vaciada.")
        }
        etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun afterTextChanged(e: Editable?) {}
            override fun onTextChanged(t: CharSequence?, start: Int, before: Int, count: Int) {
                // Enlaces ya validados (capturados por el navegador) no se vuelven a preparar.
                if (suppressResolve) return
                // Cualquier cambio invalida el enlace ya preparado, pero NO lanza una
                // preparacion automatica: mientras el usuario pega o borra, resolver una URL
                // a medias abria el navegador y hacia imposible limpiar el campo.
                etUrl.removeCallbacks(resolveRunnable)
                resolveGen += 1
                resolved = null
                resolving = false
                autoSend = false
                hideMode()
                refreshSend()
                val text = t?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    progress.visibility = View.GONE
                    say("Campo limpio. Pega la URL del PKG o entra por el navegador.")
                } else if (text.startsWith("http") && text.length >= 10) {
                    say("URL lista. Toca Listo en el teclado, Pegar o Enviar a PS4.")
                } else {
                    say("Pega el enlace del PKG.")
                }
            }
        })
        etUrl.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { resolve(); true } else false
        }
        btnSend.setOnClickListener { send() }
        btnRetry.setOnClickListener {
            btnRetry.visibility = View.GONE
            send()
        }

        render()
        say("Ingresa la IP del payload de tu PS4, activa el PayLoader en GoldHEN y toca Conectar.")
        renderQueue()
        shared(intent)

        // Splash: cubre el primer dibujado y muestra el resultado del chequeo de version.
        // Se espera al chequeo como maximo 2.6 s; una red lenta no bloquea el arranque.
        splash.postDelayed({
            splashMinShown = true
            maybeCloseSplash()
        }, 700)
        splash.postDelayed({
            startupCheckTimedOut = true
            maybeCloseSplash()
        }, 2600)
        checkUpdatesOnStart()
    }

    /** Cierra el splash cuando ya se dibujo y el chequeo termino (o vencio su tiempo). */
    private fun maybeCloseSplash() {
        if (splashClosed || !splashMinShown) return
        if (!startupCheckFinished && !startupCheckTimedOut) return
        splashClosed = true
        splash.animate()
            .alpha(0f)
            .setDuration(220)
            .withEndAction {
                splash.visibility = View.GONE
                // Tutorial de primer uso: solo la primera vez, nunca encima del splash
                // ni durante una conexion en curso.
                if (!isFinishing && conn == Conn.OFF && Onboarding.shouldShow(this@MainActivity)) {
                    Onboarding.show(this@MainActivity)
                }
                refreshUpdateBar()
            }
            .start()
    }

    // ───────────────────────── Interfaz ─────────────────────────

    /** Pinta el estado de conexión: píldora, botón, campo de IP y botón de envío. */
    private fun render() {
        // El aviso de reconexión solo es accionable en el estado "Sin verificar".
        tvLink.setOnClickListener(null)
        tvLink.isClickable = false
        val color: Int
        when (conn) {
            Conn.OFF -> {
                color = getColor(R.color.off)
                tvPill.text = "Desconectado"
                tvIpLine.text = "Sin conexión"
                tvLink.text = "Activa el PayLoader en GoldHEN antes de conectar."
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
                if (ConnState.verified) {
                    color = getColor(R.color.ok)
                    tvPill.text = "Conectado"
                    tvLink.text = "Payload activo en el puerto 12800."
                } else {
                    // La comprobación pasiva no encontró el 12800: no se cierra nada, solo se
                    // avisa. La descarga que ya empezó sigue viva y no se reenvía el payload.
                    color = getColor(R.color.warn)
                    tvPill.text = "Sin verificar"
                    tvLink.text = "No se pudo comprobar el payload. Toca aquí para reconectar."
                    tvLink.setOnClickListener { reconnect() }
                    tvLink.isClickable = true
                }
                tvIpLine.text = "IP: $host"
                tvConnect.text = "Desconectar"
                ivConnect.setImageResource(R.drawable.ic_power)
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
        refreshUpdateBar()
    }

    private fun refreshSend() {
        val text = etUrl.text.toString().trim()
        val hasUrl = text.startsWith("http") && text.length >= 10
        val on = conn == Conn.ON && !sending && !resolving &&
            (resolved != null || ConnState.queue.isNotEmpty() || hasUrl)
        btnSend.isEnabled = on
        btnSend.alpha = if (on) 1f else 0.6f
    }

    private fun setSending(value: Boolean) {
        sending = value
        refreshSend()
        refreshUpdateBar()
    }

    private fun enqueueCurrent() {
        val link = etUrl.text.toString().trim()
        if (!link.startsWith("http")) {
            say("Pega primero el enlace del PKG.", Tone.ERROR)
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
     * Termina el elemento actual de la cola y pasa automáticamente al siguiente: se retira de
     * la cola la URL que de verdad se envió (no lo que haya quedado escrito en el campo), se
     * prepara el siguiente enlace y se envía solo al terminar la preparación.
     */
    private fun advanceQueue(sentOrigin: String? = null) {
        runOnUiThread {
            if (sentOrigin != null) {
                ConnState.queue.remove(sentOrigin)
            }
            ConnState.persist(this)
            renderQueue()
            val next = ConnState.queue.firstOrNull() ?: return@runOnUiThread
            suppressResolve = true
            etUrl.setText(next)
            etUrl.setSelection(next.length)
            suppressResolve = false
            autoSend = true
            say("Siguiente PKG de la cola: preparando el enlace…", Tone.OK)
            resolve(linkOverride = next)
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
            // Un solo canal en el home: el cuadro de estado. El banner queda para el
            // navegador y Configuración, donde no hay un panel fijo equivalente.
            browser?.note(text, tone == Tone.ERROR)
        }
    }

    private fun showBanner(text: String, tone: Tone) {
        banner.removeCallbacks(bannerHide)
        banner.visibility = View.VISIBLE
        tvBanner.text = text
        val bg: Int
        val tint: Int
        when (tone) {
            Tone.OK -> { bg = R.drawable.bg_banner_ok; tint = R.color.ok }
            Tone.ERROR -> { bg = R.drawable.bg_banner_error; tint = R.color.err }
            else -> { bg = R.drawable.bg_banner_info; tint = R.color.accent }
        }
        banner.setBackgroundResource(bg)
        ivBanner.setColorFilter(getColor(tint))
        if (tone == Tone.OK) banner.postDelayed(bannerHide, 5000)
    }

    /** Boton de reintento manual tras un error de BGFT que el usuario debe resolver a mano. */
    private fun showRetry() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) btnRetry.visibility = View.VISIBLE
        }
    }

    private fun hideRetry() {
        runOnUiThread { btnRetry.visibility = View.GONE }
    }

    private fun hideBanner() {
        banner.removeCallbacks(bannerHide)
        banner.visibility = View.GONE
    }

    /** Aviso informativo visible sobre cualquier pantalla (incluida Configuración). */
    private fun showInfoBanner(text: String) {
        runOnUiThread {
            showBanner(text, Tone.INFO)
            banner.postDelayed(bannerHide, 5000)
        }
    }

    /** Aviso persistente del modo real de la transferencia (Relay o directo). */
    private fun showMode(pkg: Pkg) {
        val relay = pkg.mode != TransferMode.DIRECT
        tvMode.visibility = View.VISIBLE
        tvMode.setBackgroundResource(if (relay) R.drawable.bg_mode_relay else R.drawable.bg_mode_direct)
        ivMode.setColorFilter(getColor(if (relay) R.color.mode_relay else R.color.mode_direct))
        // Caducidad del enlace, aviso del host y motivo de Relay por largo: todo lo que el
        // usuario necesita saber antes de gastar el enlace, en la misma pildora.
        val extra = buildString {
            PkgNet.expiryLabel(pkg.expiresAtSec, System.currentTimeMillis() / 1000)?.let {
                append("\n"); append(it)
            }
            pkg.hostWarning?.let {
                append("\n"); append(it)
            }
            if (relay && PkgNet.directUrlTooLong(pkg.url)) {
                append("\n")
                append("El enlace supera el largo que la consola acepta en modo directo: por eso va por Relay.")
            }
        }
        tvModeText.text = PkgNet.modeNotice(pkg.mode) + extra
    }

    private fun hideMode() {
        tvMode.visibility = View.GONE
    }

    /**
     * Comprueba la version una vez por arranque en frio. Los tiempos son cortos para no retener
     * el splash; si la red no responde, la app arranca igual y Configuracion queda disponible.
     */
    private fun checkUpdatesOnStart() {
        Thread {
            val info = UpdateChecker.fetch(connectTimeoutMs = 1800, readTimeoutMs = 2200)
            val current = versionName()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                startupCheckFinished = true
                if (info == null) {
                    tvSplashCheck.text = "No se pudo comprobar · Podés revisar en Configuración"
                } else {
                    updateInfo = info
                    UpdateCenter.store(info)
                    getSharedPreferences("updates", MODE_PRIVATE).edit()
                        .putLong("lastCheck", System.currentTimeMillis())
                        .putString("latestVersion", info.version)
                        .apply()
                    val newer = UpdateChecker.isNewer(info.version, current)
                    tvSplashCheck.text = if (newer) {
                        "Nueva versión ${info.version} disponible"
                    } else {
                        "Estás al día (V$current)"
                    }
                    if (newer) {
                        settingsBadge.visibility = View.VISIBLE
                        if (info.apkUrl == null) {
                            say("Nueva versión ${info.version} disponible · Configuración.")
                        }
                    }
                }
                maybeCloseSplash()
                refreshUpdateBar()
            }
        }.start()
    }

    /** Muestra u oculta el aviso flotante de actualizacion segun la version y el estado. */
    private fun refreshUpdateBar() {
        if (!::updateBar.isInitialized) return
        val info = updateInfo
        val current = versionName()
        val dismissed = getSharedPreferences("updates", MODE_PRIVATE)
            .getString("dismissedVersion", null)
        val busy = sending || conn == Conn.BUSY || web != null || browser?.isOpen == true
        val show = info != null && !updateBarHandled && UpdateBarPolicy.shouldShow(
            current = current,
            latest = info.version,
            hasApk = info.apkUrl != null,
            dismissedVersion = dismissed,
            busy = busy
        )
        updateBar.visibility = if (show) View.VISIBLE else View.GONE
        updateBarSpacer.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            val rel = info ?: return
            tvUpdateBarTitle.text = "Nueva versión disponible"
            tvUpdateBarVersion.text = "V$current → V${rel.version}"
        }
    }

    /** Descarga la actualizacion desde el aviso, con el mismo flujo de Configuracion. */
    private fun startUpdateFromBar() {
        val info = updateInfo ?: return
        if (settings?.startUpdate(info) == true) {
            updateBarHandled = true
            refreshUpdateBar()
        }
    }

    /** Descarta el aviso solo para esta version; vuelve si aparece una mas nueva. */
    private fun dismissUpdateBar() {
        val info = updateInfo ?: return
        getSharedPreferences("updates", MODE_PRIVATE).edit()
            .putString("dismissedVersion", info.version)
            .apply()
        refreshUpdateBar()
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun updateProgress(pct: Int) {
        runOnUiThread {
            progressBlock.visibility = View.VISIBLE
            progress.progress = pct
            tvPercent.text = "$pct %"
            browser?.showProgress(pct)
        }
    }

    /** MB transferidos y velocidad estimada, con los datos que ya informa el payload. */
    private fun updateProgressDetail(done: Long, total: Long) {
        runOnUiThread {
            val mb = 1048576L
            val now = System.currentTimeMillis()
            var speed = 0L
            if (lastStatsAt > 0 && now > lastStatsAt && done >= lastStatsDone) {
                speed = (done - lastStatsDone) * 1000 / (now - lastStatsAt)
            }
            lastStatsDone = done
            lastStatsAt = now
            val totalText = if (total > 0) "${total / mb} MB" else "— MB"
            val reconnections = ConnState.relaySession?.reconnections ?: 0
            val suffix = if (reconnections > 0) " · $reconnections reconex." else ""
            tvProgressDetail.text = if (speed > 0) {
                "${done / mb} MB / $totalText · ${speed / mb} MB/s$suffix"
            } else {
                "${done / mb} MB / $totalText$suffix"
            }
        }
    }

    private fun resetProgressUi() {
        progressBlock.visibility = View.GONE
        progress.progress = 0
        tvPercent.text = "0 %"
        tvProgressDetail.text = "— MB / — MB"
        lastStatsAt = 0L
        lastStatsDone = 0L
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
            val left: Int
            val top: Int
            val right: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                left = i.left
                top = i.top
                right = i.right
                bottom = i.bottom
            } else {
                left = insets.systemWindowInsetLeft
                top = insets.systemWindowInsetTop
                right = insets.systemWindowInsetRight
                bottom = insets.systemWindowInsetBottom
            }
            target.setPadding(left, top, right, bottom)
            findViewById<View>(R.id.settingsContent)?.setPadding(left, top, right, bottom)
            (banner.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
                params.bottomMargin = bottom + (16 * resources.displayMetrics.density).toInt()
                banner.layoutParams = params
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
            // El PayLoader recién activado puede tardar en aceptar: un segundo intento evita
            // que el usuario tenga que tocar Conectar de nuevo.
            var failure: Exception? = null
            for (attempt in 1..2) {
                try {
                    Console.loadPayload(this, target)
                    failure = null
                    break
                } catch (e: Exception) {
                    failure = e
                    if (attempt < 2) Thread.sleep(1200)
                }
            }
            if (failure == null) {
                runOnUiThread {
                    if (gen == connGen) {
                        host = target
                        conn = Conn.ON
                        ConnState.verified = true
                        ConnState.persist(this)
                        KeepAliveService.start(this)
                        render()
                        if (resolved != null) say("Conectado. El enlace está listo: toca Enviar a PS4.", Tone.OK)
                        else say("Listo. Conectado y preparado.", Tone.OK)
                    }
                }
            } else {
                Log.w("PKG-BRIDGE", "No se pudo conectar con $target", failure)
                runOnUiThread {
                    if (gen == connGen) {
                        conn = Conn.OFF
                        ConnState.verified = false
                        render()
                        say(
                            "No se pudo conectar con $target.\n" +
                                "${failure.message}\n" +
                                "Activa el PayLoader (puerto 9090) de GoldHEN y usa la IP de esa consola.",
                            Tone.ERROR
                        )
                    }
                }
            }
        }.start()
    }

    /** true si la PS4 tiene una tarea en vuelo: enviando, aceptada, descargando o sin confirmar. */
    private fun transferInFlight(): Boolean = ConnState.tasks.values.any {
        TaskStatus.isInFlight(it.status)
    }

    /**
     * Reintento manual de la conexión desde el aviso "Sin verificar". Lo pidió el usuario, así
     * que aquí sí se puede recargar el payload; si falla, no borra la conexión ni cierra el
     * Relay: la descarga que ya empezó en la consola sigue viva.
     */
    private fun reconnect() {
        val target = host
        if (target.isEmpty()) return
        if (sending) {
            say("Espera a que termine el envío para reconectar.", Tone.INFO)
            return
        }
        if (ConnState.relaySession?.active == true) {
            // Con un Relay sirviendo a la PS4, recargar el payload solo perdería el task_id
            // de la descarga en curso. La transferencia no depende del 12800.
            say(
                "Hay una descarga por Relay en curso. Reconectar puede reiniciar el payload; " +
                    "espera a que termine.",
                Tone.INFO
            )
            return
        }
        if (transferInFlight()) {
            // Tambien en modo Directo: `sending` se limpia al aceptar la tarea, pero la PS4
            // sigue descargando. Recargar el payload perderia el task_id que sigue `watch()`.
            say(
                "Hay una descarga en curso en la PS4. Reconectar reiniciaría el seguimiento; " +
                    "espera a que termine o toca Desconectar.",
                Tone.INFO
            )
            return
        }
        // Se guarda la conexión todavía en ON: si el proceso muere durante el reintento, al
        // volver se restaura el host y la comprobación pasiva decide sin perder la conexión.
        ConnState.persist(this)
        conn = Conn.BUSY
        render()
        say("Reconectando con $target…")
        connGen += 1
        val gen = connGen
        Thread {
            // Mismo par de intentos que Conectar: el PayLoader recién activado tarda en aceptar.
            var failure: Exception? = null
            for (attempt in 1..2) {
                try {
                    Console.loadPayload(this, target)
                    failure = null
                    break
                } catch (e: Exception) {
                    failure = e
                    if (attempt < 2) Thread.sleep(1200)
                }
            }
            runOnUiThread {
                if (gen != connGen) return@runOnUiThread
                if (failure == null) {
                    ConnState.verified = true
                    conn = Conn.ON
                    render()
                    say("Conectado con $target.", Tone.OK)
                } else {
                    ConnState.verified = false
                    conn = Conn.ON
                    render()
                    say(
                        "Todavía no se pudo comprobar el payload en $target.\n" +
                            "La descarga que ya empezó sigue en la consola; revisa la IP o el PayLoader.",
                        Tone.ERROR
                    )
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
        ConnState.relaySession?.stop()
        ConnState.clear()
        ConnState.persist(this)
        sending = false
        resetProgressUi()
        browser?.showProgress(null)
        hideMode()
        render()
        say("Desconectado. Escribe la IP de otra consola y toca Conectar, o vuelve a conectar esta.")
    }

    // ───────────────────────── Envío (siempre en modo puente) ─────────────────────────

    /**
     * Devuelve true si el resultado de `resolve()` quedó obsoleto (otro cambio de texto o una
     * preparación más reciente tomó el control). No toca el estado de la preparación vigente:
     * la generación nueva ya se encarga de su propio `resolving` y `autoSend`.
     */
    private fun discardIfStale(gen: Int): Boolean = gen != resolveGen

    /** Paso 1: resuelve el enlace (verificación, anuncios, redirecciones) y comprueba que sea un PKG. */
    private fun resolve(fromBrowser: Boolean = false, linkOverride: String? = null) {
        // Una preparación explícita cancela cualquier resolución automática pendiente.
        etUrl.removeCallbacks(resolveRunnable)
        val link = linkOverride ?: directDrive(etUrl.text.toString().trim())
        if (!link.startsWith("http")) {
            autoSend = false
            say("Pega el enlace del PKG.", Tone.ERROR)
            return
        }
        if (!fromBrowser) referer = null
        resolveGen += 1
        val gen = resolveGen
        resolving = true
        resolved = null
        hideMode()
        refreshSend()
        resetProgressUi()
        say("Preparando el enlace…")
        Thread {
            try {
                val pkg = inspect(link)
                runOnUiThread {
                    if (discardIfStale(gen)) return@runOnUiThread
                    resolving = false
                    resolved = pkg
                    showMode(pkg)
                    refreshSend()
                    val mb = pkg.size / 1048576
                    val declared = pkg.headerSize
                    val warning = if (declared != null && declared > 0 && declared != pkg.size) {
                        "\nAviso: el PKG declara ${declared / 1048576} MB y el servidor entrega " +
                            "$mb MB. Revisa que el enlace sea el archivo completo."
                    } else {
                        ""
                    }
                    if (autoSend && conn == Conn.ON) {
                        autoSend = false
                        if (warning.isNotEmpty()) say("${pkg.id}$warning", Tone.INFO)
                        send()
                    } else {
                        autoSend = false
                        say(
                            "Enlace listo: ${pkg.id} ($mb MB)\n" +
                                PkgNet.modeNotice(pkg.mode) + "\n" +
                                (if (conn == Conn.ON) "Toca Enviar a PS4." else "Conecta con la PS4 y toca Enviar a PS4.") +
                                warning,
                            if (warning.isEmpty()) Tone.OK else Tone.INFO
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
                                "Vuelve a la página, completa la verificación y toca Descargar otra vez.",
                            Tone.ERROR
                        )
                    } else if (BrowserScreen.isSuperpsxHost(link) || HomePagePolicy.isPspkgHost(link)) {
                        // SuperPSX y PSPKG se abren en el navegador con pestañas y selector de fuente.
                        autoSend = false
                        say("Es una página. Continúa en el navegador…")
                        openBrowser(link)
                    } else {
                        browse(link)
                    }
                }
            } catch (e: UnsupportedContainer) {
                runOnUiThread {
                    if (discardIfStale(gen)) return@runOnUiThread
                    resolving = false
                    autoSend = false
                    refreshSend()
                    // Un RAR/ZIP/7z tomado de la cola no puede quedarse esperando: se retira para
                    // que el siguiente PKG no quede bloqueado detras de un archivo no instalable.
                    val field = etUrl.text.toString().trim()
                    if (ConnState.queue.remove(link) || ConnState.queue.remove(field)) {
                        ConnState.persist(this)
                        renderQueue()
                    }
                    val source = SourcePolicy.sourceFor(link, e.fileName)
                    val prefix = if (source != null) "$source: " else ""
                    say(prefix + (e.message ?: "Contenedor no soportado."), Tone.ERROR)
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
            // Con la cola pendiente y el campo vacío se empieza por el primero, sin sacarlo
            // de la cola: si la preparación falla, el elemento no se pierde.
            val fieldText = etUrl.text.toString().trim()
            if (ConnState.queue.isNotEmpty() && !fieldText.startsWith("http")) {
                val link = ConnState.queue.first()
                suppressResolve = true
                etUrl.setText(link)
                etUrl.setSelection(link.length)
                suppressResolve = false
                autoSend = true
                say("Preparando el primer PKG de la cola…")
                resolve(linkOverride = link)
                return
            }
            // Aún no está preparado: se prepara y se envía solo al terminar
            autoSend = true
            if (!resolving) resolve() else say("Preparando el enlace… se enviará en cuanto esté listo.")
            return
        }
        val target = host
        val taskKey = ConnState.taskKey(target, pkg.id, pkg.size)
        val existing = ConnState.task(taskKey)
        if (existing != null) {
            if (existing.status == TaskStatus.SUBMITTING && TaskStatus.isRecent(existing.updatedAt)) {
                say("${pkg.id}\nLa PS4 ya tiene esta descarga en curso. No se envía de nuevo.", Tone.INFO)
                return
            }
            if (existing.status == TaskStatus.UNKNOWN && TaskStatus.isRecent(existing.updatedAt, 300_000L)) {
                say(
                    "${pkg.id}\nNo se pudo confirmar si la PS4 recibió esta descarga. " +
                        "Revisa la consola antes de reintentar.",
                    Tone.INFO
                )
                return
            }
            if (existing.status == TaskStatus.COMPLETED && TaskStatus.isRecent(existing.updatedAt, 600_000L)) {
                say("${pkg.id}\nLa descarga ya había terminado en la PS4. No se envía de nuevo.", Tone.OK)
                advanceQueue(pkg.origin)
                return
            }
        }
        setSending(true)
        hideRetry()
        resetProgressUi()
        run += 1
        val mine = run

        Thread {
            var posted = false
            try {
                say("Conectando con la PS4…")
                Console.loadPayload(this, target)
                // Si el payload respondió, el 12800 está abierto: la píldora no debe seguir
                // diciendo "Sin verificar" después de un envío correcto.
                if (mine == run) {
                    ConnState.verified = true
                    runOnUiThread { if (mine == run) render() }
                }
                if (mine != run) return@Thread
                val check = checkTask(taskKey, target)
                if (check.state == TaskState.DONE) {
                    say("${pkg.id}\nLa descarga ya había terminado en la PS4.", Tone.OK)
                    runOnUiThread { setSending(false) }
                    advanceQueue(pkg.origin)
                    return@Thread
                }
                if (check.state == TaskState.ACTIVE) {
                    say("${pkg.id}\nLa PS4 ya tiene esta descarga en curso. Reanudando el progreso…", Tone.INFO)
                    runOnUiThread { setSending(false) }
                    if (check.taskId > 0) {
                        watch(target, check.taskId, pkg, mine, taskKey, check.direct)
                    }
                    return@Thread
                }
                if (mine != run) return@Thread
                say("Comprobando si el enlace puede descargarse solo…")
                val probe = PkgNet.probeDirect(pkg.url, pkg.ua ?: ua)
                if (mine != run) return@Thread
                // La PS4 valida la extension del path: un enlace publico sin .pkg (S3
                // presignado) responde bien al sondeo pero BGFT lo rechaza con 0x80990033.
                // Ese enlace solo puede ir por el relay, que si sirve un path .pkg. Lo mismo
                // con una URL firmada de mas de 255 caracteres (rootz/R2): el payload la
                // trunca y BGFT la rechaza igual. modeFor reune las tres condiciones.
                // El modo avisado al usuario es el que de verdad se va a usar.
                pkg.mode = PkgNet.modeFor(pkg.url, probe)
                val direct = pkg.mode == TransferMode.DIRECT
                runOnUiThread { if (!isFinishing) showMode(pkg) }
                if (probe && !direct) {
                    val motivo = when {
                        !PkgNet.directPathAllowed(pkg.url) ->
                            "La consola exige que la URL termine en .pkg: este enlace se enviará por el puente."
                        PkgNet.directUrlTooLong(pkg.url) ->
                            "El enlace es demasiado largo para la descarga directa (máx. 255 caracteres): " +
                                "se enviará por el puente (Relay)."
                        else ->
                            "Este enlace no puede ir directo: se enviará por el puente."
                    }
                    say(motivo, Tone.INFO)
                }
                val urlToSend = if (direct) {
                    ConnState.relaySession?.stop()
                    // La consola exige que la URL termine en .pkg (CE-32942): se entrega la
                    // URL directa con el fragmento que la deja terminada en .pkg.
                    PkgNet.ps4DirectUrl(pkg.url)
                } else {
                    startRelay(pkg, target)
                }
                // Persistir SUBMITTING antes del POST: si Android mata el proceso durante el
                // envío, al reabrir no se reenvía a ciegas una tarea que pudo aceptarse.
                ConnState.markTask(taskKey, TaskStatus.SUBMITTING, direct = direct)
                ConnState.persist(this)
                if (mine != run) {
                    ConnState.markTask(taskKey, TaskStatus.CANCELLED, direct = direct)
                    ConnState.persist(this)
                    return@Thread
                }
                val body = JSONObject()
                    .put("url", urlToSend)
                    .put("content_id", pkg.id)
                    .put("size", pkg.size.toString())
                    .put("package_type", pkg.type)
                    .put("patch", if (pkg.patch) "1" else "0")
                posted = true
                val taskId = post(target, "install", body).getInt("task_id")
                ConnState.markTask(taskKey, TaskStatus.ACCEPTED, taskId, direct)
                ConnState.persist(this)
                val message = if (direct) {
                    "${pkg.id}\nLa PS4 aceptó la descarga autónoma. Puedes cerrar la app: la consola sigue sola."
                } else {
                    "${pkg.id}\nLa PS4 aceptó la descarga. Modo Relay: mantén este dispositivo y la consola en la misma red hasta que termine."
                }
                say(message, Tone.OK)
                runOnUiThread { setSending(false) }
                if (mine == run) watch(target, taskId, pkg, mine, taskKey, direct)
            } catch (e: Exception) {
                val disconnected = mine != run
                val rejected = e is IllegalStateException && e.message?.contains("rechazó") == true
                when {
                    isAlreadyQueued(e) -> {
                        ConnState.markTask(taskKey, TaskStatus.ACCEPTED)
                        ConnState.persist(this)
                        say("${pkg.id}\nLa PS4 ya tiene esta descarga en cola. No hace falta enviarla otra vez.", Tone.OK)
                    }
                    rejected -> {
                        ConnState.markTask(taskKey, TaskStatus.FAILED)
                        ConnState.persist(this)
                        say(
                            "${e.javaClass.simpleName}: ${e.message}\n" +
                                "Revisa las notificaciones de la PS4 antes de reintentar.",
                            Tone.ERROR
                        )
                    }
                    posted || disconnected -> {
                        // La petición pudo llegar a la PS4 y no hay confirmación: ni FAILED ni
                        // reenvío inmediato.
                        ConnState.markTask(taskKey, TaskStatus.UNKNOWN)
                        ConnState.persist(this)
                        say(
                            "${pkg.id}\nNo se pudo confirmar la respuesta de la PS4. " +
                                "Revisa la consola antes de reintentar.",
                            Tone.ERROR
                        )
                    }
                    else -> {
                        ConnState.markTask(taskKey, TaskStatus.FAILED)
                        ConnState.persist(this)
                        say(
                            "${e.javaClass.simpleName}: ${e.message}\n" +
                                "Revisa las notificaciones de la PS4 antes de reintentar. " +
                                "Si la consola está en reposo o apagada, actívala, carga el payload y reintenta.",
                            Tone.ERROR
                        )
                    }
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
    private fun inspect(link: String, ref: String? = referer, agent: String = ua): Pkg {
        // Un enlace pegado a mano llega sin Referer y los sitios con anti-hotlink lo rechazan
        // con 403 (AkiraBox). Se usa el propio origen de la URL como Referer; nunca se simula
        // otra pagina. SuperPSX/MoCha quedan fuera: su Referer real solo lo aporta el WebView.
        val effective = ref ?: link.takeIf {
            !ChainPolicy.isSuperpsxHost(it) && !ChainPolicy.isMochaHost(it)
        }?.let { PkgNet.originReferer(it) }
        return PkgNet.inspect(link, effective, agent) { cookiesFor(it) }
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

    /**
     * Consulta el avance cada 3 s hasta que la PS4 termina de descargar.
     *
     * Un fallo de red solo oculta el progreso: la tarea sigue ACCEPTED y nunca se convierte
     * en FAILED por no poder leerla. El único fallo real es el error que informa la propia PS4.
     */
    private fun watch(ip: String, taskId: Int, pkg: Pkg, mine: Int, key: String, direct: Boolean) {
        var completed = false
        var sawProgress = false
        var sizeWarned = false
        var restNoted = false
        while (mine == run && !isDestroyed) {
            Thread.sleep(3000)
            val p = try {
                post(ip, "get_task_progress", JSONObject().put("task_id", taskId))
            } catch (e: Exception) {
                if (isTaskGone(e)) {
                    // La PS4 respondió y ya no conoce la tarea: se canceló en la consola.
                    // Se libera el registro para poder reenviarla sin reiniciar la app. El
                    // Relay sigue vivo: se cierra solo por inactividad o al desconectar.
                    ConnState.markTask(key, TaskStatus.CANCELLED, taskId)
                    ConnState.persist(this)
                    say(
                        "${pkg.id}\nLa PS4 ya no tiene esta descarga: se canceló en la consola. " +
                            "Puedes enviarla otra vez.",
                        Tone.INFO
                    )
                    return
                }
                // Sin respuesta del payload NO se corta la vigilancia: la tarea ya esta
                // aceptada y BGFT (servicio del sistema) sigue descargando aunque la consola
                // entre en reposo y el payload se congele. Solo se avisa una vez y se sigue
                // sondeando en silencio; al volver la consola, el progreso se retoma solo.
                // Nunca se marca FAILED ni se detiene el Relay por un ping perdido.
                if (!restNoted) {
                    restNoted = true
                    if (direct) {
                        say(
                            "${pkg.id}\nLa consola no responde (puede estar en reposo). " +
                                "La descarga directa continúa; el progreso se retomará al volver.",
                            Tone.INFO
                        )
                    } else {
                        say(
                            "${pkg.id}\nLa consola no responde (puede estar en reposo). " +
                                "El Relay sigue sirviendo: mantén este dispositivo encendido y en la misma red.",
                            Tone.ERROR
                        )
                    }
                }
                continue
            }
            restNoted = false
            val bgftError = p.optLong("error")
            if (bgftError != 0L) {
                // Un error de la tarea no debe tumbar el servidor: la PS4 puede reintentar y
                // el Relay se apaga solo por inactividad o cuando el usuario desconecta.
                // El codigo se traduce a una accion concreta (BgftError) y el reintento es
                // manual: repetir el envio sin resolver la causa solo consume el enlace.
                if (BgftError.isUserCancelled(bgftError)) {
                    ConnState.markTask(key, TaskStatus.CANCELLED, taskId)
                    ConnState.persist(this)
                    say("${pkg.id}\nDescarga cancelada en la consola. Puedes enviarla otra vez.", Tone.INFO)
                    return
                }
                ConnState.markTask(key, TaskStatus.FAILED, taskId)
                ConnState.persist(this)
                val info = BgftError.describe(bgftError)
                if (info != null) {
                    say("${pkg.id}\n${info.title}. ${info.action}", Tone.ERROR)
                    if (info.manualRetry) showRetry()
                } else {
                    say(
                        "${pkg.id}\nLa PS4 informa el error ${BgftError.hexLabel(bgftError)}. Revisa la consola.",
                        Tone.ERROR
                    )
                }
                return
            }
            val total = p.optLong("length_total")
            val done = p.optLong("transferred_total")
            if (!sizeWarned && total > 0 && pkg.size > 0 && total != pkg.size) {
                sizeWarned = true
                say(
                    "${pkg.id}\nLa PS4 informa ${total / 1048576} MB y el enlace declara " +
                        "${pkg.size / 1048576} MB. Si el PKG no instala, revisa que el enlace " +
                        "sea el archivo completo.",
                    Tone.INFO
                )
            }
            if (!sawProgress && done > 0 && (total <= 0 || done < total)) {
                sawProgress = true
                ConnState.markTask(key, TaskStatus.DOWNLOADING, taskId)
                ConnState.persist(this)
            }
            if (total > 0 && mine == run) {
                val pct = (100L * done / total).toInt()
                say("${pkg.id}\nDescargando: $pct %")
                updateProgress(pct)
                updateProgressDetail(done, total)
            }
            if (total > 0 && done >= total) {
                updateProgress(100)
                updateProgressDetail(done, total)
                say("Descarga completa. Confirma la instalación en la PS4.", Tone.OK)
                completed = true
                break
            }
        }
        if (completed) {
            ConnState.relaySession?.stop()
            ConnState.markTask(key, TaskStatus.COMPLETED, taskId)
            ConnState.persist(this)
            advanceQueue(pkg.origin)
        }
    }

    /**
     * Confirma contra la PS4 el estado de la tarea registrada. Si la consola ya no la conoce,
     * la marca FAILED y deja reenviar; si terminó, la marca COMPLETED. Ante una duda de red no
     * reenvía para no duplicar el install.
     */
    private fun checkTask(key: String, target: String): TaskCheck {
        val t = ConnState.task(key) ?: return TaskCheck(TaskState.NONE)
        val known = t.status == TaskStatus.ACCEPTED || t.status == TaskStatus.DOWNLOADING
        if (!known || t.taskId <= 0) return TaskCheck(TaskState.NONE)
        return try {
            val p = post(target, "get_task_progress", JSONObject().put("task_id", t.taskId))
            if (p.optLong("error") != 0L) {
                ConnState.markTask(key, TaskStatus.FAILED, t.taskId)
                ConnState.persist(this)
                TaskCheck(TaskState.NONE)
            } else {
                val total = p.optLong("length_total")
                val done = p.optLong("transferred_total")
                if (total > 0 && done >= total) {
                    ConnState.markTask(key, TaskStatus.COMPLETED, t.taskId)
                    ConnState.persist(this)
                    TaskCheck(TaskState.DONE, t.taskId, t.direct)
                } else {
                    if (t.status == TaskStatus.ACCEPTED && done > 0) {
                        ConnState.markTask(key, TaskStatus.DOWNLOADING, t.taskId)
                        ConnState.persist(this)
                    }
                    TaskCheck(TaskState.ACTIVE, t.taskId, t.direct)
                }
            }
        } catch (e: Exception) {
            if (isTaskGone(e)) {
                // La PS4 está viva y respondió "fail": esa tarea ya no existe (se canceló en
                // la consola). Se marca CANCELLED y se permite reenviar; no es una duda de red.
                ConnState.markTask(key, TaskStatus.CANCELLED, t.taskId)
                ConnState.persist(this)
                TaskCheck(TaskState.NONE)
            } else {
                // Duda de red: no se reenvía a ciegas para no duplicar el install.
                TaskCheck(TaskState.ACTIVE, t.taskId, t.direct)
            }
        }
    }

    /**
     * El payload responde `{"status":"fail","error":-1}` cuando la tarea ya no existe; `post`
     * lo convierte en IllegalStateException con "rechazó la solicitud". Un timeout o una
     * conexión caída se ven distinto y siguen contando como duda de red.
     */
    private fun isTaskGone(e: Exception): Boolean =
        e is IllegalStateException && (e.message ?: "").contains("rechazó la solicitud")

    /** El payload responde en espanol cuando el PKG ya esta instalado o en cola. */
    private fun isAlreadyQueued(e: Exception): Boolean {
        val text = (e.message ?: "").lowercase()
        return text.contains("ya instalado") || text.contains("en cola")
    }

    // ───────────────────────── Modo puente (relay) ─────────────────────────

    /**
     * Abre el servidor del modo Relay y devuelve la URL con la que la PS4 descargará a través
     * del celular. El servidor no pertenece a la Activity: sobrevive a su destrucción y solo se
     * apaga al terminar la tarea, cancelar o desconectar.
     */
    private fun startRelay(pkg: Pkg, ps4: String): String {
        ConnState.relaySession?.stop()
        val server = RelayServer(
            context = applicationContext,
            pkg = pkg,
            ps4 = ps4,
            fallbackUa = ua,
            cookies = { link ->
                try {
                    CookieManager.getInstance().getCookie(link)
                } catch (e: Exception) {
                    null
                }
            }
        )
        server.observer = { text, error -> say(text, if (error) Tone.ERROR else Tone.INFO) }
        val url = server.start()
        ConnState.relaySession = server
        return url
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
                return scheme != "http" && scheme != "https" && scheme != "about" && scheme != "blob"
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            // "Se abre en pestaña nueva": los anuncios y, al final, la descarga llegan por aquí
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                // Sin un toque real es un anuncio: no se abre ninguna ventana.
                if (!isUserGesture) return false
                if (popups.size >= MAX_POPUPS) {
                    popups.firstOrNull()?.let { dropPopup(it) }
                }
                val popup = newWeb()
                popups.add(popup)
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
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
            val failure = try { inspect(dl); null } catch (e: Exception) { e }
            runOnUiThread {
                validating = false
                if (failure == null) {
                    captured = true
                    closeWeb()
                    resolve(fromBrowser = true, linkOverride = dl)
                } else {
                    if (failure is UnsupportedContainer) {
                        // RAR/ZIP/7z desde cualquier pagina: se sale del WebView interno para
                        // que el aviso con el nombre real y la fuente quede visible en el home.
                        val source = SourcePolicy.sourceFor(ref ?: dl, failure.fileName)
                        val prefix = if (source != null) "$source: " else ""
                        closeWeb()
                        say(prefix + (failure.message ?: "Contenedor no soportado."), Tone.ERROR)
                    } else if (fromMain) {
                        say(
                            "Ese enlace no era el PKG (o pidió verificación). Toca Descargar otra vez.",
                            Tone.ERROR
                        )
                    }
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
        refreshUpdateBar()
    }

    // ───────────────────────── Navegador SuperPSX / MoCha ─────────────────────────

    /**
     * Abre la pantalla de navegador libre. La página de inicio es una preferencia del usuario;
     * SuperPSX sigue siendo la predeterminada.
     */
    private fun openBrowser(url: String? = null) {
        val target = url ?: prefs.homePage
        if (!isUsableUrl(target)) {
            say("Enlace no válido. Pega la URL completa del PKG.", Tone.ERROR)
            return
        }
        currentFocus?.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(root.windowToken, 0)
        val current = browser
        if (current != null && current.isOpen) {
            current.load(target)
            return
        }
        val created = BrowserScreen(
            activity = this,
            ua = ua,
            mainRoot = root,
            homeUrl = { prefs.homePage },
            onHomeChange = { prefs.homePage = it },
            validate = { link, ref, agent -> inspect(link, ref, agent) },
            onPkg = { pkg -> acceptBrowserPkg(pkg) }
        )
        browser = created
        created.open(target)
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
            showMode(pkg)
            refreshSend()
            browser?.close()
            browser = null
            val mb = pkg.size / 1048576
            val mode = PkgNet.modeNotice(pkg.mode)
            when {
                conn == Conn.ON && !sending -> {
                    say("PKG detectado: ${pkg.id} ($mb MB). $mode Enviando a la PS4…", Tone.OK)
                    send()
                }
                sending -> say(
                    "PKG listo: ${pkg.id} ($mb MB). $mode Espera a que termine la transferencia actual y toca Enviar a PS4.",
                    Tone.OK
                )
                else -> say("PKG listo: ${pkg.id} ($mb MB). $mode Conecta con la PS4 y toca Enviar a PS4.", Tone.OK)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (settings?.isOpen == true) {
            settings?.close()
            return
        }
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
        // El relay (servidor local) ya no pertenece a la Activity: si hay una transferencia
        // activa, sigue sirviendo a la PS4 aunque Android destruya o recree la pantalla. Se
        // apaga al completar, al cancelar la tarea, al desconectar o tras 10 minutos sin
        // peticiones. Solo se suelta la referencia a esta pantalla para no retenerla.
        ConnState.relaySession?.observer = null
        browser?.destroy()
        settings?.destroy()
        browser = null
        web?.let {
            it.stopLoading()
            it.destroy()
        }
        web = null
        popups.toList().forEach {
            it.stopLoading()
            it.destroy()
        }
        popups.clear()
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
        // Si la pantalla se recreó durante un Relay, el servidor sigue vivo en ConnState:
        // se vuelve a enganchar el aviso para que los cortes se vean en el panel.
        ConnState.relaySession?.let { session ->
            session.observer = { text, error -> say(text, if (error) Tone.ERROR else Tone.INFO) }
            if (session.active) ConnState.resolved?.let { showMode(it) }
        }
        val connected = ConnState.restore(this)
        // `resolved` es una vista de ConnState.resolved: si se restauró un PKG preparado con su
        // Referer/UA, el campo no debe volver a prepararlo ni perder la cadena de verificacion.
        if (etIp.text.toString().trim().isEmpty() && ConnState.host.isNotEmpty()) {
            etIp.setText(ConnState.host)
        }
        if (etUrl.text.toString().trim().isEmpty() && ConnState.url.isNotEmpty()) {
            suppressResolve = resolved != null
            etUrl.setText(ConnState.url)
            suppressResolve = false
        }
        if (connected) {
            // El servicio solo mantiene el proceso y la notificación; la comprobación del
            // payload es pasiva y no lo recarga.
            KeepAliveService.start(this)
            render()
            say("Conectado con $host.")
            verifyConnection()
        } else {
            // Una notificación permanente no debe sobrevivir a una conexión que ya no existe
            // (servicio recreado por el sistema sin host persistido).
            KeepAliveService.stop(this)
        }
        // La cola se restaura también sin conexión: el usuario puede revisarla o vaciarla.
        renderQueue()
    }

    /**
     * Comprobación pasiva al volver a la app: solo mira si el 12800 responde. No recarga el
     * payload (recargarlo lo reiniciaba y perdía el task_id de la descarga) y no borra la
     * conexión restaurada: si no responde, la UI queda en "Sin verificar" y el usuario decide
     * si toca Reconectar.
     */
    private fun verifyConnection() {
        val target = host
        if (target.isEmpty()) return
        val gen = connGen
        Thread {
            val ok = Console.isOpen(target, 12800, timeoutMs = 3000)
            runOnUiThread {
                if (gen != connGen || conn != Conn.ON || host != target) return@runOnUiThread
                ConnState.verified = ok
                render()
            }
        }.start()
    }

    private fun shared(intent: Intent) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val found = Regex("https?://\\S+").find(text) ?: return
        etUrl.setText(found.value)
        etUrl.setSelection(etUrl.text.length)
        // Sin debounce en el watcher, una URL compartida se prepara explícitamente.
        resolve()
    }

    companion object {
        private const val DEFAULT_IP = "10.252.223.233"
        private const val MAX_POPUPS = 3
    }
}
