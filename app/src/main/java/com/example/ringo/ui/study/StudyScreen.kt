package com.example.ringo.ui.study

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoEmptyStateCard
import kotlinx.coroutines.launch

@Composable
fun StudyScreen(
    vm: RingoViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val strings = LocalAppStrings.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
            }
            Text(strings.studyTitle, style = MaterialTheme.typography.headlineMedium)
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            item { StudySection(vm) }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
fun StudySection(vm: RingoViewModel) {
    val strings = LocalAppStrings.current
    val topics by vm.studyTopics.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var subject by remember { mutableStateOf("") }
    var material by remember { mutableStateOf("") }
    var allowOutside by remember { mutableStateOf(false) }
    var delayMinutes by remember { mutableIntStateOf(5) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = vm.container.taskExecutor.scanDocumentTextFromUri(uri)
                res.onSuccess { extracted ->
                    if (extracted.isNotBlank()) {
                        material = (material + "\n" + extracted).trim()
                    }
                }
            }
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) material = (material + " " + spoken).trim()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(strings.studyTitle, style = MaterialTheme.typography.titleLarge)

        RingoCard {
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text("Subject / Topic") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("study_subject_input")
            )
            OutlinedTextField(
                value = material,
                onValueChange = { material = it },
                label = { Text(strings.studyMaterialHint) },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth().testTag("study_material_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = strings.scanNotesPhotoBtn)
                    Spacer(Modifier.width(6.dp))
                    Text(strings.scanNotesPhotoBtn)
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.uiLanguage.aiSpeechLocale)
                        }
                        runCatching { speechLauncher.launch(intent) }
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Dictate notes")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Allow questions beyond supplied notes", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = allowOutside, onCheckedChange = { allowOutside = it })
            }
            Text("Call me in: $delayMinutes min")
            Slider(
                value = delayMinutes.toFloat(),
                onValueChange = { delayMinutes = it.toInt() },
                valueRange = 1f..120f
            )
            Button(
                onClick = {
                    vm.createStudyTestCall(subject, material, allowOutside, delayMinutes)
                    subject = ""
                    material = ""
                },
                enabled = material.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("study_schedule_btn")
            ) {
                Icon(Icons.Default.Schedule, contentDescription = strings.scheduleTestCallBtn)
                Spacer(Modifier.width(6.dp))
                Text(strings.scheduleTestCallBtn)
            }
        }

        if (topics.isEmpty()) {
            RingoEmptyStateCard(
                icon = Icons.Default.School,
                title = "No study topics yet",
                subtitle = "Paste notes or scan a page to schedule an interactive oral quiz call."
            )
        } else {
            topics.forEach { topic ->
                RingoCard(highlighted = topic.weakTopicsJson != "[]") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(topic.subject, style = MaterialTheme.typography.titleMedium)
                        Row {
                            IconButton(onClick = {
                                vm.startImmediateLiveCall(
                                    title = "Study Revision: ${topic.subject}",
                                    customPrompt = "Speak FIRST starting with \"Hi, I'm Ringo\". Conduct an adaptive oral revision quiz on ${topic.subject}. Weak topics: ${topic.weakTopicsJson}. Difficulty level: ${topic.difficultyLevel}/3. Material: ${topic.sourceMaterial.take(2000)}"
                                )
                            }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Revise now")
                            }
                            IconButton(onClick = { vm.deleteStudyTopic(topic.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn)
                            }
                        }
                    }
                    Text("${strings.lastScoreLabel}: ${topic.lastScore?.let { "$it%" } ?: "Not tested yet"} • Difficulty ${topic.difficultyLevel}/3 • Tests: ${topic.totalTests}")
                    if (topic.weakTopicsJson != "[]") {
                        Text("${strings.weakTopicsTitle}: ${topic.weakTopicsJson}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
