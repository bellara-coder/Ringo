package com.example.ringo.ui.tasks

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.ai.TaskPlanSchema
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoEmptyStateCard
import com.example.ringo.ui.components.RingoGradientButton
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun TaskDetailScreen(
    vm: RingoViewModel,
    planId: Long,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val strings = LocalAppStrings.current
    val allPlans by vm.allPlans.collectAsStateWithLifecycle()
    val playingPlanId by vm.playingPlanAudioId.collectAsStateWithLifecycle()
    val plan = allPlans.firstOrNull { it.id == planId }

    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (plan == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
                }
                Text(strings.taskDetailTitle, style = MaterialTheme.typography.headlineMedium)
            }
            Spacer(Modifier.height(16.dp))
            RingoEmptyStateCard(
                icon = Icons.Default.Call,
                title = "Plan not found",
                subtitle = "This call plan may have been deleted.",
                actionLabel = strings.backBtn,
                onAction = onBack
            )
        }
        return
    }

    val fmt = remember { DateTimeFormatter.ofPattern("EEE, dd MMM yyyy • hh:mm a").withZone(ZoneId.systemDefault()) }
    val parsedSchema = remember(plan.planJson) {
        runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<TaskPlanSchema>(plan.planJson) }.getOrNull()
    }

    var titleDraft by remember(plan.id, plan.title) { mutableStateOf(plan.title) }
    var goalDraft by remember(plan.id, plan.goal) { mutableStateOf(plan.goal) }
    var scriptDraft by remember(plan.id, plan.fallbackScript) { mutableStateOf(plan.fallbackScript) }
    var maxRetriesDraft by remember(plan.id, plan.maxRetries) { mutableIntStateOf(plan.maxRetries) }
    var retryIntervalDraft by remember(plan.id, plan.retryIntervalMinutes) { mutableIntStateOf(plan.retryIntervalMinutes) }
    var repeatDailyDraft by remember(plan.id, plan.repeatDaily) { mutableStateOf(plan.repeatDaily) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
                    }
                    Text(strings.taskDetailTitle, style = MaterialTheme.typography.headlineMedium)
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn)
                }
            }
        }

        item {
            RingoCard(highlighted = true) {
                Text(plan.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${plan.status} • ${fmt.format(Instant.ofEpochMilli(plan.scheduledAtEpochMs))}", color = MaterialTheme.colorScheme.primary)
                Text("Language: ${plan.language} • Cached Audio: ${plan.audioStatus}", style = MaterialTheme.typography.labelMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { vm.playPlanAudioPreview(plan) },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("detail_preview_audio_btn")
                    ) {
                        Icon(if (playingPlanId == plan.id) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = strings.previewAudioBtn)
                        Spacer(Modifier.width(6.dp))
                        Text(if (playingPlanId == plan.id) "Stop Audio" else strings.previewAudioBtn)
                    }
                    OutlinedButton(
                        onClick = { vm.regeneratePlanAudio(plan) },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("detail_regen_audio_btn")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = strings.regenerateAudioBtn)
                        Spacer(Modifier.width(6.dp))
                        Text(strings.regenerateAudioBtn)
                    }
                }

                RingoGradientButton(
                    text = "Call Now",
                    icon = Icons.Default.Call,
                    onClick = { vm.triggerIncomingTestCall(planId = plan.id, isTest = false) },
                    modifier = Modifier.fillMaxWidth().testTag("detail_call_now_btn")
                )
            }
        }

        item {
            RingoCard {
                Text("Editable Script & Schedule", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(value = titleDraft, onValueChange = { titleDraft = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = goalDraft, onValueChange = { goalDraft = it }, label = { Text("Goal") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = scriptDraft, onValueChange = { scriptDraft = it }, label = { Text("Offline / Opening Script") }, minLines = 3, modifier = Modifier.fillMaxWidth())

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = repeatDailyDraft, onCheckedChange = { repeatDailyDraft = it })
                    Text("Repeat Daily")
                }

                Text("${strings.retryAttemptsLabel}: $maxRetriesDraft")
                Slider(value = maxRetriesDraft.toFloat(), onValueChange = { maxRetriesDraft = it.toInt() }, valueRange = 0f..5f)

                Text("${strings.retryIntervalLabel}: $retryIntervalDraft min")
                Slider(value = retryIntervalDraft.toFloat(), onValueChange = { retryIntervalDraft = it.toInt() }, valueRange = 2f..60f)

                Button(
                    onClick = {
                        vm.updatePlan(
                            plan.copy(
                                title = titleDraft,
                                goal = goalDraft,
                                fallbackScript = scriptDraft,
                                repeatDaily = repeatDailyDraft,
                                maxRetries = maxRetriesDraft,
                                retryIntervalMinutes = retryIntervalDraft
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("detail_save_btn")
                ) {
                    Text(strings.saveBtn)
                }
            }
        }

        if (parsedSchema != null) {
            if (parsedSchema.questions.isNotEmpty()) {
                item {
                    RingoCard {
                        Text("Questions Ringo Will Ask", style = MaterialTheme.typography.titleMedium)
                        parsedSchema.questions.forEach { q ->
                            Text("• $q", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (parsedSchema.multiStepCalls.isNotEmpty()) {
                item {
                    RingoCard {
                        Text("Multi-Step Plan Steps", style = MaterialTheme.typography.titleMedium)
                        parsedSchema.multiStepCalls.forEachIndexed { idx, step ->
                            Text("${idx + 1}. Day +${step.daysFromToday} @ ${step.time24h}: ${step.stepTitle} — ${step.goal}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text("Delete '${plan.title}' and its cached audio?") },
            confirmButton = {
                Button(onClick = {
                    vm.deletePlan(plan.id)
                    showDeleteConfirm = false
                    onBack()
                }) { Text(strings.confirmBtn) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(strings.cancelBtn) }
            }
        )
    }
}
