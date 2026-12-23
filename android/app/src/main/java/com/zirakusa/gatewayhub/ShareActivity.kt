package com.zirakusa.gatewayhub

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import com.zirakusa.gatewayhub.assistant.AssistantActivity

/**
 * «Compartir con» Arka, the only way another app reaches the assistant: the text and the files go to the chat's box and
 * nothing is sent until the person taps «Enviar». A new order is made here with just those, so whatever else came with
 * the original (an action, a page, «listen») never gets in.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.let(::clean)?.let { share ->
            // Android refuses to pass on a file this share gave no right to read: then only the text goes.
            runCatching { startActivity(share) }.onFailure {
                runCatching { startActivity(share.apply { removeExtra(Intent.EXTRA_STREAM); clipData = null; flags = Intent.FLAG_ACTIVITY_NEW_TASK }) }
            }
        }
        finish()
    }

    internal fun clean(from: Intent): Intent? {
        val several = from.action == Intent.ACTION_SEND_MULTIPLE
        if (from.action != Intent.ACTION_SEND && !several) return null
        val files = if (several) IntentCompat.getParcelableArrayListExtra(from, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else listOfNotNull(IntentCompat.getParcelableExtra(from, Intent.EXTRA_STREAM, Uri::class.java))
        val content = files.filter { it.scheme == "content" }
        return Intent(this, AssistantActivity::class.java).setAction(from.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
            from.getStringExtra(Intent.EXTRA_SUBJECT)?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
            from.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { putExtra(Intent.EXTRA_TEXT, it.toString()) }
            if (content.isEmpty()) return@apply
            if (several) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(content)) else putExtra(Intent.EXTRA_STREAM, content.first())
            clipData = ClipData.newRawUri(null, content.first()).apply { content.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
