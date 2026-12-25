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
