package com.zirakusa.gatewayhub.assistant

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.asr.FileModel
import com.zirakusa.gatewayhub.assistant.local.FolderModels
import com.zirakusa.gatewayhub.assistant.local.FolderVoice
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
 * Dictation models: Cohere Transcribe nano, the three Whisper levels and other Whisper files. With the shared folder
 * linked ([folder]), whatever is already there (presets with their exact name and size, other Whisper .bin) is ready without downloading, and new
 * Whisper downloads land there so Arka and Arka Prueba share them (Cohere's always go to the private folder, where they can
 * go on after a cut). Without it, everything stays in the app's private folder.
 * The model in use is also written down ([publish]) so the floating bubble and background work find it without this
 * screen.
 */
internal class SpeechModels(private val context: Context, private val scope: CoroutineScope, val folder: ModelFolderAccess) {
    private val prefs = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    private val store = ModelStore(context)
    private val shared = FolderModels(context)
    private val documents = LinkedModelFiles(context)
    private var job: Job? = null

    val supported = WhisperModel.supported
    init { store.adoptLegacyVoices() }
    private var local by mutableStateOf(WhisperModel.entries.filter { store.whisperFile(it) != null }.toSet())
    private var imported by mutableStateOf(store.voiceModels())
    /** Cohere nano's two files, downloaded and checked. */
    private var cohereOwn by mutableStateOf(store.cohere.files())
    init { leaveSmallQ8() }
    private var chosenId by mutableStateOf(prefs.getString("voice_model", null))
    private var chosen by mutableStateOf(savedMode())
    /** «Small Q8» was the choice and left the catalog: said once, with Cohere offered in its place. */
    var smallQ8Notice by mutableStateOf(prefs.getBoolean(SMALL_Q8_NOTICE, false))
        private set
    fun smallQ8Seen() { smallQ8Notice = false; prefs.edit { remove(SMALL_Q8_NOTICE) } }
    var downloading by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    private val folderVoices get() = if (folder.linked) folder.folder?.voices.orEmpty() else emptyList()

    /** Presets found in the shared folder: ready without downloading. */
    val inFolder: Map<WhisperModel, FolderVoice>
        get() = folderVoices.let { voices ->
            WhisperModel.entries.mapNotNull { m -> voices.firstOrNull { m.matches(it.name, it.size) }?.let { m to it } }.toMap()
        }
    val installed: Set<WhisperModel> get() = local + inFolder.keys
    /** Other Whisper files, imported into Arka or found in the shared folder. */
    val custom: List<VoiceChoice>
        get() = listOfNotNull(cohere?.takeIf { !it.nano }?.let { VoiceChoice(CohereFiles.ID_PREFIX + it.encoder.uri, cohereLabel(it), uri = it.uris) }) +
            imported.map { VoiceChoice(it.name, voiceModelLabel(it), file = it) } +
            folderVoices.filter { v -> WhisperModel.entries.none { it.matches(v.name, v.size) } }
                .map { VoiceChoice(it.uri, voiceModelLabel(it.name), uri = it.uri) }
    /** Cohere Transcribe when both of its files are in the shared folder (nano counts as [DictationMode.COHERE]). */
    private val cohere get() = if (folder.linked) CohereFiles.pick(folder.folder?.speech.orEmpty()) else null
    private val cohereShared get() = cohere?.takeIf { it.nano }
    private fun cohereLabel(p: CohereFiles.Pair) =
        context.getString(if (p.nano) R.string.cohere_nano_label else R.string.cohere_label)
    /** Cohere nano is ready: downloaded by Arka, or both files in the shared folder. */
    val cohereReady get() = cohereOwn != null || cohereShared != null
    /** Downloaded by Arka (then it can be deleted here; what the person put in the folder is never touched). */
    val cohereDownloaded get() = cohereOwn != null
    /** Bytes of a download half done. */
    fun cohereHalf(): Long = if (cohereOwn != null) 0 else store.cohere.downloaded()
    val selectedChoice get() = custom.firstOrNull { it.id == chosenId }
        ?: if (chosenId == WhisperModel.SMALL_Q8) custom.firstOrNull { it.label.equals(WhisperModel.SMALL_Q8, ignoreCase = true) } else null
    /** The model chosen (Turbo Q5 at first), else another installed level, else the basic recognizer. */
    val selected: DictationMode get() = chosen.takeIf(::available)
        // Until 1.0.1 the pair in the shared folder was remembered as one of the other models.
        ?: DictationMode.COHERE.takeIf { chosen == DictationMode.IMPORTED && cohereShared?.let { p -> CohereFiles.ID_PREFIX + p.encoder.uri == chosenId } == true && available(it) }
        ?: WhisperModel.entries.firstOrNull { it in installed }?.mode ?: DictationMode.COHERE.takeIf(::available) ?: DictationMode.NONE
    /** The level chosen, even before it is downloaded (the chip shows it). */
    val chosenMode get() = chosen

