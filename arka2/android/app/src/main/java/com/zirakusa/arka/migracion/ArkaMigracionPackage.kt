package com.zirakusa.arka.migracion

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaMigracionSpec
import com.zirakusa.gatewayhub.migracion.Migracion

/** Lo que dejó Arka 1.1.2, para que la interfaz lo guarde a su manera (`src/arka/migracion.ts`). */
class ArkaMigracionModule(context: ReactApplicationContext) : NativeArkaMigracionSpec(context) {
    private val migracion = Migracion(context)

    override fun chats(desde: Double, promise: Promise) = da(promise) { chats(desde.toInt()) }
    override fun chatsHechos(copiados: Double, danados: Double, promise: Promise) = da(promise) { chatsHechos(copiados.toInt(), danados.toInt()) }
    override fun estado(promise: Promise) = da(promise) { estado() }
    override fun mover(id: String, versionDeVoz: Double, promise: Promise) = da(promise) { mover(id, versionDeVoz.toInt()) }
    override fun registrado(id: String, promise: Promise) = da(promise) { registrado(id) }
    override fun devolver(id: String, promise: Promise) = da(promise) { devolver(id) }
    override fun reintentar(id: String, promise: Promise) = da(promise) { reintentar(id) }
    override fun borrar(id: String, promise: Promise) = da(promise) { borrar(id) }
    override fun borrarChats(promise: Promise) = da(promise) { borrarChats() }
    override fun avisoVisto(promise: Promise) = da(promise) { avisoVisto() }

    override fun invalidate() {
        migracion.cerrar()
        super.invalidate()
    }

    private fun da(promise: Promise, hacer: Migracion.() -> Any?) =
        migracion.en(hacer) { r -> r.fold(promise::resolve) { promise.reject("ARKA", it.message ?: it.javaClass.simpleName) } }
}

class ArkaMigracionPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaMigracionSpec.NAME) ArkaMigracionModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaMigracionSpec.NAME to ReactModuleInfo(NativeArkaMigracionSpec.NAME, NativeArkaMigracionSpec.NAME, false, false, false, true))
    }
}
