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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.Switch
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
import com.zirakusa.arkaservidor.Buscando
import com.zirakusa.arkaservidor.Estado
import com.zirakusa.arkaservidor.Fase
import com.zirakusa.arkaservidor.Modo
import com.zirakusa.arkaservidor.Papel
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
    fun papel(p: Papel)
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
    fun ponAyudante(codigo: String)
    fun quitaAyudante()
    fun reparte(si: Boolean)
    fun borraPesos()
}

@Composable
fun Principal(e: Estado, m: Manos) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    val pregunta = e.pregunta
    when {
        pregunta != null -> Preguntar(pregunta.nombre, e.papel == Papel.AYUDANTE, pregunta::contesta)
        e.codigo.isNotEmpty() -> Emparejar(e.codigo, e.papel == Papel.AYUDANTE, m)
        else -> Portada(e, m)
    }
}

@Composable
private fun Hoja(que: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), Alignment.TopCenter) {
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp), content = que)
}

/** Ocupa toda la pantalla: no hay nada debajo que se pueda tocar por error. */
@Composable
private fun Preguntar(nombre: String, ayuda: Boolean, contesta: (Boolean) -> Unit) = Hoja {
    Spacer(Modifier.height(48.dp))
    Titulo(stringResource(R.string.pregunta, nombre), Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
    Text(stringResource(if (ayuda) R.string.pregunta_dice_ayuda else R.string.pregunta_dice), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    Boton(stringResource(R.string.dejar_entrar)) { contesta(true) }
    OutlinedButton({ contesta(false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.no)) }
}

@Composable
private fun Emparejar(codigo: String, ayuda: Boolean, m: Manos) = Hoja {
    var queda by remember(codigo) { mutableIntStateOf((Puerta.DURA_MS / 1000).toInt()) }
    LaunchedEffect(codigo) {
        val fin = android.os.SystemClock.elapsedRealtime() + Puerta.DURA_MS
        while (queda > 0) { delay(500); queda = ((fin - android.os.SystemClock.elapsedRealtime()) / 1000).toInt().coerceAtLeast(0) }
        m.caduco()
    }
    Titulo(stringResource(R.string.emparejar))
    Text(stringResource(if (ayuda) R.string.emparejar_como_ayuda else R.string.emparejar_como), style = MaterialTheme.typography.bodyLarge)
    Qr(codigo, stringResource(R.string.qr), Modifier.fillMaxWidth())
    Text(stringResource(R.string.caduca, queda), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton({ m.copiaCodigo(codigo) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.copiar)) }
    Nota(stringResource(if (ayuda) R.string.copiar_dice_ayuda else R.string.copiar_dice))
    Boton(stringResource(R.string.listo)) { m.esconde() }
}

@Composable
private fun Portada(e: Estado, m: Manos) = Hoja {
    Titulo(stringResource(R.string.app))
    Text(stringResource(if (e.papel == Papel.AYUDANTE) R.string.lema_ayuda else R.string.lema), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Interruptor(e, m)
    if (e.fase == Fase.ENCENDIDO) Boton(stringResource(R.string.emparejar)) { m.ensena() }
    Telefonos(e, m)
    if (e.papel == Papel.SERVIDOR) { LosModelos(e, m); Repartir(e, m) } else LoGuardado(e, m)
    EsteTelefono(e, m)
    Nota(stringResource(R.string.privado))
    Nota(stringResource(R.string.consejo))
    TextButton(m::licencias) { Text(stringResource(R.string.licencias)) }
}

@Composable
private fun Interruptor(e: Estado, m: Manos) = Tarjeta(null) {
    val (color, titulo, dice) = when (e.fase) {
        Fase.APAGADO -> Triple(MaterialTheme.colorScheme.outline, R.string.apagado, R.string.apagado_dice)
        Fase.ENCENDIENDO -> Triple(Ambar, R.string.encendiendo, if (e.papel == Papel.AYUDANTE) R.string.encendiendo_dice_ayuda else R.string.encendiendo_dice)
        Fase.ENCENDIDO -> Triple(Verde, if (e.contesta) (if (e.papel == Papel.AYUDANTE) R.string.ayudando else R.string.contestando) else R.string.encendido, if (e.modo == Modo.DIRECTO) R.string.encendido_dice_directo else R.string.encendido_dice)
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
            Aviso.AYUDANTE -> R.string.fallo_ayudante; Aviso.AYUDANTE_SOLO -> R.string.fallo_ayudante_solo; Aviso.AYUDANTE_NO -> R.string.fallo_ayudante_no; Aviso.AYUDANTE_OCUPADO -> R.string.fallo_ayudante_ocupado
            Aviso.AYUDANTE_QUITADO -> R.string.fallo_ayudante_quitado; Aviso.AYUDANTE_VERSION -> R.string.fallo_ayudante_version; Aviso.AYUDANTE_NO_CABE -> R.string.fallo_ayudante_no_cabe
        }), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        // Sin el otro teléfono se puede seguir con un modelo de los que ya están y caben.
        if (e.reparte && e.fase == Fase.APAGADO && it.name.startsWith("AYUDANTE")) e.modelos.filter { x -> m.cabe(x.archivo.length()) }.maxByOrNull { x -> x.archivo.length() }?.let { x ->
            TextButton({ m.reparte(false); m.elegir(x.id) }) { Text(stringResource(R.string.seguir_solo, x.nombre)) }
        }
    }
    e.envio?.let {
        val c = LocalContext.current
        Text(stringResource(R.string.enviando, Formatter.formatShortFileSize(c, it.van), Formatter.formatShortFileSize(c, it.total)))
        LinearProgressIndicator({ it.van.toFloat() / it.total }, Modifier.fillMaxWidth())
        Nota(stringResource(R.string.enviando_dice))
    }
    if (e.ritmo == Ritmo.SUAVE) Text(stringResource(R.string.ritmo_suave), color = Ambar)
    if (e.fase == Fase.APAGADO) {
        Elige(R.string.papel, Papel.entries, e.papel, m::papel) { if (it == Papel.SERVIDOR) R.string.papel_servidor to R.string.papel_servidor_dice else R.string.papel_ayudante to R.string.papel_ayudante_dice }
        // Con otro teléfono de ayudante, solo la Wi-Fi de casa.
        if (e.papel == Papel.SERVIDOR && !e.reparte) Elige(R.string.modo, Modo.entries, e.modo, m::modo) { if (it == Modo.CASA) R.string.modo_casa to R.string.modo_casa_dice else R.string.modo_directo to R.string.modo_directo_dice }
    }
    if (e.fase == Fase.APAGADO) Boton(stringResource(R.string.encender), (e.elegido.isNotEmpty() || e.papel == Papel.AYUDANTE) && e.bajada == null && e.buscando == Buscando.NO) { m.enciende() }
    else OutlinedButton(m::apaga, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.apagar)) }
}

