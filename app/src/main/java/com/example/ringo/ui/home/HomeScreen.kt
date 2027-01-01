package com.example.ringo.ui.home

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.ai.LiveTurnPhase
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoEmptyStateCard
import com.example.ringo.ui.components.RingoGradientButton
import com.example.ringo.ui.components.RingoOrb
import com.example.ringo.ui.components.formatCountdownText
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    vm: RingoViewModel,
    onOpenTalk: () -> Unit,
    onOpenTaskDetail: (Long) -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenStudy: () -> Unit,
    onOpenWakeWord: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val apiKeys by vm.apiKeys.collectAsStateWithLifecycle()
    val upcomingPlans by vm.upcomingPlans.collectAsStateWithLifecycle()
    val missedPlans by vm.missedPlans.collectAsStateWithLifecycle()
    val failoverNotice by vm.lastFailoverNotice.collectAsStateWithLifecycle()
    val clarification by vm.planClarification.collectAsStateWithLifecycle()
    val isPlanning by vm.isPlanning.collectAsStateWithLifecycle()
    val wakeRunning by vm.wakeRunning.collectAsStateWithLifecycle()
    val turnPhase by vm.liveTurnPhase.collectAsStateWithLifecycle()
    val micAmp by vm.micAmplitude.collectAsStateWithLifecycle()
    val aiAmp by vm.aiAmplitude.collectAsStateWithLifecycle()

    var commandText by remember { mutableStateOf("") }
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(upcomingPlans.isNotEmpty()) {
        while (true) {
            nowEpochMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) commandText = spoken
        }
    }

    val timeFmt = remember { DateTimeFormatter.ofPattern("dd MMM, hh:mm a").withZone(ZoneId.systemDefault()) }
    val greeting = remember {
        val h = LocalTime.now().hour
        when {
            h < 12 -> "Good morning"
            h < 17 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    val hasKey = apiKeys.any { it.enabled && it.status != "INVALID" }
    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val hasExactAlarm = vm.container.callScheduler.canScheduleExactAlarms()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("home_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Greeting + Wake Word Chip
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$greeting • ${strings.appName}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = strings.appTagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AssistChip(
                    onClick = onOpenWakeWord,
                    leadingIcon = {
                        Icon(Icons.Default.GraphicEq, contentDescription = strings.wakeWordBtn, modifier = Modifier.size(18.dp))
                    },
                    label = { Text(if (wakeRunning) strings.wakeWordActiveBadge else strings.wakeWordOffBadge) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        // Missing Key / Permission Warnings
        if (!hasKey || !hasMic || !hasExactAlarm) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                        Column(modifier = Modifier.weight(1f)) {
                            val issues = buildList {
                                if (!hasKey) add("Gemini API key missing")
                                if (!hasMic) add("Microphone permission needed")
                                if (!hasExactAlarm) add("Exact Alarm permission recommended")
                            }
                            Text(issues.joinToString(" • "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                        TextButton(onClick = onOpenSettings, modifier = Modifier.height(48.dp)) {
                            Text(strings.navSettings)
                        }
                    }
                }
            }
        }

        if (missedPlans.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.NotificationsOff, contentDescription = strings.missedCallsTitle, tint = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(strings.missedCallsTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                                Text(missedPlans.joinToString(", ") { it.title }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                        TextButton(onClick = { vm.dismissMissedCalls() }, modifier = Modifier.height(48.dp)) {
                            Text(strings.dismissBtn)
                        }
                    }
                }
            }
        }

        failoverNotice?.let { notice ->
            item {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "API Failover: ${notice.fromLabel} → ${notice.toLabel} (${notice.reason})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        // Hero Orb + Next Call Live Countdown Card
        item {
            val next = upcomingPlans.firstOrNull()
            RingoCard(highlighted = true) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(strings.nextScheduledCall, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        if (next != null) {
                            Text(next.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                text = "In ${formatCountdownText(next.scheduledAtEpochMs, nowEpochMs)}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = timeFmt.format(Instant.ofEpochMilli(next.scheduledAtEpochMs)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(strings.noUpcomingCall, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    RingoOrb(
                        phase = turnPhase,
                        micAmplitude = micAmp,
                        aiAmplitude = aiAmp,
                        size = 86.dp,
                        contentDescription = strings.talkToRingoNow,
                        onClick = onOpenTalk
                    )
                }

                if (next != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { onOpenTaskDetail(next.id) }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = strings.editBtn, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.editBtn)
                        }
                        OutlinedButton(
                            onClick = { vm.updatePlan(next.copy(status = "CANCELLED")) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = strings.cancelBtn, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.cancelBtn)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    RingoGradientButton(
                        text = strings.talkToRingoNow,
                        icon = Icons.Default.Call,
                        onClick = {
                            vm.startImmediateLiveCall()
                            onOpenTalk()
                        },
                        modifier = Modifier.weight(1f).testTag("home_talk_live_btn")
                    )
                    OutlinedButton(
                        onClick = {
                            val nextId = upcomingPlans.firstOrNull()?.id ?: -1L
                            vm.triggerIncomingTestCall(planId = nextId, isTest = nextId <= 0L)
                        },
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(Icons.Default.Alarm, contentDescription = strings.testCallBtn)
                    }
                }
            }
        }

        // Quick Action Chips Row: Call me / Test me / Briefing / Note
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = { vm.triggerIncomingTestCall(isTest = true) },
                    leadingIcon = { Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Call me now") },
                    modifier = Modifier.height(48.dp)
                )
                AssistChip(
                    onClick = onOpenStudy,
                    leadingIcon = { Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Test me") },
                    modifier = Modifier.height(48.dp)
                )
                AssistChip(
                    onClick = {
                        vm.startImmediateLiveCall(
                            title = strings.dailyBriefingTitle,
                            customPrompt = "Speak FIRST starting with \"Hi, I'm Ringo\". Give a concise daily briefing of my tasks, schedule, and weather."
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.WbSunny, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Briefing") },
                    modifier = Modifier.height(48.dp)
                )
                AssistChip(
                    onClick = { commandText = "Remind me to " },
                    leadingIcon = { Icon(Icons.Default.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    label = { Text("Note") },
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        // Natural Language Adaptive Plan Composer
        item {
            RingoCard {
                OutlinedTextField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    label = { Text(strings.askAnythingHint) },
                    trailingIcon = {
                        IconButton(onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.uiLanguage.aiSpeechLocale)
                            }
                            runCatching { speechLauncher.launch(intent) }
                        }) {
                            Icon(Icons.Default.Mic, contentDescription = "Dictate")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_plan_input")
                )

                clarification?.let { q ->
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(q, modifier = Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }

                Button(
                    onClick = {
                        vm.createPlanFromInput(commandText)
                        commandText = ""
                    },
                    enabled = commandText.isNotBlank() && !isPlanning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("home_plan_submit_btn")
                ) {
                    if (isPlanning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Send, contentDescription = strings.planAndScheduleBtn)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.planAndScheduleBtn)
                    }
                }
            }
        }

        // Capabilities & Study Coach Quick Tiles + Daily Briefing Toggle
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                RingoCard(onClick = onOpenCapabilities, modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = strings.quickCapabilitiesBtn, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.quickCapabilitiesBtn, style = MaterialTheme.typography.labelLarge)
                    }
                }
                RingoCard(onClick = onOpenStudy, modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.School, contentDescription = strings.studyCoachBtn, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.studyCoachBtn, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        item {
            RingoCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.WbSunny, contentDescription = strings.dailyBriefingTitle, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(strings.dailyBriefingTitle, style = MaterialTheme.typography.titleMedium)
                            Text(String.format("%02d:%02d", prefs.dailyBriefingHour, prefs.dailyBriefingMinute), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Switch(
                        checked = prefs.dailyBriefingEnabled,
                        onCheckedChange = { enabled -> vm.updatePrefs { it.copy(dailyBriefingEnabled = enabled) } }
                    )
                }
            }
        }

        // Today's Adaptive Plans Timeline
        item {
            Text(strings.todaysPlanTitle, style = MaterialTheme.typography.titleLarge)
        }
        if (upcomingPlans.isEmpty()) {
            item {
                RingoEmptyStateCard(
                    icon = Icons.Default.Alarm,
                    title = strings.noUpcomingCall,
                    subtitle = "Type or speak a schedule above and Ringo will call you at the exact time."
                )
            }
        } else {
            items(upcomingPlans, key = { it.id }) { plan ->
                RingoCard(onClick = { onOpenTaskDetail(plan.id) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(plan.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(plan.goal, style = MaterialTheme.typography.bodyMedium, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = "${timeFmt.format(Instant.ofEpochMilli(plan.scheduledAtEpochMs))} • In ${formatCountdownText(plan.scheduledAtEpochMs, nowEpochMs)}${if (plan.repeatDaily) " • Daily" else ""}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { vm.triggerIncomingTestCall(planId = plan.id, isTest = false) }) {
                            Icon(Icons.Default.Call, contentDescription = "Ring now", tint = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
