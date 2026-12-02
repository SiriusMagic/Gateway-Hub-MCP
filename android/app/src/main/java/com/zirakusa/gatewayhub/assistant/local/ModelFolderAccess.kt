package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The shared model folder, chosen once with Android's folder picker and kept with a persistent grant. Read and write when
 * Android allows it (downloads land there, so Arka and Arka Prueba share them); read only otherwise. Without a folder,
 * or when the grant is gone, everything stays in the app's private folder.
 */
internal class ModelFolderAccess(
    context: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val canChange: () -> Boolean,
    private val changed: suspend (ModelFolder?, ModelFolder) -> Unit,
) {
    private val resolver = context.contentResolver
    var uri by mutableStateOf(prefs.getString("model_folder", null)?.toUri())
        private set
    var folder by mutableStateOf<ModelFolder?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(null)
        private set
    /** Android still lets Arka write in the folder (downloads go there). */
    var writable by mutableStateOf(false)
        private set

    /** The folder is chosen and readable: models found there count as ready. */
    val linked get() = uri != null && folder != null

    fun choose(choice: Uri) {
        if (!canChange() || busy) return
        val existingGrant = resolver.persistedUriPermissions.any { it.uri == choice && it.isReadPermission }
        val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val granted = runCatching { resolver.takePersistableUriPermission(choice, both) }.isSuccess ||
            runCatching { resolver.takePersistableUriPermission(choice, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        if (!granted) {
            message = R.string.local_folder_error
            return
        }
        read(choice, existingGrant)
    }

    fun refresh() {
        val current = uri ?: return
        if (busy || !canChange()) return
        if (resolver.persistedUriPermissions.none { it.uri == current && it.isReadPermission }) {
            folder = null
            writable = false
            message = R.string.shared_folder_lost
            return
        }
        read(current, true)
    }

    private fun read(choice: Uri, existingGrant: Boolean) {
        busy = true
        message = null
        val previous = uri
        scope.launch {
            var accepted = false
            try {
                val scanned = withContext(Dispatchers.IO) { scanModelFolder(resolver, choice) }
                if (!canChange()) return@launch
                val old = folder
                prefs.edit { putString("model_folder", choice.toString()) }
                folder = scanned
                uri = choice
                writable = resolver.persistedUriPermissions.any { it.uri == choice && it.isWritePermission }
                accepted = true
                changed(old, scanned)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = R.string.local_folder_error
            } finally {
                if (!accepted && !existingGrant) release(choice)
                if (accepted && previous != null && previous != choice) release(previous)
                busy = false
            }
        }
    }

    private fun release(uri: Uri) {
        runCatching {
            resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }
}
