package com.zirakusa.gatewayhub.assistant.security

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubCard
import com.zirakusa.gatewayhub.ui.HubColors

/** «Errores de Arka»: the last times Arka closed by itself, to copy and send (nothing leaves unless the person copies it). */
internal fun LazyListScope.crashSection(crashes: List<Crash>, clear: () -> Unit) {
    item { Text(stringResource(R.string.security_crashes), color = HubColors.Text, fontSize = 18.sp) }
    if (crashes.isEmpty()) item { Text(stringResource(R.string.security_crashes_none), color = HubColors.Good, fontSize = 14.sp) }
    else {
        item { TextButton(clear) { Text(stringResource(R.string.security_crashes_clear)) } }
        itemsIndexed(crashes, key = { i, c -> "c$i" + c.at }) { _, c -> CrashRow(c) }
    }
}

@Suppress("DEPRECATION")
@Composable private fun CrashRow(c: Crash) = HubCard {
    val clipboard = LocalClipboardManager.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(DateUtils.getRelativeTimeSpanString(c.at).toString(), color = HubColors.Muted, fontSize = 12.sp)
        Text(c.thread, color = HubColors.Muted, fontSize = 12.sp)
    }
    Text(c.error, color = HubColors.Bad, fontSize = 14.sp)
    c.trace.take(4).forEach { Text(it.trim(), color = HubColors.Muted, fontSize = 12.sp, maxLines = 1) }
    TextButton({ clipboard.setText(AnnotatedString(c.report())) }) { Text(stringResource(R.string.security_crashes_copy)) }
}

