package com.example.ps4pkgmanager

import java.net.URI

/**
 * Reglas de la cadena SuperPSX -> dll -> MoCha, sin dependencias de Android.
 *
 * MoCha solo entrega el archivo cuando la navegacion viene de la cadena real. Estas reglas
 * deciden que paginas pertenecen a la cadena y que Referer se manda al validar la descarga.
 * `ChainPolicyTest` las fija para que un cambio futuro no abra la puerta a un enlace directo
 * ni pierda el Referer real.
 */
object ChainPolicy {

    fun isSuperpsxHost(url: String?): Boolean {
        val host = host(url) ?: return false
        return host == "superpsx.com" || host.endsWith(".superpsx.com")
    }

    fun isMochaHost(url: String?): Boolean {
        val host = host(url) ?: return false
        return host == "mocha.my" || host.endsWith(".mocha.my")
    }

    /**
     * Referer real de una descarga capturada: la pagina de la cadena que la entrego. Si la
     * pestaña ya cambio de URL (un popup que solo inicia la descarga), se usa la ultima pagina
     * SuperPSX/MoCha vista. Devuelve null cuando no hay ninguna pagina de la cadena.
     */
    fun refererFor(docUrl: String?, lastChainUrl: String?): String? {
        val doc = useful(docUrl)
        if (doc != null && (isSuperpsxHost(doc) || isMochaHost(doc))) return doc
        val chain = useful(lastChainUrl)
        return chain ?: doc
    }

    private fun useful(url: String?): String? =
        url?.takeIf { it.isNotBlank() && it != "about:blank" }

    private fun host(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return try {
            URI(url).host?.lowercase()
        } catch (e: Exception) {
            null
        }
    }
}
