package com.zirakusa.gatewayhub.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import android.content.ClipboardManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.data.FieldChecks

/** First screen: one paste with the hub address and the owner token. Nothing is saved until the hub accepts it. */
@Composable fun LoginScreen(state: UiState, connect: (String) -> Unit) {
    val context = LocalContext.current
    var access by remember { mutableStateOf("") }
    // What was last sent to the hub: its answer stays under the field until the paste changes.
    var sent by remember { mutableStateOf<String?>(null) }
    val fieldError = FieldChecks.access(access, state.hubUrl) ?: state.error?.takeIf { sent == access && !state.loading }
    Surface(Modifier.fillMaxSize(), color = HubColors.Background, contentColor = HubColors.Text) {
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
    OfflineBanner()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(40.dp))
        Icon(Icons.Default.Hub, null, Modifier.size(64.dp), tint = HubColors.Gold)
        Text(stringResource(R.string.login_title), Modifier.padding(top = 12.dp), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.login_subtitle), Modifier.padding(top = 4.dp, bottom = 24.dp), color = HubColors.Muted)
        OutlinedTextField(access, { access = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.login_access)) },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = fieldError != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            trailingIcon = { TextButton({
                access = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            }) { Text(stringResource(R.string.paste)) } })
        FieldError(fieldError, Modifier.fillMaxWidth())
        Text(stringResource(R.string.login_access_hint, state.hubUrl.removePrefix("https://")), Modifier.fillMaxWidth().padding(top = 6.dp),
            color = HubColors.Muted, fontSize = 13.sp)
        Button({ sent = access; connect(access) }, Modifier.fillMaxWidth().padding(top = 20.dp).height(50.dp),
            enabled = !state.loading && access.isNotBlank() && FieldChecks.access(access, state.hubUrl) == null) {
            if (state.loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Text(stringResource(R.string.login_connect), fontWeight = FontWeight.Bold)
        }
        TextButton({ openLucia(context, listen = true) }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(stringResource(R.string.lucia_open_offline), color = HubColors.Gold) }
        Text(stringResource(R.string.login_token_hint), Modifier.fillMaxWidth().padding(top = 16.dp), color = HubColors.Muted, fontSize = 12.sp)
    }
    }
    }
}
