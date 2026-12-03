package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.CpuCoreTelemetry
import com.example.core.GlobalEmulatorPrefs
import com.example.core.HardwareTelemetry
import com.example.ui.components.MetricGaugeBar
import com.example.ui.components.TelemetryPill
import com.example.ui.components.WinCoreSectionHeader
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cobalt400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Rose400

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TuningScreen(
    telemetry: HardwareTelemetry?,
    globalPrefs: GlobalEmulatorPrefs,
    onRefreshTelemetry: () -> Unit,
    onToggleGlobalHud: (Boolean) -> Unit,
    onToggleHaptics: (Boolean) -> Unit,
    onToggleAutoTune: (Boolean) -> Unit,
    onToggleHighContrastHud: (Boolean) -> Unit,
    onChangeTelemetryInterval: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            WinCoreSectionHeader(
                title = "Profiler Perangkat & Tuning",
                subtitle = "Telemetri real-time CPU, RAM, GPU Vulkan/EGL & termal perangkat",
                trailing = {
                    IconButton(
                        onClick = onRefreshTelemetry,
                        modifier = Modifier.testTag("refresh_telemetry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Segarkan Telemetri",
                            tint = Cyan400
                        )
                    }
                }
            )
        }

        if (telemetry != null) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = telemetry.deviceModel,
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "SoC: ${telemetry.socName} • ABI: ${telemetry.supportedAbis.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TelemetryPill(
                                label = "Skor ${telemetry.readinessScore}/100",
                                icon = Icons.Rounded.Speed,
                                accentColor = Emerald400
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        val usedRamMb = (telemetry.totalRamMb - telemetry.availableRamMb).coerceAtLeast(0L)
                        val ramProgress = if (telemetry.totalRamMb > 0L) {
                            usedRamMb.toFloat() / telemetry.totalRamMb.toFloat()
                        } else 0f
                        MetricGaugeBar(
                            label = "Memori Sistem (RAM)",
                            valueText = "$usedRamMb / ${telemetry.totalRamMb} MB",
                            progress = ramProgress,
                            accentColor = if (telemetry.lowMemory) Rose400 else Cyan400
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        val usedStorage = (telemetry.totalStorageGb - telemetry.availableStorageGb).coerceAtLeast(0f)
                        val storageProgress = if (telemetry.totalStorageGb > 0f) {
                            usedStorage / telemetry.totalStorageGb
                        } else 0f
                        MetricGaugeBar(
                            label = "Penyimpanan Internal",
                            valueText = String.format("%.1f GB bebas / %.1f GB", telemetry.availableStorageGb, telemetry.totalStorageGb),
                            progress = storageProgress,
                            accentColor = Cobalt400
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TelemetryPill(
                                label = "Termal: ${telemetry.thermalStatusLabel}",
                                icon = Icons.Rounded.Thermostat,
                                accentColor = when {
                                    telemetry.thermalSeverity >= 3 -> Rose400
                                    telemetry.thermalSeverity >= 1 -> Amber400
                                    else -> Emerald400
                                }
                            )
                            TelemetryPill(
                                label = "${String.format("%.1f", telemetry.batteryTempCelsius)}°C • ${telemetry.batteryPercent}%",
                                icon = Icons.Rounded.BatteryChargingFull,
                                accentColor = if (telemetry.batteryTempCelsius >= 42f) Amber400 else Cyan400
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = Cyan400, modifier = Modifier.size(20.dp))
                            Text(
                                text = "Topologi & Frekuensi Core CPU (${telemetry.coreCount} Core)",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        CpuCoreBarCanvas(cores = telemetry.cores)
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            telemetry.cores.forEach { core ->
                                val mhz = if (core.currentFreqKhz > 0L) "${core.currentFreqKhz / 1000} MHz" else "Aktif"
                                TelemetryPill(
                                    label = "C${core.index}: $mhz",
                                    accentColor = if (core.utilizationRatio > 0.7f) Amber400 else Cyan400
                                )
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.DeveloperBoard, contentDescription = null, tint = Emerald400, modifier = Modifier.size(20.dp))
                            Text(
                                text = "Kemampuan GPU, Vulkan & DirectX Layer",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        DetailRow("GPU Renderer", telemetry.gpu.renderer)
                        DetailRow("Vendor GPU", telemetry.gpu.vendor)
                        DetailRow("Versi OpenGL ES", telemetry.gpu.glVersion)
                        DetailRow("Dukungan Vulkan", telemetry.gpu.vulkanVersionLabel)
                        DetailRow("Rekomendasi Driver", telemetry.gpu.recommendedDriver)
                        DetailRow("Rekomendasi DX Wrapper", telemetry.gpu.recommendedDxWrapper)
                    }
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Preferensi Global Emulator",
                        style = MaterialTheme.typography.titleMedium,
                        color = Cyan400
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    PreferenceSwitchRow(
                        title = "HUD FPS & Telemetri Bawaan",
                        subtitle = "Tampilkan FPS real-time, RAM & status termal di ruang kerja",
                        checked = globalPrefs.globalTelemetryHud,
                        onCheckedChange = onToggleGlobalHud
                    )
                    PreferenceSwitchRow(
                        title = "Umpan Balik Getar Kontrol Virtual",
                        subtitle = "Aktifkan respons haptik saat menekan tombol gamepad virtual",
                        checked = globalPrefs.controllerHaptics,
                        onCheckedChange = onToggleHaptics
                    )
                    PreferenceSwitchRow(
                        title = "Auto-Tune Box64 Dynarec",
                        subtitle = "Sesuaikan flag Dynarec secara otomatis saat mengimpor .EXE baru",
                        checked = globalPrefs.autoTuneBox64,
                        onCheckedChange = onToggleAutoTune
                    )
                    PreferenceSwitchRow(
                        title = "HUD Kontras Tinggi",
                        subtitle = "Tingkatkan keterbacaan overlay di atas game gelap",
                        checked = globalPrefs.highContrastHud,
                        onCheckedChange = onToggleHighContrastHud
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Interval Sampling Telemetri", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1000 to "1.0s (Cepat)", 1500 to "1.5s (Normal)", 3000 to "3.0s (Hemat)").forEach { (ms, label) ->
                            FilterChip(
                                selected = globalPrefs.telemetryIntervalMs == ms,
                                onClick = { onChangeTelemetryInterval(ms) },
                                label = { Text(label) }
                            )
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

@Composable
private fun CpuCoreBarCanvas(cores: List<CpuCoreTelemetry>) {
    val barColor = Cyan400
    val hotColor = Amber400
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
    ) {
        if (cores.isEmpty()) return@Canvas
        val count = cores.size
        val gap = 10.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(8f)

        cores.forEachIndexed { idx, core ->
            val x = idx * (barWidth + gap)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(x, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            val ratio = if (core.maxFreqKhz > 0L) core.utilizationRatio.coerceIn(0.12f, 1f) else 0.45f
            val fillHeight = size.height * ratio
            drawRoundRect(
                color = if (ratio > 0.78f) hotColor else barColor,
                topLeft = Offset(x, size.height - fillHeight),
                size = Size(barWidth, fillHeight),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
