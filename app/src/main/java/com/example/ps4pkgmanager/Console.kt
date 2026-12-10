package com.example.ps4pkgmanager

import android.content.Context
import java.net.InetSocketAddress
import java.net.Socket

/** Utilidades de red hacia la consola, compartidas por la Activity y el servicio de keep-alive. */
object Console {

    fun isOpen(ip: String, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(ip, port), 1500) }
        true
    } catch (e: Exception) {
        false
    }

    /** Envía el payload por el PayLoader (9090) si el servidor 12800 todavía no escucha. */
    fun loadPayload(context: Context, ip: String) {
        if (isOpen(ip, 12800)) return
        val bytes = context.assets.open("rpi_payload.bin").use { it.readBytes() }
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, 9090), 5000)
            val out = s.getOutputStream()
            out.write(bytes)
            out.flush()
        }
        for (i in 0 until 10) {
            Thread.sleep(1000)
            if (isOpen(ip, 12800)) return
        }
        throw IllegalStateException("El payload no respondió en el puerto 12800.")
    }
}
