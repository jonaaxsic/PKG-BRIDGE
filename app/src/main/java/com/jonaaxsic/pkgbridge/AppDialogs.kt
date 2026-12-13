package com.jonaaxsic.pkgbridge

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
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

/**
 * Lista de opciones con el estilo de la app: filas glass, resaltado de la opción
 * activa y botón Cancelar. Devuelve el diálogo para poder cerrarlo desde fuera.
 */
fun showAppListDialog(
    context: Context,
    title: String,
    options: List<String>,
    selected: Int = -1,
    iconRes: Int? = null,
    onSelect: (Int) -> Unit
): Dialog {
    val root = LayoutInflater.from(context).inflate(R.layout.dialog_app_list, null)
    root.findViewById<ImageView>(R.id.dlIcon).setImageResource(iconRes ?: R.drawable.ic_browser)
    root.findViewById<TextView>(R.id.dlTitle).text = title

    val dialog = Dialog(context)
    val rows = root.findViewById<LinearLayout>(R.id.dlRows)
    options.forEachIndexed { index, text ->
        val row = LayoutInflater.from(context).inflate(R.layout.item_app_list_row, rows, false)
        row.findViewById<TextView>(R.id.dlRowText).text = text
        row.findViewById<ImageView>(R.id.dlRowCheck).visibility =
            if (index == selected) View.VISIBLE else View.GONE
        if (index == selected) row.setBackgroundResource(R.drawable.bg_list_row_selected)
        row.setOnClickListener {
            onSelect(index)
            dialog.dismiss()
        }
        rows.addView(row)
    }

    root.findViewById<View>(R.id.dlCancel).setOnClickListener { dialog.dismiss() }
    dialog.setContentView(root)
    val w = dialog.window
    w?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    w?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    w?.setGravity(Gravity.BOTTOM)
    w?.setDimAmount(0.6f)
    dialog.show()
    return dialog
}

/**
 * Edición de un valor de texto (por ejemplo la página de inicio) con el mismo
 * estilo de hoja inferior. [validate] devuelve el error a mostrar o null si es válido.
 */
fun showAppEditDialog(
    context: Context,
    title: String,
    message: String,
    hint: String,
    initial: String,
    iconRes: Int? = null,
    validate: ((String) -> String?)? = null,
    onSave: (String) -> Unit
): Dialog {
    val root = LayoutInflater.from(context).inflate(R.layout.dialog_edit_home, null)
    root.findViewById<ImageView>(R.id.dhIcon).setImageResource(iconRes ?: R.drawable.ic_browser)
    root.findViewById<TextView>(R.id.dhTitle).text = title
    root.findViewById<TextView>(R.id.dhMessage).text = message
    val input = root.findViewById<EditText>(R.id.dhInput)
    input.hint = hint
    input.setText(initial)
    input.setSelection(input.text.length)

    val dialog = Dialog(context)
    root.findViewById<View>(R.id.dhCancel).setOnClickListener { dialog.dismiss() }
    root.findViewById<View>(R.id.dhSave).setOnClickListener {
        val value = input.text.toString().trim()
        val error = validate?.invoke(value)
        if (error != null) {
            input.error = error
        } else {
            onSave(value)
            dialog.dismiss()
        }
    }

    dialog.setContentView(root)
    val w = dialog.window
    w?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    w?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    w?.setGravity(Gravity.BOTTOM)
    w?.setDimAmount(0.6f)
    w?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    input.requestFocus()
    return dialog
}
