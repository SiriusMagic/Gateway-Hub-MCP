package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors

/** One tool the person can give a phrase to: its intent, what it does in Spanish and the app («Sistema» for Mocos'). */
internal data class ToolChoice(val intent: String, val label: String, val app: String)

/**
 * Every tool of the family that a phrase can be taught to, in Spanish and grouped by app (Sistema first, then the apps in
 * the catalog's order). Intents with a name or message template («llama a {contacto}») are left out: a fixed phrase
 * would always call the same person. Pure.
 */
internal object ToolChoices {
    const val SYSTEM = "Sistema"

    val all: List<ToolChoice> by lazy {
        val order = listOf(IntentRecovery.LUCIA) + Catalog.apps.map { it.id }
        DatasetIntents.canonical.keys.filter { DatasetIntents.template(it)?.let(Templates::has) != true }.map { id ->
            val label = Examples.rules.firstOrNull { DatasetIntents.of(it) == id }?.label ?: DatasetIntents.canonical.getValue(id)
            val app = IntentRecovery.appOf(id)
            ToolChoice(id, label.replaceFirstChar(Char::uppercase), Catalog.apps.firstOrNull { it.id == app }?.name ?: SYSTEM)
        }.sortedWith(compareBy({ order.indexOf(IntentRecovery.appOf(it.intent)).let { i -> if (i < 0) order.size else i } }, { it.app }, { it.label }))
    }

}

/**
 * «Asignar herramienta»: the quick chooser opened by tapping a card of «No reconocidas». The apps are chips («Todas» first)
 * that narrow the list; a tap on a tool teaches it. No tokens are spent.
 */
@Composable internal fun ToolPicker(said: String, pick: (ToolChoice) -> Unit, dismiss: () -> Unit) {
    val everyApp = stringResource(R.string.human_pick_all)
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    val apps = remember { ToolChoices.all.map { it.app }.distinct() }
    val shown = remember(app) { ToolChoices.all.filter { app == null || it.app == app } }
    AlertDialog(onDismissRequest = dismiss, containerColor = HubColors.Card,
        title = { Text(stringResource(R.string.human_pick_title, said), color = HubColors.Text, fontSize = 17.sp) },
        text = {
            Column {
                Text(stringResource(R.string.human_pick_hint), color = HubColors.Muted, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf<String?>(null) + apps).forEach { a ->
                        val on = a == app
                        Text(a ?: everyApp, Modifier.clip(RoundedCornerShape(50))
                            .border(1.dp, if (on) HubColors.Gold else HubColors.Line, RoundedCornerShape(50))
                            .background(if (on) HubColors.Gold.copy(alpha = 0.16f) else HubColors.Card)
                            .clickable { app = a }.padding(horizontal = 12.dp, vertical = 6.dp),
                            color = if (on) HubColors.Gold else HubColors.Text, fontSize = 13.sp)
                    }
                }
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    shown.forEachIndexed { i, c ->
                        if (app == null && (i == 0 || shown[i - 1].app != c.app))
                            Text(c.app, Modifier.padding(top = 10.dp, bottom = 4.dp), color = HubColors.Gold, fontSize = 13.sp)
                        Column(Modifier.fillMaxWidth().clickable { pick(c) }.padding(vertical = 8.dp)) {
                            Text(c.label, color = HubColors.Text, fontSize = 15.sp)
                            Text(c.intent, color = HubColors.Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.local_cancel), color = HubColors.Gold) } })
}
