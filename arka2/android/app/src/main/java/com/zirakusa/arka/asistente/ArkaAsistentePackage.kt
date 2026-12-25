package com.zirakusa.arka.asistente

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaAsistenteSpec
import com.zirakusa.gatewayhub.asistente.OidoDelTelefono
import com.zirakusa.gatewayhub.voz.Voces

/** Lo que Ajustes necesita saber del asistente. No puede abrir el panel ni encenderle el micrófono. */
class ArkaAsistenteModule(context: ReactApplicationContext) : NativeArkaAsistenteSpec(context) {
    private val avisa: () -> Unit = { emitOnPanel() }

    override fun initialize() { super.initialize(); AlAbrirse.avisa = avisa }

    override fun estado(promise: Promise) = promise.resolve(Arguments.createMap().apply {
        putBoolean("elegida", ArkaAsistente.loEs(reactApplicationContext))
        putBoolean("microfono", OidoDelTelefono.puede(reactApplicationContext))
        putString("voz", Voces(reactApplicationContext).cual()?.id.orEmpty())
        putDouble("tardo", AlAbrirse.tardo.toDouble())
    })

    override fun ajustes(promise: Promise) = promise.resolve(ArkaAsistente.abreAjustes(reactApplicationContext))

    override fun voz(modelo: String, idioma: String) = Voces(reactApplicationContext).elige(modelo, idioma)

    override fun invalidate() { if (AlAbrirse.avisa === avisa) AlAbrirse.avisa = null; super.invalidate() }
}

class ArkaAsistentePackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaAsistenteSpec.NAME) ArkaAsistenteModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaAsistenteSpec.NAME to ReactModuleInfo(NativeArkaAsistenteSpec.NAME, NativeArkaAsistenteSpec.NAME, false, false, false, true))
    }
}
