package com.zirakusa.gatewayhub.asistente

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.R

/** Lo que se toca en el panel. */
interface Toques { fun microfono(); fun si(); fun no(); fun seguir(); fun cerrar(); fun sinFoco() }

/**
 * El panel, con vistas de Android y no con React Native: está listo en cuanto Android abre la ventana. Los colores y las
 * formas son los de la interfaz de Arka (`src/theme/tokens/colors.ts`), claros u oscuros como el teléfono.
 */
@SuppressLint("ViewConstructor")
class VistaDelPanel(context: Context, private val toques: Toques) : FrameLayout(context) {
    private val textos = Idioma.textos(context).resources
    private val oscuro = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val fondo = if (oscuro) 0xFF0E0E0E.toInt() else Color.WHITE
    private val tinta = if (oscuro) 0xFFE2E2E2.toInt() else 0xFF333333.toInt()
    private val suave = if (oscuro) 0xFFA1A1A1.toInt() else 0xFF6B6B6E.toInt()
    private val primario = if (oscuro) 0xFFDADDE6.toInt() else 0xFF333333.toInt()
    private val sobrePrimario = if (oscuro) 0xFF2D2F33.toInt() else Color.WHITE
    private val borde = if (oscuro) 0xFF444444.toInt() else 0xFFE4E4E6.toInt()
    private val rojo = if (oscuro) 0xFFFF8A6B.toInt() else 0xFFC23A17.toInt()

    private val dicho = texto(16f, suave)
    private val app = texto(13f, suave)
    private val respuesta = texto(18f, tinta)
    private val estado = texto(14f, suave).apply { gravity = Gravity.CENTER; accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE }
    private val no = boton(R.string.panel_no, lleno = false) { toques.no() }
    /** Con otra ventana encima, Android no entrega el toque: nadie puede tapar la pregunta para que se diga que sí. */
    private val si = boton(R.string.panel_si, lleno = true) { toques.si() }.apply { filterTouchesWhenObscured = true }
    private val pregunta = fila(no, si)
    private val halo = View(context).apply { background = circulo(primario); alpha = 0f }
    private val microfono = ImageButton(context).apply {
        setImageResource(R.drawable.ic_panel_microfono)
        imageTintList = ColorStateList.valueOf(sobrePrimario)
        background = RippleDrawable(ColorStateList.valueOf(0x40808080), circulo(primario), null)
        setOnClickListener { toques.microfono() }
    }
    private val zonaMicrofono = FrameLayout(context).apply {
        addView(halo, LayoutParams(dp(64), dp(64), Gravity.CENTER)); addView(microfono, LayoutParams(dp(64), dp(64), Gravity.CENTER))
        clipChildren = false
    }
    private val seguir = boton(R.string.panel_seguir, lleno = false, conBorde = false) { toques.seguir() }

