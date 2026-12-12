package com.jonaaxsic.pkgbridge

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

/**
 * Diálogo con el estilo de la app (tarjeta oscura, fondo translúcido y anclaje abajo)
 * para confirmaciones de flujo: opciones primaria y opcional secundaria.
 */
fun showAppDialog(
    context: Context,
    title: String,
    messageLines: List<String>,
    positiveLabel: String?,
    negativeLabel: String?,
    onPositive: (() -> Unit)? = null,
    onNegative: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    iconRes: Int? = null
): Dialog {
    val root = LayoutInflater.from(context).inflate(R.layout.dialog_app_action, null)
    root.findViewById<ImageView>(R.id.daIcon).setImageResource(iconRes ?: R.drawable.ic_plug)
    root.findViewById<TextView>(R.id.daTitle).text = title
    root.findViewById<TextView>(R.id.daMessage).text = messageLines.joinToString("\n")

    val positive = root.findViewById<TextView>(R.id.daPositive)
    val negative = root.findViewById<TextView>(R.id.daNegative)
    positive.text = positiveLabel ?: ""
    negative.text = negativeLabel ?: ""
    positive.visibility = if (positiveLabel != null) View.VISIBLE else View.GONE
    negative.visibility = if (negativeLabel != null) View.VISIBLE else View.GONE

    var dialog: Dialog? = null
    fun close() {
        dialog?.dismiss()
    }
    positive.setOnClickListener {
        onPositive?.invoke()
        close()
    }
    if (negativeLabel != null) {
        negative.setOnClickListener {
            onNegative?.invoke()
            close()
        }
    }

    val d = Dialog(context)
    d.setContentView(root)
    val w = d.window
    w?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    w?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    w?.setGravity(Gravity.BOTTOM)
    w?.setDimAmount(0.6f)
    d.setOnCancelListener { onCancel?.invoke() }
    d.show()
    dialog = d
    return d
}
