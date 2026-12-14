package com.zirakusa.gatewayhub.assistant

import android.os.Environment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What we know about one app's Gosbi contract. */
private data class GosbiContract(
    val app: String,
    val title: String,
    val itemCount: Int,
    val lastModified: Long,
    val commandFields: List<String>,
    val lastDone: String?,
)

private val KNOWN = mapOf(
    "stone" to ("Stone (música)" to listOf("play song_id=…", "play query=…", "toggle", "next", "previous")),
)

private fun gosbiDir() = File(
    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
    "model/gosbi"
)

private fun readContracts(): List<GosbiContract> {
    val base = gosbiDir()
    return KNOWN.mapNotNull { (app, info) ->
        val dir = File(base, app)
        val lib = File(dir, "library.json")
        val done = File(dir, "command.done.json")
        val count = if (lib.exists()) runCatching {
            JSONArray(lib.readText()).length()
        }.getOrDefault(0) else -1
        val doneText = if (done.exists()) runCatching {
            val o = JSONObject(done.readText())
            "result=${o.optString("result")} id=${o.optString("id", "—")}"
        }.getOrNull() else null
        GosbiContract(
            app = app,
            title = info.first,
            itemCount = count,
            lastModified = if (lib.exists()) lib.lastModified() else 0L,
            commandFields = info.second,
            lastDone = doneText,
        )
    }
}

private fun writeCommand(app: String, json: JSONObject) {
    val dir = File(gosbiDir(), app)
    if (!dir.exists()) dir.mkdirs()
    val part = File(dir, "command.json.part")
    part.writeText(json.toString())
    part.renameTo(File(dir, "command.json"))
}

private fun fmtTime(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))

@Composable internal fun GosbiScreen() {
    var contracts by remember { mutableStateOf(emptyList<GosbiContract>()) }
    val scope = rememberCoroutineScope()

    fun reload() { scope.launch { contracts = withContext(Dispatchers.IO) { readContracts() } } }

    LaunchedEffect(Unit) { reload() }

    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item {
            Text(
                "Descargas/model/gosbi/ — cada app escribe su estado aquí y Arka puede leerlo o enviar comandos sin abrirla.",
                color = HubColors.Muted, fontSize = 13.sp
            )
            Spacer(Modifier.height(12.dp))
        }
        items(contracts) { c -> ContractCard(c, onRefresh = ::reload) }
        item {
            Spacer(Modifier.height(8.dp))
            GoldButton("Actualizar") { reload() }
        }
    }
}

@Composable private fun ContractCard(c: GosbiContract, onRefresh: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }

    HubCard {
        Column(Modifier.padding(16.dp)) {
            Text(c.title, color = HubColors.Text, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            if (c.itemCount < 0) {
                Text("library.json no existe aún — abre la app para que escriba su índice.", color = HubColors.Bad, fontSize = 13.sp)
            } else {
                Text("${c.itemCount} elementos · actualizado ${if (c.lastModified > 0) fmtTime(c.lastModified) else "—"}", color = HubColors.Good, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text("Comandos disponibles:", color = HubColors.Muted, fontSize = 12.sp)
            c.commandFields.forEach { Text("  • $it", color = HubColors.Text, fontSize = 13.sp) }
            Spacer(Modifier.height(10.dp))
            c.lastDone?.let {
                Text("Última respuesta: $it", color = HubColors.Muted, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
            }

            val invalid = !GosbiCommand.valid(query)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Comando de prueba (ej: play query=bohemian rhapsody)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                isError = invalid,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (query.isNotBlank() && !invalid) {
                        scope.launch {
                            feedback = withContext(Dispatchers.IO) { sendCommand(c.app, query.trim()) }
                            query = ""
                            kotlinx.coroutines.delay(600)
                            onRefresh()
                        }
                    }
                })
            )
            com.zirakusa.gatewayhub.ui.FieldError(
                androidx.compose.ui.res.stringResource(com.zirakusa.gatewayhub.R.string.gosbi_command_invalid).takeIf { invalid })
            if (feedback.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                // A failed write («Error: …») in the error colour, not as if it had worked.
                Text(feedback, color = if (feedback.startsWith("Error")) HubColors.Bad else HubColors.Good, fontSize = 13.sp)
            }
            Spacer(Modifier.height(6.dp))
            GoldButton("Enviar") {
                if (query.isNotBlank() && !invalid) {
                    scope.launch {
                        feedback = withContext(Dispatchers.IO) { sendCommand(c.app, query.trim()) }
                        query = ""
                        kotlinx.coroutines.delay(600)
                        onRefresh()
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
}

private fun sendCommand(app: String, raw: String): String {
    return try {
        val json = parseCommand(raw)
        writeCommand(app, json)
        "Escrito: ${json.toString().take(120)}"
    } catch (e: Exception) {
        "Error: ${e.message}"
    }
}

/**
 * Parses a compact command string into the JSON that command.json expects.
 *
 * Formats accepted:
 *   play query=new americana
 *   play song_id=local:/some/uri
 *   toggle
 *   next
 *   previous
 *   {"action":"play","query":"..."}   (raw JSON passed through)
 */
private fun parseCommand(raw: String): JSONObject {
    if (raw.startsWith("{")) return JSONObject(raw)
    val id = "cmd_${System.currentTimeMillis()}"
    val parts = raw.trim().split(Regex("\\s+"), limit = 2)
    val action = parts[0].lowercase()
    val json = JSONObject().put("id", id).put("action", action)
    if (parts.size > 1) {
        val rest = parts[1]
        val eqIdx = rest.indexOf('=')
        if (eqIdx > 0) {
            val key = rest.substring(0, eqIdx).trim()
            val value = rest.substring(eqIdx + 1).trim()
            json.put(key, value)
        }
    }
    return json
}