    /** Old choices (the old basic recognizer, Whisper Base, Small Q3/Q6, «Comparar») become the default, Turbo Q5. */
    private fun savedMode() = DictationMode.entries.firstOrNull { it.name == prefs.getString("dictation_mode", null) && it != DictationMode.NONE }
        ?: WhisperModel.DEFAULT.mode

    /**
     * Until 1.0.1 the lightest level was Whisper Small Q8. Who used it keeps dictating with the same file (now among the
     * other models, deleted only if asked) and is told once.
     */
    private fun leaveSmallQ8() {
        val live = savedVoice(context, file = false)
        val file = savedVoice(context, file = true)
        if (prefs.getString("dictation_mode", null) != OLD_SMALL_Q8 && live?.key != OLD_SMALL_Q8) return
        prefs.edit(commit = true) {
            putString("dictation_mode", DictationMode.IMPORTED.name); putString("voice_model", WhisperModel.SMALL_Q8); putBoolean(SMALL_Q8_NOTICE, true)
        }
        // The bubble and the background work read where the model is: its file was just moved.
        val moved = imported.firstOrNull { voiceModelLabel(it) == WhisperModel.SMALL_Q8 }
            ?.let { VoiceSource(it.name, voiceModelLabel(it), path = it.absolutePath) }
        fun now(s: VoiceSource?) = if (s?.key == OLD_SMALL_Q8) moved ?: s.copy(key = WhisperModel.SMALL_Q8) else s
        publish(context, now(live) ?: moved, now(file) ?: moved)
    }

    fun available(mode: DictationMode) = when (mode) {
        DictationMode.NONE -> true
        DictationMode.COHERE -> supported && cohereReady
        DictationMode.IMPORTED -> supported && selectedChoice != null
        else -> supported && installed.any { it.mode == mode }
    }

