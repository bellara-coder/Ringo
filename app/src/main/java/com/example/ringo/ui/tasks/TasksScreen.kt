package com.example.ringo.ui.tasks

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.data.db.CallPlanEntity
import com.example.ringo.data.db.TaskItemEntity
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoEmptyStateCard
import com.example.ringo.ui.study.StudySection
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.EmeraldSafe
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Tasks Screen:
 * Tabs 0..3 correspond to Call Plan filters (Upcoming, Daily, Done, Missed) as specified,
 * plus Tabs 4..6 keep Lists & Logs, Phone Tools, and Study directly accessible without losing any capability.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    vm: RingoViewModel,
    initialTab: Int = 0,
    snackbarHostState: SnackbarHostState,
    onOpenTaskDetail: (Long) -> Unit,
    onOpenCapabilities: () -> Unit
) {
    val strings = LocalAppStrings.current
    val allPlans by vm.allPlans.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val toolOutput by vm.toolOutput.collectAsStateWithLifecycle()
    val searchResults by vm.webSearchResults.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 6)) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("all") }
    var newTaskTitle by remember { mutableStateOf("") }
    var newTaskDetails by remember { mutableStateOf("") }
    var newTaskCategory by remember { mutableStateOf("todo") }

    var confirmDeletePlan by remember { mutableStateOf<CallPlanEntity?>(null) }
    var confirmDeleteTask by remember { mutableStateOf<TaskItemEntity?>(null) }
    var editingPlan by remember { mutableStateOf<CallPlanEntity?>(null) }

    var queryInput by remember { mutableStateOf("") }
    var recipientInput by remember { mutableStateOf("") }
    var messageInput by remember { mutableStateOf("") }
    var focusMinutesLeft by remember { mutableIntStateOf(25) }
    var showAppsDialog by remember { mutableStateOf(false) }

    val voicePlanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) queryInput = spoken
        }
    }

    val docScanPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.scanImageText(uri, summarizeAfter = true)
    }
    val qrPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.scanQrImage(uri)
    }
    val openPdfOrTextPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val content = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(6000) } ?: ""
            }.getOrDefault("")
            if (content.isNotBlank()) vm.runTranslateOrSummarize(content, "Summarize this document cleanly:")
        }
    }
    val saveFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(toolOutput.ifBlank { tasks.joinToString("\n") { t -> "[${t.category}] ${t.title}: ${t.details}" } })
                }
            }
        }
    }

    val timeFmt = remember { DateTimeFormatter.ofPattern("dd MMM HH:mm").withZone(ZoneId.systemDefault()) }
    val tabLabels = listOf(
        strings.upcomingTab,
        strings.dailyTab,
        strings.doneTab,
        strings.missedTab,
        strings.listsTab,
        strings.toolsTab,
        strings.studyTab
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(strings.tasksTitle, style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = onOpenCapabilities, modifier = Modifier.height(48.dp)) {
                Text(strings.whatCanRingoDoTitle)
            }
        }

        PrimaryScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            tabLabels.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label) },
                    modifier = Modifier.testTag("tasks_tab_$idx")
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectedTab in 0..3) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = strings.searchTasksHint) },
                        label = { Text(strings.searchTasksHint) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("tasks_search_input")
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = queryInput,
                            onValueChange = { queryInput = it },
                            label = { Text(strings.askAnythingHint) },
                            trailingIcon = {
                                IconButton(onClick = {
                                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.uiLanguage.aiSpeechLocale)
                                    }
                                    runCatching { voicePlanLauncher.launch(intent) }
                                }) {
                                    Icon(Icons.Default.Mic, contentDescription = "Voice")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                vm.createPlanFromInput(queryInput)
                                queryInput = ""
                            },
                            enabled = queryInput.isNotBlank(),
                            modifier = Modifier.height(52.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = strings.createPlanBtn)
                        }
                    }
                }

                val filteredPlans = allPlans.filter { p ->
                    val tabMatch = when (selectedTab) {
                        0 -> p.status in listOf("SCHEDULED", "SNOOZED", "RINGING")
                        1 -> p.repeatDaily && p.status != "CANCELLED"
                        2 -> p.status == "COMPLETED"
                        3 -> p.status in listOf("MISSED", "ACKNOWLEDGED", "CANCELLED")
                        else -> true
                    }
                    val searchMatch = searchQuery.isBlank() ||
                        p.title.contains(searchQuery, ignoreCase = true) ||
                        p.goal.contains(searchQuery, ignoreCase = true)
                    tabMatch && searchMatch
                }

                if (filteredPlans.isEmpty()) {
                    item {
                        RingoEmptyStateCard(
                            icon = Icons.Default.Alarm,
                            title = "No ${tabLabels[selectedTab]} plans",
                            subtitle = "Ask Ringo by voice or text to schedule a call plan."
                        )
                    }
                } else {
                    items(filteredPlans, key = { it.id }) { plan ->
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                when (value) {
                                    SwipeToDismissBoxValue.StartToEnd -> {
                                        vm.updatePlan(plan.copy(status = "COMPLETED"))
                                        scope.launch {
                                            val res = snackbarHostState.showSnackbar(
                                                message = "Marked '${plan.title}' done",
                                                actionLabel = "Undo",
                                                duration = SnackbarDuration.Short
                                            )
                                            if (res == SnackbarResult.ActionPerformed) {
                                                vm.restorePlan(plan)
                                            }
                                        }
                                        true
                                    }
                                    SwipeToDismissBoxValue.EndToStart -> {
                                        confirmDeletePlan = plan
                                        false
                                    }
                                    else -> false
                                }
                            }
                        )
                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {
                                val bg = when (dismissState.targetValue) {
                                    SwipeToDismissBoxValue.StartToEnd -> EmeraldSafe.copy(alpha = 0.25f)
                                    SwipeToDismissBoxValue.EndToStart -> CrimsonAlert.copy(alpha = 0.25f)
                                    else -> Color.Transparent
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(bg, RoundedCornerShape(20.dp))
                                        .padding(horizontal = 20.dp),
                                    contentAlignment = if (dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
                                ) {
                                    if (dismissState.targetValue == SwipeToDismissBoxValue.StartToEnd) {
                                        Icon(Icons.Default.Check, contentDescription = "Done", tint = EmeraldSafe)
                                    } else if (dismissState.targetValue == SwipeToDismissBoxValue.EndToStart) {
                                        Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn, tint = CrimsonAlert)
                                    }
                                }
                            }
                        ) {
                            RingoCard(onClick = { onOpenTaskDetail(plan.id) }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(plan.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text(plan.goal, style = MaterialTheme.typography.bodyMedium, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row {
                                        IconButton(onClick = { vm.triggerIncomingTestCall(planId = plan.id, isTest = false) }) {
                                            Icon(Icons.Default.Call, contentDescription = "Ring now")
                                        }
                                        IconButton(onClick = { editingPlan = plan }) {
                                            Icon(Icons.Default.Edit, contentDescription = strings.editBtn)
                                        }
                                        IconButton(onClick = { confirmDeletePlan = plan }) {
                                            Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn)
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${plan.status} • ${timeFmt.format(Instant.ofEpochMilli(plan.scheduledAtEpochMs))}${if (plan.repeatDaily) " • Daily" else ""}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "Audio: ${plan.audioStatus}",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (selectedTab == 4) {
                val categories = listOf(
                    "all", "todo", "shopping", "note", "habit", "expense",
                    "lending", "bill", "medicine", "birthday", "countdown", "travel", "meeting"
                )
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat; if (cat != "all") newTaskCategory = cat },
                                label = { Text(cat.replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                }
                if (selectedCategory == "medicine" || newTaskCategory == "medicine") {
                    item {
                        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "User-entered medicine reminders only. Ringo does not provide medical advice or diagnoses.",
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                item {
                    RingoCard {
                        OutlinedTextField(
                            value = newTaskTitle,
                            onValueChange = { newTaskTitle = it },
                            label = { Text("Title ($newTaskCategory)") },
                            modifier = Modifier.fillMaxWidth().testTag("tasks_new_title_input")
                        )
                        OutlinedTextField(
                            value = newTaskDetails,
                            onValueChange = { newTaskDetails = it },
                            label = { Text("Details / Amount / Notes") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    vm.saveTask(newTaskCategory, newTaskTitle, newTaskDetails)
                                    newTaskTitle = ""; newTaskDetails = ""
                                },
                                enabled = newTaskTitle.isNotBlank(),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("tasks_add_item_btn")
                            ) { Text(strings.saveBtn) }
                            OutlinedButton(
                                onClick = {
                                    val coords = vm.container.taskExecutor.getLastKnownLocation()
                                    vm.saveTask(
                                        newTaskCategory,
                                        newTaskTitle.ifBlank { "Location Reminder" },
                                        newTaskDetails,
                                        lat = coords?.first,
                                        lon = coords?.second,
                                        locLabel = if (coords != null) "Current GPS" else "Location (enable GPS)"
                                    )
                                    newTaskTitle = ""; newTaskDetails = ""
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = "Attach location")
                            }
                        }
                    }
                }

                val filtered = if (selectedCategory == "all") tasks else tasks.filter { it.category == selectedCategory }
                if (filtered.isEmpty()) {
                    item {
                        RingoEmptyStateCard(
                            icon = Icons.Default.CheckCircle,
                            title = "No items in $selectedCategory",
                            subtitle = "Add tasks, shopping lists, expenses, habits, or reminders above."
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { item ->
                        RingoCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { vm.toggleTaskCompleted(item) }) {
                                    Icon(
                                        if (item.completed) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = "Toggle complete"
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("[${item.category}] ${item.title}", style = MaterialTheme.typography.titleMedium)
                                    if (item.details.isNotBlank()) Text(item.details, style = MaterialTheme.typography.bodyMedium)
                                    if (item.category == "habit") Text("Streak: ${item.streakCount}", color = MaterialTheme.colorScheme.primary)
                                    if (!item.locationLabel.isNullOrBlank()) Text("Location: ${item.locationLabel}", style = MaterialTheme.typography.labelMedium)
                                }
                                IconButton(onClick = {
                                    vm.deleteTask(item.id)
                                    scope.launch {
                                        val res = snackbarHostState.showSnackbar("Deleted '${item.title}'", actionLabel = "Undo", duration = SnackbarDuration.Short)
                                        if (res == SnackbarResult.ActionPerformed) vm.restoreTask(item.copy(id = 0))
                                    }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn)
                                }
                            }
                        }
                    }
                }
            } else if (selectedTab == 5) {
                item {
                    OutlinedTextField(
                        value = recipientInput,
                        onValueChange = { recipientInput = it },
                        label = { Text("Phone / Email / Destination / Query") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = messageInput,
                        onValueChange = { messageInput = it },
                        label = { Text("Message / Text to Translate or Summarise") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionToolChip(Icons.Default.Alarm, "Alarm 07:30") { vm.container.taskExecutor.setSystemAlarm(7, 30, "Ringo Alarm") }
                        ActionToolChip(Icons.Default.Alarm, "Timer ${focusMinutesLeft}m") { vm.container.taskExecutor.setSystemTimer(focusMinutesLeft * 60, "Focus Timer") }
                        ActionToolChip(Icons.Default.Event, "Add Calendar") {
                            val start = System.currentTimeMillis() + 3_600_000L
                            vm.container.taskExecutor.addCalendarEventConfirmed(recipientInput.ifBlank { "Ringo Event" }, start, start + 3_600_000L)
                        }
                        ActionToolChip(Icons.Default.Directions, "Maps Directions") { vm.container.taskExecutor.openMapsDirections(recipientInput.ifBlank { "Kochi" }) }
                        ActionToolChip(Icons.Default.Call, "Dialer") { vm.container.taskExecutor.openDialer(recipientInput) }
                        ActionToolChip(Icons.Default.Sms, "Draft SMS") { vm.container.taskExecutor.draftSms(recipientInput, messageInput) }
                        ActionToolChip(Icons.Default.Share, "Draft WhatsApp") { vm.container.taskExecutor.draftWhatsApp(recipientInput, messageInput) }
                        ActionToolChip(Icons.Default.Email, "Draft Email") { vm.container.taskExecutor.draftEmail(recipientInput, "From Ringo", messageInput) }
                        ActionToolChip(Icons.Default.Share, "Share Text") { vm.container.taskExecutor.shareText(messageInput.ifBlank { toolOutput }) }
                        ActionToolChip(Icons.Default.Search, "Web Search") { vm.runWebSearch(recipientInput.ifBlank { "Kerala" }) }
                        ActionToolChip(Icons.Default.WbSunny, "Weather") { vm.runWeatherCheck() }
                        ActionToolChip(Icons.Default.Newspaper, "News Summary") { vm.runNewsSummary() }
                        ActionToolChip(Icons.Default.Translate, "Translate") { vm.runTranslateOrSummarize(messageInput, "Translate accurately into Malayalam and English:") }
                        ActionToolChip(Icons.Default.DocumentScanner, "Scan Doc OCR") { docScanPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        ActionToolChip(Icons.Default.QrCodeScanner, "Scan QR") { qrPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        ActionToolChip(Icons.Default.Save, "Summarise File") { openPdfOrTextPicker.launch(arrayOf("text/*", "application/pdf")) }
                        ActionToolChip(Icons.Default.Save, "Save File") { saveFilePicker.launch("ringo_notes.txt") }
                        ActionToolChip(Icons.Default.FlashlightOn, "Flashlight") { vm.container.taskExecutor.toggleFlashlight() }
                        ActionToolChip(Icons.Default.MusicNote, "Play/Pause") { vm.container.taskExecutor.toggleMediaPlayPause() }
                        ActionToolChip(Icons.Default.VolumeUp, "Volume +") { vm.container.taskExecutor.adjustVolume(true) }
                        ActionToolChip(Icons.Default.BatteryFull, "Device Status") {
                            val st = vm.container.taskExecutor.getDeviceStatus()
                            vm.runTranslateOrSummarize("Battery ${st.batteryPct}% (charging=${st.charging}), Free Storage ${String.format("%.1f", st.freeStorageGb)} GB, Network ${st.networkType}", "Format this device status clearly:")
                        }
                        ActionToolChip(Icons.Default.Apps, "Open App") { showAppsDialog = true }
                        ActionToolChip(Icons.Default.Settings, "Wi-Fi Settings") { vm.container.taskExecutor.openSystemSettings("wifi") }
                        ActionToolChip(Icons.Default.Call, "Interview Practice") {
                            vm.startImmediateLiveCall("Interview Practice", "Speak FIRST starting with \"Hi, I'm Ringo\". Conduct a realistic mock job interview with constructive feedback.")
                        }
                        ActionToolChip(Icons.Default.Translate, "Language Practice") {
                            vm.startImmediateLiveCall("Language Practice", "Speak FIRST starting with \"Hi, I'm Ringo\". Help the user practice spoken Malayalam & English conversation gently.")
                        }
                    }
                }
                if (toolOutput.isNotBlank()) {
                    item {
                        RingoCard(highlighted = true) {
                            Text(toolOutput, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                items(searchResults) { res ->
                    RingoCard(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(res.url))) } }) {
                        Text(res.title, fontWeight = FontWeight.Bold)
                        if (res.snippet.isNotBlank()) Text(res.snippet, style = MaterialTheme.typography.bodyMedium)
                        Text(res.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            } else {
                item { StudySection(vm) }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    confirmDeletePlan?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDeletePlan = null },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text("${strings.confirmActionMessage}\n\nDelete '${p.title}'?") },
            confirmButton = {
                Button(onClick = { vm.deletePlan(p.id); confirmDeletePlan = null }) { Text(strings.confirmBtn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeletePlan = null }) { Text(strings.cancelBtn) }
            }
        )
    }

    confirmDeleteTask?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmDeleteTask = null },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text("${strings.confirmActionMessage}\n\nDelete '${t.title}'?") },
            confirmButton = {
                Button(onClick = { vm.deleteTask(t.id); confirmDeleteTask = null }) { Text(strings.confirmBtn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteTask = null }) { Text(strings.cancelBtn) }
            }
        )
    }

    editingPlan?.let { p ->
        var editTitle by remember(p.id) { mutableStateOf(p.title) }
        var editGoal by remember(p.id) { mutableStateOf(p.goal) }
        var editDaily by remember(p.id) { mutableStateOf(p.repeatDaily) }
        AlertDialog(
            onDismissRequest = { editingPlan = null },
            title = { Text(strings.editBtn) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Title") })
                    OutlinedTextField(value = editGoal, onValueChange = { editGoal = it }, label = { Text("Goal") })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = editDaily, onCheckedChange = { editDaily = it })
                        Text("Repeat Daily")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.updatePlan(p.copy(title = editTitle, goal = editGoal, repeatDaily = editDaily))
                    editingPlan = null
                }) { Text(strings.saveBtn) }
            },
            dismissButton = {
                TextButton(onClick = { editingPlan = null }) { Text(strings.cancelBtn) }
            }
        )
    }

    if (showAppsDialog) {
        val apps = remember { vm.container.taskExecutor.getInstalledLaunchableApps().take(30) }
        AlertDialog(
            onDismissRequest = { showAppsDialog = false },
            title = { Text("Open App") },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp)) {
                    items(apps) { appInfo ->
                        Text(
                            text = appInfo.label,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.container.taskExecutor.launchApp(appInfo.packageName)
                                    showAppsDialog = false
                                }
                                .padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAppsDialog = false }) { Text(strings.cancelBtn) } }
        )
    }
}

@Composable
private fun ActionToolChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.height(48.dp)
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}
