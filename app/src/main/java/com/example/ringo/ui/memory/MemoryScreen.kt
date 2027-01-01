package com.example.ringo.ui.memory

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.data.db.MemoryFactEntity
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.components.RingoCard
import com.example.ringo.ui.components.RingoEmptyStateCard

@Composable
fun MemoryScreen(
    vm: RingoViewModel,
    onBack: (() -> Unit)? = null
) {
    if (onBack != null) {
        BackHandler { onBack() }
    }
    val strings = LocalAppStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val facts by vm.memoryFacts.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var editingFact by remember { mutableStateOf<MemoryFactEntity?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    val filtered = remember(facts, searchQuery) {
        if (searchQuery.isBlank()) facts
        else facts.filter {
            it.factKey.contains(searchQuery, ignoreCase = true) ||
                it.factValue.contains(searchQuery, ignoreCase = true) ||
                it.category.contains(searchQuery, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backBtn)
                        }
                    }
                    Text(strings.memoryTitle, style = MaterialTheme.typography.headlineMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showAddDialog = true }, modifier = Modifier.testTag("memory_add_btn")) {
                        Icon(Icons.Default.Add, contentDescription = "Add memory")
                    }
                    if (facts.isNotEmpty()) {
                        TextButton(onClick = { confirmClearAll = true }, modifier = Modifier.height(48.dp)) {
                            Text(strings.deleteAllBtn)
                        }
                    }
                }
            }
        }

        item {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Text(strings.privacyBankingNotice, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Text(strings.privacyGoogleNotice, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }

        item {
            RingoCard(modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(strings.pauseLearningLabel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(checked = prefs.memoryPaused, onCheckedChange = { p -> vm.updatePrefs { it.copy(memoryPaused = p) } })
                }
                Text(strings.phoneSourcesTitle, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                SourceToggleRow("Calendar", prefs.sourceCalendar) { v -> vm.updatePrefs { it.copy(sourceCalendar = v) } }
                SourceToggleRow("Contacts", prefs.sourceContacts) { v -> vm.updatePrefs { it.copy(sourceContacts = v) } }
                SourceToggleRow("Location", prefs.sourceLocation) { v -> vm.updatePrefs { it.copy(sourceLocation = v) } }
                SourceToggleRow("Installed Apps", prefs.sourceInstalledApps) { v -> vm.updatePrefs { it.copy(sourceInstalledApps = v) } }
                SourceToggleRow("Device Status", prefs.sourceDeviceStatus) { v -> vm.updatePrefs { it.copy(sourceDeviceStatus = v) } }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = strings.searchMemoryHint) },
                label = { Text(strings.searchMemoryHint) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("memory_search_input")
            )
        }

        if (filtered.isEmpty()) {
            item {
                RingoEmptyStateCard(
                    icon = Icons.Default.Psychology,
                    title = strings.memoryTitle,
                    subtitle = if (searchQuery.isNotBlank()) "No saved facts match '$searchQuery'." else "Ringo hasn't saved any personal facts yet. Tap + to add one."
                )
            }
        } else {
            items(filtered, key = { it.id }) { fact ->
                RingoCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(fact.factKey, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(fact.factValue, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                fact.category.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row {
                            IconButton(onClick = { editingFact = fact }) {
                                Icon(Icons.Default.Edit, contentDescription = strings.editBtn)
                            }
                            IconButton(onClick = { vm.deleteMemory(fact.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = strings.deleteBtn)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showAddDialog) {
        var k by remember { mutableStateOf("") }
        var v by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Memory Fact") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = k, onValueChange = { k = it }, label = { Text("Key (e.g. Coffee preference)") })
                    OutlinedTextField(value = v, onValueChange = { v = it }, label = { Text("Value") })
                }
            },
            confirmButton = {
                Button(onClick = { vm.saveMemory("preference", k, v); showAddDialog = false }, enabled = k.isNotBlank() && v.isNotBlank()) {
                    Text(strings.saveBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text(strings.cancelBtn) }
            }
        )
    }

    editingFact?.let { f ->
        var v by remember(f.id) { mutableStateOf(f.factValue) }
        AlertDialog(
            onDismissRequest = { editingFact = null },
            title = { Text("${strings.editBtn}: ${f.factKey}") },
            text = { OutlinedTextField(value = v, onValueChange = { v = it }) },
            confirmButton = {
                Button(onClick = { vm.updateMemory(f.copy(factValue = v)); editingFact = null }) { Text(strings.saveBtn) }
            },
            dismissButton = {
                TextButton(onClick = { editingFact = null }) { Text(strings.cancelBtn) }
            }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text(strings.confirmDeleteTitle) },
            text = { Text(strings.confirmActionMessage) },
            confirmButton = {
                Button(onClick = { vm.deleteAllMemory(); confirmClearAll = false }) { Text(strings.confirmBtn) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text(strings.cancelBtn) }
            }
        )
    }
}

@Composable
private fun SourceToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}
