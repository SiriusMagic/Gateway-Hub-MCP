package com.zirakusa.arka.red

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arka.BuildConfig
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
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS,
    )

    @Test
    fun soloSeAbreDesdeElIconoOAlCompartir() {
        assertEquals("com.zirakusa.gatewayhub", contexto.packageName)
        assertEquals(
            listOf("com.zirakusa.arka.MainActivity", "com.zirakusa.arka.entradas.CompartirActivity"),
            paquete.activities.orEmpty().filter { it.exported }.map { it.name }.sorted(),
        )
        val enlace = Intent(Intent.ACTION_VIEW, Uri.parse("pocketpal://hub/run")).setPackage(contexto.packageName)
        assertTrue(contexto.packageManager.queryIntentActivities(enlace, 0).isEmpty())
    }

    /** Los atajos encienden el micrófono: solo Arka y el sistema en su nombre. El botón rápido lo abre solo el sistema. */
    @Test
    fun losBotonesRapidosNoLosTocaOtraApp() {
        val atajos = paquete.activities.orEmpty().single { it.name.endsWith("AtajoActivity") }
        assertTrue(!atajos.exported && atajos.taskAffinity.isNullOrEmpty())
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", paquete.services.orEmpty().single { it.name.endsWith("HablarTile") }.permission)
    }

    /**
     * El asistente: solo el sistema ata el panel, y nada más responde a ASSIST. Lo tercero que Android obliga a exportar
     * pide el permiso del micrófono y no reconoce nada (`AsistenteTest`).
     */
    @Test
    fun elAsistenteSoloLoAtaElSistema() {
        val piezas = paquete.services.orEmpty().filter { ".asistente." in it.name }.associate { it.name.substringAfterLast('.') to it.permission }
        assertEquals(
            mapOf(
                "ArkaAsistente" to "android.permission.BIND_VOICE_INTERACTION",
                "SesionesDelAsistente" to "android.permission.BIND_VOICE_INTERACTION",
                "SinDictado" to "android.permission.RECORD_AUDIO",
            ),
            piezas,
        )
        val pm = contexto.packageManager
        for (a in listOf(Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND, Intent.ACTION_SEARCH_LONG_PRESS, "android.intent.action.VOICE_ASSIST", "android.speech.action.VOICE_SEARCH_HANDS_FREE"))
            assertTrue(a, pm.queryIntentActivities(Intent(a).setPackage(contexto.packageName), 0).isEmpty())
        assertTrue("no sale en la lista de reconocedores", pm.queryIntentServices(Intent("android.speech.RecognitionService").setPackage(contexto.packageName), 0).isEmpty())
        assertTrue(paquete.activities.orEmpty().none { ".asistente." in it.name } && paquete.receivers.orEmpty().none { ".asistente." in it.name })
    }

    @Test
    fun loDemasExportadoExigeUnPermisoDeAndroid() {
        val abiertos = (paquete.services.orEmpty().filter { it.exported && it.permission == null } +
            paquete.receivers.orEmpty().filter { it.exported && it.permission == null } +
            paquete.providers.orEmpty().filter { it.exported && it.readPermission == null })
        assertEquals(emptyList<String>(), abiertos.map { it.name })
    }

    /** Lo que otra app de la familia puede llamar, y nada más. Cada llamada comprueba además la firma (`Familia`). */
    @Test
    fun lasPuertasDeLaFamiliaPidenSuPermiso() {
        val act = "com.zirakusa.family.permission.ACT"
        val textos = paquete.providers.orEmpty().single { it.authority == "${contexto.packageName}.text" }
        assertEquals(listOf(act, act), listOf(textos.readPermission, textos.writePermission))
        // Ningún tipo nuevo: el de descargas, que en Android incluye procesar archivos del teléfono.
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, paquete.services.orEmpty().single { it.name.endsWith("TranscribeService") }.foregroundServiceType)
        val abiertos = (paquete.services.orEmpty().filter { it.exported }.map { it.name to it.permission } +
            paquete.receivers.orEmpty().filter { it.exported }.map { it.name to it.permission } +
            paquete.providers.orEmpty().filter { it.exported }.map { it.name to it.readPermission })
        assertEquals(listOf("TextProvider", "TranscribeService"), abiertos.filter { it.second == act }.map { it.first.substringAfterLast('.') }.sorted())
    }

    /** Las tareas: la alarma, el arranque y el trabajo. Sin alarma exacta (sería un permiso nuevo). */
    @Test
    fun lasTareasNoLasPoneEnMarchaNadieDeFuera() {
        val piezas = (paquete.receivers.orEmpty().toList() + paquete.services.orEmpty()).filter { ".agent.Task" in it.name }
        assertEquals(listOf("TaskAlarmReceiver", "TaskBootReceiver", "TaskJob"), piezas.map { it.name.substringAfterLast('.') }.sorted())
        assertTrue(piezas.none { it.exported })
    }

    /** La lista entera: una biblioteca nueva no puede traer un permiso sin que se note. */
    @Test
    fun estosPermisosYNingunoMas() {
        val pedidos = paquete.requestedPermissions.orEmpty().toList() - (if (BuildConfig.DEBUG) SOLO_AL_DEPURAR else emptyList())
        assertEquals((DE_LA_BASE + DE_LAS_ORDENES).sorted(), pedidos.sorted())
    }

    @Test
    fun elCanalEntreAppsEsSoloParaLaMismaFirma() {
        val propios = paquete.permissions.orEmpty()
        assertEquals(
            listOf(
                "com.zirakusa.family.permission.ACT",
                "com.zirakusa.family.permission.SUMMARY",
                "com.zirakusa.gatewayhub.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
                "com.zirakusa.gatewayhub.permission.LINK",
            ),
            propios.map { it.name }.sorted(),
        )
        @Suppress("DEPRECATION")
        propios.forEach {
            assertEquals(it.name, PermissionInfo.PROTECTION_SIGNATURE, it.protectionLevel and PermissionInfo.PROTECTION_MASK_BASE)
        }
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

    private companion object {
        /** La app y sus bibliotecas. Los de almacenamiento no salen: solo se piden hasta Android 9. */
        val DE_LA_BASE = listOf(
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.CAMERA",
            // La red directa del teléfono servidor. Sin ubicación ni «dispositivos cercanos».
            "android.permission.CHANGE_NETWORK_STATE",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
            "android.permission.INTERNET",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.RECORD_AUDIO",
            "android.permission.RUN_USER_INITIATED_JOBS",
            "android.permission.USE_BIOMETRIC",
            "android.permission.USE_FINGERPRINT",
            "android.permission.VIBRATE",
            "android.permission.WAKE_LOCK",
            "com.zirakusa.gatewayhub.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )

        /** Lo que Arka necesita para hacer órdenes. */
        val DE_LAS_ORDENES = listOf(
            "android.permission.ANSWER_PHONE_CALLS",
            "android.permission.CALL_PHONE",
            "android.permission.KILL_BACKGROUND_PROCESSES",
            "android.permission.READ_CONTACTS",
            "android.permission.WRITE_SETTINGS",
            "com.android.alarm.permission.SET_ALARM",
            "com.zirakusa.family.permission.ACT",
            "com.zirakusa.family.permission.SUMMARY",
            "com.zirakusa.gatewayhub.permission.LINK",
        )

        /** Los añade React Native solo al compilar para depurar; `analizar-apk.js` mira el APK publicado. */
        val SOLO_AL_DEPURAR = listOf(
            "android.permission.ACCESS_LOCAL_NETWORK",
            "android.permission.SYSTEM_ALERT_WINDOW",
        )
    }
}
