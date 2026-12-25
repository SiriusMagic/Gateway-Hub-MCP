package com.zirakusa.arka.entradas

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaEntradasSpec

/** Le dice a la interfaz por dónde ha entrado la persona. */
class ArkaEntradasModule(context: ReactApplicationContext) : NativeArkaEntradasSpec(context) {
    private val avisa: () -> Unit = { emitOnEntrada() }

    override fun initialize() {
        super.initialize()
        Entradas.aviso = avisa
    }

    override fun tomar(promise: Promise) {
        val e = Entradas.toma()
        promise.resolve(Arguments.createMap().apply {
            putString("tipo", when (e) {
                Entrada.Hablar -> "hablar"
                Entrada.ChatNuevo -> "nuevo"
                null -> ""
            })
        })
    }

    override fun invalidate() {
        if (Entradas.aviso === avisa) Entradas.aviso = null
        super.invalidate()
    }
}

class ArkaEntradasPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaEntradasSpec.NAME) ArkaEntradasModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaEntradasSpec.NAME to ReactModuleInfo(NativeArkaEntradasSpec.NAME, NativeArkaEntradasSpec.NAME, false, false, false, true))
    }
}
