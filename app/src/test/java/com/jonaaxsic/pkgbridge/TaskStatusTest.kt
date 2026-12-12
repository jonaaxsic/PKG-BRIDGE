package com.jonaaxsic.pkgbridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Distincion entre aceptacion y finalizacion: `ACCEPTED` no es `COMPLETED` y una tarea
 * desconocida no se reenvia mientras pueda seguir activa en la PS4.
 */
class TaskStatusTest {

    @Test
    fun `in flight states never include completed or failed`() {
        assertTrue(TaskStatus.isInFlight(TaskStatus.SUBMITTING))
        assertTrue(TaskStatus.isInFlight(TaskStatus.ACCEPTED))
        assertTrue(TaskStatus.isInFlight(TaskStatus.DOWNLOADING))
        assertTrue(TaskStatus.isInFlight(TaskStatus.UNKNOWN))
        assertFalse(TaskStatus.isInFlight(TaskStatus.QUEUED))
        assertFalse(TaskStatus.isInFlight(TaskStatus.COMPLETED))
        assertFalse(TaskStatus.isInFlight(TaskStatus.FAILED))
        assertFalse(TaskStatus.isInFlight(TaskStatus.CANCELLED))
    }

    @Test
    fun `terminal states are completed failed and cancelled`() {
        assertTrue(TaskStatus.isTerminal(TaskStatus.COMPLETED))
        assertTrue(TaskStatus.isTerminal(TaskStatus.FAILED))
        assertTrue(TaskStatus.isTerminal(TaskStatus.CANCELLED))
        assertFalse(TaskStatus.isTerminal(TaskStatus.ACCEPTED))
        assertFalse(TaskStatus.isTerminal(TaskStatus.DOWNLOADING))
    }

    @Test
    fun `recency only covers the configured window`() {
        val now = 1_000_000L
        assertTrue(TaskStatus.isRecent(now - 1_000, now, 120_000L))
        assertFalse(TaskStatus.isRecent(now - 200_000, now, 120_000L))
        // Un reloj que retrocede no convierte la tarea en reciente.
        assertFalse(TaskStatus.isRecent(now + 10, now, 120_000L))
    }
}
