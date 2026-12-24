package com.zirakusa.gatewayhub.data

import android.annotation.SuppressLint
import android.app.job.JobScheduler
import android.content.Context
import androidx.core.content.edit
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import java.io.File
import java.security.KeyStore

/** The Android Keystore as [CredentialWipe] needs it (a fake in tests). */
internal interface KeyVault {
    fun aliases(): List<String>
    fun delete(alias: String)

    object Android : KeyVault {
        private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        override fun aliases() = store().aliases().toList()
        override fun delete(alias: String) = store().deleteEntry(alias)
    }
}

/**
 * Deletes every credential Arka has ever kept: the hub's owner token and the assistant's link, the API keys, the header
 * values of the MCP servers and their Keystore keys. The person's MCP servers and the scheduled tasks are switched off
 * and the exit is emptied. It runs once by itself on the first start of 1.1.0 ([ensure], before anything of Arka uses the
 * network or draws a screen, whoever started the process) and whenever the person taps «Borrar todas las credenciales»
 * ([now]). What fails is tried again on the next start. Deleting here revokes nothing at the providers. Never logs.
 */
internal object CredentialWipe {
    private const val PREFS = "credential_wipe"
    private const val SECRETS = "secret_"
    private const val ALIASES = "gateway_hub_"
    /** Preferences of removed features: they held a token, or data waiting to be sent to the hub. */
    private val OLD = setOf("hub_session", "lucia_mcp", "hub_prefs")
    /** The hub's failure reports (removed) and the tasks' own job. */
    private val JOBS = listOf(8451, 7701)

    internal var vault: KeyVault = KeyVault.Android
    @Volatile private var clean = false

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** True once nothing sealed by an older version is left. Cheap after the first time. */
    @Synchronized fun ensure(context: Context): Boolean {
        if (clean) return true
        val app = context.applicationContext ?: context
        val p = prefs(app)
        if (!p.getBoolean("values", false)) {
            val had = found(app)
            val done = values(app)
            p.edit(commit = true) { if (done) putBoolean("values", true); if (had) putBoolean("notice", true) }
            if (!done) return false
        }
        // A Keystore key opens nothing once its sealed value is gone, so a Keystore that fails does not block Arka.
        if (!p.getBoolean("keys", false) && keys()) p.edit(commit = true) { putBoolean("keys", true) }
        clean = true
        return true
    }

    /** «Borrar todas las credenciales»: true when nothing is left. */
    @Synchronized fun now(context: Context): Boolean {
        val app = context.applicationContext
        val values = values(app)
        val keys = keys()
        return values && keys
    }

    /** The notice of the automatic wipe, until the person closes it. */
    fun notice(context: Context) = prefs(context).getBoolean("notice", false)
    fun noticeSeen(context: Context) = prefs(context).edit { remove("notice") }

    /** Something was saved by an older version. */
    private fun found(app: Context) = names(app).isNotEmpty() || AgentStore.get(app).let { s -> s.servers.any { it.on || it.header.isNotEmpty() } || s.tasks.any { it.on } }

    private fun names(app: Context): List<String> = File(app.applicationInfo.dataDir, "shared_prefs").list().orEmpty()
        .map { it.removeSuffix(".bak").removeSuffix(".xml") }.filter { it.startsWith(SECRETS) || it in OLD }.distinct()

    @SuppressLint("UseKtx")   // whether it was written matters here, and the KTX version does not say
    private fun values(app: Context): Boolean {
        var ok = true
        for (name in names(app)) {
            ok = app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit() && ok
            app.deleteSharedPreferences(name)
        }
        ok = InternetExit.reset(app) && ok
        // The old API choice of «Rellenado» and the reports that waited for the hub.
        ok = app.getSharedPreferences("rellenado", Context.MODE_PRIVATE).edit().remove("provider").remove("custom_url").remove("custom_model").commit() && ok
        ok = app.getSharedPreferences("mcp_diagnostics", Context.MODE_PRIVATE).edit().remove("pending").remove("sending").commit() && ok
        ok = AgentStore.get(app).switchOffNetwork() && ok
        app.getSystemService(JobScheduler::class.java)?.let { s -> JOBS.forEach(s::cancel) }
        return ok && names(app).isEmpty()
    }

    private fun keys(): Boolean = runCatching {
        vault.aliases().filter { it.startsWith(ALIASES) }.forEach(vault::delete)
        vault.aliases().none { it.startsWith(ALIASES) }
    }.getOrDefault(false)

    /** Tests: as in a new process. */
    internal fun forgetProcess() { clean = false }
}
