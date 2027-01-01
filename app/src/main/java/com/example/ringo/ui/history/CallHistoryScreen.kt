package com.example.ringo.ui.history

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ringo.ai.CaptionLine
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.data.db.CallHistoryEntity
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoEmptyStateCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.EmeraldSafe
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CallHistoryScreen(vm: RingoViewModel) {
    val strings = LocalAppStrings.current
    val history by vm.callHistory.collectAsStateWithLifecycle()
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmDeleteItem by remember { mutableStateOf<CallHistoryEntity?>(null) }
    val fmt = remember { DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a").withZone(ZoneId.systemDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(strings.historyTitle, style = MaterialTheme.typography.headlineMedium)
            if (history.isNotEmpty()) {
                TextButton(
                    onClick = { confirmClearAll = true },
                    modifier = Modifier.height(48.dp).testTag("history_clear_all_btn")
                ) {
                    Text(strings.deleteAllBtn)
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        if (history.isEmpty()) {
            RingoEmptyStateCard(
                icon = Icons.Default.History,
                title = strings.historyTitle,
                subtitle = strings.noHistoryMsg
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(history, key = { it.id }) { item ->
                    val expanded = expandedId == item.id
                    val outcomeColor = when (item.outcome.uppercase()) {
                        "COMPLETED" -> EmeraldSafe
                        "OFFLINE" -> AmberGold
                        "MISSED", "DECLINED", "FAILED" -> CrimsonAlert
                        else -> ElectricTeal
                    }

                    RingoCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "${fmt.format(Instant.ofEpochMilli(item.startedAtEpochMs))} • ${item.durationSec}s",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { expandedId = if (expanded) null else item.id },
                                    modifier = Modifier.testTag("history_expand_${item.id}")
                                ) {
                                    Icon(
                                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = strings.transcriptLabel
                                    )
                                }
                                IconButton(onClick = { confirmDeleteItem = item }) {
                                    Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn)
                                }
                            }
                        }

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                color = outcomeColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    item.outcome,
                                    color = outcomeColor,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            item.studyScore?.let { score ->
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.School,
                                            contentDescription = strings.lastScoreLabel,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.height(14.dp)
                                        )
                                        Text(
                                            "${strings.lastScoreLabel}: $score%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            "${strings.summaryLabel}: ${item.summary.ifBlank { "No summary recorded." }}",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        if (expanded) {
                            val lines = remember(item.transcriptJson) {
                                runCatching { Json.decodeFromString<List<CaptionLine>>(item.transcriptJson) }.getOrDefault(emptyList())
                            }
                            Text(
                                strings.transcriptLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (lines.isEmpty()) {
                                Text(
                                    "(No transcript recorded)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    lines.forEach { line ->
                                        val isUser = line.speaker.equals("You", ignoreCase = true) ||
                                            line.speaker.equals("User", ignoreCase = true)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                                        ) {
                                            Surface(
                                                color = if (isUser) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                                                shape = RoundedCornerShape(14.dp),
                                                modifier = Modifier.fillMaxWidth(0.88f)
                                            ) {
                                                Column(Modifier.padding(10.dp)) {
                                                    Text(
                                                        line.speaker,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    Text(line.text, style = MaterialTheme.typography.bodyMedium)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text(strings.confirmActionMessage) },
            confirmButton = {
                Button(onClick = { vm.deleteAllHistory(); confirmClearAll = false }) { Text(strings.confirmBtn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text(strings.cancelBtn) }
            }
        )
    }

    confirmDeleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDeleteItem = null },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text("Delete '${item.title}'?") },
            confirmButton = {
                Button(onClick = { vm.deleteHistory(item.id); confirmDeleteItem = null }) { Text(strings.confirmBtn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteItem = null }) { Text(strings.cancelBtn) }
            }
        )
    }
}
