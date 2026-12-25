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
        when (val e = Entradas.toma()) {
            Entrada.Hablar -> promise.da("hablar")
            Entrada.ChatNuevo -> promise.da("nuevo")
            is Entrada.Dicho -> promise.da("dicho", Compartir.Leido(e.texto, emptyList(), false, 0))
            is Entrada.Pagina -> promise.da("pagina", Compartir.Leido(e.pagina, emptyList(), false, 0))
            is Entrada.Compartido -> Compartir.lee(reactApplicationContext, e) { promise.da("compartido", it) }
            null -> promise.da("")
        }
    }

    private fun Promise.da(tipo: String, l: Compartir.Leido? = null) = resolve(Arguments.createMap().apply {
        putString("tipo", tipo)
        putString("texto", l?.texto.orEmpty())
        putArray("imagenes", Arguments.createArray().apply { l?.imagenes?.forEach(::pushString) })
        putBoolean("cortado", l?.cortado == true)
        putDouble("sinLeer", (l?.sinLeer ?: 0).toDouble())
    })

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
