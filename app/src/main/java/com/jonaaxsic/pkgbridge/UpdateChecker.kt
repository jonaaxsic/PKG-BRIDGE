package com.jonaaxsic.pkgbridge

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Ultima release publicada en GitHub, con el APK adjunto si existe. */
data class ReleaseInfo(
    val version: String,
    val tag: String,
    val title: String,
    val notes: String,
    val apkUrl: String?,
    val apkName: String,
    val size: Long,
    val publishedAt: String,
    val htmlUrl: String
)

/**
 * Consulta la release mas reciente del repositorio publico y compara versiones.
 * La comparacion es numerica por segmentos: 1.0.10 > 1.0.9.
 */
object UpdateChecker {

    const val OWNER = "jonaaxsic"
    const val REPO = "PKG-BRIDGE"
    const val API = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    const val RELEASES_URL = "https://github.com/$OWNER/$REPO/releases/latest"

    /**
     * Extrae la version numerica de un tag como `PKG-BRIDGE-V1.0.3`, `v1.0.3` o `1.0.3-rc1`.
     * El tag de este repositorio lleva el prefijo de la app, asi que no alcanza con removePrefix.
     */
    fun normalizeVersion(raw: String?): String =
        Regex("""(\d+(?:\.\d+)*)""").find(raw ?: "")?.groupValues?.get(1).orEmpty()

    fun isNewer(latest: String, current: String): Boolean {
        val a = normalizeVersion(latest).split('.').map { it.toIntOrNull() ?: 0 }
        val b = normalizeVersion(current).split('.').map { it.toIntOrNull() ?: 0 }
        val size = maxOf(a.size, b.size)
        for (i in 0 until size) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Solo se ofrece descarga si hay una version estrictamente nueva y un APK adjunto. */
    fun shouldOfferUpdate(current: String, latest: String?, hasApk: Boolean): Boolean =
        latest != null && hasApk && isNewer(latest, current)

    /** Una descarga guardada solo sirve mientras su version siga siendo mas nueva que la instalada. */
    fun shouldKeepDownload(current: String, downloadedVersion: String?): Boolean =
        downloadedVersion != null && isNewer(downloadedVersion, current)

    fun parse(json: String): ReleaseInfo? = try {
        val o = JSONObject(json)
        val tag = o.optString("tag_name")
        if (tag.isBlank()) {
            null
        } else {
            var apkUrl: String? = null
            var apkSize = 0L
            var apkName = ""
            val assets = o.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url")
                        apkSize = a.optLong("size")
                        apkName = name
                        break
                    }
                }
            }
            ReleaseInfo(
                version = normalizeVersion(tag),
                tag = tag,
                title = o.optString("name").ifBlank { tag },
                notes = o.optString("body").trim(),
                apkUrl = apkUrl?.takeIf { it.startsWith("http") },
                apkName = apkName,
                size = apkSize,
                publishedAt = o.optString("published_at"),
                htmlUrl = o.optString("html_url").ifBlank { RELEASES_URL }
            )
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Bloqueante: llamar desde un hilo de fondo. Los tiempos se pueden acortar para el chequeo
     * del arranque, que no debe retener el splash.
     */
    fun fetch(connectTimeoutMs: Int = 8000, readTimeoutMs: Int = 12000): ReleaseInfo? {
        var c: HttpURLConnection? = null
        return try {
            c = URL(API).openConnection() as HttpURLConnection
            c.connectTimeout = connectTimeoutMs
            c.readTimeout = readTimeoutMs
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "PKG-BRIDGE-Android")
            if (c.responseCode != 200) {
                null
            } else {
                val text = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parse(text)
            }
        } catch (e: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }
}

/**
 * Decide si el aviso flotante de actualizacion debe verse en el home. La X descarta solo la
 * version concreta: si mas adelante aparece otra, el aviso vuelve. Nunca tapa una transferencia
 * ni el navegador.
 */
object UpdateBarPolicy {

    fun shouldShow(
        current: String,
        latest: String?,
        hasApk: Boolean,
        dismissedVersion: String?,
        busy: Boolean
    ): Boolean {
        if (busy) return false
        if (!UpdateChecker.shouldOfferUpdate(current, latest, hasApk)) return false
        val latestKey = UpdateChecker.normalizeVersion(latest)
        val dismissedKey = UpdateChecker.normalizeVersion(dismissedVersion)
        return latestKey.isNotEmpty() && latestKey != dismissedKey
    }
}

/** Descarga e instala el APK de una release con DownloadManager (sin permisos de almacenamiento). */
object ReleaseDownloader {

    fun enqueue(context: Context, release: ReleaseInfo): Long? {
        val url = release.apkUrl ?: return null
        val name = release.apkName.ifBlank { "PKG-BRIDGE-V${release.version}.apk" }
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle("PKG BRIDGE")
            .setDescription("Descargando la última versión")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            // Directorio propio de la app: funciona en todas las versiones sin permiso de
            // almacenamiento. El instalador recibe el URI del propio DownloadManager.
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, name)
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
        } catch (e: Exception) {
            null
        }
    }

    fun status(context: Context, id: Long): Int? {
        if (id <= 0) return null
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                if (c != null && c.moveToFirst()) {
                    c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Porcentaje 0..100 de una descarga; 0 mientras no se conozca el tamano total. */
    fun progressPercent(done: Long, total: Long): Int {
        if (total <= 0L || done <= 0L) return 0
        val pct = done * 100.0 / total
        return pct.toInt().coerceIn(0, 100)
    }

    /** Progreso actual del DownloadManager, o null si la descarga no existe. */
    fun progress(context: Context, id: Long): Int? {
        if (id <= 0) return null
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
                if (c != null && c.moveToFirst()) {
                    val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    progressPercent(done, total)
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun install(context: Context, id: Long): Boolean {
        return try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val uri = dm.getUriForDownloadedFile(id) ?: return false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        try {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            // Si el fabricante no expone la pantalla, el instalador del sistema pedira el permiso.
        }
    }
}
