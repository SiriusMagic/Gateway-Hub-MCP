package com.zirakusa.arka.revisar

import android.net.Uri
import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaRevisarSpec
import com.zirakusa.gatewayhub.revisar.NoSeRevisa
import com.zirakusa.gatewayhub.revisar.Parado
import com.zirakusa.gatewayhub.revisar.Revisor

/** «Revisar una app». Un fallo sale con su motivo como código, y sin nada de la app dentro. */
class ArkaRevisarModule(context: ReactApplicationContext) : NativeArkaRevisarSpec(context) {
    private val revisor = Revisor(context)

    override fun apps(promise: Promise) = da(promise) { apps() }
    override fun busca(dicho: String, promise: Promise) = da(promise) { busca(dicho) }
    override fun activas(promise: Promise) = da(promise) { activas() }
    override fun archivo(uri: String, promise: Promise) { val vez = revisor.turno(); da(promise) { archivo(Uri.parse(uri), vez) } }
    override fun instalada(paquete: String, promise: Promise) { val vez = revisor.turno(); da(promise) { instalada(paquete, vez) } }
    override fun parar() = revisor.parar()
    override fun lista(id: Double, cual: String, texto: String, desde: Double, promise: Promise) = da(promise) { lista(id.toInt(), cual, texto, desde.toInt()) }
    override fun texto(id: Double, promise: Promise) = da(promise) { texto(id.toInt()) }
    override fun paraElModelo(id: Double, promise: Promise) = da(promise) { paraElModelo(id.toInt()) }
    override fun olvida(promise: Promise) = da(promise) { olvida() }

    override fun invalidate() { revisor.cerrar(); super.invalidate() }

    private fun da(promise: Promise, hacer: Revisor.() -> Any?) = revisor.en(hacer) { r ->
        r.fold(promise::resolve) {
            when (it) {
                is NoSeRevisa -> promise.reject(it.motivo.name, it.motivo.name)
                is Parado -> promise.reject("PARADO", "PARADO")
                else -> promise.reject("FALLO", it.javaClass.simpleName)
            }
        }
    }
}

class ArkaRevisarPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaRevisarSpec.NAME) ArkaRevisarModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaRevisarSpec.NAME to ReactModuleInfo(NativeArkaRevisarSpec.NAME, NativeArkaRevisarSpec.NAME, false, false, false, true))
    }
}
