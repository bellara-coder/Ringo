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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard

private data class CapabilityGroup(
    val groupTitle: String,
    val items: List<CapabilityItem>
)

private data class CapabilityItem(
    val title: String,
    val detail: String,
    val action: () -> Unit
)

@Composable
fun WhatCanRingoDoScreen(
    vm: RingoViewModel,
    onNavigateToTools: () -> Unit,
    onNavigateToStudy: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val strings = LocalAppStrings.current

    val groups = listOf(
        CapabilityGroup(
            groupTitle = "Calls & Voice Companion",
            items = listOf(
                CapabilityItem("Scheduled AI Calls", "Plan calls in English or Malayalam at any natural time ('tomorrow 2 pm')") {
                    vm.createPlanFromInput("Call me in 30 minutes to check on my day")
                    onBack()
                },
                CapabilityItem("Custom Incoming Call Screen", "Full-screen Answer, Decline, and Snooze options over lock screen") {
                    vm.triggerIncomingTestCall(isTest = true)
                },
                CapabilityItem("Gemini Live Two-Way Voice", "Low-latency audio streaming with barge-in, captions, and echo guard") {
                    vm.startImmediateLiveCall("Ringo Live Companion", "Have a helpful voice conversation.")
                },
                CapabilityItem("Offline Cached Call Audio", "Automatic Gemini TTS pre-cached WAV scripts & local TTS fallback") {
                    onBack()
                },
                CapabilityItem("Daily Morning Briefing", "Automatic recurring check-in call covering schedule, weather & tasks") {
                    vm.startImmediateLiveCall("Daily Briefing", "Deliver a concise morning briefing for the user.")
                },
                CapabilityItem("Offline Hands-Free Wake Word", "Local 5-sample DTW & phonetic phrase detection ('Hey Ringo')") {
                    vm.toggleWakeWordService(true)
                }
            )
        ),
        CapabilityGroup(
            groupTitle = "Productivity, Plans & Lists",
            items = listOf(
                CapabilityItem("To-Do & Shopping Lists", "Track groceries, daily checklists, and chores by voice or text") { onNavigateToTools() },
                CapabilityItem("Notes & Quick Memos", "Save structured notes during or outside calls") { onNavigateToTools() },
                CapabilityItem("Habit Streak Tracker", "Track daily habits and automatic completion streaks") { onNavigateToTools() },
                CapabilityItem("Expense & Lending Log", "Record spending, money lent, or amounts owed") { onNavigateToTools() },
                CapabilityItem("Bill Due Call Reminders", "Schedule bill-payment check-in calls before due dates") { onNavigateToTools() },
                CapabilityItem("Medicine Reminder Calls", "User-entered medicine time calls (strictly user schedule, no medical advice)") { onNavigateToTools() },
                CapabilityItem("Birthdays & Countdowns", "Track upcoming anniversaries and event countdowns") { onNavigateToTools() },
                CapabilityItem("Focus Timer & Meeting Prep", "Structured focus sprints and meeting prep checklists") { onNavigateToTools() },
                CapabilityItem("Travel & Packing Checklists", "Trip prep checklists and departure call reminders") { onNavigateToTools() }
            )
        ),
        CapabilityGroup(
            groupTitle = "Device Actions & Communications",
            items = listOf(
                CapabilityItem("System Alarms & Timers", "Set native Android AlarmClock alarms and countdown timers") {
                    vm.container.taskExecutor.setSystemAlarm(7, 0, "Ringo Alarm")
                },
                CapabilityItem("Calendar Read & Add", "Check upcoming events and add confirmed calendar appointments") { onNavigateToTools() },
                CapabilityItem("Google Maps Directions", "Launch turn-by-turn directions to any destination") {
                    vm.container.taskExecutor.openMapsDirections("Kochi")
                },
                CapabilityItem("Dialer, SMS, WhatsApp & Email", "Open pre-filled drafts — you review and tap send") { onNavigateToTools() },
                CapabilityItem("Open Installed Apps", "Search and launch any installed app via PackageManager") { onNavigateToTools() },
                CapabilityItem("Flashlight Torch Toggle", "Toggle the phone's rear LED flashlight instantly") {
                    vm.container.taskExecutor.toggleFlashlight()
                },
                CapabilityItem("Media & Volume Controls", "Play/pause music and inspect or adjust device audio levels") { onNavigateToTools() },
                CapabilityItem("System Settings & Battery Check", "Jump to Wi-Fi, Bluetooth, Battery, or check storage/network status") {
                    vm.container.taskExecutor.openSystemSettings("wifi")
                },
                CapabilityItem("Location Proximity Reminders", "Opt-in WorkManager location reminders near saved places") { onNavigateToTools() }
            )
        ),
        CapabilityGroup(
            groupTitle = "Web, Documents & Study Coach",
            items = listOf(
                CapabilityItem("Web & Wikipedia Search", "Live sourced answers with clickable external citations") {
                    vm.runWebSearch("Artificial Intelligence")
                    onNavigateToTools()
                },
                CapabilityItem("Live Weather & World News", "Open-Meteo forecast & summarized BBC World headlines") {
                    vm.runWeatherCheck()
                    onNavigateToTools()
                },
                CapabilityItem("Translation & Dictation", "Translate or draft across 10 languages including Malayalam & Manglish") { onNavigateToTools() },
                CapabilityItem("Offline Document OCR", "Extract text from photos via ML Kit using Android Photo Picker") { onNavigateToTools() },
                CapabilityItem("QR & Barcode Scanner", "Decode QR codes and barcodes offline from gallery photos") { onNavigateToTools() },
                CapabilityItem("Live Camera & Screen Share", "Show Ringo your camera view or screen during live calls") {
                    vm.startImmediateLiveCall("Visual Help", "Help the user inspect what they share via camera or screen.")
                },
                CapabilityItem("Study & Oral Test Calls", "Upload notes, take voice oral exams, and track weak topics & scores") { onNavigateToStudy() },
                CapabilityItem("Interview & Language Practice", "Real-time spoken roleplay and interview prep calls") {
                    vm.startImmediateLiveCall("Practice Call", "Conduct an interactive spoken interview or language practice session.")
                }
            )
        ),
        CapabilityGroup(
            groupTitle = "Privacy, Multi-Key & Backups",
            items = listOf(
                CapabilityItem("Multi-Key Quota Failover", "Primary + unlimited Backup keys encrypted with Android Keystore") { onBack() },
                CapabilityItem("Encrypted Data Backup", "AES-GCM passphrase backup/restore of plans, tasks, notes & memory") { onBack() },
                CapabilityItem("Share-to-Ringo Receiver", "Share text, PDFs, or images from any app directly to Ringo") { onNavigateToTools() }
            )
        )
    )

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
            }
            Text(strings.whatCanRingoDoTitle, style = MaterialTheme.typography.headlineMedium)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            groups.forEach { group ->
                item(key = "hdr_${group.groupTitle}") {
                    Text(
                        group.groupTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(group.items, key = { it.title }) { cap ->
                    RingoCard(
                        onClick = cap.action,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cap.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    cap.detail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Default.PlayArrow, contentDescription = cap.title, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
