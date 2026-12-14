package com.jonaaxsic.pkgbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * Mantiene el proceso vivo con la notificacion permanente mientras hay una conexion.
 *
 * No comprueba ni recarga el payload: el puerto 12800 pertenece a la consola y reenviar el
 * payload reinicia su servidor, que vuelve a imprimir "Payload server listening" y pierde el
 * task_id de la descarga en curso. La conexion se comprueba una sola vez al volver a la app
 * y, si el usuario lo pide, al tocar Conectar o Reconectar.
 */
class KeepAliveService : Service() {

    @Volatile private var running = false
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification())
        running = true
        worker = Thread {
            var lastRelay = ConnState.relaySession?.active == true
            var lastVerified = ConnState.verified
            while (running) {
                // El texto de la notificacion depende del Relay y del estado verificado. Se
                // refresca localmente, sin tocar la red: este servicio ya no comprueba ni
                // reenvia el payload.
                val relay = ConnState.relaySession?.active == true
                val verified = ConnState.verified
                if (relay != lastRelay || verified != lastVerified) {
                    lastRelay = relay
                    lastVerified = verified
                    startForeground(NOTIFICATION_ID, buildNotification())
                }
                try {
                    Thread.sleep(REFRESH_MS)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        // Sin host persistido no hay nada que mantener: si Android recrea el servicio tras
        // matar el proceso, se quedaria una notificacion "Sin conexion activa" para siempre.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(
                CHANNEL_ID, "Conexion con la consola", NotificationManager.IMPORTANCE_MIN
            )
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val text = when {
            ConnState.relaySession?.active == true -> "Transfiriendo por Relay a ${ConnState.host}."
            ConnState.host.isEmpty() -> "Sin conexión activa."
            ConnState.verified -> "Conectado con ${ConnState.host}. La descarga sigue en la consola."
            else -> "Conexión con ${ConnState.host} sin verificar."
        }
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_ps4icon)
                .setContentTitle("PKG BRIDGE")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_ps4icon)
                .setContentTitle("PKG BRIDGE")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false)
                .build()
        }
    }

    companion object {
        private const val CHANNEL_ID = "keepalive"
        private const val NOTIFICATION_ID = 1
        private const val REFRESH_MS = 3_000L

        fun start(context: Context) {
            val i = Intent(context, KeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, KeepAliveService::class.java))
        }
    }
}