@Composable
private fun <T> Elige(titulo: Int, cuales: List<T>, elegido: T, toca: (T) -> Unit, textos: (T) -> Pair<Int, Int>) = Column(Modifier.selectableGroup()) {
    Text(stringResource(titulo), color = MaterialTheme.colorScheme.onSurfaceVariant)
    cuales.forEach { x ->
        val (que, detalle) = textos(x)
        Row(Modifier.fillMaxWidth().selectable(x == elegido, role = Role.RadioButton) { toca(x) }.heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(x == elegido, null, Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) { Text(stringResource(que)); if (x == elegido) Nota(stringResource(detalle)) }
        }
    }
}

/** El principal: su ayudante, que se empareja pegando el código. */
@Composable
private fun Repartir(e: Estado, m: Manos) = Tarjeta(stringResource(R.string.repartir)) {
    val quieto = e.fase == Fase.APAGADO && e.buscando == Buscando.NO
    if (e.ayudante.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().toggleable(e.reparte, enabled = quieto, role = Role.Switch, onValueChange = m::reparte).heightIn(min = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(stringResource(R.string.repartir_con, e.ayudante)); Nota(stringResource(R.string.repartir_con_dice)) }
            Switch(e.reparte, null, enabled = quieto)
        }
        if (e.repartido) {
            if (e.retraso >= 0) Dato(stringResource(R.string.retraso), stringResource(R.string.milisegundos, e.retraso))
            if (e.gradosDeAlli > 0) Dato(stringResource(R.string.temperatura_alli), stringResource(R.string.grados, e.gradosDeAlli))
        }
        if (quieto) TextButton(m::quitaAyudante) { Text(stringResource(R.string.quitar_ayudante)) }
    } else {
        Nota(stringResource(R.string.repartir_dice))
        if (e.fase == Fase.APAGADO) {
            // No se guarda al girar la pantalla: el código es secreto y dura dos minutos.
            var codigo by remember { mutableStateOf("") }
            OutlinedTextField(codigo, { codigo = it.take(600) }, Modifier.fillMaxWidth(), enabled = quieto, label = { Text(stringResource(R.string.codigo_ayudante)) }, singleLine = true)
            Boton(stringResource(R.string.conectar), quieto && codigo.isNotBlank()) { m.ponAyudante(codigo); codigo = "" }
        }
    }
    if (e.buscando != Buscando.NO) Text(stringResource(if (e.buscando == Buscando.PREGUNTA) R.string.toca_alli else R.string.llamando), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    e.falloDeAyudante?.let {
        Text(stringResource(when (it) { "NO_ES" -> R.string.codigo_no_es; "DE_SERVIDOR" -> R.string.codigo_de_servidor; "NO_ES_DE_CASA" -> R.string.codigo_no_de_casa; "OTRA_VERSION", "VERSION" -> R.string.fallo_ayudante_version
            "SIN_WIFI" -> R.string.fallo_sin_wifi_ayuda; "CODIGO" -> R.string.codigo_gastado; "NO_DEJADO" -> R.string.codigo_no_dejado; "KEYSTORE" -> R.string.codigo_keystore; "OCUPADO" -> R.string.fallo_ayudante_ocupado; else -> R.string.fallo_ayudante_no }),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
}

/** El ayudante: los pesos que guarda. */
@Composable
private fun LoGuardado(e: Estado, m: Manos) = Tarjeta(stringResource(R.string.guardado)) {
    var borra by rememberSaveable { mutableStateOf(false) }
    val c = LocalContext.current
    Nota(stringResource(R.string.guardado_dice))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Formatter.formatShortFileSize(c, e.guardado), Modifier.weight(1f))
        TextButton({ borra = true }, enabled = e.fase == Fase.APAGADO && e.guardado > 0) { Text(stringResource(R.string.guardado_borrar)) }
    }
    if (borra) Seguro(stringResource(R.string.guardado_borrar_pregunta), stringResource(R.string.guardado_borrar_dice), stringResource(R.string.borrar), { borra = false }) { m.borraPesos() }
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
        Seguro(stringResource(R.string.quitar_pregunta, t.nombre), stringResource(if (e.papel == Papel.AYUDANTE) R.string.quitar_dice_ayuda else R.string.quitar_dice), stringResource(R.string.quitar), { quita = null }) { m.quitar(t.id) }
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
                    Text(o.nombre); Nota(Formatter.formatShortFileSize(c, o.bytes) + " · Hugging Face · ${o.licencia}")
                    o.nota?.let { Nota(stringResource(it)) }
                    if (!m.cabe(o.bytes)) Text(stringResource(if (m.cabe(o.bytes / 2)) R.string.no_cabe_solo else R.string.no_cabe), style = MaterialTheme.typography.bodySmall, color = Ambar)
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
        if (e.respuestas > 0) Dato(stringResource(R.string.uso), e.respuestas.toString())
        if (e.medidas.escribir > 0) {
            Dato(stringResource(R.string.leer), stringResource(R.string.por_segundo, e.medidas.leer))
            Dato(stringResource(R.string.escribir), stringResource(R.string.por_segundo, e.medidas.escribir))
        }
        if (e.presta > 0) Dato(stringResource(R.string.presta), Formatter.formatShortFileSize(LocalContext.current, e.presta))
        if (e.ayudaA.isNotEmpty()) Dato(stringResource(R.string.ayuda_a), e.ayudaA)
        if (e.contexto > 0) Dato(stringResource(R.string.memoria), stringResource(R.string.memoria_dice, e.contexto.toString()))
        Dato(stringResource(if (e.papel == Papel.AYUDANTE) R.string.nombre_ayuda else R.string.nombre), guardado)
    } else {
        OutlinedTextField(nombre, { nombre = it.take(32) }, Modifier.fillMaxWidth(), label = { Text(stringResource(if (e.papel == Papel.AYUDANTE) R.string.nombre_ayuda else R.string.nombre)) }, singleLine = true)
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
