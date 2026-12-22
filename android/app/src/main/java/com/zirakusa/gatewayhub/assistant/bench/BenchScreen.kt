// Adaptado de PocketPal (MIT): BenchmarkScreen, DeviceInfoCard and BenchResultCard of src/screens/BenchmarkScreen.
// Copyright (c) 2024 Asghar Ghorbani. See assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.assistant.bench

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.ui.CurrentPill
import com.zirakusa.gatewayhub.ui.HubColors
import java.util.Locale

private val es = Locale.forLanguageTag("es")
private fun gb(bytes: Long) = String.format(es, "%.1f GB", bytes / 1_073_741_824.0)

/** «Benchmark»: the device card, the profile (Predeterminado / Rápido), «Iniciar» and the saved results. Local only. */
@Composable fun BenchScreen(runner: BenchRunner, model: String?) {
    var fast by rememberSaveable { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val config = if (fast) BenchConfig.FAST else BenchConfig.DEFAULT
    val view = LocalView.current
    val busy = runner.running != null
    // The screen stays on while it measures (the phone would slow down or stop it asleep).
    DisposableEffect(busy) { view.keepScreenOn = busy; onDispose { view.keepScreenOn = false } }
    LazyColumn(Modifier.fillMaxSize().background(HubColors.Background), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { DeviceCard(runner) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(model ?: stringResource(R.string.bench_no_model), color = if (model == null) HubColors.Bad else HubColors.Text, fontSize = 16.sp,
                    fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!fast, { fast = false }, { Text(stringResource(R.string.bench_default)) }, enabled = !busy)
                    FilterChip(fast, { fast = true }, { Text(stringResource(R.string.bench_fast)) }, enabled = !busy)
                }
                Text(config.label, color = HubColors.Muted, fontSize = 12.sp)
                if (busy) {
                    Text(stringResource(R.string.bench_running, runner.running ?: 0, config.nr), color = HubColors.Text, fontSize = 14.sp)
                    Text(stringResource(R.string.bench_keep_on), color = HubColors.Muted, fontSize = 12.sp)
                    TextButton(runner::stop) { Text(stringResource(R.string.local_stop)) }
                } else if (model != null) CurrentPill(stringResource(R.string.bench_start)) { runner.run(config) }
                if (runner.failed) Text(stringResource(R.string.bench_failed), color = HubColors.Bad, fontSize = 13.sp)
                Text(stringResource(R.string.bench_local_only), color = HubColors.Muted, fontSize = 12.sp)
            }
        }
        if (runner.results.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.bench_results), Modifier.weight(1f), color = HubColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                TextButton({ clearing = true }, enabled = !busy) { Text(stringResource(R.string.bench_clear), color = HubColors.Bad) }
            }
        }
        items(runner.results, key = { it.at }) { r -> ResultCard(r) { runner.delete(r) } }
    }
    if (clearing) AlertDialog({ clearing = false }, title = { Text(stringResource(R.string.bench_clear)) },
        text = { Text(stringResource(R.string.bench_clear_ask)) },
        confirmButton = { TextButton({ runner.clear(); clearing = false }) { Text(stringResource(R.string.bench_clear), color = HubColors.Bad) } },
        dismissButton = { TextButton({ clearing = false }) { Text(stringResource(R.string.local_cancel)) } })
}

@Composable private fun DeviceCard(runner: BenchRunner) {
    val cpu = remember { runner.cpu() }
    val shape = RoundedCornerShape(15.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(HubColors.Card).border(1.dp, HubColors.Line, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.bench_device).uppercase(), color = HubColors.Gold, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Pair(android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL, "${cpu.cores} núcleos • ${gb(runner.totalRam)}").let { (a, b) -> Line(a, b) }
        Line("Android", android.os.Build.VERSION.RELEASE)
        fun yes(b: Boolean) = if (b) "✓" else "✗"
        Line("FP16 · DotProd · SVE · I8MM", "${yes(cpu.fp16)} ${yes(cpu.dotProd)} ${yes(cpu.sve)} ${yes(cpu.i8mm)}")
    }
}

@Composable private fun Line(label: String, value: String) = Row(Modifier.fillMaxWidth()) {
    Text(label, Modifier.weight(1f), color = HubColors.Muted, fontSize = 13.sp)
    Text(value, color = HubColors.Text, fontSize = 13.sp)
}

@Composable private fun ResultCard(r: BenchResult, delete: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(HubColors.Card).border(1.dp, HubColors.Raised, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(r.model, color = HubColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text("${r.config.label} · ${r.threads} hilos · ${gb(r.sizeBytes)}", color = HubColors.Muted, fontSize = 12.sp)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HubColors.Raised).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row { Figure(Modifier.weight(1f), r.prompt.mean, "tok/s", stringResource(R.string.bench_pp), r.prompt.deviation)
                Figure(Modifier.weight(1f), r.generation.mean, "tok/s", stringResource(R.string.bench_tg), r.generation.deviation) }
            Row { Figure(Modifier.weight(1f), r.totalMs / 1000.0, "s", stringResource(R.string.bench_total), null)
                Figure(Modifier.weight(1f), r.peakRamBytes / 1_073_741_824.0, "GB", stringResource(R.string.bench_peak,
                    String.format(es, "%.0f", r.peakRamPercent)), null) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, es).format(java.util.Date(r.at)),
                Modifier.weight(1f), color = HubColors.Muted, fontSize = 11.sp)
            TextButton(delete) { Text(stringResource(R.string.bench_delete), color = HubColors.Bad, fontSize = 13.sp) }
        }
    }
}

@Composable private fun Figure(modifier: Modifier, value: Double, unit: String, label: String, deviation: Double?) = Column(modifier) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(String.format(es, "%.1f", value), color = HubColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(" $unit", color = HubColors.Muted, fontSize = 13.sp)
    }
    Text(label, color = HubColors.Muted, fontSize = 11.sp)
    deviation?.let { Text(String.format(es, "± %.2f", it), color = HubColors.Muted, fontSize = 10.sp) }
}
