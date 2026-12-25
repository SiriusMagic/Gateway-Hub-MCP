package com.zirakusa.arka.salida

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.UiThreadUtil
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaSalidaSpec
import com.zirakusa.gatewayhub.salida.EstadoDeLaSalida
import com.zirakusa.gatewayhub.salida.Salida

/** «Salida a internet» para la interfaz. La clave no pasa por aquí: se escribe en [DialogoDeClave] y no sale de Android. */
class ArkaSalidaModule(context: ReactApplicationContext) : NativeArkaSalidaSpec(context) {
    private val salida = Salida(context)

    override fun estado(promise: Promise) = salida.en({ estado() }) { promise.termina(it) { e -> e.aMapa() } }
    override fun guardar(direccion: String, modelo: String, promise: Promise) = salida.en({ guardar(direccion, modelo) }) { promise.termina(it) { m -> m } }
    override fun olvidarClave(promise: Promise) = salida.en({ olvidarClave() }) { promise.termina(it) { null } }
    override fun borrarCredenciales(promise: Promise) = salida.en({ borrarCredenciales() }) { promise.termina(it) { ok -> ok } }
    override fun avisoVisto() = salida.en({ avisoVisto() }) {}
    override fun encender(si: Boolean, promise: Promise) = promise.termina(runCatching { salida.encender(si) }) { ok -> ok }
    override fun cortar() = salida.cortar()
    override fun probar(promise: Promise) = salida.probar { r -> promise.resolve(r.exceptionOrNull()?.let(Salida::motivo).orEmpty()) }
    override fun preguntar(mensajes: String, promise: Promise) = salida.preguntar(mensajes) { promise.termina(it) { t -> t } }

    override fun pedirClave(textos: ReadableMap, promise: Promise) {
        val t = TextosDeLaClave(textos.getString("titulo").orEmpty(), textos.getString("detalle").orEmpty(), textos.getString("guardar").orEmpty(), textos.getString("cancelar").orEmpty())
        UiThreadUtil.runOnUiThread {
            val pantalla = reactApplicationContext.currentActivity
            if (pantalla == null || pantalla.isFinishing) promise.resolve(CANCELADA)
            else salida.en({ estado().servidor }) { r ->
                val servidor = r.getOrNull().orEmpty()
                UiThreadUtil.runOnUiThread {
                    if (servidor.isEmpty() || pantalla.isFinishing) promise.resolve(if (servidor.isEmpty()) "ADDRESS" else CANCELADA)
                    else DialogoDeClave.abrir(pantalla, t, servidor) { clave ->
                        if (clave == null) promise.resolve(CANCELADA)
                        else salida.en({ guardarClave(clave, servidor) }) { promise.termina(it) { m -> m } }
                    }
                }
            }
        }
    }

    /** Al fallar sale solo el nombre del fallo, sin la excepción: podría citar la dirección. */
    private fun <T> Promise.termina(r: Result<T>, forma: (T) -> Any?) = r.fold({ resolve(forma(it)) }, { reject("SALIDA", Salida.motivo(it)) })

    private fun EstadoDeLaSalida.aMapa() = Arguments.createMap().apply {
        putBoolean("encendida", encendida)
        putBoolean("configurada", configurada)
        putString("direccion", direccion)
        putString("modelo", modelo)
        putString("servidor", servidor)
        putBoolean("tieneClave", tieneClave)
        putBoolean("avisoDeBorrado", avisoDeBorrado)
    }

    private companion object { const val CANCELADA = "CANCEL" }
}

class ArkaSalidaPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaSalidaSpec.NAME) ArkaSalidaModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaSalidaSpec.NAME to ReactModuleInfo(NativeArkaSalidaSpec.NAME, NativeArkaSalidaSpec.NAME, false, false, false, true))
    }
}
