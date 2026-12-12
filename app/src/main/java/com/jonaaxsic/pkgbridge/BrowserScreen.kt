package com.jonaaxsic.pkgbridge

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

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
    private val homeUrl: () -> String,
    private val onHomeChange: (String) -> Unit,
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
    private var currentDialog: Dialog? = null

    private lateinit var tabCounter: TextView
    private lateinit var counterBox: FrameLayout
    private lateinit var switcher: FrameLayout
    private lateinit var tabGrid: LinearLayout
    private lateinit var switcherCount: TextView
    private var switcherOpen = false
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
        val tab = newTab(withHome = false)
        refreshConn()
        note(
            "Navega libremente: SuperPSX, Google o cualquier pagina. La descarga se captura igual.",
            false
        )
        if (isMochaHost(initialUrl)) {
            tab.web.loadUrl(SUPERPSX_HOME)
            guard()
        } else {
            tab.web.loadUrl(initialUrl.ifBlank { homeUrl() })
        }
    }

    /** Navega en la pestaña activa; se usa cuando el navegador ya esta abierto. */
    fun load(url: String) {
        if (!isOpen) return
        if (isMochaHost(url)) {
            guard()
            return
        }
        (active ?: newTab(withHome = false)).web.loadUrl(url)
    }

    /** Devuelve true si el boton Atras fue consumido por el navegador. */
    fun handleBack(): Boolean {
        if (!isOpen) return false
        if (switcherOpen) {
            hideTabSwitcher()
            return true
        }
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
        switcherOpen = false
        currentDialog?.dismiss()
        currentDialog = null
        flushCookies()
        destroyTabs()
        screen = null
        activity.setContentView(mainRoot)
    }

    /** Cierra la pantalla sin tocar la vista principal; se usa desde onDestroy. */
    fun destroy() {
        if (closed) return
        closed = true
        switcherOpen = false
        currentDialog?.dismiss()
        currentDialog = null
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
            (statusView.parent as? View)?.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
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
        // La banda se muestra solo si hay un mensaje activo o una transferencia/progreso.
        val statusParent = connPill.parent as? View
        if (state == Conn.ON && statusView.text.isBlank()) statusParent?.visibility = View.GONE
    }

    // ───────────────────────── Construccion de la pantalla ─────────────────────────

    private fun buildUi() {
        val ctx = activity
        val root = FrameLayout(ctx).apply { setBackgroundColor(ctx.getColor(R.color.br_surface_bar)) }
        screen = root

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(match, match))

        // Barra unica tipo Chrome movil: Inicio, direccion, nueva pestaña, contador y menu.
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(6), dp(6))
            setBackgroundColor(ctx.getColor(R.color.br_surface_bar))
        }

        val btnHome = iconGlyph(R.drawable.ic_br_home) {
            (active ?: newTab()).web.loadUrl(homeUrl())
        }.apply {
            contentDescription = "Inicio"
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        top.addView(btnHome, LinearLayout.LayoutParams(dp(40), dp(40)))

        // La direccion ocupa el centro y es la unica barra de URL del navegador.
        val addressPill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            setBackgroundResource(R.drawable.bg_br_address)
        }
        addressPill.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_br_lock)
            contentDescription = null
        }, LinearLayout.LayoutParams(dp(14), dp(14)))

        address = EditText(ctx).apply {
            setSingleLine(true)
            textSize = 14f
            setTextColor(ctx.getColor(R.color.text_primary))
            setHintTextColor(ctx.getColor(R.color.br_hint))
            hint = "Buscar o ingresar URL"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            background = null
            setPadding(dp(6), 0, dp(6), 0)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) {
                    navigateFromAddress()
                    true
                } else {
                    false
                }
            }
        }
        addressPill.addView(address, LinearLayout.LayoutParams(0, match, 1f))

        reloadBtn = iconGlyph(R.drawable.ic_br_refresh) { reloadOrStop() }.apply {
            contentDescription = "Recargar"
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        addressPill.addView(reloadBtn, LinearLayout.LayoutParams(dp(36), dp(36)))

        top.addView(addressPill, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
            marginStart = dp(4)
            marginEnd = dp(6)
        })

        val btnPlus = iconGlyph(R.drawable.ic_br_plus) {
            newTab()
        }.apply {
            contentDescription = "Nueva pestaña"
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        top.addView(btnPlus, LinearLayout.LayoutParams(dp(38), dp(38)))

        // El contador abre el selector; la caja de 40 dp amplia el area de toque.
        tabCounter = label("1", 12f, ctx.getColor(R.color.br_icon), true, Gravity.CENTER).apply {
            setBackgroundResource(R.drawable.bg_br_counter)
            isClickable = false
        }
        counterBox = FrameLayout(ctx).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Pestañas: 1"
            setOnClickListener { showTabSwitcher() }
        }
        counterBox.addView(tabCounter, FrameLayout.LayoutParams(dp(30), dp(30)).apply {
            gravity = Gravity.CENTER
        })
        top.addView(counterBox, LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            marginStart = dp(2)
        })

        val btnMore = iconGlyph(R.drawable.ic_br_more) {
            showBrowserMenu(top)
        }.apply {
            contentDescription = "Mas opciones"
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        top.addView(btnMore, LinearLayout.LayoutParams(dp(36), dp(36)))

        column.addView(top, LinearLayout.LayoutParams(match, wrap))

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
            setPadding(dp(10), dp(4), dp(10), dp(4))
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

        // Barra inferior flotante eliminada: no pertenece al navegador ni aporta navegación aquí.

        // Selector de pestañas: overlay sobre toda la pantalla.
        switcher = buildTabSwitcher(ctx)
        root.addView(switcher, FrameLayout.LayoutParams(match, match))

        applyInsets(root, column, switcher)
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

    private fun normalizeInput(raw: String): String = HomePagePolicy.searchUrl(homeUrl(), raw)

    // ───────────────────────── Pestañas ─────────────────────────

    private fun newTab(withHome: Boolean = true): Tab {
        if (tabs.size >= MAX_TABS) {
            val victim = tabs.firstOrNull { it !== active } ?: tabs.firstOrNull()
            victim?.let { closeTab(it) }
        }
        val web = WebView(activity)
        val tab = Tab(web)
        web.tag = tab
        configure(web)
        tabs.add(tab)
        content.addView(web, FrameLayout.LayoutParams(match, match))
        select(tab)
        updateTabCounter()
        if (switcherOpen) rebuildTabGrid()
        if (withHome) web.loadUrl(homeUrl())
        return tab
    }

    private fun select(tab: Tab) {
        active = tab
        tabs.forEach {
            // INVISIBLE conserva el layout para poder tomar la miniatura del selector.
            it.web.visibility = if (it === tab) View.VISIBLE else View.INVISIBLE
        }
        syncAddress(tab.docUrl)
        refreshConn()
        if (switcherOpen) rebuildTabGrid()
    }

    private fun closeTab(tab: Tab) {
        if (!tabs.remove(tab)) return
        content.removeView(tab.web)
        tab.web.stopLoading()
        tab.web.destroy()
        tab.thumb?.recycle()
        tab.thumb = null
        if (active === tab) {
            active = null
            val next = tabs.lastOrNull()
            if (next != null) select(next) else close()
        }
        updateTabCounter()
        if (switcherOpen && isOpen) rebuildTabGrid()
    }

    private fun destroyTabs() {
        if (::content.isInitialized) content.removeAllViews()
        if (::tabGrid.isInitialized) tabGrid.removeAllViews()
        tabs.forEach {
            it.thumb?.recycle()
            it.thumb = null
            it.web.stopLoading()
            it.web.destroy()
        }
        tabs.clear()
        active = null
        switcherOpen = false
    }

    private fun updateTabCounter() {
        val count = tabs.size.toString()
        if (::tabCounter.isInitialized) tabCounter.text = count
        if (::counterBox.isInitialized) counterBox.contentDescription = "Pestañas: $count"
        if (::switcherCount.isInitialized) switcherCount.text = count
    }

    // ───────────────────────── Selector de pestañas ─────────────────────────

    private fun buildTabSwitcher(ctx: Context): FrameLayout {
        val overlay = FrameLayout(ctx).apply {
            setBackgroundColor(ctx.getColor(R.color.br_bg))
            visibility = View.GONE
            isClickable = true
        }
        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(8), dp(8))
        }

        val addBtn = FrameLayout(ctx).apply {
            setBackgroundResource(R.drawable.bg_br_newtab)
            isClickable = true
            isFocusable = true
            contentDescription = "Nueva pestaña"
            setOnClickListener {
                newTab()
                hideTabSwitcher()
            }
        }
        addBtn.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_br_plus)
            contentDescription = null
        }, FrameLayout.LayoutParams(dp(20), dp(20)).apply { gravity = Gravity.CENTER })
        header.addView(addBtn, LinearLayout.LayoutParams(dp(44), dp(44)))

        header.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))

        val countPill = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            setBackgroundResource(R.drawable.bg_br_counter)
            isClickable = true
            isFocusable = true
            contentDescription = "Cerrar selector de pestañas"
            setOnClickListener { hideTabSwitcher() }
        }
        switcherCount = label("1", 13f, ctx.getColor(R.color.br_icon), true, Gravity.CENTER).apply {
            isClickable = false
        }
        countPill.addView(switcherCount, LinearLayout.LayoutParams(wrap, wrap))
        countPill.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_br_grid)
            contentDescription = null
        }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(6) })
        header.addView(countPill, LinearLayout.LayoutParams(wrap, dp(32)).apply { marginStart = dp(8) })

        header.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))

        val btnMore = iconGlyph(R.drawable.ic_br_more) {
            showBrowserMenu(header)
        }.apply {
            contentDescription = "Mas opciones"
            setPadding(dp(9), dp(9), dp(9), dp(9))
        }
        header.addView(btnMore, LinearLayout.LayoutParams(dp(36), dp(36)))

        val scroll = ScrollView(ctx).apply {
            isFillViewport = false
            clipToPadding = false
            setPadding(dp(10), dp(2), dp(10), dp(12))
        }
        tabGrid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(tabGrid, LinearLayout.LayoutParams(match, wrap))

        column.addView(header, LinearLayout.LayoutParams(match, wrap))
        column.addView(scroll, LinearLayout.LayoutParams(match, 0, 1f))
        overlay.addView(column, FrameLayout.LayoutParams(match, match))
        return overlay
    }

    private fun showTabSwitcher() {
        if (!isOpen || !::switcher.isInitialized) return
        active?.let { captureThumb(it) }
        switcherOpen = true
        rebuildTabGrid()
        switcher.visibility = View.VISIBLE
        address.clearFocus()
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(address.windowToken, 0)
    }

    private fun hideTabSwitcher() {
        if (!::switcher.isInitialized) return
        switcherOpen = false
        switcher.visibility = View.GONE
        address.clearFocus()
        syncAddress(active?.docUrl ?: "about:blank")
    }

    private fun rebuildTabGrid() {
        if (!::tabGrid.isInitialized) return
        tabGrid.removeAllViews()
        val gap = dp(10)
        var row: LinearLayout? = null
        tabs.forEachIndexed { index, tab ->
            if (index % 2 == 0) {
                row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                tabGrid.addView(row, LinearLayout.LayoutParams(match, wrap).apply {
                    if (index > 0) topMargin = gap
                })
            }
            val card = buildTabCard(tab)
            if (index % 2 == 0) {
                row?.addView(card, LinearLayout.LayoutParams(0, dp(260), 1f).apply {
                    marginEnd = gap / 2
                })
            } else {
                row?.addView(card, LinearLayout.LayoutParams(0, dp(260), 1f).apply {
                    marginStart = gap / 2
                })
            }
        }
        if (tabs.size % 2 == 1) {
            row?.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f).apply {
                marginStart = gap / 2
            })
        }
        updateTabCounter()
    }

    private fun buildTabCard(tab: Tab): View {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundResource(if (tab === active) R.drawable.bg_br_card_active else R.drawable.bg_br_card)
            isClickable = true
            isFocusable = true
            contentDescription = tab.title
            setOnClickListener {
                select(tab)
                hideTabSwitcher()
            }
        }

        val titleRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = label(tab.title, 12f, activity.getColor(R.color.text_primary), true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleRow.addView(title, LinearLayout.LayoutParams(0, wrap, 1f))
        val close = ImageView(activity).apply {
            setImageResource(R.drawable.ic_br_close)
            contentDescription = "Cerrar pestaña"
            isClickable = true
            isFocusable = true
            setPadding(dp(5), dp(5), dp(5), dp(5))
            setOnClickListener { closeTab(tab) }
        }
        titleRow.addView(close, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(4) })
        card.addView(titleRow, LinearLayout.LayoutParams(match, wrap))

        val previewBox = FrameLayout(activity).apply {
            setBackgroundColor(activity.getColor(R.color.br_surface))
        }
        val thumb = tab.thumb
        if (thumb != null) {
            previewBox.addView(ImageView(activity).apply {
                setImageBitmap(thumb)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, FrameLayout.LayoutParams(match, match))
        } else {
            previewBox.addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_br_cloud_download)
                alpha = 0.35f
                contentDescription = null
            }, FrameLayout.LayoutParams(dp(28), dp(28)).apply { gravity = Gravity.CENTER })
        }
        card.addView(previewBox, LinearLayout.LayoutParams(match, 0, 1f).apply { topMargin = dp(6) })

        return card
    }

    /** Miniatura de la pestaña para el selector; si el WebView no puede dibujarse, no hay miniatura. */
    private fun captureThumb(tab: Tab) {
        val web = tab.web
        val w = web.width
        val h = web.height
        if (w <= 0 || h <= 0) return
        val scale = 0.4f
        val bw = (w * scale).toInt().coerceAtLeast(1)
        val bh = (h * scale).toInt().coerceAtLeast(1)
        try {
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.scale(scale, scale)
            web.draw(canvas)
            if ((bmp.getPixel(bw / 2, bh / 2) ushr 24) == 0) {
                bmp.recycle()
                return
            }
            tab.thumb?.recycle()
            tab.thumb = bmp
        } catch (e: Throwable) {
            // La miniatura es opcional; sin ella la tarjeta muestra el titulo y el icono.
        }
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
                    if (!url.isNullOrEmpty() && url != "about:blank") {
                        view.postDelayed({
                            if (!closed && tab === active) {
                                captureThumb(tab)
                                if (switcherOpen) rebuildTabGrid()
                            }
                        }, 350)
                    }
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
                val opener = view.tag as? Tab
                val tab = newTab(withHome = false)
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
                tab.title = (title ?: hostOf(tab.docUrl)).take(80)
                if (switcherOpen) rebuildTabGrid()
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
                    note("PKG detectado: ${pkg.id} (modo ${if (pkg.mode == TransferMode.DIRECT) "directo" else "Relay"})", false)
                    showPkgDialog(pkg)
                }.onFailure { e ->
                    if (download.chain || download.fromActive) {
                        val text = if (e is NeedsBrowser) {
                            "La pagina todavia pide verificacion. Marca la casilla \"Verifique que es un ser humano\", " +
                                "espera a que el boton quede habilitado y recien ahi toca Descargar."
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
        // Un solo diálogo visible: si la cadena detecta otro PKG, reemplaza al anterior en vez
        // de apilar ventanas que bloquean el navegador.
        currentDialog?.dismiss()
        currentDialog = showAppDialog(
            context = activity,
            title = "PKG listo para la PS4",
            messageLines = listOf(
                "PKG listo: ${pkg.id} (${mb} MB)",
                PkgNet.modeNotice(pkg.mode)
            ),
            positiveLabel = "Enviar a PS4",
            negativeLabel = "Seguir navegando",
            onPositive = {
                note("PKG listo: ${pkg.id} (modo ${if (pkg.mode == TransferMode.DIRECT) "directo" else "Relay"})", false)
                onPkg(pkg)
            },
            onNegative = { processNext() },
            onCancel = { processNext() }
        )
    }

    private fun guard() {
        if (closed || activity.isFinishing) return
        active?.let { syncAddress(it.docUrl) }
        currentDialog?.dismiss()
        currentDialog = showAppDialog(
            context = activity,
            title = GUARD_TITLE,
            messageLines = listOf(GUARD_MESSAGE),
            positiveLabel = "Abrir SuperPSX",
            negativeLabel = "Cancelar",
            onPositive = { (active ?: newTab(withHome = false)).web.loadUrl(SUPERPSX_HOME) },
            onNegative = null,
            onCancel = null
        )
    }

    private fun applyViewport(web: WebView) {
        if (closed) return
        web.evaluateJavascript(if (desktop) VIEWPORT_DESKTOP else VIEWPORT_MOBILE, null)
    }

    private fun syncAddress(url: String) {
        if (!::address.isInitialized || address.hasFocus()) return
        address.setText(if (url == "about:blank") "" else url)
    }

    // ───────────────────────── Utilidades de vista ─────────────────────────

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

        menu.addView(row("Inicio", R.drawable.ic_br_home) {
            (active ?: newTab()).web.loadUrl(homeUrl())
        })
        menu.addView(row("Página de inicio…", R.drawable.ic_br_star) {
            homeConfigDialog()
        })
        menu.addView(row(if (desktop) "Vista: Escritorio" else "Vista: Movil", R.drawable.ic_br_desktop) {
            toggleMode()
        })
        menu.addView(row("Nueva pestaña", R.drawable.ic_br_plus) {
            newTab()
            hideTabSwitcher()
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

    /** Configuración de la página de inicio: URL propia, Google, página actual o SuperPSX. */
    private fun homeConfigDialog() {
        if (closed || activity.isFinishing) return
        currentDialog?.dismiss()
        val options = arrayOf(
            "Escribir una URL personalizada",
            "Usar Google",
            "Usar la página actual",
            "Restaurar SuperPSX"
        )
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Página de inicio")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> editHomeUrl()
                    1 -> setHome(HomePagePolicy.GOOGLE_HOME)
                    2 -> setHome(active?.docUrl)
                    else -> setHome(HomePagePolicy.DEFAULT_HOME)
                }
            }
            .setNegativeButton("Cancelar", null)
            .create()
        dialog.show()
        currentDialog = dialog
    }

    private fun editHomeUrl() {
        if (closed || activity.isFinishing) return
        currentDialog?.dismiss()
        val input = EditText(activity).apply {
            setText(homeUrl())
            setSelection(text.length)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(activity.getColor(R.color.text_primary))
            setHintTextColor(activity.getColor(R.color.br_hint))
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Página de inicio personalizada")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ -> setHome(input.text.toString()) }
            .setNegativeButton("Cancelar", null)
            .create()
        dialog.show()
        currentDialog = dialog
    }

    private fun setHome(raw: String?) {
        if (raw.isNullOrBlank() || raw == "about:blank") {
            note("No se puede usar esa página como inicio.", true)
            return
        }
        val normalized = HomePagePolicy.normalize(raw)
        if (normalized == null) {
            note("URL no válida. Usa por ejemplo https://www.superpsx.com/", true)
            return
        }
        onHomeChange(normalized)
        note("Página de inicio: $normalized", false)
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

    private fun applyInsets(source: View, target: View, overlay: View? = null) {
        source.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                target.setPadding(i.left, i.top, i.right, i.bottom)
                overlay?.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                target.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
                @Suppress("DEPRECATION")
                overlay?.setPadding(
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
        var title: String = "Nueva pestaña"
        var thumb: Bitmap? = null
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
