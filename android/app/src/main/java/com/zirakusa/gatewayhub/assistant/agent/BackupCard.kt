package com.zirakusa.gatewayhub.assistant.agent

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.AssistantState
import com.zirakusa.gatewayhub.assistant.GoldButton
import com.zirakusa.gatewayhub.assistant.Hint
import com.zirakusa.gatewayhub.assistant.SettingsCard
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.PocketDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Configuración › Almacenamiento › «Copia de seguridad»: save to a file the person chooses, or restore from one. */
@Composable internal fun BackupCard(state: AssistantState) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val store = AgentStore.get(context)
    val scope = rememberCoroutineScope()
    var restoring by remember { mutableStateOf<BackupRules.Parts?>(null) }
    fun toast(id: Int) = Toast.makeText(context, id, Toast.LENGTH_LONG).show()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val json = BackupRules.write(BackupRules.Parts(state.history, store.facts, store.memoryOn, store.skills, store.tasks, store.servers),
            System.currentTimeMillis())
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } != null }.getOrDefault(false)
            }
            toast(if (ok) R.string.backup_saved else R.string.backup_failed)
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val parts = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val bytes = java.io.ByteArrayOutputStream(); val buffer = ByteArray(16_384)
                        while (bytes.size() <= BackupRules.MAX_BYTES) { val n = input.read(buffer); if (n < 0) break; bytes.write(buffer, 0, n) }
                        BackupRules.read(bytes.toString(Charsets.UTF_8.name()))
                    }
                }.getOrNull()
            }
            if (parts == null) toast(R.string.backup_bad) else restoring = parts
        }
    }
    SettingsCard(stringResource(R.string.backup_title)) {
        Hint(stringResource(R.string.backup_hint))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GoldButton(stringResource(R.string.backup_save)) { save.launch("Arka-copia-${java.time.LocalDate.now()}.json") }
            TextButton({ open.launch(arrayOf("application/json", "application/octet-stream", "text/*")) }) { Text(stringResource(R.string.backup_restore)) }
        }
    }
    restoring?.let { p ->
        PocketDialog({ restoring = null }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.backup_ask, p.chats.size, p.facts.size, p.skills.size, p.tasks.size, p.servers.size),
                    color = HubColors.Text, fontSize = 15.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ restoring = null }) { Text(stringResource(R.string.agent_cancel)) }
                    TextButton({
                        restoring = null
                        if (store.restore(p)) {
                            state.history = p.chats
                            Toast.makeText(context, resources.getQuantityString(R.plurals.backup_restored, p.servers.size, p.servers.size),
                                Toast.LENGTH_LONG).show()
                        } else toast(R.string.backup_failed_restore)
                    }) { Text(stringResource(R.string.backup_restore), color = HubColors.Bad) }
                }
            }
        }
    }
}
