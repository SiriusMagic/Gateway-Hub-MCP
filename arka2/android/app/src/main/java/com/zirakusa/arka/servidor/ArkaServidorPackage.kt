package com.zirakusa.arka.servidor

import android.app.Activity
import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.UiThreadUtil
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.salida.DialogoDeClave
import com.zirakusa.arka.salida.TextosDeLaClave
import com.zirakusa.arka.specs.NativeArkaServidorSpec
import com.zirakusa.gatewayhub.servidor.EstadoDelServidor
import com.zirakusa.gatewayhub.servidor.TelefonoServidor
import com.zirakusa.telefonoservidor.Tramas

/** El teléfono servidor para la interfaz. El código del QR va de la cámara (o de lo pegado) a la conexión sin pasar por JavaScript. */
class ArkaServidorModule(context: ReactApplicationContext) : NativeArkaServidorSpec(context) {
    private val servidor = TelefonoServidor(context)

    override fun estado(promise: Promise) = servidor.en({ estado() }) { promise.termina(it) { e -> e.aMapa() } }
    override fun mirar(promise: Promise) = servidor.en({ mirar() }) { promise.termina(it) { e -> e.aMapa() } }
    override fun olvidar(promise: Promise) = servidor.en({ olvidar() }) { promise.termina(it) { null } }
    override fun cortar() = servidor.cortar()
    override fun soltar() = servidor.soltar()

    override fun generar(id: String, peticion: String, promise: Promise) = servidor.generar(peticion, { tipo, dice ->
        emitOnTrozo(Arguments.createMap().apply { putString("id", id); putBoolean("texto", tipo == Tramas.TROZO); putString("dice", dice.toString()) })
    }) { promise.termina(it) { r -> r } }

    override fun escanear(textos: ReadableMap, promise: Promise) = lee(promise) { pantalla, fin -> LectorDeQr.abrir(pantalla, textos.aTextos(), fin) }
    override fun pegar(textos: ReadableMap, promise: Promise) = lee(promise) { pantalla, fin ->
        val t = textos.aTextos()
        DialogoDeClave.abrir(pantalla, TextosDeLaClave(t.titulo, t.detalle, t.aceptar, t.cancelar), "", fin)
    }

    private fun lee(promise: Promise, pide: (Activity, (String?) -> Unit) -> Unit) { UiThreadUtil.runOnUiThread {
        val pantalla = reactApplicationContext.currentActivity
        if (pantalla == null || pantalla.isFinishing) promise.resolve(CANCELADA)
        else pide(pantalla) { leido ->
            if (leido == null) promise.resolve(CANCELADA)
            else servidor.emparejar(leido, { emitOnEspera() }) { r -> promise.resolve(r.exceptionOrNull()?.let(TelefonoServidor::motivo).orEmpty()) }
        }
    } }

    override fun invalidate() {
        // La interfaz se va: nadie leería lo que siga llegando.
        servidor.cortar()
        servidor.soltar()
        super.invalidate()
    }

    private fun ReadableMap.aTextos() = TextosDeEmparejar(getString("titulo").orEmpty(), getString("detalle").orEmpty(), getString("otro").orEmpty(), getString("aceptar").orEmpty(), getString("cancelar").orEmpty())

    /** Al fallar sale solo el nombre del fallo. */
    private fun <T> Promise.termina(r: Result<T>, forma: (T) -> Any?) = r.fold({ resolve(forma(it)) }, { reject("SERVIDOR", TelefonoServidor.motivo(it)) })

    private fun EstadoDelServidor.aMapa() = Arguments.createMap().apply {
        putBoolean("emparejado", emparejado); putString("nombre", nombre); putString("modelo", modelo); putInt("contexto", contexto); putBoolean("directo", directo)
    }

    private companion object { const val CANCELADA = "CANCEL" }
}

class ArkaServidorPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaServidorSpec.NAME) ArkaServidorModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaServidorSpec.NAME to ReactModuleInfo(NativeArkaServidorSpec.NAME, NativeArkaServidorSpec.NAME, false, false, false, true))
    }
}
