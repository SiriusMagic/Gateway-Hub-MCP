package com.zirakusa.gatewayhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.zirakusa.gatewayhub.assistant.AssistantActivity

/**
 * Where the shortcut of Arka's icon lands first («Abrir asistente»): no window, and no entry
 * in Recents. Android starts a static shortcut with NEW_TASK | CLEAR_TASK, which would wipe Arka's running task (and the
 * chat in it) if the shortcut pointed at it; this activity has an empty affinity of its own, so only its own empty task
 * is cleared. It then hands over to Arka's one task ([ArkaLaunch]) and goes.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ArkaLaunch.route(this, intent?.action)?.let(::startActivity)
        finish()
    }
}

/**
 * Arka is one task: the assistant (`singleTask`, the same affinity as the icon). Opening her again brings back what is
 * already running instead of stacking a second window in Recents.
 */
internal object ArkaLaunch {
    const val OPEN_ASSISTANT = "com.zirakusa.gatewayhub.action.OPEN_ASSISTANT"

    /**
     * The assistant: the running instance with its chat as it was, or a new one in Arka's task. [listen]: the person asked
     * for the assistant itself (the icon's «Abrir asistente», the microphone button, the tile), so the microphone turns
     * on at once.
     */
    fun assistant(context: Context, listen: Boolean = false): Intent = Intent(context, AssistantActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (listen) action = AssistantActivity.LISTEN }

    fun route(context: Context, action: String?): Intent? = when (action) {
        OPEN_ASSISTANT -> assistant(context, listen = true)
        else -> null
    }
}
