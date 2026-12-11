package com.example.ps4pkgmanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Registro de tareas enviadas (spec S4): una misma descarga no debe enviarse dos veces.
 *
 * Lo que se fija aqui es la identidad de la tarea y que una actualizacion de estado parcial no
 * borre el task_id que la PS4 ya nos dio; sin el, no se puede consultar el progreso.
 */
class ConnStateTest {

    @Test
    fun `same host content id and size map to the same task key`() {
        val first = ConnState.taskKey("192.168.0.10", "CUSA00552", 43_523_964_928)
        val again = ConnState.taskKey("192.168.0.10", "CUSA00552", 43_523_964_928)

        assertEquals(first, again)
    }

    @Test
    fun `a different size for the same content id is a different task`() {
        val base = ConnState.taskKey("192.168.0.10", "CUSA00552", 43_523_964_928)
        val patch = ConnState.taskKey("192.168.0.10", "CUSA00552", 1_048_576)

        assertNotEquals(base, patch)
    }

    @Test
    fun `updating the status keeps the task id already known`() {
        val key = ConnState.taskKey("192.168.0.11", "CUSA00001", 100)
        ConnState.markTask(key, "ACCEPTED", 42)

        ConnState.markTask(key, "COMPLETED")

        val record = ConnState.task(key)
        assertNotNull(record)
        assertEquals("COMPLETED", record!!.status)
        assertEquals(42, record.taskId)
    }
}
