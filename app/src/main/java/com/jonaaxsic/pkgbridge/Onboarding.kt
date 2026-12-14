package com.jonaaxsic.pkgbridge

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Tutorial de primer uso (plan de UI 6.4). Cuatro diapositivas en una hoja inferior,
 * con "Saltar" siempre visible. Se muestra una sola vez, despues del splash, y puede
 * reabrirse desde Configuracion. Solo usa vistas del framework: no agrega dependencias.
 */
object Onboarding {

    private const val PREFS = "onboarding_prefs"
    private const val KEY_DONE = "onboarding_done"

    private data class Slide(
        val title: String,
        val body: String,
        val modes: Boolean = false
    )

    private val slides = listOf(
        Slide(
            title = "Qué hace PKG Bridge",
            body = "Es un puente. Tú le das el enlace de un archivo PKG y tu PS4 lo descarga e " +
                "instala. El archivo no se guarda en tu teléfono."
        ),
        Slide(
            title = "Paso 1 · Conecta",
            body = "Activa GoldHEN en la PS4 y abre el Payload Server. Escribe aquí la IP que " +
                "muestra y toca Conectar. Debe decir Conectado."
        ),
        Slide(
            title = "Paso 2 · Envía",
            body = "Pega la URL del PKG (o búscala en el Navegador) y toca Enviar a PS4. " +
                "Puedes juntar varios en la cola: base, update y DLC, en ese orden."
        ),
        Slide(
            title = "Directo o Relay",
            body = "Ambos modos permiten descargar juegos directamente en tu PS4. La diferencia " +
                "está en cómo se obtiene y entrega el archivo.",
            modes = true
        )
    )

    /**
     * La bandera vive fuera de la version instalada: una actualizacion de la app no
     * vuelve a mostrar el tutorial. Solo se consulta al terminar el splash.
     */
    fun shouldShow(context: Context): Boolean =
        !context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DONE, false)

    fun markDone(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DONE, true)
            .apply()
    }

    /** Muestra el tutorial desde [startSlide]; al terminar o saltar deja la bandera puesta. */
    fun show(context: Context, startSlide: Int = 0) {
        val root = LayoutInflater.from(context).inflate(R.layout.dialog_onboarding, null)
        val step = root.findViewById<TextView>(R.id.obStep)
        val skip = root.findViewById<TextView>(R.id.obSkip)
        val title = root.findViewById<TextView>(R.id.obTitle)
        val body = root.findViewById<TextView>(R.id.obBody)
        val modes = root.findViewById<LinearLayout>(R.id.obModes)
        val directCard = root.findViewById<LinearLayout>(R.id.obDirectCard)
        val relayCard = root.findViewById<LinearLayout>(R.id.obRelayCard)
        val dots = root.findViewById<TextView>(R.id.obDots)
        val next = root.findViewById<TextView>(R.id.obNext)

        val dialog = Dialog(context)
        dialog.setContentView(root)
        val w = dialog.window
        w?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        w?.setGravity(Gravity.BOTTOM)
        w?.setDimAmount(0.6f)

        var index = startSlide.coerceIn(0, slides.lastIndex)

        fun render() {
            val slide = slides[index]
            step.text = "${index + 1} de ${slides.size}"
            title.text = slide.title
            body.text = slide.body
            modes.visibility = if (slide.modes) View.VISIBLE else View.GONE
            if (slide.modes) {
                // Las dos tarjetas deben verse parejas: igualamos su altura a la mayor
                // cuando el layout ya las midio, sin importar cual texto ocupa mas lineas.
                modes.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        v: View,
                        left: Int,
                        top: Int,
                        right: Int,
                        bottom: Int,
                        oldLeft: Int,
                        oldTop: Int,
                        oldRight: Int,
                        oldBottom: Int
                    ) {
                        if (directCard.height <= 0 || relayCard.height <= 0) return
                        v.removeOnLayoutChangeListener(this)
                        val height = maxOf(directCard.height, relayCard.height)
                        listOf(directCard, relayCard).forEach { card ->
                            if (card.layoutParams.height != height) {
                                val lp = card.layoutParams
                                lp.height = height
                                card.layoutParams = lp
                            }
                        }
                    }
                })
            }
            dots.text = buildString {
                slides.indices.forEach { i ->
                    if (i > 0) append("  ")
                    append(if (i == index) "●" else "○")
                }
            }
            next.text = if (index == slides.lastIndex) "Empezar" else "Siguiente"
        }

        skip.setOnClickListener {
            markDone(context)
            dialog.dismiss()
        }
        next.setOnClickListener {
            if (index < slides.lastIndex) {
                index++
                render()
            } else {
                markDone(context)
                dialog.dismiss()
            }
        }

        render()
        dialog.show()
    }
}
