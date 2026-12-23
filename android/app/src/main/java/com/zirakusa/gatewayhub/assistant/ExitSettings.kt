package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.data.CredentialWipe
import com.zirakusa.gatewayhub.data.ExitRules
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.ui.FieldError
import com.zirakusa.gatewayhub.ui.HubColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * «Salida a internet»: the switch (off from the factory), the address of the person's own Worker, the model, the key if
 * it asks for one (typed hidden, never shown again) and «Probar», which sends one short question through the same door as
 * everything else ([InternetExit.chat]).
 */
@Composable internal fun ExitCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on = InternetExit.on(context)
    val configured = InternetExit.configured(context)
    val hasKey = InternetExit.hasKey(context)
    var address by remember { mutableStateOf(InternetExit.address(context)) }
    var model by remember { mutableStateOf(InternetExit.model(context)) }
    var key by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var testing by remember { mutableStateOf(false) }
    SettingsCard(stringResource(R.string.exit_title)) {
        Hint(stringResource(R.string.exit_hint))
        SettingSwitch(stringResource(R.string.exit_switch), stringResource(if (on) R.string.exit_on else R.string.exit_off), on) {
            note = if (InternetExit.set(context, it)) null else R.string.exit_first to false
        }
        val badAddress = address.isNotBlank() && ExitRules.endpoint(address) == null
        OutlinedTextField(address, { address = it.take(ExitRules.MAX_URL); note = null }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.exit_address)) }, placeholder = { Text("https://mi-worker.ejemplo.dev") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false), isError = badAddress)
        FieldError(stringResource(R.string.exit_address_invalid).takeIf { badAddress })
        val badModel = model.isNotBlank() && !ExitRules.validModel(model)
        OutlinedTextField(model, { model = it.take(100); note = null }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.exit_model)) }, isError = badModel)
        FieldError(stringResource(R.string.exit_model_invalid).takeIf { badModel })
        OutlinedTextField(key, { key = it.take(ExitRules.MAX_KEY); note = null }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(if (hasKey) R.string.exit_key_saved else R.string.exit_key)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GoldButton(stringResource(R.string.exit_save)) {
                val problem = InternetExit.save(context, address, model, key)
                if (problem == null) key = ""
                note = when (problem) {
                    null -> R.string.exit_saved to true
                    ExitRules.Problem.ADDRESS -> R.string.exit_address_invalid to false
                    ExitRules.Problem.MODEL -> R.string.exit_model_invalid to false
                    ExitRules.Problem.KEY -> R.string.exit_key_invalid to false
                    ExitRules.Problem.KEYSTORE -> R.string.exit_key_store to false
                }
            }
            TextButton({
                testing = true
                scope.launch {
                    note = try { withContext(Dispatchers.IO) { ExitTest.run { InternetExit.chat(context, it) } }; R.string.exit_works to true }
                        catch (e: InternetExit.Failed) { exitProblem(e.failure) to false }
                        finally { testing = false }
                }
            }, enabled = on && configured && !testing) { Text(stringResource(if (testing) R.string.exit_testing else R.string.exit_test)) }
        }
        note?.let { (text, good) -> Hint(stringResource(text), if (good) HubColors.Good else HubColors.Bad) }
        if (hasKey) TextButton({ InternetExit.forgetKey(context); note = R.string.exit_key_forgotten to true }) {
            Text(stringResource(R.string.exit_key_forget), color = HubColors.Bad)
        }
        Hint(stringResource(R.string.exit_private))
    }
}

/** «Probar»: one word asked, and an answer in the right shape. */
internal object ExitTest {
    fun run(chat: (String) -> String) {
        val body = JSONObject().put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Responde solo: ok")))
            .put("max_tokens", 16).put("stream", false).toString()
        ExitRules.content(chat(body)) ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
    }
}

/** Why the exit did not answer. */
internal fun exitProblem(f: InternetExit.Failure) = when (f) {
    InternetExit.Failure.OFF -> R.string.chat_api_needed
    InternetExit.Failure.KEY -> R.string.dataset_fail_key
    InternetExit.Failure.BALANCE -> R.string.dataset_fail_balance
    InternetExit.Failure.BUSY -> R.string.dataset_fail_busy
    InternetExit.Failure.NETWORK -> R.string.dataset_fail_network
    InternetExit.Failure.FORMAT -> R.string.dataset_fail_format
}

/** «Borrar todas las credenciales»: asks once, deletes them all ([CredentialWipe.now]) and says what is still to do. */
@Composable internal fun WipeCard() {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<Boolean?>(null) }
    SettingsCard(stringResource(R.string.wipe_title)) {
        Hint(stringResource(R.string.wipe_hint))
        TextButton({ asking = true; done = null }) { Text(stringResource(R.string.wipe_action), color = HubColors.Bad, fontSize = 16.sp) }
        done?.let { Hint(stringResource(if (it) R.string.wipe_done else R.string.wipe_failed), if (it) HubColors.Good else HubColors.Bad) }
    }
    if (asking) AlertDialog(onDismissRequest = { asking = false }, containerColor = HubColors.Card,
        title = { Text(stringResource(R.string.wipe_ask)) }, text = { Text(stringResource(R.string.wipe_what)) },
        confirmButton = { TextButton({ asking = false; done = CredentialWipe.now(context) }) { Text(stringResource(R.string.wipe_confirm), color = HubColors.Bad) } },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.agent_cancel)) } })
}

/** Once, after the automatic wipe of 1.1.0: what was deleted, and that only the provider can revoke it. */
@Composable internal fun CredentialNotice() {
    val context = LocalContext.current
    var shown by remember { mutableStateOf(CredentialWipe.notice(context)) }
    if (shown) AlertDialog(onDismissRequest = {}, containerColor = HubColors.Card,
        title = { Text(stringResource(R.string.wipe_notice_title)) }, text = { Text(stringResource(R.string.wipe_notice)) },
        confirmButton = { TextButton({ CredentialWipe.noticeSeen(context); shown = false }) { Text(stringResource(R.string.wipe_notice_ok), color = HubColors.Gold) } })
}
