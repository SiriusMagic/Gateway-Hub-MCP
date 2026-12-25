package com.zirakusa.arka.paginas

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaPaginasSpec
import com.zirakusa.gatewayhub.paginas.PaginasDeArka

/** Las páginas de Arka en Ajustes. Solo las toca la persona: ni el modelo ni una orden llegan aquí. */
class ArkaPaginasModule(context: ReactApplicationContext) : NativeArkaPaginasSpec(context) {
    private val paginas = PaginasDeArka(context)

    override fun apps(promise: Promise) = da(promise) { apps() }
    override fun conectar(paquete: String, si: Boolean, promise: Promise) = da(promise) { conectar(paquete, si) }
    override fun conectarTodas(si: Boolean, promise: Promise) = da(promise) { conectarTodas(si) }
    override fun abrir(paquete: String, conexion: Boolean, promise: Promise) = da(promise) { abrir(paquete, conexion) }
    override fun memoria(promise: Promise) = da(promise) { memoria() }
    override fun encenderMemoria(si: Boolean, promise: Promise) = da(promise) { encenderMemoria(si) }
    override fun guardarRecuerdo(id: String, texto: String, promise: Promise) = da(promise) { guardarRecuerdo(id, texto) }
    override fun olvidarRecuerdo(id: String, promise: Promise) = da(promise) { olvidarRecuerdo(id) }
    override fun memoriaParaElModelo(promise: Promise) = da(promise) { memoriaParaElModelo() }
    override fun frases(promise: Promise) = da(promise) { frases() }
    override fun ordenes(promise: Promise) = da(promise) { ordenes() }
    override fun ensenar(texto: String, intento: String, promise: Promise) = da(promise) { ensenar(texto, intento) }
    override fun noEsOrden(texto: String, promise: Promise) = da(promise) { noEsOrden(texto) }
    override fun olvidarFrase(intento: String, texto: String, promise: Promise) = da(promise) { olvidarFrase(intento, texto) }

    override fun tareas(promise: Promise) = da(promise) { tareas() }
    override fun guardarTarea(json: String, promise: Promise) = da(promise) { guardarTarea(json) }
    override fun encenderTarea(id: String, si: Boolean, promise: Promise) = da(promise) { encenderTarea(id, si) }
    override fun borrarTarea(id: String, promise: Promise) = da(promise) { borrarTarea(id) }
    override fun seguridad(promise: Promise) = da(promise) { seguridad() }
    override fun borrarCierres(promise: Promise) = da(promise) { borrarCierres() }
    override fun puertos(completo: Boolean, promise: Promise) = paginas.puertos(completo) { r ->
        r.fold(promise::resolve) { promise.reject("ARKA", it.javaClass.simpleName) }
    }
    override fun dejarDeMirar() = paginas.dejarDeMirar()

    override fun invalidate() {
        paginas.cerrar()
        super.invalidate()
    }

    private fun da(promise: Promise, hacer: PaginasDeArka.() -> Any?) =
        paginas.en(hacer) { r -> r.fold(promise::resolve) { promise.reject("ARKA", it.javaClass.simpleName) } }
}

class ArkaPaginasPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaPaginasSpec.NAME) ArkaPaginasModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaPaginasSpec.NAME to ReactModuleInfo(NativeArkaPaginasSpec.NAME, NativeArkaPaginasSpec.NAME, false, false, false, true))
    }
}
