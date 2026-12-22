package com.zirakusa.gatewayhub.assistant.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.SoftKind
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun LocalModelSettings(local: LocalAssistant) {
    Text(stringResource(R.string.local_models), color = HubColors.Text, fontSize = 17.sp)
    if (!local.models.supported) {
        Text(stringResource(R.string.local_arm64), color = HubColors.Muted)
        return
    }

    val models = local.models
    val canChange = !local.busy && local.pending == null
    var sheet by remember { mutableStateOf(false) }
    if (sheet) com.zirakusa.gatewayhub.assistant.GenerationSheet(local) { sheet = false }
    val settingsLabel = stringResource(R.string.gen_title)
    val download = stringResource(R.string.local_download)
    val use = stringResource(R.string.local_use)
    val active = stringResource(R.string.local_active)
    // «Cabe / justo / no cabe» with this model's context, before downloading or loading it.
    val context = androidx.compose.ui.platform.LocalContext.current
    val ram = remember { android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) } }
    val ctx = local.settings().contextSize; val q8 = local.settings().kvQ8
    fun fit(bytes: Long) = if (bytes <= 0) null else MemoryFit.verdict(MemoryFit.need(bytes, ctx, q8), ram.availMem, ram.totalMem)
    // «Liberar modelo»: the weights leave memory now (they load again with the next question).
    val engine = LocalLanguageModel.shared
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    engine.loadedName?.let { name ->
        Text(stringResource(R.string.model_in_memory, name), color = HubColors.Muted, fontSize = 13.sp)
        com.zirakusa.gatewayhub.ui.SoftButton(stringResource(R.string.model_release), SoftKind.LOAD, enabled = canChange) {
            scope.launch { engine.close() }
        }
    }
    for (model in LocalModel.entries) {
        val downloading = models.downloads.builtIn == model
        val installed = model in models.installed
        val selected = models.selected == model
        ModelCard(model.title, model.sizeLabel, vision = false,
            action = when {
                downloading -> CardAction(stringResource(R.string.local_cancel), SoftKind.LOAD, true, models.downloads::cancel)
                selected -> CardAction(active, SoftKind.READY, false) {}
                installed -> CardAction(use, SoftKind.LOAD, canChange) { models.select(model) }
                else -> CardAction(download, SoftKind.DOWNLOAD, !models.downloads.active) { models.download(model) }
            },
            progress = models.downloads.progress.takeIf { downloading },
            progressDetail = if (downloading) "${(models.downloads.progress * 100).toInt()} %" else null,
            settings = if (selected) ({ sheet = true }) else null, settingsLabel = settingsLabel,
            remove = if (installed && canChange) ({ models.delete(model) }) else null, removeLabel = stringResource(R.string.local_delete),
            fit = fit(model.size))
    }
    models.downloads.message?.let { Text(stringResource(it), color = HubColors.Bad) }

    // A .gguf already on the phone (downloaded with the browser, or by another app into Descargas): used in place.
    for (model in models.linked) {
        val selected = models.selectedLinked == model
        ModelCard(model.name, model.sizeLabel, vision = selected && models.canSee,
            action = if (selected) CardAction(active, SoftKind.READY, false) {} else CardAction(use, SoftKind.LOAD, canChange) { models.selectLinked(model) },
            settings = if (selected) ({ sheet = true }) else null, settingsLabel = settingsLabel,
            remove = if (canChange && !models.downloads.active) ({ models.unlink(model) }) else null,
            removeLabel = stringResource(if (models.isRepositoryModel(model)) R.string.local_delete else R.string.local_unlink),
            fit = fit(model.size))
    }
    // The shared folder's models (Descargas/model/), used where they are.
    for (model in models.directory.folder?.models.orEmpty().filter { m -> models.linked.none { it.id == m.id } }) {
        val selected = models.selectedLinked == model
        ModelCard(model.name, model.sizeLabel, vision = VisionFiles.pick(model.name, models.directory.folder?.projectors.orEmpty()) != null,
            action = if (selected) CardAction(active, SoftKind.READY, false) {} else CardAction(use, SoftKind.LOAD, canChange) { models.selectLinked(model) },
            settings = if (selected) ({ sheet = true }) else null, settingsLabel = settingsLabel, fit = fit(model.size))
    }
    Text(stringResource(R.string.vision_hint), color = HubColors.Muted, fontSize = 13.sp)
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(models::link)
    }
    Text(stringResource(R.string.local_link_hint), color = HubColors.Muted)
    TextButton({ runCatching { pick.launch(arrayOf("application/octet-stream", "*/*")) } }, enabled = canChange) {
        Text(stringResource(R.string.local_link))
    }
    models.linkMessage?.let { Text(stringResource(it), color = HubColors.Bad) }
    ModelSourceSettings(models, canChange)
}

/** «Personalidad»: how the phone's model talks (Natural, Cálido, Directo). In Configuración › Personalizar asistente. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ToneSettings(local: LocalAssistant) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (tone in ConversationTone.entries) {
            val label = when (tone) {
                ConversationTone.NATURAL -> R.string.local_natural
                ConversationTone.WARM -> R.string.local_warm
                ConversationTone.DIRECT -> R.string.local_direct
            }
            FilterChip(local.tone == tone, { local.updateTone(tone) }, label = { Text(stringResource(label)) })
        }
    }
}

@Composable internal fun HubConnectionSettings(local: LocalAssistant) {
    if (!local.models.supported) return
    Text(stringResource(R.string.local_hub), color = HubColors.Text, fontSize = 17.sp)
    val hub = local.hub
    val host = hub.hubAddress
    if (host != null) {
        Text(stringResource(R.string.local_hub_connected, host), color = HubColors.Text)
        Text(stringResource(R.string.local_hub_example), color = HubColors.Muted)
        TextButton(hub::disconnect, enabled = !local.busy && local.pending == null) {
            Text(stringResource(R.string.local_hub_disconnect))
        }
    } else {
        var link by remember { mutableStateOf("") }
        Text(stringResource(R.string.local_hub_hint), color = HubColors.Muted)
        // A link that is not an agent's (https://…/mcp?token=gw_…) is said under the field, before going to the hub.
        val linkInvalid = link.isNotBlank() && runCatching { AgentLink.parse(link) }.isFailure
        OutlinedTextField(link, { link = it.take(2_048) }, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.local_hub_agent_link)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            enabled = !hub.linkBusy, isError = linkInvalid)
        com.zirakusa.gatewayhub.ui.FieldError(stringResource(R.string.local_hub_link_invalid).takeIf { linkInvalid })
        TextButton({ hub.connect(link) { link = "" } }, enabled = link.isNotBlank() && !linkInvalid && !hub.linkBusy) {
            Text(stringResource(if (hub.linkBusy) R.string.local_working else R.string.local_hub_connect))
        }
    }
    hub.linkMessage?.let { Text(stringResource(it), color = HubColors.Bad) }
}
