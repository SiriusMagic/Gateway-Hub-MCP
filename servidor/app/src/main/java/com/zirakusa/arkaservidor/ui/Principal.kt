package com.zirakusa.arkaservidor.ui

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zirakusa.arkaservidor.Aviso
import com.zirakusa.arkaservidor.Estado
import com.zirakusa.arkaservidor.Fase
import com.zirakusa.arkaservidor.Modo
import com.zirakusa.arkaservidor.R
import com.zirakusa.arkaservidor.Ritmo
import com.zirakusa.arkaservidor.modelo.Modelos
import com.zirakusa.arkaservidor.modelo.Ofrecido
import com.zirakusa.arkaservidor.red.Puerta
import java.util.Date
import kotlinx.coroutines.delay

/** Lo que se puede tocar. */
interface Manos {
    val nombre: String
    fun llamar(nombre: String)
    fun modo(m: Modo)
    fun enciende()
    fun apaga()
    fun ensena()
    fun esconde()
    /** Pasaron los dos minutos con el código delante. */
    fun caduco()
    fun copiaCodigo(codigo: String)
    fun quitar(id: String)
    fun baja(o: Ofrecido)
    fun dejaDeBajar()
    fun archivo()
    fun elegir(id: String)
    fun borrar(id: String)
    fun cabe(bytes: Long): Boolean
    fun aMedias(o: Ofrecido): Long
    fun licencias()
}

@Composable
fun Principal(e: Estado, m: Manos) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    val pregunta = e.pregunta
    when {
        pregunta != null -> Preguntar(pregunta.nombre, pregunta::contesta)
        e.codigo.isNotEmpty() -> Emparejar(e.codigo, m)
        else -> Portada(e, m)
    }
}

@Composable
private fun Hoja(que: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp), content = que)
}

