package com.zirakusa.arka.codigo

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaCodigoSpec
import com.zirakusa.gatewayhub.codigo.NoSePuede
import com.zirakusa.gatewayhub.codigo.Taller

/** Los proyectos de «Código». Un fallo sale con su motivo (`No`) como código y el archivo como mensaje. */
class ArkaCodigoModule(context: ReactApplicationContext) : NativeArkaCodigoSpec(context) {
    private val taller = Taller(context)

    override fun lista(promise: Promise) = da(promise) { lista() }
    override fun crear(nombre: String, promise: Promise) = da(promise) { crear(nombre) }
    override fun renombrar(id: String, nombre: String, promise: Promise) = da(promise) { renombrar(id, nombre) }
    override fun borrar(id: String, promise: Promise) = da(promise) { borrar(id) }
    override fun estado(id: String, promise: Promise) = da(promise) { estado(id) }
    override fun charla(id: String, promise: Promise) = da(promise) { charla(id) }
    override fun ponerCharla(id: String, json: String, promise: Promise) = da(promise) { ponerCharla(id, json) }
    override fun leer(id: String, nombre: String, promise: Promise) = da(promise) { leer(id, nombre) }
    override fun usar(id: String, cual: String, datos: String, promise: Promise) = da(promise) { usar(id, cual, datos) }
    override fun quitar(id: String, nombre: String, promise: Promise) = da(promise) { quitar(id, nombre) }
    override fun punto(id: String, pide: String, promise: Promise) = da(promise) { punto(id, pide) }
    override fun deshacer(id: String, promise: Promise) = da(promise) { deshacer(id) }
    override fun guardar(id: String, promise: Promise) = da(promise) { guardar(id) }
    override fun descartar(id: String, promise: Promise) = da(promise) { descartar(id) }
    override fun cambiados(id: String, promise: Promise) = da(promise) { cambiados(id) }
    override fun diferencias(id: String, promise: Promise) = da(promise) { diferencias(id) }
    override fun pagina(id: String, entrada: String, promise: Promise) = da(promise) { pagina(id, entrada) }
    override fun exportar(id: String, promise: Promise) = da(promise) { exportar(id) }
    override fun importar(uri: String, carpeta: Boolean, nombre: String, promise: Promise) = da(promise) { importar(uri, carpeta, nombre) }

    override fun invalidate() { taller.cerrar(); super.invalidate() }

    private fun da(promise: Promise, hacer: Taller.() -> Any?) = taller.en(hacer) { r ->
        r.fold(promise::resolve) { if (it is NoSePuede) promise.reject(it.no.name, it.que) else promise.reject("FALLO", it.javaClass.simpleName) }
    }
}

class ArkaCodigoPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaCodigoSpec.NAME) ArkaCodigoModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaCodigoSpec.NAME to ReactModuleInfo(NativeArkaCodigoSpec.NAME, NativeArkaCodigoSpec.NAME, false, false, false, true))
    }
}
