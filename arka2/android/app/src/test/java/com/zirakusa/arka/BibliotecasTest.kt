package com.zirakusa.arka

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.facebook.react.soloader.OpenSourceMergedSoMapping
import com.facebook.soloader.SoLoader
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Las bibliotecas nativas van comprimidas en el APK (`useLegacyPackaging`): Android las extrae al instalar. SoLoader, el
 * cargador de React Native, sabe leerlas de dentro del APK; aquí tiene que buscarlas donde Android las dejó.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 34])
class BibliotecasTest {
    private val base: Context = ApplicationProvider.getApplicationContext()

    @After fun soltar() = SoLoader.deinitForTest()

    @Test
    fun seCarganDeDondeAndroidLasExtrajo() {
        val carpeta = File(base.cacheDir, "nativas/arm64-v8a").apply { mkdirs() }
        val extraida = File(carpeta, "libdeprueba.so").apply { writeBytes(ByteArray(64)) }
        val apk = File(base.cacheDir, "comprimido.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("lib/arm64-v8a/libdeprueba.so").apply { method = ZipEntry.DEFLATED })
            zip.write(ByteArray(64)); zip.closeEntry()
        }
        val instalada = ApplicationInfo(base.applicationInfo).apply {
            flags = flags or ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS
            nativeLibraryDir = carpeta.path; sourceDir = apk.path; publicSourceDir = apk.path
        }
        val contexto = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getApplicationInfo() = instalada
        }
        SoLoader.deinitForTest()
        SoLoader.init(contexto, OpenSourceMergedSoMapping)
        assertEquals(extraida.canonicalPath, File(SoLoader.getLibraryPath("libdeprueba.so")!!).canonicalPath)
        assertTrue(SoLoader.makeLdLibraryPath().contains(carpeta.path))
    }
}
