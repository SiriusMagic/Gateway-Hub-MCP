// Adaptado de PocketPal (MIT): CompletionSettings and ModelSettingsSheet of src/components. Copyright (c) 2024 Asghar
// Ghorbani. See assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.local.GenerationSettings
import com.zirakusa.gatewayhub.assistant.local.GenerationSettings.Field
import com.zirakusa.gatewayhub.assistant.local.LocalAssistant
import com.zirakusa.gatewayhub.ui.HubColors
import com.zirakusa.gatewayhub.ui.InputSlider
import com.zirakusa.gatewayhub.ui.PocketDialog

/**
 * «Ajustes del modelo»: how the chosen model writes and loads, and its system prompt, kept for that model. Out-of-range
 * values are listed and not saved. Changes to the context or threads apply on the next answer (each answer opens its
 * own context).
 */
@Composable internal fun GenerationSheet(local: LocalAssistant, close: () -> Unit) {
    val id = local.models.currentId ?: return close()
    val cores = Runtime.getRuntime().availableProcessors()
    var s by remember(id) { mutableStateOf(local.settings()) }
    var tried by remember { mutableStateOf(false) }
    val problems = s.problems(cores)
    fun bad(f: Field) = tried && f in problems
    PocketDialog(close) {
        Column(Modifier.padding(24.dp).heightIn(max = 620.dp)) {
            Text(stringResource(R.string.gen_title), color = HubColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(local.models.currentName.orEmpty(), color = HubColors.Muted, fontSize = 13.sp)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 8.dp)
                .clip(RoundedCornerShape(12.dp)).background(HubColors.Card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InputSlider(stringResource(R.string.gen_temperature), stringResource(R.string.gen_temperature_hint), s.temperature, 0f..2f, 2,
                    bad(Field.TEMPERATURE)) { s = s.copy(temperature = it) }
                InputSlider("Top-P", stringResource(R.string.gen_top_p_hint), s.topP, 0f..1f, 2, bad(Field.TOP_P)) { s = s.copy(topP = it) }
                InputSlider("Top-K", stringResource(R.string.gen_top_k_hint), s.topK.toFloat(), 1f..128f, 0, bad(Field.TOP_K)) { s = s.copy(topK = it.toInt()) }
                InputSlider("Min-P", stringResource(R.string.gen_min_p_hint), s.minP, 0f..1f, 2, bad(Field.MIN_P)) { s = s.copy(minP = it) }
                InputSlider(stringResource(R.string.gen_repeat), stringResource(R.string.gen_repeat_hint), s.repeatPenalty,
                    GenerationSettings.MIN_PENALTY..2f, 2, bad(Field.REPEAT_PENALTY)) { s = s.copy(repeatPenalty = it) }
                InputSlider(stringResource(R.string.gen_repeat_last), stringResource(R.string.gen_repeat_last_hint), s.repeatLastN.toFloat(),
                    0f..256f, 0, bad(Field.REPEAT_LAST_N)) { s = s.copy(repeatLastN = it.toInt()) }
                InputSlider(stringResource(R.string.gen_max_tokens), stringResource(R.string.gen_max_tokens_hint, GenerationSettings.maxAnswer(s.contextSize)),
                    s.maxTokens.toFloat(), GenerationSettings.MIN_TOKENS.toFloat()..GenerationSettings.maxAnswer(s.contextSize).toFloat(), 0,
                    bad(Field.MAX_TOKENS)) { s = s.copy(maxTokens = it.toInt()) }
                InputSlider(stringResource(R.string.gen_context), stringResource(R.string.gen_context_hint), s.contextSize.toFloat(),
                    GenerationSettings.MIN_CONTEXT.toFloat()..16384f, 0, bad(Field.CONTEXT)) { s = s.copy(contextSize = (it.toInt() / 256) * 256) }
                InputSlider(stringResource(R.string.gen_threads), stringResource(R.string.gen_threads_hint, cores), s.threads.toFloat(),
                    0f..cores.coerceIn(1, GenerationSettings.MAX_THREADS).toFloat(), 0, bad(Field.THREADS)) { s = s.copy(threads = it.toInt()) }
                Text(stringResource(R.string.gen_gpu_note), color = HubColors.Muted, fontSize = 12.sp)
                OutlinedTextField(if (s.seed < 0) "" else s.seed.toString(), { t -> s = s.copy(seed = t.filter(Char::isDigit).take(9).toIntOrNull() ?: -1) },
                    Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.gen_seed)) }, singleLine = true, isError = bad(Field.SEED))
                OutlinedTextField(s.systemPrompt, { s = s.copy(systemPrompt = it.take(GenerationSettings.MAX_PROMPT + 1)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.gen_system)) }, placeholder = { Text(stringResource(R.string.gen_system_hint)) },
                    minLines = 3, maxLines = 6, isError = bad(Field.SYSTEM_PROMPT))
                SettingSwitch(stringResource(R.string.think_chip), stringResource(R.string.gen_think_hint), s.thinking) { s = s.copy(thinking = it) }
                // Chat template and stop words for this model (PocketPal's «plantilla» and «palabras de parada»).
                Text(stringResource(R.string.gen_template), color = HubColors.Text, fontSize = 15.sp)
                ChipGrid(listOf(ChipItem(stringResource(R.string.gen_template_auto), s.template.isEmpty()) { s = s.copy(template = "") }) +
                    com.zirakusa.gatewayhub.assistant.local.Template.entries.map { t -> ChipItem(t.name, s.template == t.name) { s = s.copy(template = t.name) } }, 3)
                var stops by remember(id) { mutableStateOf(s.stopWords.joinToString(", ") { it.replace("\n", "\\n") }) }
                OutlinedTextField(stops, { stops = it.take(400); s = s.copy(stopWords = GenerationSettings.parseStops(it)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.gen_stops)) }, placeholder = { Text("<|im_end|>, Usuario:") },
                    supportingText = { Text(stringResource(R.string.gen_stops_hint)) }, isError = bad(Field.STOP_WORDS))
                SettingSwitch(stringResource(R.string.gen_kv), stringResource(R.string.gen_kv_hint), s.kvQ8) { s = s.copy(kvQ8 = it) }
            }
            if (tried && problems.isNotEmpty()) Text(stringResource(R.string.gen_errors, problems.joinToString { fieldName(it) }),
                Modifier.padding(top = 8.dp), color = HubColors.Bad, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                TextButton({ local.generation.reset(id); s = GenerationSettings() }) { Text(stringResource(R.string.gen_reset)) }
                TextButton(close) { Text(stringResource(R.string.local_cancel)) }
                TextButton({ tried = true; if (local.generation.save(id, s, cores)) close() }) { Text(stringResource(R.string.gen_save)) }
            }
        }
    }
}

private fun fieldName(f: Field) = when (f) {
    Field.TEMPERATURE -> "temperatura"; Field.TOP_P -> "top-p"; Field.TOP_K -> "top-k"; Field.MIN_P -> "min-p"
    Field.REPEAT_PENALTY -> "penalización"; Field.REPEAT_LAST_N -> "últimos tokens"; Field.MAX_TOKENS -> "máx. tokens"
    Field.CONTEXT -> "contexto"; Field.THREADS -> "hilos"; Field.SEED -> "semilla"; Field.SYSTEM_PROMPT -> "prompt de sistema"
    Field.TEMPLATE -> "plantilla"; Field.STOP_WORDS -> "palabras de parada"
}