    /** Before downloading or loading Turbo Q8 or Large-v3: true when the phone has little memory (a warning only). */
    fun lowMemory(model: WhisperModel): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return RamCheck.warn(model, info.totalMem, info.availMem)
    }

    fun select(mode: DictationMode) {
        if (!available(mode)) return
        chosen = mode
        prefs.edit { putString("dictation_mode", mode.name) }
        engines()
    }

    fun select(choice: VoiceChoice) {
        if (!supported || choice !in custom) return
        chosenId = choice.id
        chosen = DictationMode.IMPORTED
        prefs.edit {
            putString("voice_model", choice.id)
            putString("dictation_mode", DictationMode.IMPORTED.name)
        }
        engines()
    }

    /** The engine for live orders (none: the basic recognizer); also writes it down for the bubble ([publish]). */
    fun engines(): List<DictationEngine> {
        val live = if (!supported) null else when (val mode = selected) {
            DictationMode.NONE -> null
            DictationMode.COHERE -> cohereSource()
            DictationMode.IMPORTED -> selectedChoice?.let {
                if (it.id.startsWith(CohereFiles.ID_PREFIX)) VoiceSource(CohereFiles.KEY, it.label, uri = it.uri)
                else VoiceSource(it.id, it.label, it.file?.takeIf(File::isFile)?.absolutePath, it.uri)
            }
            else -> WhisperModel.of(mode)?.let(::source)
        }
        // Whole files are always Whisper's (Cohere gives no timestamps).
        val file = FileModel.pick(installed, WhisperModel.of(selected))?.let(::source) ?: live?.takeIf { it.key != CohereFiles.KEY }
            ?: custom.firstOrNull { !it.id.startsWith(CohereFiles.ID_PREFIX) }?.let { VoiceSource(it.id, it.label, it.file?.absolutePath, it.uri) }
        publish(context, live, file)
        return listOfNotNull(live?.let { engine(it, documents) })
    }

    private fun cohereSource(): VoiceSource? {
        val label = context.getString(R.string.cohere_nano_label)
        cohereOwn?.let { own -> return VoiceSource(CohereFiles.KEY, label, path = own.joinToString("\n") { it.absolutePath }) }
        return cohereShared?.let { VoiceSource(CohereFiles.KEY, label, uri = it.uris) }
    }

    private fun source(preset: WhisperModel): VoiceSource? {
        val label = context.getString(preset.label)
        inFolder[preset]?.let { return VoiceSource(preset.name, label, uri = it.uri) }
        return store.whisperFile(preset)?.let { VoiceSource(preset.name, label, path = it.absolutePath) }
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
        withContext(Dispatchers.Main.immediate) { if (chosen == model.mode || !installed.any { it != model }) select(model.mode) }
    }

    /** Cohere nano: both files as one download, on where it was left; chosen when it is complete and checked. */
    fun downloadCohere() = install { progress ->
        store.cohere.download(progress)
        withContext(Dispatchers.Main.immediate) { cohereOwn = store.cohere.files(); select(DictationMode.COHERE) }
    }

    /** What Arka downloaded (whole or half); a pair in the shared folder is the person's and stays. */
    fun deleteCohere() {
        if (downloading) return
        error = if (store.cohere.delete()) null else R.string.local_delete_error
        cohereOwn = store.cohere.files()
        engines()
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

    private fun install(work: suspend (suspend (Float) -> Unit) -> Unit) {
        if (!supported || downloading || job?.isActive == true) return
        downloading = true
        progress = 0f
        error = null
        job = scope.launch {
            try {
                work { value -> withContext(Dispatchers.Main.immediate) { progress = value } }
                folder.refresh()
                engines()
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
        engines()
    }

    fun delete(choice: VoiceChoice) {
        if (downloading || choice !in custom || choice.id.startsWith(CohereFiles.ID_PREFIX)) return
        val wasChosen = selectedChoice == choice
        choice.uri?.let { documents.close(listOf(it)) }
        val ok = choice.file?.delete() ?: choice.uri?.let(shared::delete) ?: false
        if (!ok) {
            error = R.string.local_delete_error
            return
        }
        if (wasChosen) {
            chosenId = null
            prefs.edit { remove("voice_model") }
        }
        imported = store.voiceModels()
        error = null
        folder.refresh()
        engines()
    }
}

private const val SMALL_Q8_NOTICE = "small_q8_notice"
/** How 1.0.1 wrote it down. */
private const val OLD_SMALL_Q8 = "SMALL_Q8"

/**
 * Where the model in use is: its [key] (what the native side keeps in memory), a private [path] or a shared-folder
 * [uri] (for Cohere, its two files, one per line). Written to the preferences so the floating bubble, Grabadora's
 * requests and «Rellenado» use the same model.
 */
internal data class VoiceSource(val key: String, val label: String, val path: String? = null, val uri: String? = null)

private fun writeVoice(prefs: android.content.SharedPreferences, prefix: String, s: VoiceSource?) = prefs.edit {
    if (s == null) listOf("key", "label", "path", "uri").forEach { remove("$prefix$it") }
    else { putString("${prefix}key", s.key); putString("${prefix}label", s.label); putString("${prefix}path", s.path); putString("${prefix}uri", s.uri) }
}

internal fun publish(context: Context, live: VoiceSource?, file: VoiceSource?) {
    val prefs = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    writeVoice(prefs, "asr_live_", live)
    writeVoice(prefs, "asr_file_", file)
}

/** The model for live orders ([file] false) or for whole files, as last chosen in Ajustes; null: none installed. */
internal fun savedVoice(context: Context, file: Boolean): VoiceSource? {
    val prefs = context.getSharedPreferences("assistant", Context.MODE_PRIVATE)
    val p = if (file) "asr_file_" else "asr_live_"
    val key = prefs.getString("${p}key", null) ?: return null
    return VoiceSource(key, prefs.getString("${p}label", null) ?: key, prefs.getString("${p}path", null), prefs.getString("${p}uri", null))
}

/** A file native code can open: the private file, or the shared document kept open by [documents]. */
internal fun resolve(source: VoiceSource, documents: LinkedModelFiles): File? =
    source.path?.let(::File)?.takeIf(File::isFile) ?: source.uri?.let(documents::path)

/** The live engine for screens without Ajustes (the floating bubble); empty when none is installed. */
internal fun savedEngines(context: Context, documents: LinkedModelFiles): List<DictationEngine> {
    if (!WhisperModel.supported) return emptyList()
    val source = savedVoice(context, file = false) ?: return emptyList()
    return listOfNotNull(engine(source, documents))
}

/** The live engine for a saved choice: Cohere Transcribe (two documents) or a Whisper file; null when it is missing. */
internal fun engine(source: VoiceSource, documents: LinkedModelFiles): DictationEngine? {
    if (source.key == CohereFiles.KEY) {
        if (source.path != null) return CohereFiles.files(source.path)?.let { (d, e) -> DictationEngine(source.label, CohereDictation(d, e)) }
        val (decoder, encoder) = CohereFiles.split(source.uri) ?: return null
        val d = documents.path(decoder) ?: return null
        val e = documents.path(encoder) ?: return null
        return DictationEngine(source.label, CohereDictation(d, e))
    }
    val path = resolve(source, documents) ?: return null
    return DictationEngine(source.label, WhisperDictation(source.key, path))
}
