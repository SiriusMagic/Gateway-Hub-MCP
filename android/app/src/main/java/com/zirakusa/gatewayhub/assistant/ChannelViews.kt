package com.zirakusa.gatewayhub.assistant

import android.text.format.DateUtils
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.ChannelState
import com.zirakusa.gatewayhub.ui.HubColors

/**
 * What an app says of its channel with Arka, in «MCP» and «Puertos y accesos»: until when it is on, or why it is off and
 * where to switch it on (with a button when only the person can). An app that says nothing shows nothing.
 */
@Composable internal fun ChannelLines(c: ChannelState, label: String, packageName: String) {
    val on = c.on ?: return
    if (on) {
        val context = LocalContext.current
        val until = c.until?.let { DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH) }
        Line(if (until != null) stringResource(R.string.channel_until, until) else stringResource(if (c.personOnly) R.string.channel_on else R.string.channel_on_old))
        val hours = c.left?.let { (it / DateUtils.HOUR_IN_MILLIS).toInt() }
        val left = when {
            hours == null -> null
            hours >= 24 -> (hours / 24).let { pluralStringResource(R.plurals.channel_left_days, it, it) }
            hours >= 1 -> pluralStringResource(R.plurals.channel_left_hours, hours, hours)
            else -> stringResource(R.string.channel_left_soon)
        }
        listOfNotNull(left, c.days?.let { pluralStringResource(R.plurals.channel_days, it, it) }).takeIf { it.isNotEmpty() }?.let { Line(it.joinToString(" ")) }
        return
    }
    Line(stringResource(c.why?.label ?: R.string.channel_off))
    if (c.message.isNotEmpty()) Text(c.message, color = HubColors.Gold, fontSize = 13.sp)
    // The app's own message already says where.
    else if (c.where.isNotEmpty()) Line(stringResource(R.string.channel_where, c.where))
    else if (c.personOnly) Line(stringResource(R.string.channel_where_default, label))
    if (c.personOnly) OpenChannel(label, packageName)
}

/** «Encender en SMS»: opens that app on the page of its switch; the person decides there. */
@Composable internal fun OpenChannel(label: String, packageName: String) {
    val context = LocalContext.current
    var failed by remember(packageName) { mutableStateOf(false) }
    OutlinedButton({ failed = !ChannelState.open(context, packageName) }) { Text(stringResource(R.string.channel_open, label)) }
    if (failed) Text(stringResource(R.string.phone_mcp_open_failed), color = HubColors.Bad, fontSize = 13.sp)
}

@Composable private fun Line(text: String) = Text(text, color = HubColors.Muted, fontSize = 13.sp)
