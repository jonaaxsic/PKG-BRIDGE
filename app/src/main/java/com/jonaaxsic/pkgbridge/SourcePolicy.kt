package com.jonaaxsic.pkgbridge

import java.net.URI
import java.net.URLDecoder

/**
 * Identifica la fuente de un PKG por la etiqueta del nombre o, si no hay etiqueta, por el host.
 * Sin dependencias de Android para poder probarla en la JVM.
 *
 * La etiqueta es una pista para el aviso al usuario: nunca autoriza saltarse `PkgNet.inspect`,
 * que decide por la firma binaria del archivo. `[SUPER-PSX]`/`[SUPERPSX]` identifica a SuperPSX y
 * `[PSPKG.com]`/`[PSPKG]` a PSPKG, aunque el archivo se sirva desde un CDN distinto.
 */
object SourcePolicy {

    const val SUPERPSX = "SuperPSX"
    const val PSPKG = "PSPKG"

    fun sourceFor(url: String?, fileName: String? = null): String? {
        val names = listOfNotNull(fileName, fileNameOf(url))
        for (name in names) {
            val tag = name.lowercase()
            if (tag.contains("[super-psx]") || tag.contains("[superpsx]")) return SUPERPSX
            if (tag.contains("[pspkg.com]") || tag.contains("[pspkg]")) return PSPKG
        }
        return when {
            ChainPolicy.isSuperpsxHost(url) -> SUPERPSX
            HomePagePolicy.isPspkgHost(url) -> PSPKG
            else -> null
        }
    }

    /** Ultimo segmento de la URL, decodificado: los servidores suelen percent-encodear `[` y `]`. */
    private fun fileNameOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return try {
            val path = URI(url).path ?: return null
            val raw = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return null
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            null
        }
    }
}
