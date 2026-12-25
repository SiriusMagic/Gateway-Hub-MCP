package com.zirakusa.arka.servidor

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import java.nio.ByteBuffer
import java.util.concurrent.Executors

internal class TextosDeEmparejar(val titulo: String, val detalle: String, val otro: String, val aceptar: String, val cancelar: String)

/**
 * La cámara, solo para leer el QR de Arka Servidor. Es una ventana de Android para que el código, que sirve para entrar, no
 * exista en JavaScript. Las imágenes se miran en memoria y se tiran: ni se guardan ni salen.
 */
internal object LectorDeQr {
    /** [fin] recibe lo leído, o null si la persona lo dejó. */
    fun abrir(pantalla: Activity, t: TextosDeEmparejar, fin: (String?) -> Unit): Dialog {
        val vista = PreviewView(pantalla).apply { contentDescription = t.titulo }
        val aviso = letrero(pantalla, t.detalle).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        var leido: String? = null
        lateinit var ventana: Dialog
        val abajo = LinearLayout(pantalla).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xCC000000.toInt())
            fitsSystemWindows = true
            addView(aviso)
            addView(Button(pantalla).apply { text = t.cancelar; setOnClickListener { ventana.dismiss() } })
        }
        val hilo = Executors.newSingleThreadExecutor()
        var suelta = {}
        ventana = Dialog(pantalla, android.R.style.Theme_Black_NoTitleBar).apply {
            setContentView(FrameLayout(pantalla).apply {
                addView(vista)
                addView(abajo, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            })
            window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
            setOnDismissListener { suelta(); hilo.shutdown(); fin(leido) }
            show()
        }
        val proveedor = ProcessCameraProvider.getInstance(pantalla)
        proveedor.addListener({
            // Se cerró antes de que la cámara estuviera, o no hay cámara.
            if (ventana.isShowing) runCatching {
                val camara = proveedor.get()
                val previa = Preview.Builder().build().apply { surfaceProvider = vista.surfaceProvider }
                val mira = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()).build()
                mira.setAnalyzer(hilo) { imagen ->
                    val texto = imagen.use { val p = it.planes[0]; lee(p.buffer, p.rowStride, it.width, it.height) } ?: return@setAnalyzer
                    vista.post {
                        if (!ventana.isShowing) return@post
                        if (esNuestro(texto)) { leido = texto; ventana.dismiss() } else if (aviso.text != t.otro) aviso.text = t.otro
                    }
                }
                camara.bindToLifecycle(pantalla as LifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, previa, mira)
                suelta = { mira.clearAnalyzer(); camara.unbind(previa, mira) }
            }.onFailure { ventana.dismiss() }
        }, ContextCompat.getMainExecutor(pantalla))
        return ventana
    }

    fun esNuestro(texto: String) = texto.startsWith(CodigoDeEmparejar.INICIO) && texto.length <= CodigoDeEmparejar.MAX

    /** El QR que haya en la luz de la imagen, o null. */
    fun lee(luz: ByteBuffer, fila: Int, ancho: Int, alto: Int): String? {
        val puntos = ByteArray(fila * alto)
        luz.rewind(); luz.get(puntos, 0, minOf(luz.remaining(), puntos.size))
        return try { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(puntos, fila, alto, 0, 0, ancho, alto, false)))).text } catch (_: ReaderException) { null }
    }

    private fun letrero(c: Activity, dice: String) = TextView(c).apply {
        text = dice; setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
        val m = (20 * c.resources.displayMetrics.density).toInt(); setPadding(m, m, m, m / 2)
    }
}
