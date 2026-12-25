package com.zirakusa.arka.salida

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout

internal class TextosDeLaClave(val titulo: String, val detalle: String, val guardar: String, val cancelar: String)

/**
 * Donde la persona escribe la clave de su servidor. Es una ventana de Android y no de la interfaz para que la clave no
 * exista nunca en JavaScript. También sirve para pegar el código de Arka Servidor, que es otro secreto. No sale en capturas, ni la guarda el autorrelleno, ni la aprende el teclado.
 */
internal object DialogoDeClave {
    /** [fin] recibe lo escrito, o null si lo dejó. [servidor] se enseña: es el único sitio al que irá la clave. */
    fun abrir(pantalla: Activity, textos: TextosDeLaClave, servidor: String, fin: (String?) -> Unit): AlertDialog {
        val campo = EditText(pantalla).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSaveEnabled = false
            isSingleLine = true
            contentDescription = textos.titulo
        }
        val margen = (24 * pantalla.resources.displayMetrics.density).toInt()
        var escrita: String? = null
        return AlertDialog.Builder(pantalla)
            .setTitle(textos.titulo)
            .setMessage((textos.detalle + "\n\n" + servidor).trim())
            .setView(FrameLayout(pantalla).apply { setPadding(margen, 0, margen, 0); addView(campo) })
            .setPositiveButton(textos.guardar) { _, _ -> escrita = campo.text.toString() }
            .setNegativeButton(textos.cancelar, null)
            .setOnDismissListener { campo.text.clear(); fin(escrita) }
            .create().apply {
                window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
                show()
            }
    }
}
