package com.zirakusa.gatewayhub.assistant

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.FolderModels
import com.zirakusa.gatewayhub.assistant.local.FolderVoice
import com.zirakusa.gatewayhub.assistant.local.FolderVosk
import com.zirakusa.gatewayhub.assistant.local.LinkedModelFiles
import com.zirakusa.gatewayhub.assistant.local.ModelDownloadError
import com.zirakusa.gatewayhub.assistant.local.ModelFolderAccess
import com.zirakusa.gatewayhub.assistant.local.ModelStore
import com.zirakusa.gatewayhub.assistant.local.RepositoryModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dictation models. With the shared folder linked ([folder]), whatever is already there (Vosk, Whisper presets with
 * their exact name and size, other Whisper .bin) is ready without downloading, and new downloads land there so Arka and
 * Arka Prueba share them. Without it, everything stays in the app's private folder.
 */
internal class SpeechModels(private val context: Context, private val scope: CoroutineScope, val folder: ModelFolderAccess) {
    private val prefs = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    private val store = ModelStore(context)
    private val shared = FolderModels(context)
    private val documents = LinkedModelFiles(context)
    private var job: Job? = null
    private val compare = listOf(WhisperModel.BASE, WhisperModel.SMALL)

    val supported = WhisperModel.supported
    private var local by mutableStateOf(WhisperModel.entries.filter { store.whisperFile(it) != null }.toSet())
    private var imported by mutableStateOf(store.voiceModels())
    private var chosen by mutableStateOf(savedMode())
    private var chosenId by mutableStateOf(prefs.getString("voice_model", null))
    var downloading by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    /** The Vosk model copied from the shared folder (null: the one inside the app). */
    var vosk by mutableStateOf(Vosk.chosen(context)?.name)
        private set
    /** Called after Vosk changes, so «Oye …» restarts with the new model. */
    var voskChanged: () -> Unit = {}

    private val folderVoices get() = if (folder.linked) folder.folder?.voices.orEmpty() else emptyList()

    /** Presets found in the shared folder: ready without downloading. */
    val inFolder: Map<WhisperModel, FolderVoice>
        get() = folderVoices.let { voices ->
            WhisperModel.entries.mapNotNull { m -> voices.firstOrNull { m.matches(it.name, it.size) }?.let { m to it } }.toMap()
        }
    val installed: Set<WhisperModel> get() = local + inFolder.keys
    /** Other Whisper files, imported into Arka or found in the shared folder. */
    val custom: List<VoiceChoice>
        get() = imported.map { VoiceChoice(it.name, voiceModelLabel(it), file = it) } +
            folderVoices.filter { v -> WhisperModel.entries.none { it.matches(v.name, v.size) } }
                .map { VoiceChoice(it.uri, voiceModelLabel(it.name), uri = it.uri) }
    val selectedChoice get() = custom.firstOrNull { it.id == chosenId }
    val voskModels: List<FolderVosk> get() = if (folder.linked) folder.folder?.vosk.orEmpty() else emptyList()
    /** The chosen mode while it can run; otherwise Whisper Base or Vosk (a folder still being read keeps the choice). */
    val selected: DictationMode get() = chosen.takeIf(::available) ?: defaultWhisperOrVosk()

    private fun savedMode() = DictationMode.entries.firstOrNull { it.name == prefs.getString("dictation_mode", null) }
        ?: if (prefs.getBoolean("whisper_selected", false)) DictationMode.WHISPER else DictationMode.VOSK

    fun available(mode: DictationMode) = when (mode) {
        DictationMode.VOSK -> true
        DictationMode.COMPARE -> supported && installed.containsAll(compare)
        DictationMode.IMPORTED -> supported && selectedChoice != null
        else -> supported && installed.any { it.mode == mode }
    }

    private fun defaultWhisperOrVosk() = if (available(DictationMode.WHISPER)) DictationMode.WHISPER else DictationMode.VOSK

    fun select(mode: DictationMode) {
        if (!available(mode)) return
        chosen = mode
        prefs.edit { putString("dictation_mode", mode.name) }
    }

    fun select(choice: VoiceChoice) {
        if (!supported || choice !in custom) return
        chosenId = choice.id
        chosen = DictationMode.IMPORTED
        prefs.edit {
            putString("voice_model", choice.id)
            putString("dictation_mode", DictationMode.IMPORTED.name)
        }
    }

