package com.zirakusa.gatewayhub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.zirakusa.gatewayhub.assistant.AssistantActivity

/**
 * Where the two shortcuts of Arka's icon land first («Abrir asistente», «Administrar el hub»): no window, and no entry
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
 * Arka is one task: the assistant (`singleTask`, the same affinity as the icon) and the hub's administration on top of
 * her. Opening either again brings back what is already running instead of stacking a second window in Recents.
 */
internal object ArkaLaunch {
    const val OPEN_ASSISTANT = "com.zirakusa.gatewayhub.action.OPEN_ASSISTANT"

    /** The assistant: the running instance with its chat as it was, or a new one in Arka's task. */
    fun assistant(context: Context): Intent = Intent(context, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The hub's administration in Arka's task: the one already open comes to the front, otherwise one goes on top. */
    fun hub(context: Context): Intent = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_MANAGE_HUB)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

    fun route(context: Context, action: String?): Intent? = when (action) {
        OPEN_ASSISTANT -> assistant(context)
        MainActivity.ACTION_MANAGE_HUB -> hub(context)
        else -> null
    }
}
