package com.example.ringo.ui.wakeword

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoGradientButton

@Composable
fun WakeWordScreen(
    vm: RingoViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val strings = LocalAppStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val calibrations by vm.wakeCalibrations.collectAsStateWithLifecycle()
    val calibratingStep by vm.calibratingStep.collectAsStateWithLifecycle()
    val wakeRunning by vm.wakeRunning.collectAsStateWithLifecycle()
    val lastDetected by vm.wakeLastDetected.collectAsStateWithLifecycle()
    val wakeTestResult by vm.wakeTestResult.collectAsStateWithLifecycle()

    var phraseInput by remember(prefs.wakePhrase) { mutableStateOf(prefs.wakePhrase) }
    var replyInput by remember(prefs.wakeReply) { mutableStateOf(prefs.wakeReply) }
    var testInput by remember { mutableStateOf("hey lingo") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
            }
            Text(strings.wakeWordTitle, style = MaterialTheme.typography.headlineMedium)
        }

        // Service toggle & Privacy badge
        RingoCard(
            highlighted = true,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = strings.offlinePrivacyNotice)
                        Spacer(Modifier.width(6.dp))
                        Text(strings.offlinePrivacyNotice, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        if (wakeRunning) "Foreground service active • $lastDetected" else strings.rebootMicNotice,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Switch(
                    checked = prefs.wakeWordEnabled,
                    onCheckedChange = { vm.toggleWakeWordService(it) },
                    modifier = Modifier.testTag("wake_word_toggle")
                )
            }
        }

        // Phrase & Reply editor
        RingoCard(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = phraseInput,
                onValueChange = { phraseInput = it },
                label = { Text(strings.wakePhraseLabel) },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = replyInput,
                onValueChange = { replyInput = it },
                label = { Text(strings.wakeReplyLabel) },
                modifier = Modifier.fillMaxWidth()
            )
            RingoGradientButton(
                text = strings.saveBtn,
                onClick = {
                    vm.updatePrefs {
                        it.copy(
                            wakePhrase = phraseInput.ifBlank { "Hey Ringo" },
                            wakeReply = replyInput.ifBlank { "Yes, I am listening!" }
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 5-Sample Calibration
        RingoCard(modifier = Modifier.fillMaxWidth()) {
            Text("${strings.calibrate5TimesBtn} (${calibrations.size}/5)", style = MaterialTheme.typography.titleMedium)
            if (calibratingStep > 0) {
                LinearProgressIndicator(
                    progress = { calibratingStep / 5f },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                )
                Text(String.format(strings.recordingSampleProgress, calibratingStep), color = MaterialTheme.colorScheme.primary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { vm.run5SampleCalibration(phraseInput.ifBlank { "Hey Ringo" }) },
                    enabled = calibratingStep == 0,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("wake_calibrate_btn")
                ) {
                    Icon(Icons.Default.Mic, contentDescription = strings.calibrate5TimesBtn)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.calibrate5TimesBtn)
                }
                OutlinedButton(
                    onClick = { vm.clearWakeCalibrations() },
                    modifier = Modifier.height(48.dp)
                ) { Text(strings.deleteBtn) }
            }
        }

        // Sensitivity & False-trigger protection
        RingoCard(modifier = Modifier.fillMaxWidth()) {
            Text("${strings.sensitivityLabel}: ${(prefs.wakeSensitivity * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = prefs.wakeSensitivity,
                onValueChange = { s -> vm.updatePrefs { it.copy(wakeSensitivity = s) } },
                valueRange = 0.2f..0.95f
            )
            Text("${strings.falseTriggerProtectionLabel}: ${prefs.wakeCooldownSec}s", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = prefs.wakeCooldownSec.toFloat(),
                onValueChange = { sec -> vm.updatePrefs { it.copy(wakeCooldownSec = sec.toInt()) } },
                valueRange = 2f..15f
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Battery Saver Duty Cycle", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = prefs.wakePowerSaverMode,
                    onCheckedChange = { p -> vm.updatePrefs { it.copy(wakePowerSaverMode = p) } }
                )
            }
        }

        // Live Fuzzy/Phonetic Test Screen
        RingoCard(
            highlighted = true,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(strings.testWakeWordBtn, style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = testInput,
                onValueChange = { testInput = it },
                label = { Text("Try e.g. 'hey ringu', 'hey lingo', 'ey ringo'") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { vm.testWakePhrase(testInput) },
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Default.GraphicEq, contentDescription = strings.testWakeWordBtn)
                Spacer(Modifier.width(6.dp))
                Text(strings.testWakeWordBtn)
            }
            wakeTestResult?.let { res ->
                Surface(
                    color = if (res.matched) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (res.matched) "MATCHED '${res.matchedVariant}' (${(res.score * 100).toInt()}%)" else "Not matched (${(res.score * 100).toInt()}%)",
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(strings.wakeLicenseNotice, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
        }
        Spacer(Modifier.height(16.dp))
    }
}