    init {
        setOnClickListener { toques.cerrar() }
        setBackgroundColor(0x52000000)
        contentDescription = textos.getString(R.string.panel_cerrar)
        val cerrar = ImageButton(context).apply {
            setImageResource(R.drawable.ic_panel_cerrar); imageTintList = ColorStateList.valueOf(suave)
            background = RippleDrawable(ColorStateList.valueOf(0x40808080), null, circulo(Color.WHITE))
            contentDescription = textos.getString(R.string.panel_cerrar)
            setOnClickListener { toques.cerrar() }
        }
        val titulo = texto(18f, tinta).apply { text = "Arka"; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); ViewCompat.setAccessibilityHeading(this, true) }
        val cabecera = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(titulo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); addView(cerrar, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        val leido = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; listOf(dicho, app, respuesta).forEach { addView(it, abajo(8)) } }
        val hoja = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true // tocar la hoja no la cierra
            background = GradientDrawable().apply { setColor(fondo); val r = dp(24).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f); if (oscuro) setStroke(dp(1), borde) }
            setPadding(dp(24), dp(12), dp(16), dp(16))
            addView(cabecera, abajo(4))
            addView(object : ScrollView(context) {
                // Una respuesta larga se desplaza: los botones siempre se ven.
                override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(this@VistaDelPanel.height.takeIf { it > 0 }?.let { it * 2 / 5 } ?: dp(280), MeasureSpec.AT_MOST))
            }.apply { addView(leido) }, abajo(8))
            addView(pregunta, abajo(12)); addView(zonaMicrofono, LinearLayout.LayoutParams(MATCH_PARENT, dp(96)))
            addView(estado, abajo(4)); addView(seguir, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        addView(hoja, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, i ->
            val b = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            setPadding(b.left, b.top, b.right, 0); hoja.setPadding(dp(24), dp(12), dp(16), dp(16) + b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        pinta(Vista(Fase.QUIETO))
    }

    fun pinta(v: Vista) {
        val bloqueado = v.fase == Fase.BLOQUEADO
        dicho.pon(if (v.dicho.isEmpty()) "" else textos.getString(R.string.panel_dicho, v.dicho))
        app.pon(v.app.orEmpty())
        respuesta.pon(if (bloqueado) textos.getString(R.string.panel_bloqueado) else v.respuesta)
        respuesta.setTextColor(if (v.fallo) rojo else tinta)
        pregunta.isVisible = v.fase == Fase.PREGUNTA
        zonaMicrofono.isVisible = !bloqueado
        microfono.isEnabled = v.fase != Fase.ESCRIBE && v.fase != Fase.PIENSA
        microfono.alpha = if (microfono.isEnabled) 1f else 0.4f
        microfono.contentDescription = textos.getString(if (v.fase == Fase.ESCUCHA) R.string.panel_ya else R.string.panel_hablar)
        if (v.fase != Fase.ESCUCHA) nivel(0f)
        estado.pon(when (v.fase) {
            Fase.BLOQUEADO -> ""
            Fase.QUIETO -> textos.getString(R.string.panel_toca)
            Fase.ESCUCHA -> textos.getString(R.string.panel_escucho)
            Fase.ESCRIBE -> textos.getString(R.string.panel_escribo)
            Fase.PIENSA -> textos.getString(R.string.panel_pienso)
            Fase.PREGUNTA -> textos.getString(R.string.panel_responde)
        })
        seguir.isVisible = !bloqueado
    }

    /** El halo crece con la voz: se ve que el micrófono está oyendo. */
    fun nivel(n: Float) { halo.alpha = if (n <= 0f) 0f else 0.18f; val s = 1f + 0.5f * n; halo.scaleX = s; halo.scaleY = s }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) { super.onWindowFocusChanged(hasWindowFocus); if (!hasWindowFocus) toques.sinFoco() }

    private fun TextView.pon(t: String) { if (text.toString() != t) text = t; isVisible = t.isNotEmpty() }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun texto(sp: Float, color: Int) = TextView(context).apply { textSize = sp; setTextColor(color); setLineSpacing(0f, 1.15f) }
    private fun abajo(margen: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(margen) }
    private fun circulo(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    private fun fila(vararg v: View) = LinearLayout(context).apply { v.forEachIndexed { i, b -> addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(12) }) } }
    private fun boton(texto: Int, lleno: Boolean, conBorde: Boolean = true, toca: () -> Unit) = TextView(context).apply {
        text = textos.getString(texto); textSize = 16f; gravity = Gravity.CENTER; minHeight = dp(48); setPadding(dp(20), dp(10), dp(20), dp(10))
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (lleno) sobrePrimario else tinta)
        val forma = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(if (lleno) primario else Color.TRANSPARENT); if (!lleno && conBorde) setStroke(dp(1), suave) }
        background = RippleDrawable(ColorStateList.valueOf(0x40808080), forma, GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(Color.WHITE) })
        setOnClickListener { toca() }
        ViewCompat.setAccessibilityDelegate(this, object : androidx.core.view.AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat) { super.onInitializeAccessibilityNodeInfo(host, info); info.className = "android.widget.Button" }
        })
    }
}
