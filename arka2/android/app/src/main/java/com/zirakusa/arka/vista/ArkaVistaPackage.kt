package com.zirakusa.arka.vista

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.facebook.react.uimanager.SimpleViewManager
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.UIManagerHelper
import com.facebook.react.uimanager.ViewManager
import com.facebook.react.uimanager.events.Event
import com.facebook.react.viewmanagers.ArkaVistaAisladaManagerDelegate
import com.facebook.react.viewmanagers.ArkaVistaAisladaManagerInterface
import com.zirakusa.gatewayhub.vista.VistaAislada

/** [VistaAislada] en React Native. La página se enseña cuando ya han llegado las dos propiedades, y solo si cambian. */
class ArkaVistaManager : SimpleViewManager<VistaAislada>(), ArkaVistaAisladaManagerInterface<VistaAislada> {
    private class Pedido { var html = ""; var js = false; var nuevo = true }
    private val pedidos = java.util.WeakHashMap<VistaAislada, Pedido>()
    private val delegado = ArkaVistaAisladaManagerDelegate(this)

    override fun getName() = NOMBRE
    override fun getDelegate() = delegado

    override fun createViewInstance(context: ThemedReactContext) = VistaAislada(context).also { v ->
        pedidos[v] = Pedido()
        fun da(e: (Int) -> Event<*>) { UIManagerHelper.getEventDispatcherForReactTag(context, v.id)?.dispatchEvent(e(UIManagerHelper.getSurfaceId(v))) }
        v.alAvisar = { a -> da { Aviso(it, v.id, a.name) } }
        v.alFallar = { que, linea -> da { Fallo(it, v.id, que, linea) } }
    }

    override fun setHtml(view: VistaAislada, value: String?) { pedidos[view]?.let { if (it.html != value.orEmpty()) { it.html = value.orEmpty(); it.nuevo = true } } }
    override fun setConJavaScript(view: VistaAislada, value: Boolean) { pedidos[view]?.let { if (it.js != value) { it.js = value; it.nuevo = true } } }

    override fun onAfterUpdateTransaction(view: VistaAislada) {
        super.onAfterUpdateTransaction(view)
        pedidos[view]?.takeIf { it.nuevo }?.let { it.nuevo = false; view.ensenar(it.html, it.js) }
    }

    override fun onDropViewInstance(view: VistaAislada) { pedidos.remove(view); view.quitar(); super.onDropViewInstance(view) }

    private class Aviso(superficie: Int, vista: Int, private val que: String) : Event<Aviso>(superficie, vista) {
        override fun getEventName() = "topAviso"
        override fun getEventData() = Arguments.createMap().apply { putString("que", que) }
    }

    private class Fallo(superficie: Int, vista: Int, private val que: String, private val linea: Int) : Event<Fallo>(superficie, vista) {
        override fun getEventName() = "topFallo"
        override fun canCoalesce() = false
        override fun getEventData() = Arguments.createMap().apply { putString("que", que); putInt("linea", linea) }
    }

    companion object { const val NOMBRE = "ArkaVistaAislada" }
}

class ArkaVistaPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? = null
    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider { emptyMap() }
    override fun createViewManagers(reactContext: ReactApplicationContext): List<ViewManager<*, *>> = listOf(ArkaVistaManager())
}
