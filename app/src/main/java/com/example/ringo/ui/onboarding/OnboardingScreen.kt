package com.example.ringo.ui.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.ringo.core.i18n.AppLanguage
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoGradientButton

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    vm: RingoViewModel,
    onCompleted: () -> Unit
) {
    val strings = LocalAppStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val keyTestState by vm.keyTestState.collectAsStateWithLifecycle()
    val isTestingKey by vm.isTestingKey.collectAsStateWithLifecycle()
    val isPreviewingVoice by vm.isPreviewingVoice.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var step by remember { mutableIntStateOf(0) }
    var apiKeyInput by remember { mutableStateOf("") }
    var permIndex by remember { mutableIntStateOf(0) }
    var permRefreshTick by remember { mutableIntStateOf(0) }

    val singlePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        permRefreshTick++
        if (permIndex < 8) permIndex++
    }

    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Step ${step + 1} of 5", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("${((step + 1) * 20)}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { (step + 1) / 5f },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
        )
        Spacer(Modifier.height(14.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (step) {
                0 -> {
                    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_ringo_hero_1798797411016) else null
                    AsyncImage(
                        model = R.drawable.img_ringo_hero_1798797411016,
                        contentDescription = strings.welcomeTitle,
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(22.dp))
                    )
                    Text(
                        text = strings.welcomeTitle,
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = strings.welcomeSubtitle,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    RingoCard(highlighted = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Speaks first, listens live, acts on replies", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text("100% local-first with encrypted Keystore keys & offline script cache", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(
                        text = strings.chooseUiLanguage,
                        style = MaterialTheme.typography.titleMedium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = prefs.uiLanguage == lang,
                                onClick = { vm.setUiLanguage(lang) },
                                label = { Text("${lang.nativeName} (${lang.englishName})") },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                }

                1 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Key, contentDescription = strings.stepApiKeyTitle, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(strings.stepApiKeyTitle, style = MaterialTheme.typography.headlineMedium)
                    }
                    Text(strings.stepApiKeyDesc, style = MaterialTheme.typography.bodyLarge)

                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = strings.getApiKeyLinkLabel)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.getApiKeyLinkLabel)
                    }

                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text(strings.enterApiKeyLabel) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_api_key_input")
                    )

                    Button(
                        onClick = { vm.testAndOptionallySaveKey(apiKeyInput, "Primary", saveIfValid = true) },
                        enabled = apiKeyInput.isNotBlank() && !isTestingKey,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("onboarding_test_key_btn")
                    ) {
                        if (isTestingKey) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(strings.testingKey)
                        } else {
                            Text(strings.testKeyBtn)
                        }
                    }

                    keyTestState?.let { res ->
                        Surface(
                            color = if (res.valid) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (res.valid) "${strings.keyValidMsg} (${res.message})" else "${strings.keyInvalidMsg}: ${res.message}",
                                modifier = Modifier.padding(14.dp),
                                color = if (res.valid) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                2 -> {
                    Text(strings.stepVoiceTitle, style = MaterialTheme.typography.headlineMedium)
                    Text(strings.aiLanguageLabel, style = MaterialTheme.typography.titleMedium)
                    val convLangs = listOf(
                        "Malayalam + English (Manglish)",
                        "Malayalam (മലയാളം)",
                        "English",
                        "Hindi (हिन्दी)",
                        "Tamil (தமிழ்)",
                        "Auto (Match user speech)"
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        convLangs.forEach { lang ->
                            FilterChip(
                                selected = prefs.aiLanguage == lang,
                                onClick = { vm.updatePrefs { it.copy(aiLanguage = lang) } },
                                label = { Text(lang) },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.aiVoiceLabel, style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(
                            onClick = { vm.previewVoiceSample(prefs.aiVoice) },
                            enabled = !isPreviewingVoice,
                            modifier = Modifier.height(48.dp).testTag("onboarding_preview_voice_btn")
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = strings.previewVoiceBtn, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isPreviewingVoice) "Playing..." else strings.previewVoiceBtn)
                        }
                    }

                    val voices = listOf("Aoede", "Puck", "Charon", "Kore", "Fenrir")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        voices.forEach { v ->
                            FilterChip(
                                selected = prefs.aiVoice == v,
                                onClick = {
                                    vm.updatePrefs { it.copy(aiVoice = v) }
                                    vm.ensureOnboardingGreetingCached()
                                },
                                label = { Text(v) },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }

                    Text(strings.aiPersonalityLabel, style = MaterialTheme.typography.titleMedium)
                    val personalities = listOf(
                        "Warm, concise, proactive companion",
                        "Friendly Malayalam-speaking best friend",
                        "Strict study coach & focus mentor",
                        "Calm, formal executive assistant"
                    )
                    personalities.forEach { p ->
                        FilterChip(
                            selected = prefs.aiPersonality == p,
                            onClick = { vm.updatePrefs { it.copy(aiPersonality = p) } },
                            label = { Text(p) },
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        )
                    }
                }

                3 -> {
                    Text(strings.stepPermissionsTitle, style = MaterialTheme.typography.headlineMedium)
                    Text(strings.stepPermissionsDesc, style = MaterialTheme.typography.bodyMedium)

                    val permItems = listOf(
                        Triple(strings.permMicTitle, strings.permMicDesc, Manifest.permission.RECORD_AUDIO),
                        Triple(strings.permNotifTitle, strings.permNotifDesc, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else ""),
                        Triple(strings.permAlarmTitle, strings.permAlarmDesc, "EXACT_ALARM"),
                        Triple(strings.permFullScreenTitle, strings.permFullScreenDesc, "FULL_SCREEN_INTENT"),
                        Triple(strings.permBatteryTitle, strings.permBatteryDesc, "BATTERY_EXEMPTION"),
                        Triple(strings.permCameraTitle, strings.permCameraDesc, Manifest.permission.CAMERA),
                        Triple(strings.permCalendarTitle, strings.permCalendarDesc, Manifest.permission.READ_CALENDAR),
                        Triple(strings.permContactsTitle, strings.permContactsDesc, Manifest.permission.READ_CONTACTS),
                        Triple(strings.permLocationTitle, strings.permLocationDesc, Manifest.permission.ACCESS_COARSE_LOCATION)
                    )

                    val currentPerm = permItems[permIndex.coerceIn(permItems.indices)]
                    val isGranted = remember(permIndex, permRefreshTick) {
                        when (currentPerm.third) {
                            "" -> true
                            "EXACT_ALARM" -> vm.container.callScheduler.canScheduleExactAlarms()
                            "FULL_SCREEN_INTENT" -> true
                            "BATTERY_EXEMPTION" -> {
                                val pm = context.getSystemService(PowerManager::class.java)
                                pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                            }
                            else -> ContextCompat.checkSelfPermission(context, currentPerm.third) == PackageManager.PERMISSION_GRANTED
                        }
                    }

                    RingoCard(highlighted = true) {
                        Text("${permIndex + 1} / ${permItems.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(currentPerm.first, style = MaterialTheme.typography.titleLarge)
                        Text(currentPerm.second, style = MaterialTheme.typography.bodyLarge)
                        if (permIndex >= 5) {
                            Text(strings.permissionOptionalNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    when (currentPerm.third) {
                                        "" -> if (permIndex < permItems.lastIndex) permIndex++
                                        "EXACT_ALARM" -> {
                                            vm.container.taskExecutor.openSystemSettings("alarm")
                                            if (permIndex < permItems.lastIndex) permIndex++
                                        }
                                        "FULL_SCREEN_INTENT" -> {
                                            if (Build.VERSION.SDK_INT >= 34) {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                                            data = Uri.fromParts("package", context.packageName, null)
                                                        }
                                                    )
                                                }
                                            }
                                            if (permIndex < permItems.lastIndex) permIndex++
                                        }
                                        "BATTERY_EXEMPTION" -> {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                                        data = Uri.parse("package:${context.packageName}")
                                                    }
                                                )
                                            }
                                            if (permIndex < permItems.lastIndex) permIndex++
                                        }
                                        else -> singlePermissionLauncher.launch(currentPerm.third)
                                    }
                                },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                if (isGranted) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = strings.permissionGranted)
                                    Spacer(Modifier.width(6.dp))
                                    Text(strings.permissionGranted)
                                } else {
                                    Text(strings.grantPermission)
                                }
                            }
                            OutlinedButton(
                                onClick = { if (permIndex < permItems.lastIndex) permIndex++ },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(strings.skipForNow)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            onClick = { if (permIndex > 0) permIndex-- },
                            enabled = permIndex > 0,
                            modifier = Modifier.height(48.dp)
                        ) { Text(strings.backBtn) }
                        TextButton(
                            onClick = { if (permIndex < permItems.lastIndex) permIndex++ },
                            enabled = permIndex < permItems.lastIndex,
                            modifier = Modifier.height(48.dp)
                        ) { Text(strings.nextBtn) }
                    }
                }

                4 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PhoneAndroid, contentDescription = strings.oemGuideTitle, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(strings.oemGuideTitle, style = MaterialTheme.typography.headlineMedium)
                    }
                    Text(strings.oemGuideDesc, style = MaterialTheme.typography.bodyLarge)

                    val brands = listOf(
                        "Xiaomi / HyperOS / MIUI" to "xiaomi",
                        "Realme / Oppo / ColorOS" to "realme",
                        "Vivo / FuntouchOS" to "vivo",
                        "Samsung / OneUI" to "samsung"
                    )
                    brands.forEach { (label, key) ->
                        RingoCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.titleMedium)
                                    Text("Enable Autostart & Unrestricted Battery", style = MaterialTheme.typography.bodyMedium)
                                }
                                OutlinedButton(
                                    onClick = { vm.container.taskExecutor.openOemAutostartSettings(key) },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text(strings.openSettingsBtn)
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { vm.triggerIncomingTestCall(isTest = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("onboarding_test_call_btn")
                    ) {
                        Icon(Icons.Default.Call, contentDescription = strings.testCallBtn)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.testCallBtn)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (step > 0) {
                OutlinedButton(
                    onClick = { step-- },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.backBtn)
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }

            if (step < 4) {
                Button(
                    onClick = {
                        if (step == 2) vm.ensureOnboardingGreetingCached()
                        step++
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("onboarding_next_btn")
                ) {
                    Text(strings.nextBtn)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = strings.nextBtn)
                }
            } else {
                RingoGradientButton(
                    text = strings.finishOnboardingBtn,
                    onClick = {
                        vm.ensureOnboardingGreetingCached()
                        vm.updatePrefs { it.copy(onboardingCompleted = true) }
                        onCompleted()
                    },
                    modifier = Modifier.width(210.dp).testTag("onboarding_finish_btn")
                )
            }
        }
    }
}
