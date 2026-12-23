package com.zirakusa.gatewayhub

import android.app.Application
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.assistant.security.CrashLog

/** Arka's process: before anything else, the errors that would close it are noted (MCP › Puertos › «Errores de Arka»). */
class ArkaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        // Whoever started the process (the icon, an alarm, a job, a family app): the old credentials go first.
        CredentialWipe.ensure(this)
    }
}
