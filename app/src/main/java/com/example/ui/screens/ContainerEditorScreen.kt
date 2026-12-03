package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.HardwareProbe
import com.example.core.HardwareTelemetry
import com.example.core.WinePrefixManager
import com.example.data.ContainerEntity
import com.example.data.InputProfileEntity
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContainerEditorScreen(
    existingContainer: ContainerEntity?,
    inputProfiles: List<InputProfileEntity>,
    telemetry: HardwareTelemetry?,
    onBack: () -> Unit,
    onSave: (ContainerEntity) -> Unit
) {
    val totalCores = telemetry?.coreCount ?: Runtime.getRuntime().availableProcessors().coerceAtLeast(4)

    var name by remember { mutableStateOf(existingContainer?.name ?: "Kontainer Baru x64") }
    var wineVersion by remember { mutableStateOf(existingContainer?.wineVersion ?: "Wine 9.2 (WoW64)") }
    var resolution by remember { mutableStateOf(existingContainer?.screenResolution ?: "1280x720") }
    var graphicsDriver by remember {
        mutableStateOf(
            existingContainer?.graphicsDriver ?: telemetry?.gpu?.recommendedDriver ?: "Turnip (Adreno Vulkan)"
        )
    }
    var dxWrapper by remember {
        mutableStateOf(
            existingContainer?.dxWrapper ?: telemetry?.gpu?.recommendedDxWrapper ?: "DXVK 2.4.1"
        )
    }
    var audioDriver by remember { mutableStateOf(existingContainer?.audioDriver ?: "PulseAudio") }
    var box64Preset by remember { mutableStateOf(existingContainer?.box64Preset ?: "Performance") }
    var safeFlags by remember { mutableIntStateOf(existingContainer?.box64SafeFlags ?: 1) }
    var bigBlock by remember { mutableIntStateOf(existingContainer?.box64BigBlock ?: 3) }
    var strongMem by remember { mutableIntStateOf(existingContainer?.box64StrongMem ?: 0) }
    var fastNan by remember { mutableStateOf(existingContainer?.box64FastNan ?: true) }
    var fastRound by remember { mutableStateOf(existingContainer?.box64FastRound ?: true) }
    var callRet by remember { mutableStateOf(existingContainer?.box64CallRet ?: true) }
    var esyncEnabled by remember { mutableStateOf(existingContainer?.esyncEnabled ?: true) }
    var fsyncEnabled by remember { mutableStateOf(existingContainer?.fsyncEnabled ?: true) }
    var dxvkAsync by remember { mutableStateOf(existingContainer?.dxvkAsync ?: true) }
    var showFpsHud by remember { mutableStateOf(existingContainer?.showFpsHud ?: true) }
    var startupSelection by remember { mutableStateOf(existingContainer?.startupSelection ?: "Aggressive") }
    var vramSlider by remember { mutableFloatStateOf((existingContainer?.videoMemoryMb ?: 2048).toFloat()) }
    var selectedProfileId by remember {
        mutableStateOf(existingContainer?.inputProfileId ?: inputProfiles.firstOrNull()?.id ?: 1L)
    }
    var selectedCores by remember {
        mutableStateOf(
            WinePrefixManager.parseAffinityCores(
                existingContainer?.cpuAffinityMask ?: HardwareProbe.buildDefaultCoreAffinityMask(totalCores)
            ).toSet()
        )
    }

    LaunchedEffect(existingContainer?.id) {
        if (existingContainer != null) {
            name = existingContainer.name
            wineVersion = existingContainer.wineVersion
            resolution = existingContainer.screenResolution
            graphicsDriver = existingContainer.graphicsDriver
            dxWrapper = existingContainer.dxWrapper
            audioDriver = existingContainer.audioDriver
            box64Preset = existingContainer.box64Preset
            safeFlags = existingContainer.box64SafeFlags
            bigBlock = existingContainer.box64BigBlock
            strongMem = existingContainer.box64StrongMem
            fastNan = existingContainer.box64FastNan
            fastRound = existingContainer.box64FastRound
            callRet = existingContainer.box64CallRet
            esyncEnabled = existingContainer.esyncEnabled
            fsyncEnabled = existingContainer.fsyncEnabled
            dxvkAsync = existingContainer.dxvkAsync
            showFpsHud = existingContainer.showFpsHud
            startupSelection = existingContainer.startupSelection
            vramSlider = existingContainer.videoMemoryMb.toFloat()
            selectedProfileId = existingContainer.inputProfileId
            selectedCores = WinePrefixManager.parseAffinityCores(existingContainer.cpuAffinityMask).toSet()
        }
    }

    fun applyBox64Preset(preset: String) {
        box64Preset = preset
        when (preset) {
            "Performance" -> {
                safeFlags = 1; bigBlock = 3; strongMem = 0
                fastNan = true; fastRound = true; callRet = true
            }
            "Balanced" -> {
                safeFlags = 1; bigBlock = 2; strongMem = 1
                fastNan = true; fastRound = false; callRet = true
            }
            "Stability" -> {
                safeFlags = 2; bigBlock = 1; strongMem = 2
                fastNan = false; fastRound = false; callRet = false
            }
        }
    }

    fun buildEntity(): ContainerEntity {
        var mask = 0
        selectedCores.forEach { core ->
            if (core in 0 until 16) mask = mask or (1 shl core)
        }
        if (mask == 0) mask = 0x0F
        val vramRounded = ((vramSlider / 256f).roundToInt() * 256).coerceIn(512, 4096)

        return ContainerEntity(
            id = existingContainer?.id ?: 0L,
            name = name.trim().ifBlank { "Kontainer WinCore" },
            wineVersion = wineVersion,
            screenResolution = resolution,
            graphicsDriver = graphicsDriver,
            dxWrapper = dxWrapper,
            audioDriver = audioDriver,
            box64Preset = box64Preset,
            box64SafeFlags = safeFlags,
            box64FastNan = fastNan,
            box64FastRound = fastRound,
            box64BigBlock = bigBlock,
            box64StrongMem = strongMem,
            box64CallRet = callRet,
            esyncEnabled = esyncEnabled,
            fsyncEnabled = fsyncEnabled,
            dxvkAsync = dxvkAsync,
            cpuAffinityMask = mask.toString(16).uppercase().padStart(2, '0'),
            videoMemoryMb = vramRounded,
            startupSelection = startupSelection,
            showFpsHud = showFpsHud,
            inputProfileId = selectedProfileId,
            lastLaunchedAt = existingContainer?.lastLaunchedAt ?: 0L,
            createdAt = existingContainer?.createdAt ?: System.currentTimeMillis()
        )
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(if (existingContainer == null) "Buat Kontainer Baru" else "Konfigurasi Kontainer")
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    Button(
                        onClick = { onSave(buildEntity()) },
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("save_container_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Simpan")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = Emerald400.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, Emerald400.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Penyetelan Otomatis Perangkat",
                                style = MaterialTheme.typography.titleSmall,
                                color = Emerald400
                            )
                            Text(
                                text = telemetry?.gpu?.renderer ?: "GPU Mobile Terdeteksi",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                telemetry?.let { hw ->
                                    graphicsDriver = hw.gpu.recommendedDriver
                                    dxWrapper = hw.gpu.recommendedDxWrapper
                                    applyBox64Preset("Performance")
                                    selectedCores = WinePrefixManager.parseAffinityCores(
                                        HardwareProbe.buildDefaultCoreAffinityMask(hw.coreCount)
                                    ).toSet()
                                    vramSlider = ((hw.totalRamMb / 4).coerceIn(1024L, 4096L)).toFloat()
                                    esyncEnabled = true
                                    fsyncEnabled = true
                                    dxvkAsync = true
                                }
                            },
                            modifier = Modifier.testTag("auto_optimize_button")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Optimalkan")
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Kontainer") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("container_name_input")
                )
            }

            item {
                ConfigSectionCard(title = "Tampilan & Driver Grafis") {
                    Text("Resolusi Layar", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("854x480", "1280x720", "1600x900", "1920x1080").forEach { res ->
                            FilterChip(
                                selected = resolution == res,
                                onClick = { resolution = res },
                                label = { Text(res) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("Driver GPU", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            "Turnip (Adreno Vulkan)",
                            "Vortek (Universal Vulkan)",
                            "VirGL (OpenGL ES)",
                            "LLVMpipe"
                        ).forEach { drv ->
                            FilterChip(
                                selected = graphicsDriver == drv,
                                onClick = { graphicsDriver = drv },
                                label = { Text(drv) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("DirectX Translation Wrapper", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("DXVK 2.4.1", "VKD3D-Proton 2.13", "WineD3D").forEach { dx ->
                            FilterChip(
                                selected = dxWrapper == dx,
                                onClick = { dxWrapper = dx },
                                label = { Text(dx) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    val vramMb = ((vramSlider / 256f).roundToInt() * 256).coerceIn(512, 4096)
                    Text("Batas VRAM Virtual: $vramMb MB", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = vramSlider,
                        onValueChange = { vramSlider = it },
                        valueRange = 512f..4096f,
                        steps = 13
                    )
                }
            }

            item {
                ConfigSectionCard(title = "Box64 Dynarec & Sinkronisasi Wine") {
                    Text("Preset Recompiler", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Performance", "Balanced", "Stability", "Custom").forEach { preset ->
                            FilterChip(
                                selected = box64Preset == preset,
                                onClick = { applyBox64Preset(preset) },
                                label = { Text(preset) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("BIGBLOCK Level: $bigBlock (Lebih tinggi = FPS lebih cepat)", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = bigBlock.toFloat(),
                        onValueChange = {
                            bigBlock = it.roundToInt().coerceIn(0, 3)
                            box64Preset = "Custom"
                        },
                        valueRange = 0f..3f,
                        steps = 2
                    )
                    Text("STRONGMEM Level: $strongMem (0 = Tercepat, 2 = Paling Stabil)", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = strongMem.toFloat(),
                        onValueChange = {
                            strongMem = it.roundToInt().coerceIn(0, 3)
                            box64Preset = "Custom"
                        },
                        valueRange = 0f..3f,
                        steps = 2
                    )

                    SettingToggleRow("FASTNAN (Optimasi Floating-Point)", fastNan) {
                        fastNan = it; box64Preset = "Custom"
                    }
                    SettingToggleRow("FASTROUND (Pembulatan Cepat)", fastRound) {
                        fastRound = it; box64Preset = "Custom"
                    }
                    SettingToggleRow("CALLRET (Optimasi Stack Call/Ret)", callRet) {
                        callRet = it; box64Preset = "Custom"
                    }
                    SettingToggleRow("Wine ESync & FSync Threading", esyncEnabled && fsyncEnabled) {
                        esyncEnabled = it; fsyncEnabled = it
                    }
                    SettingToggleRow("DXVK Async Shader Compilation", dxvkAsync) { dxvkAsync = it }
                    SettingToggleRow("Tampilkan HUD FPS & Telemetri", showFpsHud) { showFpsHud = it }
                }
            }

            item {
                ConfigSectionCard(title = "Afinitas Core CPU (${selectedCores.size}/$totalCores Aktif)") {
                    Text(
                        text = "Pilih core performa tinggi (big.LITTLE) untuk mengurangi bottleneck thread x86.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (idx in 0 until totalCores.coerceAtMost(16)) {
                            val active = idx in selectedCores
                            FilterChip(
                                selected = active,
                                onClick = {
                                    selectedCores = if (active && selectedCores.size > 1) {
                                        selectedCores - idx
                                    } else {
                                        selectedCores + idx
                                    }
                                },
                                leadingIcon = if (active) {
                                    {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                label = { Text("CPU $idx") }
                            )
                        }
                    }
                }
            }

            item {
                ConfigSectionCard(title = "Audio, Wine & Profil Kontrol") {
                    Text("Versi Wine", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Wine 9.2 (WoW64)", "Wine 9.0 (Stable)", "Proton 9.0-ARM64").forEach { wv ->
                            FilterChip(
                                selected = wineVersion == wv,
                                onClick = { wineVersion = wv },
                                label = { Text(wv) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Driver Audio", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("PulseAudio", "ALSA").forEach { aud ->
                            FilterChip(
                                selected = audioDriver == aud,
                                onClick = { audioDriver = aud },
                                label = { Text(aud) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Profil Input Bawaan", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        inputProfiles.forEach { prof ->
                            FilterChip(
                                selected = selectedProfileId == prof.id,
                                onClick = { selectedProfileId = prof.id },
                                label = { Text(prof.name) }
                            )
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ConfigSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Cyan400
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
