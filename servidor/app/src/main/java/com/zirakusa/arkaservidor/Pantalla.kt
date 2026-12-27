package com.zirakusa.arkaservidor

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import com.zirakusa.arkaservidor.modelo.Ofrecido
import com.zirakusa.arkaservidor.red.PermisosDelDirecto
import com.zirakusa.arkaservidor.ui.Manos
import com.zirakusa.arkaservidor.ui.Principal
import com.zirakusa.arkaservidor.ui.Tema

/** La única pantalla. No recibe nada de otras apps: lo que traiga el Intent que la abre no se mira. */
class Pantalla : ComponentActivity(), Manos {
    private val servidor by lazy { Servidor.de(this) }
    /** Lo que se hace después de preguntar por los avisos, se dejen o no: sin ellos funciona igual, pero no se ven. */
    private var despues: (() -> Unit)? = null
    private val avisos = registerForActivityResult(ActivityResultContracts.RequestPermission()) { despues?.invoke(); despues = null }
    private val elegir = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { servidor.copia(it); Servicio.empieza(this) } }

    private val permisoDelDirecto = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (PermisosDelDirecto.hay(this)) enciendeYa() else servidor.avisa(Aviso.PERMISO) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val e by servidor.mira().collectAsState()
            val secreto = e.codigo.isNotEmpty() || e.pregunta != null
            // El código no sale en capturas, en la pantalla de recientes ni en una pantalla compartida.
            LaunchedEffect(secreto) { if (secreto) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
            Tema { Principal(e, this) }
        }
        // «Dejar entrar» no se toca a través de una ventana de otra app puesta encima.
        findViewById<ViewGroup>(android.R.id.content).filterTouchesWhenObscured = true
    }

    private fun conAvisos(hacer: () -> Unit) {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return hacer()
        despues = hacer
        avisos.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override val nombre get() = servidor.nombre
    override fun llamar(nombre: String) = servidor.llamar(nombre)
    override fun modo(m: Modo) = servidor.modo(m)
    override fun enciende() {
        if (servidor.mira().value.modo == Modo.CASA || PermisosDelDirecto.hay(this)) return enciendeYa()
        // Android lo llama de una manera que asusta: primero se dice para qué es.
        AlertDialog.Builder(this).setTitle(R.string.permiso).setMessage(if (Build.VERSION.SDK_INT >= 33) R.string.permiso_cercanos else R.string.permiso_ubicacion)
            .setPositiveButton(R.string.permiso_seguir) { _, _ -> permisoDelDirecto.launch(PermisosDelDirecto.faltan(this)) }
            .setNegativeButton(R.string.permiso_no) { _, _ -> servidor.avisa(Aviso.PERMISO) }.setOnCancelListener { servidor.avisa(Aviso.PERMISO) }.show()
    }
    private fun enciendeYa() = conAvisos { servidor.enciende(); Servicio.empieza(this) }
    override fun apaga() = servidor.apaga()
    override fun ensena() = servidor.ensena()
    override fun esconde() = servidor.esconde()
    /** Otro, solo si se sigue mirando: sin nadie delante no se queda la puerta abierta. */
    override fun caduco() = if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) servidor.ensena() else servidor.esconde()
    override fun quitar(id: String) = servidor.quitar(id)
    override fun papel(p: Papel) = servidor.papel(p)
    override fun ponAyudante(codigo: String) = servidor.ponAyudante(codigo)
    override fun quitaAyudante() = servidor.quitaAyudante()
    override fun reparte(si: Boolean) = servidor.reparte(si)
    override fun borraPesos() = servidor.borraPesos()
    override fun baja(o: Ofrecido) = conAvisos { servidor.baja(o); Servicio.empieza(this) }
    override fun dejaDeBajar() = servidor.dejaDeBajar()
    override fun archivo() = elegir.launch(arrayOf("*/*"))
    override fun elegir(id: String) = servidor.elegir(id)
    override fun borrar(id: String) = servidor.borrar(id)
    override fun cabe(bytes: Long) = servidor.cabe(bytes)
    override fun aMedias(o: Ofrecido) = servidor.aMedias(o)

    override fun copiaCodigo(codigo: String) {
        val c = ClipData.newPlainText(getString(R.string.app), codigo)
        // Que el teclado no lo enseñe ni lo recuerde.
        c.description.extras = PersistableBundle().apply { putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(c)
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copiado, Toast.LENGTH_SHORT).show()
    }

    override fun licencias() {
        AlertDialog.Builder(this).setTitle(R.string.licencias).setMessage(assets.open("licencias.txt").bufferedReader().readText()).setPositiveButton(R.string.listo, null).show()
    }
}
