package com.zirakusa.gatewayhub.assistant

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.ModelFolderAccess
import com.zirakusa.gatewayhub.assistant.local.RepositoryModelSearch
import com.zirakusa.gatewayhub.assistant.local.acceptsVoiceModel
import com.zirakusa.gatewayhub.ui.HubColors

/** Where the folder picker opens the first time: «Descargas/model/». */
private val suggestedFolder = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download/model")

/** What the delete confirmation (cuadro de diálogo) is about: a preset or another Whisper file. */
private sealed interface Removal {
    /** Not a removal: «Descargar …» from the menu goes through the same question as tapping the chip. */
    data class Download(val model: WhisperModel) : Removal
    data object DownloadCohere : Removal
    data object Cohere : Removal
    data class Preset(val model: WhisperModel, val shared: Boolean) : Removal
    data class Other(val choice: VoiceChoice) : Removal
}

/**
 * «Reconocimiento de voz»: the shared model folder (path field and «Elegir carpeta»), each model in its own box and one
 * «Gestionar modelos» menu (importar, Hugging Face, descargar, eliminar con confirmación).
 */
@Composable internal fun DictationSettings(models: SpeechModels, listening: Boolean, showFolder: Boolean = true) {
    val folder = models.folder
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(models::importFile) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(folder::choose) }
    LaunchedEffect(folder) { folder.refresh() }   // moved by hand since last time? found now, without downloading
    val canChange = !listening && !models.downloading && !folder.busy
    var removal by remember { mutableStateOf<Removal?>(null) }
    var huggingFace by remember { mutableStateOf(false) }
    var offer by remember { mutableStateOf<WhisperModel?>(null) }
    var offerCohere by remember { mutableStateOf(false) }

    if (showFolder) SharedFolderField(folder, models, canChange) { pickFolder.launch(folder.uri ?: suggestedFolder) }
    Text(stringResource(R.string.dictation_model), color = HubColors.Muted, fontSize = 14.sp)
    if (models.smallQ8Notice) SmallQ8Notice(canChange && models.supported && !models.cohereReady,
        offer = { models.smallQ8Seen(); offerCohere = true }, close = models::smallQ8Seen)
    // A model not downloaded yet asks first (and warns when the phone has little RAM).
    val half = remember(models.downloading, models.cohereReady) { (models.cohereHalf() * 100 / CohereFiles.BYTES).toInt() }
    OptionBox(ChipItem(stringResource(R.string.cohere_nano), models.selected == DictationMode.COHERE, canChange && models.supported,
        detail = if (half > 0 && !models.cohereReady) stringResource(R.string.cohere_nano_half, half) else stringResource(R.string.cohere_nano_detail)) {
        if (models.cohereReady) models.select(DictationMode.COHERE) else offerCohere = true
    }, download = !models.cohereReady)
    WhisperModel.entries.forEach { m ->
        OptionBox(ChipItem(stringResource(m.label), models.selected == m.mode, canChange && models.supported,
            detail = stringResource(m.detail)) { offer = m }, download = m !in models.installed)
    }
    if (models.supported) models.custom.forEach { c ->
        val size = c.file?.length()?.takeIf { it > 0 }?.let { stringResource(R.string.asr_other_size, (it + 500_000) / 1_000_000) }
        OptionBox(ChipItem(c.label, models.selected == DictationMode.IMPORTED && models.selectedChoice == c, canChange,
            detail = size ?: stringResource(R.string.asr_other)) { models.select(c) })
    }
    when {
        !models.supported -> Hint(stringResource(R.string.asr_unsupported))
        models.selected == DictationMode.NONE -> Hint(stringResource(R.string.asr_basic_hint))
    }
    if (models.downloading) {
        if (models.progress > 0) LinearProgressIndicator(progress = { models.progress }, modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        TextButton(models::cancel) { Text(stringResource(R.string.local_cancel)) }
    }
    if (models.supported) Hint(stringResource(R.string.cohere_hint))
    ListenPaceField(canChange)
    ManageModels(models, canChange, importFile = { importer.launch(arrayOf("*/*")) }, huggingFace = { huggingFace = true },
        remove = { when (it) { is Removal.Download -> offer = it.model; Removal.DownloadCohere -> offerCohere = true; else -> removal = it } })
    models.error?.let { Hint(stringResource(it), HubColors.Bad) }

    if (offerCohere) AlertDialog(
        onDismissRequest = { offerCohere = false },
        title = { Text(stringResource(R.string.asr_download_ask, stringResource(R.string.cohere_nano))) },
        text = { Text(stringResource(R.string.cohere_download_text, (CohereFiles.BYTES + 500_000) / 1_000_000)) },
        confirmButton = { TextButton({ offerCohere = false; models.downloadCohere() }) { Text(stringResource(R.string.asr_download), color = HubColors.Gold) } },
        dismissButton = { TextButton({ offerCohere = false }) { Text(stringResource(R.string.local_cancel)) } },
    )
    offer?.let { m ->
        val installed = m in models.installed
        val lowMemory = remember(m) { models.lowMemory(m) }
        if (installed && !lowMemory) LaunchedEffect(m) { models.select(m.mode); offer = null }
        else AlertDialog(
            onDismissRequest = { offer = null },
            title = { Text(stringResource(if (installed) R.string.asr_use_ask else R.string.asr_download_ask, stringResource(m.label))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!installed) Text(stringResource(R.string.asr_download_size, m.megabytes))
                    if (lowMemory) Text(stringResource(R.string.asr_low_memory), color = HubColors.Bad)
                }
            },
            confirmButton = { TextButton({ if (installed) models.select(m.mode) else models.download(m); offer = null }) {
                Text(stringResource(if (installed) R.string.asr_use else R.string.asr_download), color = HubColors.Gold)
            } },
            dismissButton = { TextButton({ offer = null }) { Text(stringResource(R.string.local_cancel)) } },
        )
    }
    removal?.let { target -> RemovalDialog(target, dismiss = { removal = null }) {
        when (target) {
            is Removal.Preset -> models.delete(target.model)
            is Removal.Other -> models.delete(target.choice)
            Removal.Cohere -> models.deleteCohere()
            is Removal.Download, Removal.DownloadCohere -> Unit
        }
        removal = null
    } }
    if (huggingFace) AlertDialog(
        onDismissRequest = { huggingFace = false },
        title = { Text(stringResource(R.string.local_hf_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RepositoryModelSearch(canChange, ::acceptsVoiceModel, R.string.dictation_hf_empty, R.string.dictation_hf_find) {
                    models.download(it)
                    huggingFace = false
                }
            }
        },
        confirmButton = { TextButton({ huggingFace = false }) { Text(stringResource(R.string.local_cancel)) } },
    )
}

