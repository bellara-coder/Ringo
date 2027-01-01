package com.example.ringo.ui.call

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ringo.call.PostCallSummaryState
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoGradientButton
import com.example.ui.theme.EmeraldSafe

@Composable
fun AfterCallScreen(
    vm: RingoViewModel,
    summary: PostCallSummaryState,
    onDone: () -> Unit
) {
    BackHandler { onDone() }
    val strings = LocalAppStrings.current
    val editableTasks = remember(summary.historyId) {
        mutableStateListOf<Pair<Boolean, com.example.ringo.ai.DiscoveredTaskSuggestion>>().apply {
            summary.suggestedTasks.forEach { add(true to it) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = EmeraldSafe.copy(alpha = 0.2f),
                        shape = CircleShape,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.CheckCircle, contentDescription = strings.afterCallTitle, tint = EmeraldSafe, modifier = Modifier.size(30.dp))
                        }
                    }
                    Column {
                        Text(strings.afterCallTitle, style = MaterialTheme.typography.headlineMedium)
                        Text("${summary.title} • ${summary.durationSec}s • ${summary.outcome}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            summary.studyScore?.let { score ->
                item {
                    RingoCard(highlighted = true) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.School, contentDescription = strings.lastScoreLabel, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                            Column {
                                Text("Oral Quiz Score", style = MaterialTheme.typography.titleMedium)
                                Text("$score%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            item {
                RingoCard {
                    Text(strings.summaryLabel, style = MaterialTheme.typography.titleMedium)
                    Text(summary.summary, style = MaterialTheme.typography.bodyLarge)
                }
            }

            if (editableTasks.isNotEmpty()) {
                item {
                    Text(strings.discoveredTasksTitle, style = MaterialTheme.typography.titleLarge)
                }
                itemsIndexed(editableTasks) { idx, pair ->
                    val (checked, item) = pair
                    RingoCard {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { editableTasks[idx] = it to item }
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = item.title,
                                    onValueChange = { editableTasks[idx] = checked to item.copy(title = it) },
                                    label = { Text(item.category) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (item.details.isNotBlank()) {
                                    Text(item.details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        RingoGradientButton(
            text = if (editableTasks.any { it.first }) "Save Selected & Finish" else "Done",
            onClick = {
                editableTasks.filter { it.first && it.second.title.isNotBlank() }.forEach { (_, task) ->
                    vm.acceptDiscoveredTask(task)
                }
                onDone()
            },
            modifier = Modifier.fillMaxWidth().testTag("after_call_done_btn")
        )
    }
}
