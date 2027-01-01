package com.example.ringo.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoGradientButton
import com.example.ringo.ui.components.RingoStatusPill

@Composable
fun VoiceTestScreen(
    vm: RingoViewModel,
    onBack: () -> Unit
) {
    BackHandler {
        vm.stopVoiceTestMic()
        onBack()
    }
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val apiKeys by vm.apiKeys.collectAsStateWithLifecycle()
    val liveDiag by vm.liveDiagnostics.collectAsStateWithLifecycle()
    val audioDiag by vm.audioDiagnostics.collectAsStateWithLifecycle()
    val micAmp by vm.micAmplitude.collectAsStateWithLifecycle()
    val voiceTestLog by vm.voiceTestLog.collectAsStateWithLifecycle()
    val isRunning by vm.isRunningVoiceTest.collectAsStateWithLifecycle()
    val recentLogs by vm.diagnosticLogs.collectAsStateWithLifecycle()

    var micMonitoring by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micMonitoring = true
            vm.startVoiceTestMic()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.stopVoiceTestMic()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    vm.stopVoiceTestMic()
                    onBack()
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
                }
                Column {
                    Text(strings.voiceTestTitle, style = MaterialTheme.typography.headlineMedium)
                    Text(strings.voiceTestSubtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            RingoGradientButton(
                text = if (isRunning) "Running Diagnostic Check..." else "Run Full Voice Diagnostic",
                loading = isRunning,
                icon = Icons.Default.GraphicEq,
                onClick = { vm.runVoiceTestFullCheck() },
                modifier = Modifier.fillMaxWidth().testTag("voice_test_run_btn")
            )
        }

        if (voiceTestLog.isNotEmpty()) {
            item {
                RingoCard(highlighted = true) {
                    Text("Diagnostic Results", style = MaterialTheme.typography.titleMedium)
                    voiceTestLog.forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // 1. Key & WebSocket Setup Status
        item {
            val activeKey = apiKeys.firstOrNull { it.enabled && it.status != "INVALID" }
            RingoCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("1. API Key & Live Connection", style = MaterialTheme.typography.titleMedium)
                    RingoStatusPill(phase = liveDiag.turnPhase)
                }
                DiagRow("Active Key", activeKey?.let { "${it.label} (••••${it.last4}) [${it.status}]" } ?: "None configured")
                DiagRow("Selected Live Model", "models/${prefs.selectedLiveModel.removePrefix("models/")}")
                DiagRow("WebSocket State", liveDiag.connectionState)
                DiagRow("SetupConfirmed", if (liveDiag.setupConfirmed) "Yes (${liveDiag.setupLatencyMs}ms)" else "Not yet")
                if (liveDiag.activeOptions.isNotBlank()) DiagRow("Setup Options", liveDiag.activeOptions)
                if (liveDiag.lastCloseCode != 0) DiagRow("Last WS Close", "${liveDiag.lastCloseCode} ${liveDiag.lastCloseReason}")
                if (liveDiag.lastError.isNotBlank()) DiagRow("Last Error", liveDiag.lastError)
            }
        }

        // 2. Live Mic Level & Hardware Effects
        item {
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            RingoCard {
                Text("2. Microphone Capture (16 kHz Mono PCM)", style = MaterialTheme.typography.titleMedium)
                DiagRow("Permission", if (hasMic) "Granted" else "Denied")
                DiagRow("Hardware AEC / NS / AGC", "AEC=${audioDiag.aecActive} • NS=${audioDiag.nsActive} • AGC=${audioDiag.agcActive}")
                Text("Live Mic Level: ${(micAmp * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                LinearProgressIndicator(
                    progress = { micAmp.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(6.dp))
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (micMonitoring) {
                                micMonitoring = false
                                vm.stopVoiceTestMic()
                            } else if (hasMic) {
                                micMonitoring = true
                                vm.startVoiceTestMic()
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("voice_test_mic_btn")
                    ) {
                        Icon(if (micMonitoring) Icons.Default.Stop else Icons.Default.Mic, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (micMonitoring) "Stop Mic Test" else "Test Mic Level")
                    }
                }
            }
        }

        // 3. Audio Reception & Speaker Output
        item {
            RingoCard {
                Text("3. Audio Received & Speaker Playback (24 kHz PCM)", style = MaterialTheme.typography.titleMedium)
                DiagRow("Audio Chunks Sent", "${liveDiag.audioChunksSent} (${liveDiag.audioBytesSent} bytes)")
                DiagRow("Audio Chunks Received", "${liveDiag.audioChunksReceived} (${liveDiag.audioBytesReceived} bytes)")
                DiagRow("AudioTrack", if (audioDiag.audioTrackReady) "Ready @ ${audioDiag.currentSampleRateOut}Hz" else "Idle")
                DiagRow("Voice Call Volume", "${audioDiag.streamVolume} / ${audioDiag.maxStreamVolume}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { vm.playVoiceTestSpeakerChime() },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("voice_test_speaker_btn")
                    ) {
                        Icon(Icons.Default.VolumeUp, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Play Speaker Chime")
                    }
                    OutlinedButton(
                        onClick = { vm.startImmediateLiveCall("Voice Live Test", "Speak FIRST right now: say 'Hi, I'm Ringo! Voice diagnostic test succeeded.' clearly.") },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Test Live Reply")
                    }
                }
            }
        }

        item {
            Text("Recent Scrubbed Live Logs", style = MaterialTheme.typography.titleMedium)
        }
        items(recentLogs.take(25)) { log ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "[${log.level}] ${log.tag}: ${log.message}",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}
