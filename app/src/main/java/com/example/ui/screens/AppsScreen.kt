package com.example.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.PeAnalysisResult
import com.example.data.ContainerEntity
import com.example.data.WindowsAppEntity
import com.example.ui.components.PeReportSummary
import com.example.ui.components.TelemetryPill
import com.example.ui.components.WinCoreSectionHeader
import com.example.ui.components.formatBytes
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppsScreen(
    apps: List<WindowsAppEntity>,
    containers: List<ContainerEntity>,
    pendingPeAnalysis: Pair<Uri, PeAnalysisResult>?,
    isAnalyzingPe: Boolean,
    onPickExecutable: () -> Unit,
    onDismissAnalysis: () -> Unit,
    onRegisterApp: (Uri, PeAnalysisResult, Long, String, Boolean) -> Unit,
    onLaunchApp: (WindowsAppEntity) -> Unit,
    onDeleteApp: (WindowsAppEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }

    val filteredApps = remember(apps, searchQuery) {
        if (searchQuery.isBlank()) apps
        else apps.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.exeFileName.contains(searchQuery, ignoreCase = true) ||
                it.graphicsApi.contains(searchQuery, ignoreCase = true)
        }
    }

    if (pendingPeAnalysis != null) {
        val (uri, analysis) = pendingPeAnalysis
        PeImportDialog(
            uri = uri,
            analysis = analysis,
            containers = containers,
            onDismiss = onDismissAnalysis,
            onConfirm = onRegisterApp
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    WinCoreSectionHeader(
                        title = "Penganalisis & Pustaka .EXE",
                        subtitle = "Pilih file Windows (.exe, .dll, .bat) untuk inspeksi header PE32/PE32+ & DLL otomatis"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onPickExecutable,
                        enabled = !isAnalyzingPe,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pick_exe_button")
                    ) {
                        if (isAnalyzingPe) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Memindai Biner PE...")
                        } else {
                            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Pilih File Windows (.EXE / .BAT / .DLL)")
                        }
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = apps.isNotEmpty()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    placeholder = { Text("Cari nama aplikasi, biner, atau DirectX...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_apps_input")
                )
            }
        }

        if (filteredApps.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = Cyan400,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (apps.isEmpty()) "Pustaka Aplikasi Masih Kosong" else "Tidak Ada Hasil Cocok",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Ketuk 'Pilih File Windows' di atas untuk menganalisis file .EXE dari penyimpanan Anda dan mengikatnya ke kontainer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredApps, key = { it.id }) { app ->
                val containerName = containers.firstOrNull { it.id == app.containerId }?.name ?: "Kontainer #${app.containerId}"
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${app.exeFileName} • ${formatBytes(app.fileSizeBytes)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TelemetryPill(label = app.architecture, accentColor = Emerald400)
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TelemetryPill(label = app.graphicsApi, accentColor = Cyan400)
                            TelemetryPill(label = containerName, accentColor = MaterialTheme.colorScheme.secondary)
                            if (app.localExePath.isNotBlank()) {
                                TelemetryPill(label = "Tersalin ke C:\\", accentColor = Emerald400)
                            }
                        }

                        if (app.notes.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = app.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { onDeleteApp(app) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Hapus Aplikasi",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                            Button(onClick = { onLaunchApp(app) }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Buka di Kontainer", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(72.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeImportDialog(
    uri: Uri,
    analysis: PeAnalysisResult,
    containers: List<ContainerEntity>,
    onDismiss: () -> Unit,
    onConfirm: (Uri, PeAnalysisResult, Long, String, Boolean) -> Unit
) {
    var displayName by remember { mutableStateOf(analysis.fileName.substringBeforeLast('.')) }
    var selectedContainerId by remember { mutableStateOf(containers.firstOrNull()?.id ?: 0L) }
    var copyIntoContainer by remember { mutableStateOf(analysis.fileSizeBytes in 1L..(128L * 1024L * 1024L)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hasil Analisis Biner Windows") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PeReportSummary(analysis = analysis)
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Nama Pintasan") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (containers.isNotEmpty()) {
                    Text("Target Kontainer:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        containers.forEach { c ->
                            FilterChip(
                                selected = selectedContainerId == c.id,
                                onClick = { selectedContainerId = c.id },
                                label = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = copyIntoContainer,
                        onCheckedChange = { copyIntoContainer = it }
                    )
                    Text(
                        text = "Salin file ke C:\\Program Files\\Imported",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selectedContainerId > 0L,
                onClick = {
                    onConfirm(uri, analysis, selectedContainerId, displayName, copyIntoContainer)
                }
            ) {
                Text("Tambahkan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
