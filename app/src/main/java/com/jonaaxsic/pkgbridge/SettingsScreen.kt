package com.jonaaxsic.pkgbridge

import android.app.Activity
import android.app.Dialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView

/**
 * Pantalla de Configuracion superpuesta al home: comprobacion, descarga e instalacion de la
 * ultima release publicada en GitHub. La pagina de inicio del navegador se edita desde el
 * menu del propio navegador.
 */
class SettingsScreen(
    private val activity: Activity,
    private val view: View,
    private val prefs: BrowserPreferences,
    private val onMessage: (String) -> Unit
) {

    private val updatePrefs = activity.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private lateinit var tvHomeValue: TextView
    private lateinit var tvUpdateStatus: TextView
    private lateinit var btnUpdateAction: View
    private lateinit var tvUpdateAction: TextView
    private lateinit var tvAboutVersion: TextView

    private var release: ReleaseInfo? = null
    private var checking = false
    private var downloadId = -1L
    private var receiver: BroadcastReceiver? = null

    val isOpen: Boolean get() = view.visibility == View.VISIBLE

    init {
        tvHomeValue = view.findViewById(R.id.tvHomeValue)
        tvUpdateStatus = view.findViewById(R.id.tvUpdateStatus)
        btnUpdateAction = view.findViewById(R.id.btnUpdateAction)
        tvUpdateAction = view.findViewById(R.id.tvUpdateAction)
        tvAboutVersion = view.findViewById(R.id.tvAboutVersion)

        view.findViewById<View>(R.id.btnSettingsBack).setOnClickListener { close() }
        view.findViewById<View>(R.id.rowHomePage).setOnClickListener { editHome() }
        view.findViewById<View>(R.id.rowUpdates).setOnClickListener { check(manual = true) }
        view.findViewById<View>(R.id.rowAbout).setOnClickListener { showAbout() }
        view.findViewById<View>(R.id.rowCredits).setOnClickListener { showCredits() }
        view.findViewById<View>(R.id.rowLicenses).setOnClickListener { showLicenses() }
        btnUpdateAction.setOnClickListener { primaryAction() }

        tvAboutVersion.text = "Versión ${versionName()}"
        refreshHome()

        downloadId = updatePrefs.getLong("downloadId", -1L)
        val downloadedVersion = updatePrefs.getString("downloadVersion", null)
        if (!UpdateChecker.shouldKeepDownload(versionName(), downloadedVersion)) {
            // Descarga vieja o de una version ya instalada: no debe quedar un "Instalar" fantasma.
            clearDownload()
        } else if (downloadId > 0) {
            registerReceiver()
        }
    }

    fun open() {
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(170).start()
        refreshHome()
        refreshDownload()
        if (release == null && !checking) check(manual = false)
    }

    fun close() {
        view.visibility = View.GONE
    }

    fun destroy() {
        unregisterReceiver()
    }

    private fun versionName(): String =
        try {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }

    private fun refreshHome() {
        tvHomeValue.text = prefs.homePage
    }

    // ───────────────────────── Actualizaciones ─────────────────────────

    private fun check(manual: Boolean) {
        if (checking) return
        checking = true
        tvUpdateStatus.text = "Buscando actualizaciones…"
        Thread {
            val result = UpdateChecker.fetch()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                checking = false
                if (result == null) {
                    tvUpdateStatus.text = "No se pudo consultar. Revisá tu conexión."
                    if (manual) onMessage("No se pudo consultar la última versión. Probá de nuevo.")
                } else {
                    release = result
                    updatePrefs.edit()
                        .putLong("lastCheck", System.currentTimeMillis())
                        .putString("latestVersion", result.version)
                        .apply()
                    syncDownloadWith(result)
                    renderRelease(result)
                }
            }
        }.start()
    }

    /** Una descarga solo sirve para la release que se esta consultando ahora. */
    private fun syncDownloadWith(info: ReleaseInfo) {
        val saved = updatePrefs.getString("downloadVersion", null)
        if (downloadId > 0 && saved != info.version) clearDownload()
    }

    private fun renderRelease(info: ReleaseInfo) {
        val current = versionName()
        val newer = UpdateChecker.isNewer(info.version, current)
        tvUpdateStatus.text = if (newer) {
            "Nueva versión ${info.version} disponible"
        } else {
            "Estás al día (V$current)"
        }

        // Sin version nueva (o sin APK) no hay boton: no queda una card de actualizacion vacia.
        if (!UpdateChecker.shouldOfferUpdate(current, info.version, info.apkUrl != null)) {
            btnUpdateAction.visibility = View.GONE
            clearDownload()
            return
        }
        btnUpdateAction.visibility = View.VISIBLE
        tvUpdateAction.text = "Descargar V${info.version}"
        refreshDownload()
    }

    private fun primaryAction() {
        val info = release ?: return
        val current = versionName()
        if (!UpdateChecker.shouldOfferUpdate(current, info.version, info.apkUrl != null)) return

        when (ReleaseDownloader.status(activity, downloadId)) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                install()
                return
            }
            DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING -> {
                onMessage("La descarga ya está en curso. Revisá la notificación.")
                return
            }
            DownloadManager.STATUS_FAILED -> clearDownload()
            else -> Unit
        }

        val id = ReleaseDownloader.enqueue(activity, info)
        if (id == null) {
            onMessage("No se pudo iniciar la descarga. Probá de nuevo en unos minutos.")
            return
        }
        downloadId = id
        updatePrefs.edit()
            .putLong("downloadId", id)
            .putString("downloadVersion", info.version)
            .apply()
        tvUpdateStatus.text = "Descargando V${info.version}…"
        tvUpdateAction.text = "Descargando…"
        onMessage("Descarga iniciada. Al terminar, tocá Instalar en Configuración.")
        registerReceiver()
    }

    private fun install() {
        if (!ReleaseDownloader.canInstall(activity)) {
            onMessage("Habilitá \"Instalar apps desconocidas\" para PKG BRIDGE y volvé a tocar Instalar.")
            ReleaseDownloader.openInstallPermission(activity)
            return
        }
        if (!ReleaseDownloader.install(activity, downloadId)) {
            onMessage("No se pudo abrir el instalador. Buscá el APK en Descargas.")
        }
    }

    private fun refreshDownload() {
        val info = release ?: return
        if (!UpdateChecker.shouldOfferUpdate(versionName(), info.version, info.apkUrl != null)) {
            btnUpdateAction.visibility = View.GONE
            return
        }
        if (downloadId <= 0) {
            btnUpdateAction.visibility = View.VISIBLE
            tvUpdateAction.text = "Descargar V${info.version}"
            return
        }
        when (ReleaseDownloader.status(activity, downloadId)) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                tvUpdateStatus.text = "Actualización descargada."
                tvUpdateAction.text = "Instalar"
                btnUpdateAction.visibility = View.VISIBLE
            }
            DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING -> {
                tvUpdateStatus.text = "Descargando V${info.version}…"
                tvUpdateAction.text = "Descargando…"
                btnUpdateAction.visibility = View.VISIBLE
            }
            DownloadManager.STATUS_FAILED, null -> {
                clearDownload()
                tvUpdateStatus.text = "La descarga no se completó. Reintentá."
                btnUpdateAction.visibility = View.VISIBLE
                tvUpdateAction.text = "Descargar V${info.version}"
            }
            else -> Unit
        }
    }

    private fun clearDownload() {
        downloadId = -1L
        updatePrefs.edit()
            .remove("downloadId")
            .remove("downloadVersion")
            .apply()
        btnUpdateAction.visibility = View.GONE
    }

    private fun registerReceiver() {
        unregisterReceiver()
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null || intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return
                refreshDownload()
                if (ReleaseDownloader.status(activity, downloadId) == DownloadManager.STATUS_SUCCESSFUL) {
                    onMessage("Descarga completa. Tocá Instalar para actualizar PKG Bridge.")
                }
            }
        }
        receiver = r
        try {
            val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
            if (Build.VERSION.SDK_INT >= 33) {
                activity.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                activity.registerReceiver(r, filter)
            }
        } catch (e: Exception) {
            receiver = null
        }
    }

    private fun unregisterReceiver() {
        val r = receiver ?: return
        receiver = null
        try {
            activity.unregisterReceiver(r)
        } catch (e: Exception) {
            // Ya estaba desregistrado.
        }
    }

    // ───────────────────────── Información ─────────────────────────

    private fun showAbout() {
        showAppDialog(
            context = activity,
            title = "Acerca de PKG Bridge",
            messageLines = listOf(
                "Versión ${versionName()}",
                "Puente entre tu Android y tu PS4 para enviar archivos PKG por la red local.",
                "El navegador integrado detecta los enlaces PKG y los envía al PayLoader de la consola."
            ),
            positiveLabel = "Cerrar",
            negativeLabel = null,
            iconRes = R.drawable.ic_info
        )
    }

    private fun showCredits() {
        showAppDialog(
            context = activity,
            title = "Créditos",
            messageLines = listOf(
                "PKG Bridge fue creada por jonaaxsic.",
                "Agradecimiento especial a SuperPSX por el catálogo y los enlaces de juegos de PS4.",
                "GoldHEN y PayLoader hacen posible la recepción de los PKG en la consola."
            ),
            positiveLabel = "Cerrar",
            negativeLabel = null,
            iconRes = R.drawable.ic_heart
        )
    }

    private fun showLicenses() {
        showAppDialog(
            context = activity,
            title = "Licencias",
            messageLines = listOf(
                "PKG Bridge usa Android y la biblioteca estándar de Kotlin.",
                "JUnit 4 (Eclipse Public License 1.0) solo se usa en las pruebas; no se incluye en el APK.",
                "rpi_payload.bin: origen y licencia sin verificar. Consulta docs/PAYLOAD-PROVENANCE.md en el repositorio."
            ),
            positiveLabel = "Cerrar",
            negativeLabel = null,
            iconRes = R.drawable.ic_document
        )
    }

    // ───────────────────────── Pagina de inicio ─────────────────────────

    private fun editHome() {
        val dialogRoot = LayoutInflater.from(activity).inflate(R.layout.dialog_edit_home, null)
        val input = dialogRoot.findViewById<EditText>(R.id.dhInput)
        input.setText(prefs.homePage)
        input.setSelection(input.text.length)

        val dialog = Dialog(activity)
        dialog.setContentView(dialogRoot)
        val window = dialog.window
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window?.setGravity(Gravity.BOTTOM)
        window?.setDimAmount(0.6f)
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)

        dialogRoot.findViewById<View>(R.id.dhCancel).setOnClickListener { dialog.dismiss() }
        dialogRoot.findViewById<View>(R.id.dhSave).setOnClickListener {
            val normalized = HomePagePolicy.normalize(input.text.toString())
            if (normalized == null || !HomePagePolicy.isUsable(normalized)) {
                input.error = "Dirección no válida. Ejemplo: superpsx.com"
                return@setOnClickListener
            }
            prefs.homePage = normalized
            refreshHome()
            onMessage("Página de inicio actualizada.")
            dialog.dismiss()
        }
        dialog.show()
        input.requestFocus()
    }
}
