package com.zirakusa.gatewayhub

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import com.zirakusa.gatewayhub.assistant.DictationMode
import com.zirakusa.gatewayhub.assistant.SpeechModels
import com.zirakusa.gatewayhub.assistant.WhisperModel
import com.zirakusa.gatewayhub.assistant.local.ModelFolderAccess
import com.zirakusa.gatewayhub.assistant.local.SharedFolder
import com.zirakusa.gatewayhub.assistant.local.scanModelFolder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowContentResolver

/**
 * The shared model folder («Descargas/model/»): what is already there counts as ready without downloading, even files
 * moved by hand after downloading them from Hugging Face or the browser.
 */
@RunWith(RobolectricTestRunner::class)
class SharedModelFolderTest {
    private val dir = DocumentsContract.Document.MIME_TYPE_DIR
    private val bin = "application/octet-stream"

    /** A tree provider: id → children (id, name, size, mime). */
    private fun provider(authority: String, children: Map<String, List<Array<Any?>>>) {
        ShadowContentResolver.registerProviderInternal(authority, object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
                sortOrder: String?) = MatrixCursor(requireNotNull(projection)).apply {
                if (uri.lastPathSegment != "children") addRow(arrayOf<Any?>("model"))
                else children[DocumentsContract.getDocumentId(uri)].orEmpty().forEach(::addRow)
            }
        })
    }

    private val shared = mapOf(
        "model" to listOf(
            arrayOf<Any?>("model/base", "ggml-small-q8_0.bin", WhisperModel.SMALL_Q8.bytes, bin),
            arrayOf<Any?>("model/broken", "ggml-large-v3-q5_0.bin", 1_000L, bin),               // not the real size: not ready
            arrayOf<Any?>("model/chat", "Qwen3-4B-Q4_K_M.gguf", 2_497_280_256L, bin),
            arrayOf<Any?>("model/vosk", "vosk-model-es-0.42", 0L, dir),
            arrayOf<Any?>("model/whisper", "whisper", 0L, dir),
        ),
        "model/vosk" to listOf(
            arrayOf<Any?>("model/vosk/am", "am", 0L, dir), arrayOf<Any?>("model/vosk/conf", "conf", 0L, dir),
            arrayOf<Any?>("model/vosk/graph", "graph", 0L, dir), arrayOf<Any?>("model/vosk/README", "README", 900L, bin),
        ),
        "model/whisper" to listOf(arrayOf<Any?>("model/whisper/q6", "ggml-large-v3-turbo-q5_0.bin", WhisperModel.TURBO_Q5.bytes, bin),
            arrayOf<Any?>("model/whisper/es", "ggml-medium-es.bin", 300_000_000L, bin)),
    )

    @Test fun theFolderListsChatVoiceAndVoskModelsWhereTheyAre() {
        provider("shared.models.test", shared)
        val tree = DocumentsContract.buildTreeDocumentUri("shared.models.test", "model")
        val folder = scanModelFolder(RuntimeEnvironment.getApplication().contentResolver, tree)
        assertEquals(listOf("Qwen3-4B-Q4_K_M.gguf"), folder.models.map { it.name })
        // The truncated file is too small to be a model; the one in «whisper/» is found one level down.
        assertEquals(listOf("ggml-large-v3-turbo-q5_0.bin", "ggml-medium-es.bin", "ggml-small-q8_0.bin"), folder.voices.map { it.name }.sorted())
        assertEquals(listOf("vosk-model-es-0.42"), folder.vosk.map { it.name })
        assertEquals("model/", folder.path)
    }

    @Test fun presetsInTheFolderAreReadyWithoutDownloading() = runBlocking {
        provider("shared.ready.test", shared)
        val context = RuntimeEnvironment.getApplication()
        val tree = DocumentsContract.buildTreeDocumentUri("shared.ready.test", "model")
        val prefs = context.getSharedPreferences("shared-test", Context.MODE_PRIVATE)
        val access = ModelFolderAccess(context, prefs, this, canChange = { true }, changed = { _, _ -> })
        val models = SpeechModels(context, this, access)
        assertFalse(access.linked)
        assertTrue(models.installed.isEmpty())
        access.choose(tree)
        while (access.busy) kotlinx.coroutines.yield()
        assertTrue(access.linked)
        // Exact name and size: Small Q8 and Turbo Q5 are ready; the truncated Large-v3 is not.
        assertEquals(setOf(WhisperModel.SMALL_Q8, WhisperModel.TURBO_Q5), models.inFolder.keys)
        assertEquals(setOf(WhisperModel.SMALL_Q8, WhisperModel.TURBO_Q5), models.installed)
        assertEquals(listOf("ggml-medium-es"), models.custom.map { it.label })
        assertEquals(models.supported, models.available(DictationMode.TURBO_Q5))
        assertFalse(models.available(DictationMode.LARGE_Q5))
        // Turbo Q5 is the default choice; with it installed it is the one in use.
        if (models.supported) assertEquals(DictationMode.TURBO_Q5, models.selected)
    }

    @Test fun pathsReadInSpanishAndVoskNeedsItsThreeFolders() {
        val external = "com.android.externalstorage.documents"
        assertEquals("Descargas/model/", SharedFolder.displayPath(external, "primary:Download/model", "model"))
        assertEquals("Documentos/IA/voz/", SharedFolder.displayPath(external, "primary:Documents/IA/voz", "voz"))
        assertEquals("Almacenamiento interno/", SharedFolder.displayPath(external, "primary:", "0"))
        assertEquals("1A2B-3C4D/model/", SharedFolder.displayPath(external, "1A2B-3C4D:model", "model"))
        assertEquals("model/", SharedFolder.displayPath("com.android.providers.downloads.documents", "msf:42", "model"))
        assertTrue(SharedFolder.isVoskModel(listOf("AM", "conf", "graph", "ivector")))
        assertFalse(SharedFolder.isVoskModel(listOf("am", "conf")))
        assertTrue(WhisperModel.TURBO_Q5.matches("GGML-LARGE-V3-TURBO-Q5_0.bin", WhisperModel.TURBO_Q5.bytes))
        assertFalse(WhisperModel.TURBO_Q5.matches("ggml-large-v3-turbo-q5_0.bin", WhisperModel.TURBO_Q5.bytes - 1))
    }
}
