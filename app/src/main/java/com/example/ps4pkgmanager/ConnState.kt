package com.example.ps4pkgmanager

import android.content.Context
import java.net.ServerSocket

/**
 * Estado de conexión. Vive fuera de la Activity para sobrevivir a destrucción y recreación.
 * `Conn` se define en MainActivity.kt.
 */

object ConnState {

    @Volatile var conn: Conn = Conn.OFF
    @Volatile var host: String = ""
    @Volatile var relay: ServerSocket? = null
    @Volatile var resolved: Pkg? = null

    /** Última URL escrita en el formulario, para restaurarla al volver. */
    @Volatile var url: String = ""

    /** Cola de PKG pendientes (base -> update -> DLC), en orden. */
    @Volatile var queue: MutableList<String> = mutableListOf()

    private const val PREF = "conn_state"

    /** Guarda todo el estado. Se llama en onPause, que es el último punto fiable antes de irse. */
    fun persist(context: Context) {
        val p = resolved
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("host", if (conn == Conn.ON) host else "")
            .putString("url", url)
            .putString("queue", queue.joinToString("\n"))
            .putString("pkg_url", p?.url ?: "")
            .putString("pkg_origin", p?.origin ?: "")
            .putString("pkg_id", p?.id ?: "")
            .putLong("pkg_size", p?.size ?: 0L)
            .putString("pkg_type", p?.type ?: "")
            .putBoolean("pkg_patch", p?.patch ?: false)
            .putString("pkg_referer", p?.referer ?: "")
            .putString("pkg_ua", p?.ua ?: "")
            .apply()
    }

    /**
     * Restaura lo que se guardó. Devuelve true si había una conexión registrada: en ese caso la
     * Activity puede pintar "Conectado" sin volver a cargar el payload, y el servicio se encarga
     * de verificar que el puerto 12800 siga vivo.
     */
    fun restore(context: Context): Boolean {
        val s = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        url = s.getString("url", "") ?: ""
        queue = (s.getString("queue", "") ?: "")
            .split("\n").map { it.trim() }.filter { it.startsWith("http") }.toMutableList()
        val h = s.getString("host", "") ?: ""
        val pkgUrl = s.getString("pkg_url", "") ?: ""
        resolved = if (pkgUrl.isNotEmpty()) {
            Pkg(
                url = pkgUrl,
                origin = s.getString("pkg_origin", "") ?: "",
                id = s.getString("pkg_id", "") ?: "",
                size = s.getLong("pkg_size", 0L),
                type = s.getString("pkg_type", "") ?: "PS4GD",
                patch = s.getBoolean("pkg_patch", false),
                referer = s.getString("pkg_referer", "")?.takeIf { it.isNotEmpty() },
                ua = s.getString("pkg_ua", "")?.takeIf { it.isNotEmpty() }
            )
        } else null
        return if (h.isNotEmpty()) {
            host = h
            conn = Conn.ON
            true
        } else {
            false
        }
    }

    /** Limpia la conexión (el usuario tocó Desconectar). No debe usarse al destruir la Activity. */
    fun clear() {
        conn = Conn.OFF
        host = ""
        relay?.close()
        relay = null
    }
}
