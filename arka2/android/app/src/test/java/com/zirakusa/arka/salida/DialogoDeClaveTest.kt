package com.zirakusa.arka.salida

import android.app.Activity
import android.app.AlertDialog
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DialogoDeClaveTest {
    private val pantalla = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val contestado = mutableListOf<String?>()
    private fun abrir() = DialogoDeClave.abrir(pantalla, TextosDeLaClave("Clave", "Va solo a este servidor", "Guardar", "Cancelar"), "https://mio.example.dev:443") { contestado += it }
    private fun vistas(v: View): Sequence<View> = sequence { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(vistas(v.getChildAt(i))) }
    private fun AlertDialog.campo() = vistas(window!!.decorView).filterIsInstance<EditText>().single()
    private fun toca(d: AlertDialog, cual: Int) { d.getButton(cual).performClick(); shadowOf(Looper.getMainLooper()).idle() }

    @Test fun noSeVeNiSeGuardaEnOtroSitio() {
        val d = abrir(); val campo = d.campo()
        assertTrue(d.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, campo.inputType and InputType.TYPE_MASK_VARIATION)
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO, campo.importantForAutofill)
        assertTrue(vistas(d.window!!.decorView).filterIsInstance<TextView>().any { "https://mio.example.dev:443" in it.text })
        d.dismiss()
    }

    @Test fun guardarDaLoEscritoUnaVezYLoBorraDeLaVentana() {
        val d = abrir(); val campo = d.campo(); campo.setText("clave-1"); toca(d, AlertDialog.BUTTON_POSITIVE)
        assertEquals(listOf<String?>("clave-1"), contestado); assertEquals("", campo.text.toString())
    }

    @Test fun dejarloNoDaNada() {
        val d = abrir(); d.campo().setText("clave-1"); toca(d, AlertDialog.BUTTON_NEGATIVE)
        assertNull(contestado.single())
    }
}