/** Once, to who used Whisper Small Q8: it still works, it is no longer offered, and Cohere nano takes its place. */
@Composable private fun SmallQ8Notice(canDownload: Boolean, offer: () -> Unit, close: () -> Unit) =
    GroupedCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.small_q8_gone), color = HubColors.Text, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canDownload) TextButton(offer) { Text(stringResource(R.string.small_q8_offer), color = HubColors.Gold) }
                TextButton(close) { Text(stringResource(R.string.small_q8_keep)) }
            }
        }
    }

/** «Espera al terminar de hablar»: how long a pause ends an order, and whether the last pass is the precise one. */
@Composable private fun ListenPaceField(canChange: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { Prefs(context) }
    var pace by remember { mutableStateOf(prefs.listenPace) }
    Text(stringResource(R.string.listen_pace), color = HubColors.Muted, fontSize = 14.sp)
    ChipGrid(com.zirakusa.gatewayhub.assistant.asr.ListenPace.entries.map { p ->
        ChipItem(stringResource(when (p) {
            com.zirakusa.gatewayhub.assistant.asr.ListenPace.QUICK -> R.string.listen_pace_quick
            com.zirakusa.gatewayhub.assistant.asr.ListenPace.NORMAL -> R.string.listen_pace_normal
            com.zirakusa.gatewayhub.assistant.asr.ListenPace.PATIENT -> R.string.listen_pace_patient
        }), pace == p, canChange) { prefs.listenPace = p; pace = p }
    }, columns = 3)
    Hint(stringResource(R.string.listen_pace_hint))
}

/** The path field (read only: Android grants folders through its own picker), «Elegir carpeta» and what was found. */
/** Only the shared folder (Descargas/model/): its path, «Elegir carpeta» (Android's folder picker, SAF) and what is there. */
@Composable internal fun ModelFolderField(models: SpeechModels, listening: Boolean) {
    val folder = models.folder
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(folder::choose) }
    LaunchedEffect(folder) { folder.refresh() }
    SharedFolderField(folder, models, !listening && !models.downloading && !folder.busy) { pickFolder.launch(folder.uri ?: suggestedFolder) }
}

