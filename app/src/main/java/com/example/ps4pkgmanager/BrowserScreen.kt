package com.example.ps4pkgmanager

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Message
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.net.URLEncoder

/**
 * Navegador de la cadena SuperPSX -> pagina dll -> MoCha.
 *
 * Mantiene pestañas reales y visibles (nada de WebViews ocultos), respeta el User-Agent Android
 * del resto de la app y captura la descarga para entregarla al mismo puente de MainActivity.
 * MoCha solo se acepta cuando la navegacion viene de una pagina de SuperPSX o de otra pagina
 * de MoCha ya abierta en la cadena; un enlace pegado directo se bloquea con una explicacion.
 */
@SuppressLint("SetJavaScriptEnabled")
class BrowserScreen(
    private val activity: Activity,
    private val ua: String,
    private val mainRoot: View,
    private val validate: (url: String, referer: String?, agent: String) -> Pkg,
    private val onPkg: (Pkg) -> Unit
) {

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    private val tabs = mutableListOf<Tab>()
    private val downloads = ArrayDeque<Download>()
    private var validating = false
    private var active: Tab? = null
    private var desktop = false
    private var closed = true
    private var screen: FrameLayout? = null

    private lateinit var tabsRow: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private lateinit var statusView: TextView
    private lateinit var connPill: TextView
    private lateinit var transferBar: ProgressBar
    private lateinit var modeBtn: TextView
    private lateinit var reloadBtn: ImageView

    val isOpen: Boolean get() = !closed && screen != null

    // ───────────────────────── Ciclo de la pantalla ─────────────────────────

    fun open(initialUrl: String) {
        if (isOpen) {
            load(initialUrl)
            return
        }
        closed = false
        buildUi()
        val tab = newTab()
        refreshConn()
        note(
            "Entra por la ficha del juego en SuperPSX y toca el boton de descarga. " +
                "MoCha solo entrega el archivo dentro de esta cadena.",
            false
        )
        if (isMochaHost(initialUrl)) {
            tab.web.loadUrl(SUPERPSX_HOME)
            guard()
        } else {
            tab.web.loadUrl(initialUrl.ifBlank { SUPERPSX_HOME })
        }
    }

    /** Navega en la pestaña activa; se usa cuando el navegador ya esta abierto. */
    fun load(url: String) {
        if (!isOpen) return
        if (isMochaHost(url)) {
            guard()
            return
        }
        (active ?: newTab()).web.loadUrl(url)
    }

    /** Devuelve true si el boton Atras fue consumido por el navegador. */
    fun handleBack(): Boolean {
        if (!isOpen) return false
        val tab = active
        if (tab != null && tab.web.canGoBack()) {
            tab.web.goBack()
            return true
        }
        if (tabs.size > 1) {
            closeTab(tab ?: tabs.last())
            return true
        }
        close()
        return true
    }

    fun close() {
        if (closed) return
        closed = true
        flushCookies()
        destroyTabs()
        screen = null
        activity.setContentView(mainRoot)
    }

    /** Cierra la pantalla sin tocar la vista principal; se usa desde onDestroy. */
    fun destroy() {
        if (closed) return
        closed = true
        flushCookies()
        destroyTabs()
        screen = null
    }

    // ───────────────────────── Estado que muestra MainActivity ─────────────────────────

    /** Mensaje del puente (envio, cola, errores) tambien visible dentro del navegador. */
    fun note(text: String, error: Boolean) {
        if (!isOpen || !::statusView.isInitialized) return
        activity.runOnUiThread {
            if (!::statusView.isInitialized) return@runOnUiThread
            statusView.text = text
            statusView.setTextColor(activity.getColor(if (error) R.color.err else R.color.text_secondary))
        }
    }

    fun showProgress(pct: Int?) {
        if (!isOpen || !::transferBar.isInitialized) return
        activity.runOnUiThread {
            if (!::transferBar.isInitialized) return@runOnUiThread
            if (pct == null) {
                transferBar.visibility = View.GONE
            } else {
                transferBar.visibility = View.VISIBLE
                transferBar.progress = pct
            }
        }
    }

    fun refreshConn() {
        if (!isOpen || !::connPill.isInitialized) return
        val state = ConnState.conn
        connPill.text = when (state) {
            Conn.OFF -> "PS4 sin conectar"
            Conn.BUSY -> "Conectando con la PS4..."
            Conn.ON -> "PS4 conectada - ${ConnState.host}"
        }
        connPill.setTextColor(
            activity.getColor(
                when (state) {
                    Conn.ON -> R.color.ok
                    Conn.BUSY -> R.color.warn
                    Conn.OFF -> R.color.off
                }
            )
        )
    }

    // ───────────────────────── Construccion de la pantalla ─────────────────────────

    private fun buildUi() {
        val ctx = activity
        val root = FrameLayout(ctx).apply { setBackgroundColor(ctx.getColor(R.color.br_bg)) }
        screen = root

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(match, match))

        // Fila superior tipo Chrome/Mozilla: Inicio, pestañas, nueva pestaña, contador y menú.
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(4))
        }

        val btnHome = iconGlyph(R.drawable.ic_br_home) {
            (active ?: newTab()).web.loadUrl(SUPERPSX_HOME)
        }
        top.addView(btnHome, LinearLayout.LayoutParams(dp(40), dp(40)))

        val tabsScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
        }
        tabsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabsScroll.addView(tabsRow, FrameLayout.LayoutParams(wrap, match))
        top.addView(
            tabsScroll,
            LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
        )

        val btnPlus = iconGlyph(R.drawable.ic_br_plus) {
            newTab().web.loadUrl(SUPERPSX_HOME)
        }.apply { setBackgroundResource(R.drawable.bg_br_circle) }
        top.addView(btnPlus, LinearLayout.LayoutParams(dp(40), dp(40)))

        val tabCounter = label("1", 13f, ctx.getColor(R.color.br_icon), true, Gravity.CENTER).apply {
            setBackgroundResource(R.drawable.bg_br_counter)
        }
        top.addView(tabCounter, LinearLayout.LayoutParams(dp(32), dp(32)).apply {
            marginStart = dp(6)
        })

        val btnMore = iconGlyph(R.drawable.ic_br_more) {
            showBrowserMenu(top)
        }
        top.addView(btnMore, LinearLayout.LayoutParams(dp(40), dp(40)))

        tabsRow.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View, child: View) {
                tabCounter.text = tabsRow.childCount.toString()
            }
            override fun onChildViewRemoved(parent: View, child: View) {
                tabCounter.text = tabsRow.childCount.toString()
            }
        })

        column.addView(top, LinearLayout.LayoutParams(match, wrap))

        // Barra de dirección completa tipo Chrome/Mozilla.
        val addressPill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            setBackgroundResource(R.drawable.bg_br_address)
        }

        val lock = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_br_lock)
        }
        addressPill.addView(lock, LinearLayout.LayoutParams(dp(20), dp(20)))

        address = EditText(ctx).apply {
            setSingleLine(true)
            textSize = 16f
            setTextColor(ctx.getColor(R.color.text_primary))
            setHintTextColor(ctx.getColor(R.color.br_hint))
            hint = "Buscar o ingresar URL"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = null
            setPadding(dp(8), 0, dp(8), 0)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) {
                    navigateFromAddress()
                    true
                } else {
                    false
                }
            }
        }
        addressPill.addView(address, LinearLayout.LayoutParams(0, dp(42), 1f))

        reloadBtn = iconGlyph(R.drawable.ic_br_refresh) { reloadOrStop() }
        addressPill.addView(reloadBtn, LinearLayout.LayoutParams(dp(40), dp(40)))

        column.addView(addressPill, LinearLayout.LayoutParams(match, dp(42)).apply {
            marginStart = dp(10)
            marginEnd = dp(10)
            bottomMargin = dp(6)
        })

        val dividerBox = FrameLayout(ctx).apply { setBackgroundColor(ctx.getColor(R.color.br_divider)) }
        progress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(ctx.getColor(R.color.accent))
            visibility = View.GONE
        }
        dividerBox.addView(progress, FrameLayout.LayoutParams(match, dp(2)).apply {
            gravity = Gravity.CENTER_VERTICAL
        })
        column.addView(dividerBox, LinearLayout.LayoutParams(match, dp(1)))

        modeBtn = label(if (desktop) "Escritorio" else "Movil", 12f, ctx.getColor(R.color.text_primary), true, Gravity.CENTER)
        modeBtn.visibility = View.GONE

        content = FrameLayout(ctx).apply { setBackgroundColor(ctx.getColor(R.color.br_bg)) }
        column.addView(content, LinearLayout.LayoutParams(match, 0, 1f))

        // Banda compacta de estado PS4 (D1). Se mantiene visible y el botón descargas la muestra/oculta (D3).
        val statusStrip = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setBackgroundResource(R.drawable.bg_br_status)
            visibility = View.GONE
        }
        connPill = label("PS4 sin conectar", 12f, ctx.getColor(R.color.off), true)
        statusStrip.addView(connPill, LinearLayout.LayoutParams(match, wrap))
        statusView = label("", 12f, ctx.getColor(R.color.text_secondary))
        statusView.maxLines = 2
        statusView.ellipsize = TextUtils.TruncateAt.END
        statusStrip.addView(statusView, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(2) })
        transferBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(ctx.getColor(R.color.ok))
            visibility = View.GONE
        }
        statusStrip.addView(transferBar, LinearLayout.LayoutParams(match, dp(3)).apply { topMargin = dp(4) })
        column.addView(statusStrip, LinearLayout.LayoutParams(match, wrap).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
            topMargin = dp(4)
        })

        val bottomBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_br_bottom)
        }

        fun bottomIcon(res: Int, enabled: Boolean = true, action: () -> Unit): ImageView {
            return iconGlyph(res, action).apply {
                val lp = LinearLayout.LayoutParams(0, dp(52), 1f)
                layoutParams = lp
                setPadding(dp(14), dp(14), dp(14), dp(14))
                alpha = if (enabled) 1f else 0.4f
                isEnabled = enabled
            }
        }

        val backView = bottomIcon(R.drawable.ic_br_back) {
            active?.web?.let { if (it.canGoBack()) it.goBack() }
        }.apply { tag = "br_back" }
        val forwardView = bottomIcon(R.drawable.ic_br_forward, false) {
            active?.web?.let { if (it.canGoForward()) it.goForward() }
        }.apply { tag = "br_forward" }
        val homeView = bottomIcon(R.drawable.ic_br_home) {
            (active ?: newTab()).web.loadUrl(SUPERPSX_HOME)
        }
        val starView = bottomIcon(R.drawable.ic_br_star, false) {}
        val downloadView = bottomIcon(R.drawable.ic_br_download) {
            statusStrip.visibility = if (statusStrip.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        bottomBar.addView(backView)
        bottomBar.addView(forwardView)
        bottomBar.addView(homeView)
        bottomBar.addView(starView)
        bottomBar.addView(downloadView)

        column.addView(bottomBar, LinearLayout.LayoutParams(match, dp(52)).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
            bottomMargin = dp(6)
        })

        applyInsets(root, column)
        activity.setContentView(root)
    }

    private fun toggleMode() {
        desktop = !desktop
        modeBtn.text = if (desktop) "Escritorio" else "Movil"
        tabs.forEach { applyViewport(it.web) }
        active?.web?.reload()
    }

    private fun reloadOrStop() {
        val w = active?.web ?: return
        if (w.progress in 0..99) {
            w.stopLoading()
            progress.visibility = View.GONE
        } else {
            w.reload()
        }
    }

    private fun navigateFromAddress() {
        val raw = address.text.toString().trim()
        if (raw.isEmpty()) return
        val url = normalizeInput(raw)
        address.clearFocus()
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(address.windowToken, 0)
        if (isMochaHost(url)) {
            guard()
            return
        }
        (active ?: newTab()).web.loadUrl(url)
    }

    private fun normalizeInput(raw: String): String {
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        if (raw.contains(" ") || !raw.contains(".")) {
            return SUPERPSX_HOME + "?s=" + URLEncoder.encode(raw, "UTF-8")
        }
        return "https://$raw"
    }

    // ───────────────────────── Pestañas ─────────────────────────

    private fun newTab(): Tab {
        val web = WebView(activity)
        val tab = Tab(web)
        web.tag = tab
        configure(web)
        tabs.add(tab)
        content.addView(web, FrameLayout.LayoutParams(match, match))
        buildStrip(tab)
        select(tab)
        return tab
    }

    private fun buildStrip(tab: Tab) {
        val chip = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(4), 0)
            setBackgroundResource(R.drawable.bg_br_tab_inactive)
            isClickable = true
            isFocusable = true
            setOnClickListener { select(tab) }
        }
        val cloud = ImageView(activity).apply {
            setImageResource(R.drawable.ic_br_cloud_download)
        }
        chip.addView(cloud, LinearLayout.LayoutParams(dp(20), dp(20)))
        val title = TextView(activity).apply {
            textSize = 14f
            setTextColor(activity.getColor(R.color.text_primary))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(150)
            text = "Nueva pestaña"
            setPadding(dp(6), 0, 0, 0)
        }
        chip.addView(title, LinearLayout.LayoutParams(wrap, wrap))
        val close = ImageView(activity).apply {
            setImageResource(R.drawable.ic_br_close)
            setOnClickListener { closeTab(tab) }
        }
        chip.addView(close, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(4) })
        tabsRow.addView(chip, LinearLayout.LayoutParams(wrap, dp(40)).apply { marginEnd = dp(6) })
        tab.strip = chip
        tab.titleView = title
    }

    private fun select(tab: Tab) {
        active = tab
        tabs.forEach {
            it.web.visibility = if (it === tab) View.VISIBLE else View.GONE
            it.strip?.setBackgroundResource(if (it === tab) R.drawable.bg_br_tab_active else R.drawable.bg_br_tab_inactive)
        }
        syncAddress(tab.docUrl)
        refreshConn()
    }

    private fun closeTab(tab: Tab) {
        if (!tabs.remove(tab)) return
        tab.strip?.let { tabsRow.removeView(it) }
        content.removeView(tab.web)
        tab.web.stopLoading()
        tab.web.destroy()
        if (active === tab) {
            active = null
            val next = tabs.lastOrNull()
            if (next != null) select(next) else close()
        }
    }

    private fun destroyTabs() {
        if (::content.isInitialized) content.removeAllViews()
        tabs.forEach {
            it.web.stopLoading()
            it.web.destroy()
        }
        tabs.clear()
        active = null
        if (::tabsRow.isInitialized) tabsRow.removeAllViews()
    }

    // ───────────────────────── WebView ─────────────────────────

    private fun configure(web: WebView) {
        web.setBackgroundColor(Color.TRANSPARENT)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = ua
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme ?: return true
                if (scheme != "http" && scheme != "https" && scheme != "about" && scheme != "blob") return true
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                val tab = view.tag as? Tab ?: return false
                if (isMochaHost(url) && !canEnterMocha(tab)) {
                    guard()
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val tab = view.tag as? Tab ?: return
                if (!url.isNullOrEmpty()) {
                    tab.docUrl = url
                    if (isSuperpsxHost(url) || isMochaHost(url)) tab.lastChainUrl = url
                }
                if (tab === active) {
                    progress.visibility = View.VISIBLE
                    progress.progress = 0
                    syncAddress(url ?: tab.docUrl)
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val tab = view.tag as? Tab ?: return
                if (!url.isNullOrEmpty()) {
                    tab.docUrl = url
                    if (isSuperpsxHost(url) || isMochaHost(url)) tab.lastChainUrl = url
                }
                if (tab.firstNavPending && !url.isNullOrEmpty() && url != "about:blank") {
                    tab.firstNavPending = false
                    if (!isMochaHost(url)) tab.openerSuperpsx = false
                }
                if (tab === active) {
                    progress.visibility = View.GONE
                    syncAddress(url ?: tab.docUrl)
                }
                if (isSuperpsxHost(url)) {
                    if (desktop) applyViewport(view)
                    view.evaluateJavascript(RELAX_LINKS, null)
                } else if (desktop) {
                    applyViewport(view)
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message
            ): Boolean {
                if (closed) return false
                // Fuera los popups de anuncios: solo se abre pestaña si hubo un toque real.
                if (!isUserGesture) return false
                if (tabs.size >= MAX_TABS) {
                    val victim = tabs.firstOrNull { it !== active } ?: tabs.firstOrNull()
                    victim?.let { closeTab(it) }
                }
                val opener = view.tag as? Tab
                val tab = newTab()
                tab.openerSuperpsx = opener != null && isSuperpsxHost(opener.docUrl)
                tab.firstNavPending = true
                // Si el popup solo inicia una descarga no habra navegacion: el Referer real es
                // la pagina que lo abrio, no "about:blank".
                if (opener != null) {
                    tab.docUrl = opener.docUrl
                    tab.lastChainUrl = opener.lastChainUrl
                }
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = tab.web
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                val tab = window.tag as? Tab ?: return
                if (tabs.contains(tab)) closeTab(tab)
            }

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (view !== active?.web) return
                progress.progress = newProgress
                if (newProgress in 1..99) progress.visibility = View.VISIBLE
                if (newProgress >= 100) progress.visibility = View.GONE
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                val tab = view.tag as? Tab ?: return
                tab.titleView?.text = (title ?: hostOf(tab.docUrl)).take(28)
            }
        }
        web.setDownloadListener { url, userAgent, _, _, _ ->
            onDownload(web, url, userAgent)
        }
    }

    /**
     * Solo se permite MoCha cuando la pagina actual es SuperPSX (clic real en la cadena) o cuando
     * la pestaña nacio de un SuperPSX y aun no completo su primera navegacion. Nunca por pegar
     * la URL directo.
     */
    private fun canEnterMocha(tab: Tab): Boolean {
        if (isSuperpsxHost(tab.docUrl)) return true
        if (isMochaHost(tab.docUrl)) return true
        return tab.openerSuperpsx && tab.firstNavPending
    }

    private fun onDownload(web: WebView, url: String, userAgent: String) {
        if (closed) return
        val tab = web.tag as? Tab
        if (!url.startsWith("http")) {
            if (tab === active) {
                note("La pagina genero una descarga local que la PS4 no puede abrir.", true)
            }
            return
        }
        val referer = ChainPolicy.refererFor(tab?.docUrl, tab?.lastChainUrl)
        // Referer real: la pagina de la cadena que entrego la descarga. Si la pestaña ya cambio
        // de URL (popup que solo descarga), se usa la ultima pagina SuperPSX/MoCha vista.
        val chain = ChainPolicy.isSuperpsxHost(referer) || ChainPolicy.isMochaHost(referer)
        downloads.addLast(
            Download(
                url = url,
                referer = referer,
                agent = agentOrUa(userAgent),
                fromActive = tab === active,
                chain = chain
            )
        )
        if (!validating) processNext()
    }

    /** Algunos WebView entregan un User-Agent vacio o nulo en la descarga; se usa el de la app. */
    private fun agentOrUa(agent: String?): String =
        if (agent.isNullOrBlank()) ua else agent

    private fun processNext() {
        if (closed) return
        val download = downloads.removeFirstOrNull() ?: return
        validating = true
        note("Comprobando el enlace descargado...", false)
        Thread {
            val outcome: Result<Pkg> = try {
                Result.success(validate(download.url, download.referer, download.agent))
            } catch (e: Exception) {
                Result.failure(e)
            }
            activity.runOnUiThread {
                validating = false
                if (closed) return@runOnUiThread
                outcome.onSuccess { pkg ->
                    note("PKG detectado: ${pkg.id}", false)
                    showPkgDialog(pkg)
                }.onFailure { e ->
                    if (download.chain || download.fromActive) {
                        val text = if (e is NeedsBrowser) {
                            "La descarga pide verificacion. Completa el desafio en la pagina y toca Descargar otra vez."
                        } else {
                            "Ese enlace no era un PKG. ${e.message ?: "Sin detalles."}"
                        }
                        note(text, true)
                    }
                    processNext()
                }
            }
        }.start()
    }

    private fun showPkgDialog(pkg: Pkg) {
        if (closed || activity.isFinishing) return
        val mb = pkg.size / 1048576L
        showAppDialog(
            context = activity,
            title = "PKG listo para la PS4",
            messageLines = listOf("PKG listo: ${pkg.id} (${mb} MB)"),
            positiveLabel = "Enviar a PS4",
            negativeLabel = "Seguir navegando",
            onPositive = {
                note("PKG listo: ${pkg.id}", false)
                onPkg(pkg)
            },
            onNegative = { processNext() },
            onCancel = { processNext() }
        )
    }

    private fun guard() {
        if (closed || activity.isFinishing) return
        active?.let { syncAddress(it.docUrl) }
        showAppDialog(
            context = activity,
            title = GUARD_TITLE,
            messageLines = listOf(GUARD_MESSAGE),
            positiveLabel = "Abrir SuperPSX",
            negativeLabel = "Cancelar",
            onPositive = { (active ?: newTab()).web.loadUrl(SUPERPSX_HOME) },
            onNegative = null,
            onCancel = null
        )
    }

    private fun applyViewport(web: WebView) {
        if (closed) return
        web.evaluateJavascript(if (desktop) VIEWPORT_DESKTOP else VIEWPORT_MOBILE, null)
    }

    private fun syncAddress(url: String) {
        updateNavState()
        if (!::address.isInitialized || address.hasFocus()) return
        address.setText(if (url == "about:blank") "" else url)
    }

    // ───────────────────────── Utilidades de vista ─────────────────────────

    private fun updateNavState() {
        val back = active?.web?.canGoBack() == true
        val forward = active?.web?.canGoForward() == true
        val backView = (screen as? View)?.findViewWithTag<View>("br_back")
        val forwardView = (screen as? View)?.findViewWithTag<View>("br_forward")
        backView?.apply {
            alpha = if (back) 1f else 0.4f
            isEnabled = back
        }
        forwardView?.apply {
            alpha = if (forward) 1f else 0.4f
            isEnabled = forward
        }
    }

    private fun glyph(text: String, onClick: () -> Unit): TextView {
        return TextView(activity).apply {
            this.text = text
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(activity.getColor(R.color.text_primary))
            setBackgroundResource(R.drawable.bg_chip)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    /** Mismo estilo que glyph(), pero con un icono vectorial en vez de un glifo.
     * Sin fondo: se ve como el glyph de Chrome/Mozilla en la barra de navegación. */
    private fun iconGlyph(res: Int, onClick: () -> Unit): ImageView {
        return ImageView(activity).apply {
            setImageResource(res)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun showBrowserMenu(anchor: View) {
        val menu = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundResource(R.drawable.bg_br_menu)
        }

        fun row(text: String, res: Int, action: () -> Unit): LinearLayout {
            val item = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
            item.addView(ImageView(activity).apply {
                setImageResource(res)
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            item.addView(label(text, 14f, activity.getColor(R.color.text_primary)), LinearLayout.LayoutParams(wrap, wrap).apply {
                marginStart = dp(10)
            })
            return item
        }

        menu.addView(row(if (desktop) "Vista: Escritorio" else "Vista: Movil", R.drawable.ic_br_desktop) {
            toggleMode()
        })
        menu.addView(row("Nueva pestaña", R.drawable.ic_br_plus) {
            newTab().web.loadUrl(SUPERPSX_HOME)
        })
        menu.addView(row("Cerrar navegador", R.drawable.ic_br_exit) {
            close()
        })

        val popup = android.widget.PopupWindow(
            menu,
            dp(210),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
        }
        popup.showAsDropDown(anchor, 0, dp(6), Gravity.END)
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false, gravity: Int = Gravity.CENTER_VERTICAL): TextView {
        return TextView(activity).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            this.gravity = gravity
            includeFontPadding = false
        }
    }

    private fun applyInsets(source: View, target: View) {
        source.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                target.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                target.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }
        source.requestApplyInsets()
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()

    private fun hostOf(url: String?): String {
        if (url.isNullOrBlank()) return "Nueva pestaña"
        return try {
            Uri.parse(url).host ?: url
        } catch (e: Exception) {
            url
        }
    }

    private fun flushCookies() {
        try {
            CookieManager.getInstance().flush()
        } catch (e: Exception) {
            // El WebView pudo destruirse antes; las cookies ya estan en el proceso.
        }
    }

    // ───────────────────────── Tipos internos ─────────────────────────

    private class Tab(val web: WebView) {
        var strip: LinearLayout? = null
        var titleView: TextView? = null
        var docUrl: String = "about:blank"
        var lastChainUrl: String = "about:blank"   // ultima pagina SuperPSX/MoCha vista en la pestaña
        var openerSuperpsx: Boolean = false
        var firstNavPending: Boolean = true
    }

    private class Download(
        val url: String,
        val referer: String?,
        val agent: String,
        val fromActive: Boolean,
        val chain: Boolean
    )

    companion object {
        const val SUPERPSX_HOME = "https://www.superpsx.com/"
        const val GUARD_TITLE = "Mocha solo entrega desde SuperPSX"
        const val GUARD_MESSAGE =
            "MoCha bloquea la descarga cuando el enlace se abre directamente.\n\n" +
                "Entra por la ficha del juego en SuperPSX: abre el navegador, busca el juego y sigue " +
                "la cadena SuperPSX -> pagina del juego -> MoCha -> verificacion -> Descargar."

        private const val MAX_TABS = 6

        fun isSuperpsxHost(url: String?): Boolean = ChainPolicy.isSuperpsxHost(url)

        fun isMochaHost(url: String?): Boolean = ChainPolicy.isMochaHost(url)

        /**
         * En las paginas de SuperPSX se quita target=_blank a los enlaces de la cadena y se
         * navega en la misma pestaña. SuperPSX responde con Referrer-Policy: same-origin y su
         * propio script marca los enlaces de descarga con referrerpolicy="origin"; por eso el
         * clic se reenvia al ancla real en vez de usar location.href, que aplicaria la politica
         * del documento y dejaria el Referer vacio hacia MoCha. No se fabrica ninguna cabecera:
         * solo viaja el origen superpsx.com que el sitio ya declara.
         */
        private const val RELAX_LINKS = """
            (function(){
              function chainLink(abs){
                return abs.indexOf('mocha.my')>=0 || abs.indexOf('superpsx.com')>=0 || abs.indexOf('/dll-')>=0;
              }
              function prep(a){
                if(!chainLink(a.href||'')) return;
                a.removeAttribute('target');
                if(!a.getAttribute('referrerpolicy')) a.setAttribute('referrerpolicy','origin');
              }
              function fix(){
                var as=document.querySelectorAll('a[href]');
                for(var i=0;i<as.length;i++){prep(as[i]);}
              }
              fix();
              if(!window.__pkgBridgeChain){
                window.__pkgBridgeChain=true;
                document.addEventListener('click',function(e){
                  var t=e.target;
                  while(t && t.tagName!=='A'){t=t.parentElement;}
                  if(!t) return;
                  if(!chainLink(t.href||'')) return;
                  if(window.__pkgBridgeGo){
                    e.stopImmediatePropagation();
                    return;
                  }
                  e.preventDefault();
                  e.stopImmediatePropagation();
                  prep(t);
                  window.__pkgBridgeGo=true;
                  try{t.click();}finally{window.__pkgBridgeGo=false;}
                },true);
                try{new MutationObserver(fix).observe(document.documentElement,{childList:true,subtree:true});}catch(err){}
              }
            })();
        """

        /** Vista de escritorio sin cambiar el User-Agent: 980 px de ancho, escalado a la pantalla. */
        private const val VIEWPORT_DESKTOP = """
            (function(){
              var m=document.querySelector('meta[name="viewport"]');
              if(!m){m=document.createElement('meta');m.setAttribute('name','viewport');(document.head||document.documentElement).appendChild(m);}
              m.setAttribute('content','width=980, user-scalable=yes');
            })();
        """

        private const val VIEWPORT_MOBILE = """
            (function(){
              var m=document.querySelector('meta[name="viewport"]');
              if(m){m.setAttribute('content','width=device-width, initial-scale=1');}
            })();
        """
    }
}
