package com.zirakusa.arka.servidor

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La imagen como la da la cámara: solo la luz, con relleno al final de cada fila y la última sin él. */
class LectorDeQrTest {
    private val codigo = CodigoDeEmparejar("192.168.100.141", 51234, ByteArray(32) { (it * 11).toByte() }, ByteArray(16) { (it * 13).toByte() }).toString()

    private fun foto(texto: String, girada: Boolean, ruido: Int, lado: Int = 420): ByteBuffer {
        val m = QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, lado, lado, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L))
        val azar = java.util.Random(4)
        val luz = ByteArray(FILA * ALTO - (FILA - ANCHO)) { 120 }
        for (y in 0 until ALTO) for (x in 0 until ANCHO) {
            val qx = x - 400; val qy = y - 150
            val negro = if (qx in 0 until m.width && qy in 0 until m.height) (if (girada) m[qy, m.width - 1 - qx] else m[qx, qy]) else false
            luz[y * FILA + x] = ((if (negro) 60 else 190) + azar.nextInt(ruido * 2 + 1) - ruido).toByte()
        }
        return ByteBuffer.wrap(luz)
    }

    @Test fun leeElQrDeLaCamara() {
        for (girada in listOf(false, true)) assertEquals(codigo, LectorDeQr.lee(foto(codigo, girada, 25), FILA, ANCHO, ALTO))
        assertNull(LectorDeQr.lee(ByteBuffer.wrap(ByteArray(FILA * ALTO) { (it % 7 * 30).toByte() }), FILA, ANCHO, ALTO))
    }

    @Test fun soloLosNuestros() {
        assertTrue(LectorDeQr.esNuestro(codigo))
        for (no in listOf("https://ejemplo.com", "WIFI:S:casa;P:clave;;", "arkaservidor:" + "x".repeat(600), "")) assertFalse(no, LectorDeQr.esNuestro(no))
    }

    private companion object { const val ANCHO = 1280; const val ALTO = 720; const val FILA = 1344 }
}
