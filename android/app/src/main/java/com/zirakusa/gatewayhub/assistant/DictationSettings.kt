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
    data class Preset(val model: WhisperModel, val shared: Boolean) : Removal
    data class Other(val choice: VoiceChoice) : Removal
}

/**
 * «Reconocimiento de voz»: the shared model folder (path field and «Elegir carpeta»), the model chips and one
 * «Gestionar modelos» menu (importar, Hugging Face, descargar, eliminar con confirmación, Vosk de la carpeta).
 */
@Composable internal fun DictationSettings(models: SpeechModels, listening: Boolean) {
    val folder = models.folder
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(models::importFile) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(folder::choose) }
    LaunchedEffect(folder) { folder.refresh() }   // moved by hand since last time? found now, without downloading
    val canChange = !listening && !models.downloading && !folder.busy
    var removal by remember { mutableStateOf<Removal?>(null) }
    var huggingFace by remember { mutableStateOf(false) }

    SharedFolderField(folder, models, canChange) { pickFolder.launch(folder.uri ?: suggestedFolder) }
    Text(stringResource(R.string.dictation_model), color = HubColors.Muted, fontSize = 14.sp)
    val chips = buildList {
        add(ChipItem(stringResource(R.string.dictation_vosk), models.selected == DictationMode.VOSK, canChange) { models.select(DictationMode.VOSK) })
        WhisperModel.entries.forEach { m ->
            add(ChipItem(stringResource(m.label), models.selected == m.mode, canChange && models.available(m.mode)) { models.select(m.mode) })
        }
        add(ChipItem(stringResource(R.string.dictation_compare), models.selected == DictationMode.COMPARE,
            canChange && models.available(DictationMode.COMPARE)) { models.select(DictationMode.COMPARE) })
        if (models.supported) models.custom.forEach { c ->
            add(ChipItem(c.label, models.selected == DictationMode.IMPORTED && models.selectedChoice == c, canChange) { models.select(c) })
        }
    }
    ChipGrid(chips, columns = 2)
    if (models.selected == DictationMode.COMPARE) Hint(stringResource(R.string.dictation_compare_hint))
    if (models.downloading) {
        if (models.progress > 0) LinearProgressIndicator(progress = { models.progress }, modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        TextButton(models::cancel) { Text(stringResource(R.string.local_cancel)) }
    }
    ManageModels(models, canChange, importFile = { importer.launch(arrayOf("*/*")) }, huggingFace = { huggingFace = true },
        remove = { removal = it })
    models.error?.let { Hint(stringResource(it), HubColors.Bad) }

    removal?.let { target -> RemovalDialog(target, dismiss = { removal = null }) {
        when (target) {
            is Removal.Preset -> models.delete(target.model)
            is Removal.Other -> models.delete(target.choice)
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

/** The path field (read only: Android grants folders through its own picker), «Elegir carpeta» and what was found. */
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
            val count = models.inFolder.size + models.custom.count { it.uri != null } + models.voskModels.size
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
            WhisperModel.entries.forEach { m ->
                val label = stringResource(m.label)
                if (m in models.installed) Item(stringResource(R.string.dictation_delete, label), Icons.Default.Delete) {
                    pick { remove(Removal.Preset(m, m in models.inFolder)) }
                } else Item(stringResource(R.string.dictation_download, label), Icons.Default.Download, "${m.megabytes} MB") {
                    pick { models.download(m) }
                }
            }
            models.custom.forEach { c ->
                Item(stringResource(R.string.dictation_delete, c.label), Icons.Default.Delete) { pick { remove(Removal.Other(c)) } }
            }
        }
        if (models.voskModels.isNotEmpty() || models.vosk != null) HorizontalDivider()
        models.voskModels.filterNot(models::usesVosk).forEach { v ->
            Item(stringResource(R.string.dictation_vosk_use, v.name), Icons.Default.Folder) { pick { models.useVosk(v) } }
        }
        if (models.vosk != null) Item(stringResource(R.string.dictation_vosk_builtin), Icons.Default.Refresh) { pick { models.useVosk(null) } }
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
        Text(stringResource(R.string.dictation_vosk_result, result.vosk.ifBlank { empty }),
            color = HubColors.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        result.samples.forEach { sample ->
            val format = if (result.comparison) R.string.dictation_compare_result else R.string.dictation_whisper_result
            Text(stringResource(format, sample.label, sample.text ?: empty, sample.endToTextMs),
                color = HubColors.Muted, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
