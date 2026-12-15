package com.jonaaxsic.pkgbridge

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Última tarea enviada a una PS4, identificada por host + content_id + tamaño. */
class TaskRecord(
    val key: String,
    @Volatile var status: String,
    @Volatile var taskId: Int,
    @Volatile var updatedAt: Long,
    /** true si la PS4 la descarga con el enlace directo (no depende del puente). */
    @Volatile var direct: Boolean
)

/**
 * Estado de conexión. Vive fuera de la Activity para sobrevivir a destrucción y recreación.
 * `Conn` se define en MainActivity.kt.
 */

object ConnState {

    @Volatile var conn: Conn = Conn.OFF
    @Volatile var host: String = ""
    @Volatile var relaySession: RelayServer? = null
    @Volatile var resolved: Pkg? = null

    /** Última URL escrita en el formulario, para restaurarla al volver. */
    @Volatile var url: String = ""

    /**
     * true si el puerto 12800 respondió la última comprobación. En un proceso nuevo arranca en
     * false y la comprobación pasiva lo actualiza al volver a la app. Nunca cierra la conexión
     * por sí sola.
     */
    @Volatile var verified: Boolean = false

    /** Cola de PKG pendientes (base -> update -> DLC), en orden. Segura entre hilos. */
    @Volatile var queue: MutableList<String> = CopyOnWriteArrayList()

    /** Tareas enviadas a la PS4, para no repetir el mismo install. */
    val tasks: MutableMap<String, TaskRecord> = ConcurrentHashMap()

    fun taskKey(host: String, id: String, size: Long): String = "$host/$id/$size"

    fun markTask(key: String, status: String, taskId: Int = 0, direct: Boolean? = null) {
        val previous = tasks[key]
        val id = if (taskId != 0) taskId else (previous?.taskId ?: 0)
        tasks[key] = TaskRecord(
            key,
            status,
            id,
            System.currentTimeMillis(),
            direct ?: previous?.direct ?: false
        )
    }

    fun task(key: String): TaskRecord? = tasks[key]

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
            .putLong("pkg_expires", p?.expiresAtSec ?: 0L)
            .putString("pkg_warn", p?.hostWarning ?: "")
            .putString("tasks", tasks.values.joinToString("\n") { "${it.key}|${it.status}|${it.taskId}|${it.updatedAt}|${if (it.direct) 1 else 0}" })
            .apply()
    }

    /**
     * Restaura lo que se guardó. Devuelve true si había una conexión registrada: en ese caso la
     * Activity puede pintar la conexión sin volver a cargar el payload. El último resultado de
     * la comprobación se conserva en memoria para no parpadear en cada reanudación; en un
     * proceso nuevo arranca en false y la comprobación pasiva lo actualiza. Nunca recarga el
     * payload solo.
     */
    fun restore(context: Context): Boolean {
        val s = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        url = s.getString("url", "") ?: ""
        queue = (s.getString("queue", "") ?: "")
            .split("\n").map { it.trim() }.filter { it.startsWith("http") }
            .let { CopyOnWriteArrayList(it) }
        tasks.clear()
        (s.getString("tasks", "") ?: "").split("\n").forEach { line ->
            val parts = line.split("|")
            if (parts.size >= 4) {
                val record = TaskRecord(
                    key = parts[0],
                    status = if (parts[1] == TaskStatus.SUBMITTING) TaskStatus.UNKNOWN else parts[1],
                    taskId = parts[2].toIntOrNull() ?: 0,
                    updatedAt = parts[3].toLongOrNull() ?: 0L,
                    direct = parts.size > 4 && parts[4] == "1"
                )
                tasks[record.key] = record
            }
        }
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
                ua = s.getString("pkg_ua", "")?.takeIf { it.isNotEmpty() },
                expiresAtSec = s.getLong("pkg_expires", 0L).takeIf { it > 0 },
                hostWarning = s.getString("pkg_warn", "")?.takeIf { it.isNotEmpty() }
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
        verified = false
        relaySession?.stop()
        relaySession = null
    }
}
