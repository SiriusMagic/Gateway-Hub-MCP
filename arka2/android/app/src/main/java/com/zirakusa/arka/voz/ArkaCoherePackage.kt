package com.zirakusa.arka.voz

import android.util.Base64
import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaCohereSpec
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.voz.Cohere
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Uno detrás de otro, en su propio hilo. Los ficheros, solo de la carpeta privada de Arka. */
class ArkaCohereModule(context: ReactApplicationContext) : NativeArkaCohereSpec(context) {
    private val hilo = Executors.newSingleThreadExecutor { Thread(it, "arka-cohere") }
    private var cohere: Cohere? = null
    @Volatile private var parado = AtomicBoolean()

    private fun en(promise: Promise, hacer: () -> Any?) {
        // Un UnsatisfiedLinkError también es un fallo de este modelo, no de Arka.
        runCatching { hilo.execute { try { promise.resolve(hacer()) } catch (e: Throwable) { promise.reject("COHERE", e.javaClass.simpleName) } } }
            .onFailure { promise.reject("COHERE", "CERRADO") }
    }

    private fun propio(ruta: String) = File(ruta).canonicalFile.also { require(it.path.startsWith(reactApplicationContext.filesDir.canonicalPath + "/")) }

    override fun cargar(decoder: String, encoder: String, promise: Promise) = en(promise) {
        cohere = Cohere(propio(decoder), propio(encoder)).also { it.cargar() }
        null
    }

    override fun transcribir(audio: String, idioma: String, promise: Promise) {
        val este = AtomicBoolean().also { parado = it }
        en(promise) { checkNotNull(cohere).transcribir(Base64.decode(audio, Base64.DEFAULT), idioma.ifEmpty { Idioma.locale.language }, este)?.toString().orEmpty() }
    }

    override fun parar() = parado.set(true)

    override fun soltar(promise: Promise) { parar(); en(promise) { cohere?.soltar(); cohere = null; null } }

    override fun invalidate() {
        parar()
        runCatching { hilo.execute { cohere?.soltar(); cohere = null } }
        hilo.shutdown()
        super.invalidate()
    }
}

class ArkaCoherePackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaCohereSpec.NAME) ArkaCohereModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaCohereSpec.NAME to ReactModuleInfo(NativeArkaCohereSpec.NAME, NativeArkaCohereSpec.NAME, false, false, false, true))
    }
}