@Composable private fun SharedFolderField(folder: ModelFolderAccess, models: SpeechModels, canChange: Boolean, choose: () -> Unit) {
    val found = folder.folder
    OutlinedTextField(found?.path ?: stringResource(R.string.shared_folder_none), {}, Modifier.fillMaxWidth(), readOnly = true,
        singleLine = true, label = { Text(stringResource(R.string.shared_folder_label)) },
        leadingIcon = { Icon(Icons.Default.Folder, null, tint = HubColors.Gold) },
        trailingIcon = {
            if (folder.uri != null) IconButton(folder::refresh, enabled = canChange) {
                Icon(Icons.Default.Refresh, stringResource(R.string.shared_folder_refresh), tint = HubColors.Muted)
            }
        })
    if (folder.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    val notice = folder.message
    when {
        notice != null -> Hint(stringResource(notice), HubColors.Bad)
        !folder.linked -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Info, null, Modifier.size(20.dp), tint = HubColors.Gold)
            Hint(stringResource(R.string.shared_folder_internal), HubColors.Text)
        }
        !folder.writable -> Hint(stringResource(R.string.shared_folder_read_only))
        else -> {
            val count = models.inFolder.size + models.custom.count { it.uri != null }
            Hint(if (count == 0) stringResource(R.string.shared_folder_empty)
                else pluralStringResource(R.plurals.shared_folder_found, count, count))
        }
    }
    OutlinedButton(choose, enabled = canChange) {
        Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
        Text(stringResource(R.string.shared_folder_choose), Modifier.padding(start = 8.dp))
    }
}

/** «Gestionar modelos»: one dropdown menu instead of a long list of loose actions. */
@Composable private fun ManageModels(
    models: SpeechModels, canChange: Boolean, importFile: () -> Unit, huggingFace: () -> Unit, remove: (Removal) -> Unit,
) = Box {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, enabled = canChange) {
        Icon(Icons.Default.Tune, null, Modifier.size(18.dp))
        Text(stringResource(R.string.dictation_manage), Modifier.padding(horizontal = 8.dp))
        Icon(Icons.Default.ArrowDropDown, null)
    }
    DropdownMenu(open, { open = false }, containerColor = HubColors.Card) {
        fun pick(action: () -> Unit) { open = false; action() }
        if (models.supported) {
            Item(stringResource(R.string.dictation_import), Icons.Default.UploadFile) { pick(importFile) }
            Item(stringResource(R.string.local_hf_add), Icons.Default.CloudDownload) { pick(huggingFace) }
            HorizontalDivider()
            val cohere = stringResource(R.string.cohere_nano)
            if (models.cohereDownloaded || models.cohereHalf() > 0) Item(stringResource(R.string.dictation_delete, cohere), Icons.Default.Delete) { pick { remove(Removal.Cohere) } }
            if (!models.cohereReady) Item(stringResource(R.string.dictation_download, cohere), Icons.Default.Download,
                "${(CohereFiles.BYTES + 500_000) / 1_000_000} MB") { pick { remove(Removal.DownloadCohere) } }
            WhisperModel.entries.forEach { m ->
                val label = stringResource(m.label)
                if (m in models.installed) Item(stringResource(R.string.dictation_delete, label), Icons.Default.Delete) {
                    pick { remove(Removal.Preset(m, m in models.inFolder)) }
                } else Item(stringResource(R.string.dictation_download, label), Icons.Default.Download, "${m.megabytes} MB") {
                    pick { remove(Removal.Download(m)) }
                }
            }
            // The Cohere files the person put in the shared folder stay there (Arka never deletes them).
            models.custom.filterNot { it.id.startsWith(CohereFiles.ID_PREFIX) }.forEach { c ->
                Item(stringResource(R.string.dictation_delete, c.label), Icons.Default.Delete) { pick { remove(Removal.Other(c)) } }
            }
        }
    }
}

@Composable private fun Item(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, size: String? = null, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis) }, onClick = onClick,
        leadingIcon = { Icon(icon, null, tint = HubColors.Gold) },
        trailingIcon = size?.let { { Text(it, color = HubColors.Muted, fontSize = 13.sp) } })

/** The confirmation before deleting a model: it says whether Arka Prueba loses it too. */
@Composable private fun RemovalDialog(target: Removal, dismiss: () -> Unit, confirm: () -> Unit) {
    val (label, shared) = when (target) {
        is Removal.Preset -> stringResource(target.model.label) to target.shared
        is Removal.Other -> target.choice.label to (target.choice.uri != null)
        Removal.Cohere -> stringResource(R.string.cohere_nano) to false
        is Removal.Download, Removal.DownloadCohere -> return
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.dictation_delete_ask, label)) },
        text = { Text(stringResource(if (shared) R.string.dictation_delete_shared else R.string.dictation_delete_private)) },
        confirmButton = { TextButton(confirm) { Text(stringResource(R.string.local_delete), color = HubColors.Bad) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.local_cancel)) } },
    )
}

@Composable internal fun DictationResult(result: DictationComparison, modifier: Modifier = Modifier) {
    val empty = stringResource(R.string.dictation_empty)
    Column(modifier) {
        result.samples.forEach { sample ->
            Text(stringResource(R.string.dictation_whisper_result, sample.label, sample.text ?: empty, sample.endToTextMs),
                color = HubColors.Muted, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
