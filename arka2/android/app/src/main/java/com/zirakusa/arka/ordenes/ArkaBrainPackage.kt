package com.zirakusa.arka.ordenes

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.WritableMap
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaBrainSpec
import com.zirakusa.gatewayhub.chat.HiloDeArka
import com.zirakusa.gatewayhub.chat.Respuesta

/** El chat le pasa a Arka lo que escribe o dice la persona, y solo eso. */
class ArkaBrainModule(context: ReactApplicationContext) : NativeArkaBrainSpec(context) {
    private val hilo = HiloDeArka.crear(context) { emitOnCorreccion(it.aMapa()) }

    override fun entiende(texto: String, chat: String, promise: Promise) =
        hilo.en({ it.entiende(texto, chat) }) { promise.termina(it) { si -> si } }

    override fun atender(texto: String, porVoz: Boolean, chat: String, promise: Promise) =
        hilo.atender(texto, porVoz, chat) { promise.termina(it, ::lista) }

    override fun reanudar(concedido: Boolean, chat: String, promise: Promise) =
        hilo.en({ it.reanudar(concedido, chat) }) { promise.termina(it, ::lista) }

    override fun olvidar() = hilo.en({ it.olvidar() })

    override fun mcpLocal(promise: Promise) = promise.resolve(hilo.mcpLocal)

    override fun ponerMcpLocal(encendido: Boolean) { hilo.mcpLocal = encendido }

    override fun idioma(codigo: String) = hilo.idioma(codigo)

    override fun invalidate() {
        hilo.cerrar()
        super.invalidate()
    }

    private fun <T> Promise.termina(r: Result<T>, forma: (T) -> Any?) =
        r.fold({ resolve(forma(it)) }, { reject("ARKA", it.message ?: it.javaClass.simpleName, it) })

    private fun lista(r: List<Respuesta>) = Arguments.createArray().apply { r.forEach { pushMap(it.aMapa()) } }

    private fun Respuesta.aMapa(): WritableMap = Arguments.createMap().apply {
        putString("id", id)
        putString("texto", texto)
        putString("app", app.orEmpty())
        putString("estado", estado.name.lowercase())
        putString("pide", pide.orEmpty())
        putString("pagina", pagina.orEmpty())
        putString("reemplaza", reemplaza.orEmpty())
    }
}

class ArkaBrainPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaBrainSpec.NAME) ArkaBrainModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(
            NativeArkaBrainSpec.NAME to ReactModuleInfo(
                NativeArkaBrainSpec.NAME,
                NativeArkaBrainSpec.NAME,
                false, // canOverrideExistingModule
                false, // needsEagerInit
                false, // isCxxModule
                true, // isTurboModule
            ),
        )
    }
}
