package com.rzstudio.singing

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable
internal fun PhysicalBenchmarkPanel() {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<PhysicalBenchmarkController?>(null) }
    var state by remember { mutableStateOf("IDLE") }
    var report by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("Physical-device acceptance: NOT_RUN") }

    fun startController() {
        runCatching {
            controller?.close()
            val next = PhysicalBenchmarkController(context = context.applicationContext)
            controller = next
            report = null
            val result = next.start()
            state = next.state.name
            message = if (result == 0) {
                "Benchmark running. Microphone stream is active; no audio file is recorded or uploaded."
            } else {
                "Benchmark start failed (result $result). Export evidence for diagnosis."
            }
        }.onFailure {
            state = controller?.state?.name ?: "FAILED"
            message = "Benchmark start failed: ${it.javaClass.simpleName}"
            report = runCatching { controller?.evidenceJson() }.getOrNull()
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startController() else message = "Microphone permission denied; benchmark not started."
    }

    val exportReport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val snapshot = report
        if (uri != null && snapshot != null) {
            runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("Unable to open selected destination")
                output.bufferedWriter().use { it.write(snapshot) }
            }.onSuccess {
                message = "Benchmark JSON evidence saved."
            }.onFailure {
                message = "Evidence export failed: ${it.javaClass.simpleName}"
            }
        }
    }

    DisposableEffect(controller) {
        onDispose { runCatching { controller?.close() } }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF171B24))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("PHYSICAL AUDIO BENCHMARK", color = Color(0xFFB9A2FF), fontWeight = FontWeight.Bold)
            Text(
                "Explicitly start a short microphone/audio-engine diagnostic. Audio samples are processed in memory only; this benchmark does not save or upload recordings.",
                color = Color.LightGray
            )
            Text("Controller: $state", color = Color.White, modifier = Modifier.testTag("benchmark_state"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        ) startController() else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = state != "RUNNING",
                    modifier = Modifier.weight(1f).testTag("benchmark_start")
                ) { Text("Start") }
                Button(
                    onClick = {
                        val active = controller
                        if (active == null) {
                            message = "Start a benchmark session first."
                        } else {
                            runCatching { active.stop() }
                                .onSuccess {
                                    state = active.state.name
                                    report = active.evidenceJson()
                                    message = "Benchmark stopped. Export the JSON evidence."
                                }
                                .onFailure {
                                    state = active.state.name
                                    report = runCatching { active.evidenceJson() }.getOrNull()
                                    message = "Benchmark stop failed: ${it.javaClass.simpleName}"
                                }
                        }
                    },
                    enabled = state == "RUNNING",
                    modifier = Modifier.weight(1f).testTag("benchmark_stop")
                ) { Text("Stop") }
            }
            Button(
                onClick = {
                    if (report == null) {
                        report = runCatching { controller?.evidenceJson() }.getOrNull()
                    }
                    if (report == null) message = "No benchmark evidence is available yet."
                    else exportReport.launch("rz-physical-benchmark.json")
                },
                enabled = controller != null,
                modifier = Modifier.fillMaxWidth().testTag("benchmark_export")
            ) { Text("Export JSON evidence") }
            Text(message, color = Color.LightGray, modifier = Modifier.testTag("benchmark_message"))
        }
    }
}
