package com.zirakusa.gatewayhub.assistant.node

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.HubColors

/** Long press on a node: Renombrar, Activar / Desactivar and Eliminar (Lucía cannot be removed). */
@Composable internal fun NodeMenu(n: MapNode, vm: NodeMapViewModel) {
    var confirm by remember(n.id) { mutableStateOf(false) }
    if (confirm) return AlertDialog({ confirm = false; vm.closeMenu() },
        confirmButton = { TextButton({ vm.delete(n.id) }) { Text(stringResource(R.string.node_delete), color = HubColors.Bad) } },
        dismissButton = { TextButton({ confirm = false; vm.closeMenu() }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.node_delete_title, n.name)) },
        text = { Text(stringResource(R.string.node_delete_hint)) })
    AlertDialog(vm::closeMenu, confirmButton = { TextButton(vm::closeMenu) { Text(stringResource(R.string.cancel)) } },
        title = { Text(n.name) },
        text = {
            Column {
                TextButton({ vm.startRename(n.id) }) { Text(stringResource(R.string.node_rename), color = HubColors.Gold) }
                if (!n.central) {
                    TextButton({ vm.toggleActive(n.id); vm.closeMenu() }) {
                        Text(stringResource(if (n.active) R.string.node_deactivate else R.string.node_activate), color = HubColors.Gold)
                    }
                    TextButton({ confirm = true }) { Text(stringResource(R.string.node_delete), color = HubColors.Bad) }
                }
            }
        })
}

/**
 * «Renombrar», right on the canvas (a card at the bottom, no separate window): the current name all selected, so typing
 * replaces it; «Guardar» (or the keyboard's done) only with a name.
 */
@Composable internal fun RenameCard(n: MapNode, vm: NodeMapViewModel, modifier: Modifier = Modifier) {
    var value by remember(n.id) { mutableStateOf(TextFieldValue(n.name, TextRange(0, n.name.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(n.id) { runCatching { focus.requestFocus() } }
    val ok = NodeLayout.clean(value.text) != null
    Column(modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(12.dp).clip(RoundedCornerShape(24.dp))
        .background(HubColors.Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.node_rename), color = HubColors.Text, fontSize = 18.sp)
        OutlinedTextField(value, { value = it.copy(text = it.text.take(40)) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
            label = { Text(stringResource(R.string.node_name)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (ok) vm.rename(n.id, value.text) }),
            isError = !ok)
        com.zirakusa.gatewayhub.ui.FieldError(stringResource(R.string.node_name_required).takeIf { !ok })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(vm::cancelRename) { Text(stringResource(R.string.cancel), color = HubColors.Muted) }
            TextButton({ vm.rename(n.id, value.text) }, enabled = ok) { Text(stringResource(R.string.node_save), color = if (ok) HubColors.Gold else HubColors.Muted) }
        }
    }
}
