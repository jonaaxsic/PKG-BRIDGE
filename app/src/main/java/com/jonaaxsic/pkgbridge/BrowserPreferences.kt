package com.jonaaxsic.pkgbridge

import android.content.Context

/**
 * Preferencias del navegador. La pagina de inicio es una preferencia del usuario, no una URL
 * codificada en el flujo de descargas. Se guarda normalizada y validada.
 */
class BrowserPreferences(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    var homePage: String
        get() = prefs.getString(KEY_HOME, null)
            ?.takeIf { HomePagePolicy.isUsable(it) }
            ?: HomePagePolicy.DEFAULT_HOME
        set(value) {
            val normalized = HomePagePolicy.normalize(value) ?: return
            prefs.edit().putString(KEY_HOME, normalized).apply()
        }

    fun resetHome() {
        prefs.edit().putString(KEY_HOME, HomePagePolicy.DEFAULT_HOME).apply()
    }

    companion object {
        private const val PREF_NAME = "browser_prefs"
        private const val KEY_HOME = "home_page_url"
    }
}
