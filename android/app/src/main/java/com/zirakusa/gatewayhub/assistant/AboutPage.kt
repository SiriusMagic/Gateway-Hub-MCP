package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.BuildConfig
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.PocketDialog

/** The licence files shipped in `assets/licenses`, as names to show («llama.cpp.txt» → «llama.cpp»). Pure. */
internal object Licences {
    const val FOLDER = "licenses"
    fun names(files: List<String>) = files.filter { it.endsWith(".txt") }.sortedBy { it.lowercase() }.map { it to it.removeSuffix(".txt") }
}

/** Configuración › Acerca de: Arka's version, and every licence file in the app (tap one to read it whole). */
@Composable internal fun AboutPage() {
    val context = LocalContext.current
    val files = remember { Licences.names(context.assets.list(Licences.FOLDER)?.toList().orEmpty()) }
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }
    SettingsCard(stringResource(R.string.about_version, BuildConfig.VERSION_NAME)) { Hint(stringResource(R.string.about_credits)) }
    SettingsCard(stringResource(R.string.about_licences)) {
        GroupedCard {
            files.forEachIndexed { i, (file, name) ->
                if (i > 0) GroupDivider()
                GroupRow(Icons.Outlined.Description, name) { open = file to name }
            }
        }
    }
    open?.let { (file, name) ->
        val text = remember(file) { runCatching { context.assets.open("${Licences.FOLDER}/$file").bufferedReader().use { it.readText() } }.getOrDefault("") }
        PocketDialog({ open = null }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(name, color = HubColors.Text, fontSize = 18.sp)
                Text(text, Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    color = HubColors.Muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                TextButton({ open = null }, Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.about_close)) }
            }
        }
    }
}