/** Ocupa toda la pantalla: no hay nada debajo que se pueda tocar por error. */
@Composable
private fun Preguntar(nombre: String, contesta: (Boolean) -> Unit) = Hoja {
    Spacer(Modifier.height(48.dp))
    Titulo(stringResource(R.string.pregunta, nombre), Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
    Text(stringResource(R.string.pregunta_dice), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    Boton(stringResource(R.string.dejar_entrar)) { contesta(true) }
    OutlinedButton({ contesta(false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.no)) }
}

@Composable
private fun Emparejar(codigo: String, m: Manos) = Hoja {
    var queda by remember(codigo) { mutableIntStateOf((Puerta.DURA_MS / 1000).toInt()) }
    LaunchedEffect(codigo) {
        val fin = android.os.SystemClock.elapsedRealtime() + Puerta.DURA_MS
        while (queda > 0) { delay(500); queda = ((fin - android.os.SystemClock.elapsedRealtime()) / 1000).toInt().coerceAtLeast(0) }
        m.caduco()
    }
    Titulo(stringResource(R.string.emparejar))
    Text(stringResource(R.string.emparejar_como), style = MaterialTheme.typography.bodyLarge)
    Qr(codigo, stringResource(R.string.qr), Modifier.fillMaxWidth())
    Text(stringResource(R.string.caduca, queda), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton({ m.copiaCodigo(codigo) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.copiar)) }
    Nota(stringResource(R.string.copiar_dice))
    Boton(stringResource(R.string.listo)) { m.esconde() }
}

@Composable
private fun Portada(e: Estado, m: Manos) = Hoja {
    Titulo(stringResource(R.string.app))
    Text(stringResource(R.string.lema), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Interruptor(e, m)
    if (e.fase == Fase.ENCENDIDO) Boton(stringResource(R.string.emparejar)) { m.ensena() }
    Telefonos(e, m)
    LosModelos(e, m)
    EsteTelefono(e, m)
    Nota(stringResource(R.string.privado))
    Nota(stringResource(R.string.consejo))
    TextButton(m::licencias) { Text(stringResource(R.string.licencias)) }
}

@Composable
private fun Interruptor(e: Estado, m: Manos) = Tarjeta(null) {
    val (color, titulo, dice) = when (e.fase) {
        Fase.APAGADO -> Triple(MaterialTheme.colorScheme.outline, R.string.apagado, R.string.apagado_dice)
        Fase.ENCENDIENDO -> Triple(Ambar, R.string.encendiendo, R.string.encendiendo_dice)
        Fase.ENCENDIDO -> Triple(Verde, if (e.contesta) R.string.contestando else R.string.encendido, if (e.modo == Modo.DIRECTO) R.string.encendido_dice_directo else R.string.encendido_dice)
    }
    Row(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Column {
            Text(stringResource(titulo), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(stringResource(dice), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    e.aviso?.let {
        Text(stringResource(when (it) {
            Aviso.SIN_WIFI -> R.string.fallo_sin_wifi; Aviso.SIN_WIFI_YA -> R.string.fallo_sin_wifi_ya; Aviso.CALOR -> R.string.fallo_calor; Aviso.BATERIA -> R.string.fallo_bateria
            Aviso.MODELO -> R.string.fallo_modelo; Aviso.MEMORIA -> R.string.fallo_memoria; Aviso.PLANTILLA -> R.string.fallo_plantilla; Aviso.PUERTO -> R.string.fallo_puerto; Aviso.FALLO -> R.string.fallo_otro
            Aviso.WIFI_APAGADA -> R.string.fallo_wifi_apagada; Aviso.DIRECTO_NO -> R.string.fallo_directo_no; Aviso.DIRECTO_OCUPADO -> R.string.fallo_directo_ocupado
            Aviso.DIRECTO_FALLO -> R.string.fallo_directo; Aviso.DIRECTO_YA -> R.string.fallo_directo_ya; Aviso.PERMISO -> R.string.fallo_permiso
        }), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
    if (e.ritmo == Ritmo.SUAVE) Text(stringResource(R.string.ritmo_suave), color = Ambar)
    if (e.fase == Fase.APAGADO) Column(Modifier.selectableGroup()) {
        Text(stringResource(R.string.modo), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Modo.entries.forEach { x ->
            val (que, detalle) = if (x == Modo.CASA) R.string.modo_casa to R.string.modo_casa_dice else R.string.modo_directo to R.string.modo_directo_dice
            Row(Modifier.fillMaxWidth().selectable(x == e.modo, role = Role.RadioButton) { m.modo(x) }.heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(x == e.modo, null, Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) { Text(stringResource(que)); if (x == e.modo) Nota(stringResource(detalle)) }
            }
        }
    }
    if (e.fase == Fase.APAGADO) Boton(stringResource(R.string.encender), e.elegido.isNotEmpty() && e.bajada == null) { m.enciende() }
    else OutlinedButton(m::apaga, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.apagar)) }
}

@Composable
private fun Telefonos(e: Estado, m: Manos) = Tarjeta(stringResource(R.string.telefonos)) {
    var quita by rememberSaveable { mutableStateOf<String?>(null) }
    if (e.telefonos.isEmpty()) Nota(stringResource(R.string.sin_telefonos))
    val c = LocalContext.current
    e.telefonos.forEach { t ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(t.nombre); Nota(stringResource(R.string.desde, DateFormat.getMediumDateFormat(c).format(Date(t.desde)))) }
            TextButton({ quita = t.id }) { Text(stringResource(R.string.quitar)) }
        }
    }
    e.telefonos.find { it.id == quita }?.let { t ->
        Seguro(stringResource(R.string.quitar_pregunta, t.nombre), stringResource(R.string.quitar_dice), stringResource(R.string.quitar), { quita = null }) { m.quitar(t.id) }
    }
}

@Composable
private fun LosModelos(e: Estado, m: Manos) = Tarjeta(stringResource(R.string.modelo)) {
    var borra by rememberSaveable { mutableStateOf<String?>(null) }
    val quieto = e.fase == Fase.APAGADO && e.bajada == null
    val c = LocalContext.current
    if (e.modelos.isEmpty()) Nota(stringResource(R.string.sin_modelo))
    e.modelos.forEach { x ->
        Row(Modifier.fillMaxWidth().selectable(x.id == e.elegido, quieto, Role.RadioButton) { m.elegir(x.id) }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(x.id == e.elegido, null, Modifier.padding(end = 12.dp), enabled = quieto)
            Column(Modifier.weight(1f)) { Text(x.nombre); Nota(Formatter.formatShortFileSize(c, x.archivo.length())) }
            TextButton({ borra = x.id }, enabled = quieto) { Text(stringResource(R.string.borrar)) }
        }
    }
    val b = e.bajada
    if (b != null) {
        Text(if (b.que.isEmpty()) stringResource(R.string.copiando) else stringResource(R.string.bajando, b.que))
        if (b.total > 0) LinearProgressIndicator({ b.van.toFloat() / b.total }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Formatter.formatShortFileSize(c, b.van) + if (b.total > 0) " / " + Formatter.formatShortFileSize(c, b.total) else "", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(m::dejaDeBajar) { Text(stringResource(R.string.dejar)) }
        }
    } else if (e.fase == Fase.APAGADO) {
        e.falloDeBajada?.let {
            Text(stringResource(when (it) { "SITIO" -> R.string.baja_sitio; "RED" -> R.string.baja_red; "NO_COINCIDE" -> R.string.baja_no_coincide; "NO_ES" -> R.string.baja_no_es; else -> R.string.baja_leer }), color = MaterialTheme.colorScheme.error)
        }
        Modelos.OFRECIDOS.filter { o -> e.modelos.none { it.id == o.id } }.forEach { o ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(o.nombre); Nota(Formatter.formatShortFileSize(c, o.bytes) + " · Hugging Face · Apache 2.0")
                    if (!m.cabe(o.bytes)) Text(stringResource(R.string.no_cabe), style = MaterialTheme.typography.bodySmall, color = Ambar)
                }
                TextButton({ m.baja(o) }) { Text(stringResource(if (m.aMedias(o) > 0) R.string.seguir else R.string.descargar)) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        TextButton(m::archivo) { Text(stringResource(R.string.usar_archivo)) }
        Nota(stringResource(R.string.archivo_copia))
    }
    e.modelos.find { it.id == borra }?.let { x ->
        Seguro(stringResource(R.string.borrar_pregunta, x.nombre), stringResource(R.string.borrar_dice), stringResource(R.string.borrar), { borra = null }) { m.borrar(x.id) }
    }
}

@Composable
private fun EsteTelefono(e: Estado, m: Manos) = Tarjeta(stringResource(R.string.telefono)) {
    var nombre by rememberSaveable { mutableStateOf(m.nombre) }
    var guardado by rememberSaveable { mutableStateOf(m.nombre) }
    if (e.fase != Fase.APAGADO) {
        if (e.salud.carga >= 0) Dato(stringResource(R.string.bateria), stringResource(if (e.salud.cargando) R.string.cargando else R.string.carga, e.salud.carga))
        if (e.salud.grados > 0) Dato(stringResource(R.string.temperatura), stringResource(R.string.grados, e.salud.grados))
        if (e.respuestas > 0) Dato(stringResource(R.string.uso), stringResource(R.string.uso_dice, e.respuestas, e.velocidad))
        if (e.contexto > 0) Dato(stringResource(R.string.memoria), stringResource(R.string.memoria_dice, e.contexto.toString()))
        Dato(stringResource(R.string.nombre), guardado)
    } else {
        OutlinedTextField(nombre, { nombre = it.take(32) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.nombre)) }, singleLine = true)
        if (nombre != guardado) TextButton({ m.llamar(nombre); nombre = m.nombre; guardado = nombre }) { Text(stringResource(R.string.guardar)) }
    }
}

@Composable
private fun Dato(que: String, cuanto: String) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(16.dp)) {
    Text(que, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(cuanto, Modifier.weight(1f), textAlign = TextAlign.End)
}

@Composable
private fun Seguro(titulo: String, dice: String, si: String, cierra: () -> Unit, hace: () -> Unit) = AlertDialog(cierra, { TextButton({ hace(); cierra() }) { Text(si, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(cierra) { Text(stringResource(R.string.cancelar)) } }, title = { Text(titulo) }, text = { Text(dice) })

@Composable
private fun Titulo(t: String, modifier: Modifier = Modifier) = Text(t, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun Nota(t: String) = Text(t, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Boton(t: String, se: Boolean = true, toca: () -> Unit) = Button(toca, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = se) { Text(t) }

@Composable
private fun Tarjeta(titulo: String?, que: @Composable ColumnScope.() -> Unit) = Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
        titulo?.let { Text(it, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        que()
    }
}
