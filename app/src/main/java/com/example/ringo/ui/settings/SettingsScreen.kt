package com.example.ringo.ui.settings

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.core.i18n.AppLanguage
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.data.db.ApiKeyEntity
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoGradientButton
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSafe
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.launch

private data class PermChecklistItem(
    val title: String,
    val granted: Boolean,
    val runtimePermission: String?,
    val settingsAction: String? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    vm: RingoViewModel,
    onOpenVoiceTest: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenWakeWord: () -> Unit,
    onOpenCapabilities: () -> Unit
) {
    val strings = LocalAppStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val apiKeys by vm.apiKeys.collectAsStateWithLifecycle()
    val liveModels by vm.liveModels.collectAsStateWithLifecycle()
    val plannerModels by vm.plannerModels.collectAsStateWithLifecycle()
    val modelCompatMap by vm.modelCompatMap.collectAsStateWithLifecycle()
    val isProbingModels by vm.isProbingModels.collectAsStateWithLifecycle()
    val isPreviewingVoice by vm.isPreviewingVoice.collectAsStateWithLifecycle()
    val missingModelWarn by vm.missingLiveModelWarning.collectAsStateWithLifecycle()
    val logs by vm.diagnosticLogs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showAddKeyDialog by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf<ApiKeyEntity?>(null) }
    var confirmDeleteKey by remember { mutableStateOf<ApiKeyEntity?>(null) }
    var showPricingDialog by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var showBackupPassphraseDialog by remember { mutableStateOf<String?>(null) }
    var backupPassphrase by remember { mutableStateOf("") }
    var backupMessage by remember { mutableStateOf("") }
    var customInstDraft by remember(prefs.customInstructions) { mutableStateOf(prefs.customInstructions) }
    var permRefreshTick by remember { mutableIntStateOf(0) }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> permRefreshTick++ }

    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri: Uri? = res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            vm.updatePrefs { it.copy(ringtoneUri = uri?.toString().orEmpty()) }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && backupPassphrase.length >= 4) {
            scope.launch {
                runCatching {
                    val enc = vm.container.repo.exportEncryptedBackup(backupPassphrase)
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(enc) }
                }.onSuccess {
                    backupMessage = "Encrypted backup exported (API keys excluded)."
                }.onFailure {
                    backupMessage = "Export failed: ${it.message}"
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && backupPassphrase.length >= 4) {
            scope.launch {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    vm.container.repo.importEncryptedBackup(raw, backupPassphrase)
                }.onSuccess { count ->
                    backupMessage = "Restored $count item(s) from encrypted backup."
                    vm.container.callScheduler.restoreAllAfterBootOrTimeChange()
                }.onFailure {
                    backupMessage = "Import failed: ${it.message}"
                }
            }
        }
    }

    val permissionChecklist = remember(permRefreshTick) {
        val pm = context.getSystemService(PowerManager::class.java)
        val nm = context.getSystemService(NotificationManager::class.java)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val hasFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            nm?.canUseFullScreenIntent() == true
        } else true
        val hasBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

        listOf(
            PermChecklistItem(
                strings.permMicTitle,
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                Manifest.permission.RECORD_AUDIO
            ),
            PermChecklistItem(
                strings.permNotifTitle,
                hasNotif,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
                Settings.ACTION_APP_NOTIFICATION_SETTINGS
            ),
            PermChecklistItem(
                strings.permAlarmTitle,
                vm.container.callScheduler.canScheduleExactAlarms(),
                null,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM else Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            ),
            PermChecklistItem(
                strings.permFullScreenTitle,
                hasFullScreen,
                null,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT else Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            ),
            PermChecklistItem(
                strings.permBatteryTitle,
                hasBattery,
                null,
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
            ),
            PermChecklistItem(
                strings.permCameraTitle,
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
                Manifest.permission.CAMERA
            ),
            PermChecklistItem(
                strings.permCalendarTitle,
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED,
                Manifest.permission.READ_CALENDAR
            ),
            PermChecklistItem(
                strings.permContactsTitle,
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED,
                Manifest.permission.READ_CONTACTS
            ),
            PermChecklistItem(
                strings.permLocationTitle,
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text(strings.settingsTitle, style = MaterialTheme.typography.headlineMedium) }

        // Quick Hub Links: Voice Test Diagnostics, AI Memory, Wake Word, Capabilities
        item {
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                RingoGradientButton(
                    text = strings.voiceTestTitle,
                    onClick = onOpenVoiceTest,
                    icon = Icons.Default.RecordVoiceOver,
                    modifier = Modifier.fillMaxWidth().testTag("settings_voice_test_btn")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onOpenMemory,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("settings_memory_btn")
                    ) {
                        Icon(Icons.Default.Psychology, contentDescription = strings.navMemory)
                        Spacer(Modifier.width(6.dp))
                        Text(strings.navMemory, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenCapabilities,
                        modifier = Modifier.weight(1f).height(48.dp).testTag("settings_capabilities_btn")
                    ) {
                        Icon(Icons.Default.Explore, contentDescription = strings.whatCanRingoDoTitle)
                        Spacer(Modifier.width(6.dp))
                        Text("30+ Tools", maxLines = 1)
                    }
                }
            }
        }

        // 1. Clean App UI Language Picker
        item {
            RingoCard(
                onClick = { showLanguageDialog = true },
                highlighted = true,
                modifier = Modifier.fillMaxWidth().testTag("settings_language_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Language, contentDescription = strings.uiLanguageLabel)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(strings.uiLanguageLabel, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${prefs.uiLanguage.nativeName} • ${prefs.uiLanguage.englishName}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(strings.editBtn, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // 2. Theme, Voice (+ Preview), Personality & Custom Instructions
        item {
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                Text(strings.themeLabel, style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = prefs.themePreference == ThemePreference.DARK,
                        onClick = { vm.setThemePreference(ThemePreference.DARK) },
                        label = { Text(strings.themeDark) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    FilterChip(
                        selected = prefs.themePreference == ThemePreference.LIGHT,
                        onClick = { vm.setThemePreference(ThemePreference.LIGHT) },
                        label = { Text(strings.themeLight) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                    FilterChip(
                        selected = prefs.themePreference == ThemePreference.SYSTEM,
                        onClick = { vm.setThemePreference(ThemePreference.SYSTEM) },
                        label = { Text(strings.themeSystem) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.aiVoiceLabel, style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = { vm.previewVoiceSample(prefs.aiVoice) },
                        enabled = !isPreviewingVoice,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Default.VolumeUp, contentDescription = strings.previewVoiceBtn, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isPreviewingVoice) "Playing..." else strings.previewVoiceBtn)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Aoede", "Puck", "Charon", "Kore", "Fenrir").forEach { v ->
                        FilterChip(
                            selected = prefs.aiVoice == v,
                            onClick = { vm.updatePrefs { it.copy(aiVoice = v) } },
                            label = { Text(v) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = customInstDraft,
                    onValueChange = { customInstDraft = it },
                    label = { Text(strings.customInstructionsLabel) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { vm.updatePrefs { it.copy(customInstructions = customInstDraft) } },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) { Text(strings.saveBtn) }
            }
        }

        // 3. API Keys & Failover
        item {
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.apiKeysTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { showAddKeyDialog = true },
                        modifier = Modifier.height(48.dp).testTag("settings_add_key_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = strings.addBackupKeyBtn)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.addBackupKeyBtn)
                    }
                }
                Text(strings.sameProjectQuotaNotice, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
                Text(strings.failoverActiveNotice, style = MaterialTheme.typography.bodyMedium)

                apiKeys.forEachIndexed { idx, key ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${key.label} •••• ${key.last4}", fontWeight = FontWeight.Bold)
                                    Text(
                                        "Status: ${key.status} ${if (key.lastError.isNotBlank()) "(${key.lastError.take(50)})" else ""}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Switch(checked = key.enabled, onCheckedChange = { vm.toggleApiKey(key, it) })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(onClick = { vm.testSavedKey(key) }, modifier = Modifier.height(48.dp)) {
                                    Text(strings.testKeyBtn)
                                }
                                IconButton(onClick = { vm.moveApiKey(key, up = true) }, enabled = idx > 0) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = "Move up")
                                }
                                IconButton(onClick = { vm.moveApiKey(key, up = false) }, enabled = idx < apiKeys.lastIndex) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = "Move down")
                                }
                                IconButton(onClick = { editingKey = key }) {
                                    Icon(Icons.Default.Edit, contentDescription = strings.editBtn)
                                }
                                IconButton(onClick = { confirmDeleteKey = key }) {
                                    Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Dynamic Models, Real Compatibility Probe & Pricing
        item {
            val pricingSample = remember(prefs.selectedLiveModel, prefs.customPricingJson) {
                vm.container.pricingRepository.resolvePricing(prefs.selectedLiveModel, prefs.customPricingJson)
            }
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.modelsTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { vm.fetchModels() }, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = strings.refreshModelsBtn)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.refreshModelsBtn)
                    }
                }

                Button(
                    onClick = { vm.probeAllLiveModels() },
                    enabled = !isProbingModels,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_probe_models_btn")
                ) {
                    if (isProbingModels) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Default.Science, contentDescription = strings.testLiveModelsBtn)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(strings.testLiveModelsBtn)
                }

                missingModelWarn?.let { missing ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${strings.modelMissingWarn} ($missing)", color = MaterialTheme.colorScheme.onErrorContainer)
                            val replacement = liveModels.firstOrNull { m ->
                                modelCompatMap[m.shortId]?.compatible != false
                            }?.shortId
                            if (replacement != null) {
                                Button(onClick = { vm.selectLiveModel(replacement) }) {
                                    Text("Switch to $replacement")
                                }
                            }
                        }
                    }
                }

                Text("${strings.liveModelLabel}: ${prefs.selectedLiveModel}", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    liveModels.forEach { m ->
                        val pricing = vm.container.pricingRepository.resolvePricing(m.shortId, prefs.customPricingJson)
                        val compat = modelCompatMap[m.shortId]
                        val incompatible = compat != null && !compat.compatible
                        val badgeSuffix = when {
                            incompatible -> " • ${strings.notCompatibleBadge}"
                            compat?.compatible == true -> " • OK (${compat.latencyMs}ms)"
                            else -> ""
                        }
                        FilterChip(
                            selected = prefs.selectedLiveModel == m.shortId,
                            onClick = { vm.selectLiveModel(m.shortId) },
                            label = {
                                Text(
                                    "${m.shortId} [${pricing.badge}]$badgeSuffix",
                                    color = if (incompatible) CrimsonAlert else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                // Show failure reasons for incompatible live models
                modelCompatMap.values.filter { !it.compatible }.forEach { bad ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "${bad.modelId}: ${strings.notCompatibleBadge} — ${bad.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Text("${strings.plannerModelLabel}: ${prefs.selectedPlannerModel}", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    plannerModels.take(10).forEach { m ->
                        val pricing = vm.container.pricingRepository.resolvePricing(m.shortId, prefs.customPricingJson)
                        FilterChip(
                            selected = prefs.selectedPlannerModel == m.shortId,
                            onClick = { vm.updatePrefs { it.copy(selectedPlannerModel = m.shortId) } },
                            label = { Text("${m.shortId} [${pricing.badge}]") },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }

                Text("${strings.pricingLastUpdated}: ${pricingSample.lastUpdated}", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showPricingDialog = true }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text(strings.pricingJsonBtn)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pricingSample.pricingPageUrl))) }
                        },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = strings.openPricingPageBtn)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.openPricingPageBtn)
                    }
                }
            }
        }

        // 5. Ringtone, Snooze, Retry Policy, Quiet Hours, Wake Word
        item {
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, strings.ringtoneLabel)
                        }
                        runCatching { ringtonePicker.launch(intent) }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Default.MusicNote, contentDescription = strings.ringtoneLabel)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.ringtoneLabel)
                }

                Text("${strings.snoozeBtn}: ${prefs.snoozeMinutes} min")
                Slider(
                    value = prefs.snoozeMinutes.toFloat(),
                    onValueChange = { v -> vm.updatePrefs { it.copy(snoozeMinutes = v.toInt()) } },
                    valueRange = 5f..60f
                )

                Text("${strings.retryIntervalLabel}: ${prefs.retryIntervalMinutes} min")
                Slider(
                    value = prefs.retryIntervalMinutes.toFloat(),
                    onValueChange = { v -> vm.updatePrefs { it.copy(retryIntervalMinutes = v.toInt()) } },
                    valueRange = 2f..60f
                )
                Text("${strings.retryAttemptsLabel}: ${prefs.retryMaxAttempts}")
                Slider(
                    value = prefs.retryMaxAttempts.toFloat(),
                    onValueChange = { v -> vm.updatePrefs { it.copy(retryMaxAttempts = v.toInt()) } },
                    valueRange = 0f..5f
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${strings.quietHoursTitle} (${prefs.quietStartHour}:00 – ${prefs.quietEndHour}:00)", style = MaterialTheme.typography.titleMedium)
                    Switch(checked = prefs.quietHoursEnabled, onCheckedChange = { q -> vm.updatePrefs { it.copy(quietHoursEnabled = q) } })
                }

                OutlinedButton(onClick = onOpenWakeWord, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Icon(Icons.Default.GraphicEq, contentDescription = strings.wakeWordTitle)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.wakeWordTitle)
                }
            }
        }

        // 6. Live Permissions Checklist
        item {
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = strings.stepPermissionsTitle, tint = MaterialTheme.colorScheme.primary)
                    Text(strings.stepPermissionsTitle, style = MaterialTheme.typography.titleMedium)
                }
                permissionChecklist.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (item.granted) strings.permissionGranted else "Not granted",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.granted) EmeraldSafe else MaterialTheme.colorScheme.tertiary
                            )
                        }
                        if (!item.granted) {
                            TextButton(
                                onClick = {
                                    when {
                                        item.runtimePermission != null -> runtimePermLauncher.launch(item.runtimePermission)
                                        item.settingsAction != null -> {
                                            val intent = when (item.settingsAction) {
                                                Settings.ACTION_APP_NOTIFICATION_SETTINGS -> Intent(item.settingsAction).apply {
                                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                }
                                                else -> Intent(item.settingsAction, Uri.parse("package:${context.packageName}"))
                                            }
                                            runCatching { context.startActivity(intent) }
                                                .onFailure {
                                                    runCatching {
                                                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                                                    }
                                                }
                                        }
                                    }
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(strings.grantPermission)
                            }
                        }
                    }
                }
            }
        }

        // 7. Encrypted Backup, Diagnostics & About
        item {
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                Text(strings.backupRestoreTitle, style = MaterialTheme.typography.titleMedium)
                Text("API keys are excluded by default from backups.", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { showBackupPassphraseDialog = "export" }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Icon(Icons.Default.Save, contentDescription = strings.exportBackupBtn)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.exportBackupBtn)
                    }
                    OutlinedButton(onClick = { showBackupPassphraseDialog = "import" }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text(strings.importBackupBtn)
                    }
                }
                if (backupMessage.isNotBlank()) {
                    Text(backupMessage, color = MaterialTheme.colorScheme.primary)
                }
                OutlinedButton(onClick = { showDiagnosticsDialog = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Icon(Icons.Default.BugReport, contentDescription = strings.diagnosticsTitle)
                    Spacer(Modifier.width(8.dp))
                    Text(strings.diagnosticsTitle)
                }
            }
        }

        item {
            RingoCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("${strings.appName} v1.0 • Local-First AI Companion", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "All API keys are encrypted locally via Android Keystore. Voice, tasks, plans, and cached WAV audio remain strictly on your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(strings.uiLanguageLabel) },
            text = {
                LazyColumn(modifier = Modifier.height(380.dp)) {
                    items(AppLanguage.entries) { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.setUiLanguage(lang)
                                    showLanguageDialog = false
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(lang.nativeName, style = MaterialTheme.typography.titleMedium)
                                Text(lang.englishName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (prefs.uiLanguage == lang) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLanguageDialog = false }) { Text(strings.cancelBtn) } }
        )
    }

    if (showAddKeyDialog) {
        var label by remember { mutableStateOf("Backup ${apiKeys.size}") }
        var keyVal by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddKeyDialog = false },
            title = { Text(strings.addBackupKeyBtn) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label (e.g. Primary, Backup 1)") })
                    OutlinedTextField(
                        value = keyVal,
                        onValueChange = { keyVal = it },
                        label = { Text(strings.enterApiKeyLabel) },
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                Button(onClick = { vm.addBackupKey(label, keyVal); showAddKeyDialog = false }, enabled = keyVal.isNotBlank()) {
                    Text(strings.saveBtn)
                }
            },
            dismissButton = { TextButton(onClick = { showAddKeyDialog = false }) { Text(strings.cancelBtn) } }
        )
    }

    editingKey?.let { entity ->
        var label by remember(entity.id) { mutableStateOf(entity.label) }
        var newKey by remember(entity.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editingKey = null },
            title = { Text("${strings.editBtn}: ${entity.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") })
                    OutlinedTextField(
                        value = newKey,
                        onValueChange = { newKey = it },
                        label = { Text("New Key (leave blank to keep •••• ${entity.last4})") },
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                Button(onClick = { vm.replaceApiKey(entity, label, newKey.ifBlank { null }); editingKey = null }) { Text(strings.saveBtn) }
            },
            dismissButton = { TextButton(onClick = { editingKey = null }) { Text(strings.cancelBtn) } }
        )
    }

    confirmDeleteKey?.let { k ->
        AlertDialog(
            onDismissRequest = { confirmDeleteKey = null },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text("Delete API key '${k.label}' (•••• ${k.last4})?") },
            confirmButton = { Button(onClick = { vm.deleteApiKey(k.id); confirmDeleteKey = null }) { Text(strings.confirmBtn) } },
            dismissButton = { TextButton(onClick = { confirmDeleteKey = null }) { Text(strings.cancelBtn) } }
        )
    }

    if (showPricingDialog) {
        var jsonDraft by remember { mutableStateOf(prefs.customPricingJson.ifBlank { vm.container.pricingRepository.loadBundledJson() }) }
        var urlDraft by remember { mutableStateOf(prefs.remotePricingUrl) }
        AlertDialog(
            onDismissRequest = { showPricingDialog = false },
            title = { Text(strings.pricingJsonBtn) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = urlDraft, onValueChange = { urlDraft = it }, label = { Text("Optional Remote HTTPS JSON URL") })
                    OutlinedButton(onClick = { vm.fetchRemotePricing(urlDraft) }, enabled = urlDraft.startsWith("https://")) {
                        Text("Fetch Remote JSON")
                    }
                    OutlinedTextField(value = jsonDraft, onValueChange = { jsonDraft = it }, minLines = 6, maxLines = 10)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (vm.container.pricingRepository.parseDocument(jsonDraft).isSuccess) {
                        vm.updatePrefs { it.copy(customPricingJson = jsonDraft, remotePricingUrl = urlDraft) }
                        showPricingDialog = false
                    }
                }) { Text(strings.saveBtn) }
            },
            dismissButton = { TextButton(onClick = { showPricingDialog = false }) { Text(strings.cancelBtn) } }
        )
    }

    showBackupPassphraseDialog?.let { mode ->
        AlertDialog(
            onDismissRequest = { showBackupPassphraseDialog = null },
            title = { Text(if (mode == "export") strings.exportBackupBtn else strings.importBackupBtn) },
            text = {
                OutlinedTextField(
                    value = backupPassphrase,
                    onValueChange = { backupPassphrase = it },
                    label = { Text("Encryption Passphrase (min 4 chars)") },
                    visualTransformation = PasswordVisualTransformation()
                )
            },
            confirmButton = {
                Button(
                    enabled = backupPassphrase.length >= 4,
                    onClick = {
                        showBackupPassphraseDialog = null
                        if (mode == "export") exportLauncher.launch("ringo_backup.enc.json")
                        else importLauncher.launch(arrayOf("application/json", "*/*"))
                    }
                ) { Text(strings.confirmBtn) }
            },
            dismissButton = { TextButton(onClick = { showBackupPassphraseDialog = null }) { Text(strings.cancelBtn) } }
        )
    }

    if (showDiagnosticsDialog) {
        AlertDialog(
            onDismissRequest = { showDiagnosticsDialog = false },
            title = { Text(strings.diagnosticsTitle) },
            text = {
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    items(logs) { log ->
                        Text("[${log.level}] ${log.tag}: ${log.message}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { scope.launch { vm.container.logger.clear() } }) { Text(strings.deleteAllBtn) }
            },
            dismissButton = { TextButton(onClick = { showDiagnosticsDialog = false }) { Text(strings.cancelBtn) } }
        )
    }
}
