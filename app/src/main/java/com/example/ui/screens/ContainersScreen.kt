package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SettingsSuggest
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.HardwareTelemetry
import com.example.core.WinePrefixManager
import com.example.data.ContainerEntity
import com.example.ui.components.TelemetryPill
import com.example.ui.components.WinCoreSectionHeader
import com.example.ui.components.formatBytes
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400

@Composable
fun ContainersScreen(
    containers: List<ContainerEntity>,
    containerSizes: Map<Long, Long>,
    telemetry: HardwareTelemetry?,
    onCreateContainer: () -> Unit,
    onEditContainer: (Long) -> Unit,
    onLaunchContainer: (Long) -> Unit,
    onCloneContainer: (ContainerEntity) -> Unit,
    onDeleteContainer: (ContainerEntity) -> Unit,
    onImportExe: () -> Unit,
    onImportFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HeroRigCard(
                telemetry = telemetry,
                containerCount = containers.size,
                onCreateContainer = onCreateContainer,
                onImportExe = onImportExe,
                onImportFolder = onImportFolder
            )
        }

        item {
            WinCoreSectionHeader(
                title = "Kontainer Wine & Box64",
                subtitle = "Prefix virtual terisolasi dengan profil GPU, DXVK, dan Dynarec terpisah",
                trailing = {
                    FilledTonalButton(
                        onClick = onCreateContainer,
                        modifier = Modifier.testTag("create_container_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.cd_create_container),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Baru")
                    }
                }
            )
        }

        if (containers.isEmpty()) {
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
                            imageVector = Icons.Rounded.DeveloperBoard,
                            contentDescription = null,
                            tint = Cyan400,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Belum Ada Kontainer Windows",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Buat kontainer pertama dengan preset Box64 & DXVK otomatis untuk perangkat Anda.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(onClick = onCreateContainer) {
                            Text("Buat Kontainer Pertama")
                        }
                    }
                }
            }
        } else {
            items(containers, key = { it.id }) { container ->
                ContainerCard(
                    container = container,
                    diskUsageBytes = containerSizes[container.id] ?: 0L,
                    onLaunch = { onLaunchContainer(container.id) },
                    onEdit = { onEditContainer(container.id) },
                    onClone = { onCloneContainer(container) },
                    onDelete = { onDeleteContainer(container) }
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(72.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroRigCard(
    telemetry: HardwareTelemetry?,
    containerCount: Int,
    onCreateContainer: () -> Unit,
    onImportExe: () -> Unit,
    onImportFolder: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.28f))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(154.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_hero_rig),
                    contentDescription = stringResource(R.string.cd_hero_banner),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.15f),
                                    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryPill(
                            label = if (telemetry != null) "Skor Kesiapan ${telemetry.readinessScore}/100" else "Memindai SoC...",
                            accentColor = Emerald400
                        )
                        TelemetryPill(
                            label = "$containerCount Kontainer",
                            accentColor = Cyan400
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = telemetry?.socName ?: "Perangkat ARM Mobile",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                AnimatedVisibility(visible = telemetry != null) {
                    telemetry?.let { hw ->
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TelemetryPill(
                                label = hw.gpu.renderer.take(28),
                                icon = Icons.Rounded.DeveloperBoard,
                                accentColor = Cyan400
                            )
                            TelemetryPill(
                                label = hw.gpu.vulkanVersionLabel,
                                accentColor = MaterialTheme.colorScheme.secondary
                            )
                            TelemetryPill(
                                label = "RAM ${hw.availableRamMb}/${hw.totalRamMb} MB",
                                icon = Icons.Rounded.Memory,
                                accentColor = if (hw.lowMemory) Amber400 else Emerald400
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onImportFolder,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hero_import_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderCopy,
                            contentDescription = "Impor Folder Game PC",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Folder Game", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onImportExe,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hero_import_exe_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileOpen,
                            contentDescription = stringResource(R.string.cd_import_exe),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("File .EXE", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContainerCard(
    container: ContainerEntity,
    diskUsageBytes: Long,
    onLaunch: () -> Unit,
    onEdit: () -> Unit,
    onClone: () -> Unit,
    onDelete: () -> Unit
) {
    val activeCores = WinePrefixManager.parseAffinityCores(container.cpuAffinityMask)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("container_card_${container.id}"),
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
                        text = container.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${container.wineVersion} • ${container.screenResolution} • VRAM ${container.videoMemoryMb} MB",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TelemetryPill(
                    label = container.box64Preset,
                    accentColor = if (container.box64Preset == "Performance") Emerald400 else Cyan400
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryPill(label = container.graphicsDriver, accentColor = Cyan400)
                TelemetryPill(label = container.dxWrapper, accentColor = MaterialTheme.colorScheme.secondary)
                TelemetryPill(label = "CPU ${activeCores.size} Core", accentColor = Emerald400)
                TelemetryPill(
                    label = "C:\\ ${formatBytes(diskUsageBytes)}",
                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .testTag("edit_container_${container.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.cd_container_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onClone,
                        modifier = Modifier.testTag("clone_container_${container.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Duplikat Kontainer",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_container_${container.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_container),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Button(
                    onClick = onLaunch,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("launch_container_${container.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_launch_container),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Jalankan", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