    fun engines(): List<DictationEngine> {
        if (!supported) return emptyList()
        if (selected == DictationMode.IMPORTED) {
            val choice = selectedChoice ?: return emptyList()
            val file = choice.file?.takeIf(File::isFile) ?: choice.uri?.let(documents::path) ?: return emptyList()
            return listOf(DictationEngine(choice.label, WhisperDictation(file)))
        }
        val presets = if (selected == DictationMode.COMPARE) compare else WhisperModel.entries.filter { it.mode == selected }
        return presets.mapNotNull { preset ->
            val file = inFolder[preset]?.let { documents.path(it.uri) } ?: store.whisperFile(preset)
            file?.let { DictationEngine(context.getString(preset.label), WhisperDictation(it)) }
        }
    }

    /** The shared folder when Android lets Arka write there; null means the private folder. */
    private val target get() = folder.uri.takeIf { folder.linked && folder.writable }

    fun download(model: WhisperModel) = install { progress ->
        val tree = target
        if (tree != null) {
            shared.download(tree, model.url, model.fileName, model.bytes, model.digest, replace = true, validate = { true }, progress)
        } else {
            store.downloadWhisper(model, progress)
            if (store.whisperFile(model) != null) local = local + model
        }
    }

    fun download(model: RepositoryModel) = install { progress ->
        val tree = target
        if (tree != null) {
            shared.download(tree, model.url, model.name.substringAfterLast('/'), model.size, model.sha256, replace = false,
                ::compatibleWhisper, progress)
        } else {
            store.downloadVoice(model, progress)
            imported = store.voiceModels()
        }
    }

    fun importFile(uri: Uri) = install { progress ->
        val tree = target
        if (tree != null) shared.import(tree, uri, folderVoices, ::compatibleWhisper, progress)
        else {
            store.importVoice(uri, progress)
            imported = store.voiceModels()
        }
    }

    /** Copies a Vosk model found in the folder into Arka (Vosk needs real files) and uses it from the next recording. */
    fun useVosk(model: FolderVosk?) = install(whisper = false) {
        val directory = model?.let { File(Vosk.folder(context), voskDirectoryName(it.name)) }
        if (directory != null && !directory.isDirectory) shared.copyVosk(model, directory)
        Vosk.use(context, directory)
        vosk = directory?.name
        voskChanged()
    }

    private fun install(whisper: Boolean = true, work: suspend (suspend (Float) -> Unit) -> Unit) {
        if ((whisper && !supported) || downloading || job?.isActive == true) return
        downloading = true
        progress = 0f
        error = null
        job = scope.launch {
            try {
                work { value -> withContext(Dispatchers.Main.immediate) { progress = value } }
                folder.refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = when (failure) {
                    is ModelDownloadError.Storage -> R.string.local_storage_error
                    is ModelDownloadError.Integrity -> R.string.local_integrity_error
                    is ModelDownloadError.Format -> R.string.dictation_invalid_file
                    else -> R.string.local_download_error
                }
            } finally {
                downloading = false
            }
        }
    }

    fun cancel() { job?.cancel() }

    fun usesVosk(model: FolderVosk) = vosk == voskDirectoryName(model.name)

    /** Deletes a preset everywhere Arka keeps it; from the shared folder too (Arka Prueba loses it as well). */
    fun delete(model: WhisperModel) {
        if (downloading) return
        val shared = inFolder[model]
        documents.close(listOfNotNull(shared?.uri))
        val ok = store.deleteWhisper(model) && (shared == null || this.shared.delete(shared.uri))
        if (!ok) {
            error = R.string.local_delete_error
            return
        }
        local = local - model
        error = null
        folder.refresh()
    }

    fun delete(choice: VoiceChoice) {
        if (downloading || choice !in custom) return
        choice.uri?.let { documents.close(listOf(it)) }
        val ok = choice.file?.delete() ?: choice.uri?.let(shared::delete) ?: false
        if (!ok) {
            error = R.string.local_delete_error
            return
        }
        if (chosenId == choice.id) {
            chosenId = null
            prefs.edit { remove("voice_model") }
        }
        imported = store.voiceModels()
        error = null
        folder.refresh()
    }
}

/** The private directory a Vosk model from the folder is copied to: its name, kept to safe characters. */
internal fun voskDirectoryName(name: String) = name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_").take(80)
