package com.jonaaxsic.pkgbridge

/**
 * Estados inequívocos de una tarea enviada a la PS4. `ACCEPTED` no equivale a `COMPLETED`:
 * la consola aceptó la orden, pero todavía no terminó de descargar.
 */
object TaskStatus {
    const val QUEUED = "QUEUED"
    const val VALIDATING = "VALIDATING"
    const val READY = "READY"
    const val SUBMITTING = "SUBMITTING"
    const val ACCEPTED = "ACCEPTED"
    const val DOWNLOADING = "DOWNLOADING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
    const val UNKNOWN = "UNKNOWN"

    /** Una tarea en estos estados no debe reenviarse sin confirmar contra la PS4. */
    fun isInFlight(status: String): Boolean =
        status == SUBMITTING || status == ACCEPTED || status == DOWNLOADING || status == UNKNOWN

    /** `COMPLETED` y los fallos son terminales, pero un reenvío reciente sigue bloqueado. */
    fun isTerminal(status: String): Boolean =
        status == COMPLETED || status == FAILED || status == CANCELLED

    fun isRecent(updatedAt: Long, now: Long = System.currentTimeMillis(), windowMs: Long = 120_000L): Boolean {
        val delta = now - updatedAt
        return delta in 0..windowMs
    }
}
