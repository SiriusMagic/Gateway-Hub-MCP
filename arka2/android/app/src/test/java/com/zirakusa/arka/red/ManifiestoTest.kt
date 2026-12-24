package com.zirakusa.arka.red

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** El manifiesto ya fusionado con el de todas las bibliotecas. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManifiestoTest {
    private val contexto: Context = ApplicationProvider.getApplicationContext()
    private val paquete = contexto.packageManager.getPackageInfo(
        contexto.packageName,
        PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS,
    )

    @Test
    fun soloSeAbreDesdeElIcono() {
        assertEquals("com.zirakusa.gatewayhub", contexto.packageName)
        assertEquals(
            listOf("com.zirakusa.arka.MainActivity"),
            paquete.activities.orEmpty().filter { it.exported }.map { it.name },
        )
        val enlace = Intent(Intent.ACTION_VIEW, Uri.parse("pocketpal://hub/run")).setPackage(contexto.packageName)
        assertTrue(contexto.packageManager.queryIntentActivities(enlace, 0).isEmpty())
    }

    @Test
    fun loDemasExportadoExigeUnPermisoDeAndroid() {
        val abiertos = (paquete.services.orEmpty().filter { it.exported && it.permission == null } +
            paquete.receivers.orEmpty().filter { it.exported && it.permission == null } +
            paquete.providers.orEmpty().filter { it.exported && it.readPermission == null })
        assertEquals(emptyList<String>(), abiertos.map { it.name })
    }

    @Test
    fun nadaDeGoogleArrancaSolo() {
        val piezas = paquete.services.orEmpty().map { it.name } +
            paquete.receivers.orEmpty().map { it.name } +
            paquete.providers.orEmpty().map { it.name }
        assertTrue(piezas.isNotEmpty())
        assertEquals(emptyList<String>(), piezas.filter { it.startsWith("com.google.") })
    }

    /**
     * El lector de códigos no está: los tipos que nombran las clases de la cámara tienen que resolverse sin él.
     * No se inicializan, porque su biblioteca nativa solo existe en Android: la cámara se prueba en un teléfono.
     */
    @Test
    fun laCamaraNoNombraElLectorDeCodigos() {
        listOf("react.CameraView", "react.CameraViewManager", "react.CameraViewModule", "core.CameraSession").forEach {
            val clase = Class.forName("com.mrousavy.camera.$it", false, javaClass.classLoader)
            assertTrue(clase.declaredMethods.isNotEmpty())
            assertTrue(clase.declaredConstructors.isNotEmpty())
        }
    }

    @Test
    fun sinCopiasNiTextoClaro() {
        val opciones = contexto.applicationInfo.flags
        assertEquals(0, opciones and ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertEquals(0, opciones and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
    }
}
