package com.jonaaxsic.pkgbridge

import java.net.URI
import java.net.URLEncoder

/**
 * Reglas de la pagina de inicio del navegador, sin dependencias de Android para poder probarlas
 * en la JVM. La preferencia se guarda en `BrowserPreferences`; este objeto solo normaliza,
 * valida y construye la busqueda.
 */
object HomePagePolicy {

    const val DEFAULT_HOME = "https://www.superpsx.com/"
    const val GOOGLE_HOME = "https://www.google.com/"

    fun normalize(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        val withScheme = when {
            text.startsWith("http://") || text.startsWith("https://") -> text
            else -> "https://$text"
        }
        return try {
            val uri = URI(withScheme)
            if (uri.host.isNullOrBlank()) null else withScheme
        } catch (e: Exception) {
            null
        }
    }

    fun isUsable(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return normalize(url) != null
    }

    /**
     * Convierte texto escrito en la barra de direcciones en una URL. Si no parece una URL,
     * busca con el mismo proveedor de la pagina de inicio (Google o SuperPSX).
     */
    fun searchUrl(homePage: String, raw: String): String {
        val text = raw.trim()
        if (text.startsWith("http://") || text.startsWith("https://")) return text
        if (text.contains(" ") || !text.contains(".")) {
            val encoded = URLEncoder.encode(text, "UTF-8")
            return if (isGoogle(homePage)) {
                "https://www.google.com/search?q=$encoded"
            } else {
                DEFAULT_HOME + "?s=" + encoded
            }
        }
        return "https://$text"
    }

    fun isGoogle(url: String?): Boolean {
        val host = try {
            url?.let { URI(it).host?.lowercase() }
        } catch (e: Exception) {
            null
        } ?: return false
        return host == "google.com" || host.endsWith(".google.com")
    }
}
