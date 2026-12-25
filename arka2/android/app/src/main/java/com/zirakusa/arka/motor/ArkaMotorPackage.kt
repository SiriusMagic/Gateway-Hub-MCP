package com.zirakusa.arka.motor

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.zirakusa.arka.specs.NativeArkaMotorSpec
import com.zirakusa.gatewayhub.assistant.asr.TranscribeService
import com.zirakusa.gatewayhub.motor.MotorDeArka
import com.zirakusa.gatewayhub.motor.MotorDeArka.Motivo
import com.zirakusa.gatewayhub.motor.MotorDeArka.Pedido
import java.util.concurrent.ConcurrentHashMap

/** Lleva a la interfaz lo que piden las apps de la familia y trae lo que contesta su modelo. */
class ArkaMotorModule(context: ReactApplicationContext) : NativeArkaMotorSpec(context), MotorDeArka.Interfaz {
    override fun escuchando() {
        MotorDeArka.abre(this)
        TranscribeService.resume(reactApplicationContext)
    }

    override fun pide(p: Pedido) = when (p) {
        is Pedido.Texto -> emitOnTexto(Arguments.createMap().apply {
            putString("id", p.id); putString("sistema", p.sistema); putString("usuario", p.usuario)
            putDouble("temperatura", p.temperatura); putDouble("limite", p.limite.toDouble())
        })
        is Pedido.Dictado -> emitOnDictado(Arguments.createMap().apply { putString("id", p.id); putString("audio", p.audio) })
    }

    override fun para(id: String) = emitOnPara(id)

    override fun aceptar(id: String, promise: Promise) = promise.resolve(MotorDeArka.acepta(id))

    override fun contestar(id: String, texto: String, detalle: String) = MotorDeArka.contesta(id, MotorDeArka.Contestado(texto, detalle))

    override fun rechazar(id: String, motivo: String) =
        MotorDeArka.rechaza(id, Motivo.entries.firstOrNull { it.name == motivo } ?: Motivo.FALLO)

    /** Uno por cada cosa cargada: «modelo» y «voz». */
    private val soltar = ConcurrentHashMap<String, SoltarLuego>()
    override fun avisarLuego(que: String, ms: Double) = soltar.computeIfAbsent(que) {
        SoltarLuego(reactApplicationContext.applicationContext) { motivo ->
            emitOnSoltar(Arguments.createMap().apply { putString("que", que); putString("motivo", motivo) })
        }
    }.empieza(ms.toLong())
    override fun noAvisar(que: String) { soltar[que]?.deja() }

    override fun invalidate() {
        soltar.values.forEach(SoltarLuego::deja)
        MotorDeArka.cierra(this)
        super.invalidate()
    }
}

class ArkaMotorPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
        if (name == NativeArkaMotorSpec.NAME) ArkaMotorModule(reactContext) else null

    override fun getReactModuleInfoProvider() = ReactModuleInfoProvider {
        mapOf(NativeArkaMotorSpec.NAME to ReactModuleInfo(NativeArkaMotorSpec.NAME, NativeArkaMotorSpec.NAME, false, false, false, true))
    }
}
