package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors

/**
 * Ajustes › «Modelos y API»: the DeepSeek key. Typed in a hidden field, sealed with the Keystore ([DatasetControls.saveKey])
 * and never shown again; only whether one is saved. It only goes to api.deepseek.com when the person asks for something.
 */
@Composable internal fun ApiCard(data: DatasetControls) = SettingsCard(stringResource(R.string.api_title)) {
    Hint(stringResource(R.string.api_hint))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Key, null, tint = if (data.hasKey) HubColors.Gold else HubColors.Muted)
        Text(stringResource(R.string.api_key_label) + ": " + stringResource(if (data.hasKey) R.string.api_key_saved else R.string.api_key_none),
            color = if (data.hasKey) HubColors.Good else HubColors.Muted, fontSize = 14.sp)
    }
    var key by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Boolean?>(null) }
    fun save() { result = data.saveKey(key); if (result == true) key = "" }
    OutlinedTextField(key, { key = it.take(200); result = null }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.dataset_key_field)) }, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (key.isNotBlank()) save() }),
        isError = result == false)
    when (result) {
        false -> Text(stringResource(R.string.dataset_key_invalid), color = HubColors.Bad, fontSize = 13.sp)
        true -> Text(stringResource(R.string.api_key_saved_now), color = HubColors.Good, fontSize = 13.sp)
        null -> Unit
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(::save, enabled = key.isNotBlank()) { Text(stringResource(R.string.dataset_key_save), color = HubColors.Gold) }
        if (data.hasKey) TextButton({ data.forgetKey(); result = null }) { Text(stringResource(R.string.dataset_key_forget), color = HubColors.Bad) }
    }
}
