package com.example.ui.screens

import android.content.Intent
import android.view.Choreographer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.core.GlobalEmulatorPrefs
import com.example.core.HardwareTelemetry
import com.example.core.PeBinaryParser
import com.example.core.PrefixFileEntry
import com.example.core.WinePrefixManager
import com.example.data.ContainerEntity
import com.example.data.ControlElementType
import com.example.data.InputProfileEntity
import com.example.data.VirtualControlItem
import com.example.data.WinCoreRepository
import com.example.data.WindowsAppEntity
import com.example.ui.components.TelemetryPill
import com.example.ui.components.formatBytes
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian950
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private enum class WorkspaceTab { TERMINAL, EXPLORER, ENV_CONFIG }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkspaceScreen(
    container: ContainerEntity?,
    launchedApp: WindowsAppEntity?,
    inputProfile: InputProfileEntity?,
    telemetry: HardwareTelemetry?,
    globalPrefs: GlobalEmulatorPrefs,
    onExit: () -> Unit
) {
    BackHandler { onExit() }

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(WorkspaceTab.TERMINAL) }
    var showOverlay by remember { mutableStateOf(true) }
    var showHud by remember(container?.showFpsHud, globalPrefs.globalTelemetryHud) {
        mutableStateOf((container?.showFpsHud ?: true) && globalPrefs.globalTelemetryHud)
    }

    // Live FPS measurement via Android Choreographer
    var currentFps by remember { mutableIntStateOf(60) }
    DisposableEffect(Unit) {
        var frameCount = 0
        var lastTimeNs = System.nanoTime()
        val choreographer = Choreographer.getInstance()
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                frameCount++
                val elapsed = frameTimeNanos - lastTimeNs
                if (elapsed >= 1_000_000_000L) {
                    currentFps = ((frameCount * 1_000_000_000L) / elapsed).toInt().coerceIn(1, 144)
                    frameCount = 0
                    lastTimeNs = frameTimeNanos
                }
                choreographer.postFrameCallback(this)
            }
        }
        choreographer.postFrameCallback(callback)
        onDispose { choreographer.removeFrameCallback(callback) }
    }

    // Virtual cursor position (normalized) + last dispatched input event
    var cursorX by remember { mutableFloatStateOf(0.5f) }
    var cursorY by remember { mutableFloatStateOf(0.45f) }
    var lastInputEvent by remember { mutableStateOf("Siap") }

    // Real container filesystem & terminal state
    var currentRelPath by remember { mutableStateOf("") }
    var driveCEntries by remember { mutableStateOf<List<PrefixFileEntry>>(emptyList()) }
    var box64ConfText by remember { mutableStateOf("") }
    var launchEnvText by remember { mutableStateOf("") }
    var regText by remember { mutableStateOf("") }

    val terminalLines = remember { mutableStateListOf<String>() }
    var cmdInput by remember { mutableStateOf("") }
    val terminalListState = rememberLazyListState()

    val controls: List<VirtualControlItem> = remember(inputProfile?.controlsJson) {
        inputProfile?.let { WinCoreRepository.decodeControls(it.controlsJson) } ?: emptyList()
    }

    LaunchedEffect(container?.id) {
        if (container != null) {
            WinePrefixManager.ensureAndSyncPrefix(context, container)
            driveCEntries = WinePrefixManager.listDriveCEntries(context, container.id, currentRelPath)
            box64ConfText = WinePrefixManager.readContainerConfigFile(context, container.id, "box64.conf")
            launchEnvText = WinePrefixManager.readContainerConfigFile(context, container.id, "launch.env")
            regText = WinePrefixManager.readContainerConfigFile(context, container.id, "user.reg")

            if (terminalLines.isEmpty()) {
                terminalLines.add("WinCore Wine Console [Versi ${container.wineVersion}]")
                terminalLines.add("Prefix: C:\\ -> ${WinePrefixManager.driveCDir(context, container.id).absolutePath}")
                terminalLines.add("Pipeline: ${container.graphicsDriver} | ${container.dxWrapper} | Box64=${container.box64Preset}")
                if (launchedApp != null) {
                    terminalLines.add("Target App: ${launchedApp.exeFileName} (${launchedApp.architecture}, ${launchedApp.graphicsApi})")
                    if (launchedApp.localExePath.isBlank()) {
                        terminalLines.add("Catatan: Biner belum disalin ke drive_c; memantau profil runtime & environment.")
                    }
                }
                terminalLines.add("Ketik 'help' untuk daftar perintah Wine CMD, 'dir' untuk isi C:\\, atau 'box64' untuk status Dynarec.")
            }
        }
    }

    LaunchedEffect(terminalLines.size) {
        if (terminalLines.isNotEmpty()) {
            terminalListState.animateScrollToItem(terminalLines.lastIndex)
        }
    }

    fun executeCommand(rawCmd: String) {
        val c = container ?: return
        val cmd = rawCmd.trim()
        if (cmd.isEmpty()) return
        val drivePrompt = if (currentRelPath.isEmpty()) "C:\\>" else "C:\\${currentRelPath.replace('/', '\\')}>"
        terminalLines.add("$drivePrompt $cmd")

        val parts = cmd.split(Regex("\\s+"))
        val verb = parts[0].lowercase()
        val arg = cmd.substringAfter(' ', "").trim()

        scope.launch {
            when (verb) {
                "help" -> {
                    terminalLines.add("Perintah tersedia:")
                    terminalLines.add("  dir              - Tampilkan file & folder di direktori C:\\ saat ini")
                    terminalLines.add("  cd <folder>      - Masuk ke subfolder atau '..' untuk naik")
                    terminalLines.add("  mkdir <nama>     - Buat direktori baru di drive_c")
                    terminalLines.add("  type <file>      - Tampilkan isi berkas teks/batch")
                    terminalLines.add("  box64            - Inspeksi konfigurasi Box64 Dynarec aktif")
                    terminalLines.add("  env / set        - Tampilkan variabel environment Wine & DXVK")
                    terminalLines.add("  sysinfo          - Tampilkan telemetri SoC, GPU & RAM nyata")
                    terminalLines.add("  peinfo <file>    - Analisis header PE32/PE32+ file .exe di drive_c")
                    terminalLines.add("  cls              - Bersihkan layar terminal")
                }
                "cls", "clear" -> terminalLines.clear()
                "dir", "ls" -> {
                    val entries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath)
                    driveCEntries = entries
                    if (entries.isEmpty()) {
                        terminalLines.add("  <Direktori kosong>")
                    } else {
                        entries.forEach { entry ->
                            val tag = if (entry.isDirectory) "<DIR>" else formatBytes(entry.sizeBytes).padStart(8)
                            terminalLines.add("  $tag  ${entry.name}")
                        }
                    }
                }
                "cd" -> {
                    if (arg.isEmpty() || arg == "\\") {
                        currentRelPath = ""
                    } else if (arg == "..") {
                        currentRelPath = currentRelPath.substringBeforeLast('/', "")
                        if (currentRelPath == currentRelPath.substringBeforeLast('/')) {
                            if (!currentRelPath.contains('/')) currentRelPath = ""
                        }
                    } else {
                        val candidate = if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg"
                        val targetDir = File(WinePrefixManager.driveCDir(context, c.id), candidate)
                        if (targetDir.exists() && targetDir.isDirectory) {
                            currentRelPath = candidate.trim('/')
                        } else {
                            terminalLines.add("Sistem tidak dapat menemukan jalur: $arg")
                        }
                    }
                    driveCEntries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath)
                }
                "mkdir", "md" -> {
                    if (arg.isBlank()) {
                        terminalLines.add("Sintaks perintah salah: mkdir <nama>")
                    } else {
                        val target = File(
                            WinePrefixManager.driveCDir(context, c.id),
                            if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg"
                        )
                        val ok = withContext(Dispatchers.IO) { target.mkdirs() }
                        terminalLines.add(if (ok) "Direktori '$arg' dibuat." else "Gagal membuat direktori '$arg'.")
                        driveCEntries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath)
                    }
                }
                "type", "cat" -> {
                    if (arg.isBlank()) {
                        terminalLines.add("Sintaks: type <nama_file>")
                    } else {
                        val target = File(
                            WinePrefixManager.driveCDir(context, c.id),
                            if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg"
                        )
                        val content = withContext(Dispatchers.IO) {
                            if (target.exists() && target.isFile) target.readText().take(2048) else null
                        }
                        if (content != null) {
                            content.lines().forEach { terminalLines.add(it) }
                        } else {
                            terminalLines.add("Berkas tidak ditemukan: $arg")
                        }
                    }
                }
                "box64" -> {
                    box64ConfText.lines().forEach { terminalLines.add(it) }
                }
                "env", "set" -> {
                    launchEnvText.lines().forEach { terminalLines.add(it) }
                }
                "sysinfo" -> {
                    telemetry?.let { hw ->
                        terminalLines.add("Perangkat : ${hw.deviceModel} (${hw.socName})")
                        terminalLines.add("CPU Cores : ${hw.coreCount} core | ABI: ${hw.supportedAbis.joinToString()}")
                        terminalLines.add("RAM       : ${hw.availableRamMb} MB bebas / ${hw.totalRamMb} MB total")
                        terminalLines.add("GPU       : ${hw.gpu.renderer} (${hw.gpu.vulkanVersionLabel})")
                        terminalLines.add("Termal    : ${hw.thermalStatusLabel} (${hw.batteryTempCelsius}°C)")
                    } ?: terminalLines.add("Telemetri sedang dikumpulkan...")
                }
                "peinfo" -> {
                    if (arg.isBlank()) {
                        terminalLines.add("Sintaks: peinfo <nama_file.exe>")
                    } else {
                        val target = File(
                            WinePrefixManager.driveCDir(context, c.id),
                            if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg"
                        )
                        if (target.exists() && target.isFile) {
                            val res = withContext(Dispatchers.IO) {
                                PeBinaryParser.parseBytes(target.name, target.length(), target.readBytes().take(8 * 1024 * 1024).toByteArray())
                            }
                            terminalLines.add("PE Valid: ${res.isValidPe} | Arch: ${res.architecture} | API: ${res.detectedGraphicsApi}")
                            terminalLines.add("Entry: ${res.entryPointRva} | Base: ${res.imageBase} | DLL: ${res.importedDlls.take(6).joinToString()}")
                        } else {
                            terminalLines.add("File tidak ditemukan di direktori saat ini: $arg")
                        }
                    }
                }
                else -> {
                    terminalLines.add("'$verb' dievaluasi oleh Wine shell. Untuk menjalankan biner x86/x64 penuh diperlukan rootfs native Box64/Wine.")
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Obsidian950, Color(0xFF0A1428))
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Telemetry & Action Bar
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onExit,
                            modifier = Modifier.testTag("workspace_exit_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Keluar Workspace")
                        }
                        Column {
                            Text(
                                text = launchedApp?.name ?: container?.name ?: "Workspace",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${container?.screenResolution ?: "1280x720"} • ${container?.dxWrapper ?: "DXVK"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Cyan400
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimatedVisibility(visible = showHud) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TelemetryPill(label = "$currentFps FPS", accentColor = Emerald400)
                                telemetry?.let { hw ->
                                    TelemetryPill(
                                        label = "${hw.availableRamMb}M",
                                        icon = Icons.Rounded.Memory,
                                        accentColor = Cyan400
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { showHud = !showHud }) {
                            Icon(
                                imageVector = if (showHud) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "Toggle HUD",
                                tint = Cyan400
                            )
                        }
                        IconButton(
                            onClick = { showOverlay = !showOverlay },
                            modifier = Modifier.testTag("toggle_virtual_controls_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Gamepad,
                                contentDescription = "Toggle Kontrol Virtual",
                                tint = if (showOverlay) Emerald400 else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                val shareText = buildString {
                                    appendLine("=== WinCore Container Export: ${container?.name} ===")
                                    appendLine(box64ConfText)
                                    appendLine()
                                    appendLine(launchEnvText)
                                }
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Bagikan Konfigurasi Kontainer"))
                            }
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Ekspor Konfigurasi")
                        }
                    }
                }
            }

            // Window Switcher Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = activeTab == WorkspaceTab.TERMINAL,
                    onClick = { activeTab = WorkspaceTab.TERMINAL },
                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Wine CMD") }
                )
                FilterChip(
                    selected = activeTab == WorkspaceTab.EXPLORER,
                    onClick = { activeTab = WorkspaceTab.EXPLORER },
                    leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Drive C:\\") }
                )
                FilterChip(
                    selected = activeTab == WorkspaceTab.ENV_CONFIG,
                    onClick = { activeTab = WorkspaceTab.ENV_CONFIG },
                    leadingIcon = { Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Box64 & Reg") }
                )
            }

            // Desktop Content Surface + Virtual Input Overlay
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                val density = LocalDensity.current
                val areaWidthPx = with(density) { maxWidth.toPx() }
                val areaHeightPx = with(density) { maxHeight.toPx() }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = MaterialTheme.shapes.large,
                    color = Color(0xFF060B16),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    when (activeTab) {
                        WorkspaceTab.TERMINAL -> {
                            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "cmd.exe — Wine Console",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Cyan400
                                    )
                                    Text(
                                        text = "Input: $lastInputEvent",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Amber400
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyColumn(
                                    state = terminalListState,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    items(terminalLines) { line ->
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (line.startsWith("C:\\")) Emerald400 else Color(0xFFD6E4FF)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("dir", "box64", "sysinfo", "env", "cls").forEach { quickCmd ->
                                        FilterChip(
                                            selected = false,
                                            onClick = { executeCommand(quickCmd) },
                                            label = { Text(quickCmd) }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = cmdInput,
                                        onValueChange = { cmdInput = it },
                                        placeholder = { Text("Ketik perintah CMD (misal: dir, help)...") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = {
                                            executeCommand(cmdInput)
                                            cmdInput = ""
                                        }),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("workspace_cmd_input")
                                    )
                                    IconButton(
                                        onClick = {
                                            executeCommand(cmdInput)
                                            cmdInput = ""
                                        },
                                        modifier = Modifier.testTag("workspace_cmd_send")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Jalankan Perintah", tint = Cyan400)
                                    }
                                }
                            }
                        }

                        WorkspaceTab.EXPLORER -> {
                            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "C:\\${currentRelPath.replace('/', '\\')}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Cyan400,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (currentRelPath.isNotEmpty()) {
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                currentRelPath = if (currentRelPath.contains('/')) {
                                                    currentRelPath.substringBeforeLast('/')
                                                } else ""
                                                container?.let { c ->
                                                    scope.launch {
                                                        driveCEntries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath)
                                                    }
                                                }
                                            },
                                            label = { Text(".. Naik") }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(driveCEntries) { entry ->
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    if (entry.isDirectory && container != null) {
                                                        currentRelPath = entry.relativePath
                                                        scope.launch {
                                                            driveCEntries = WinePrefixManager.listDriveCEntries(context, container.id, currentRelPath)
                                                        }
                                                    } else {
                                                        activeTab = WorkspaceTab.TERMINAL
                                                        val cmd = if (entry.name.endsWith(".exe", true)) "peinfo ${entry.name}" else "type ${entry.name}"
                                                        executeCommand(cmd)
                                                    }
                                                },
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainer
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                                                    contentDescription = null,
                                                    tint = if (entry.isDirectory) Amber400 else Cyan400
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(entry.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                    Text(
                                                        text = if (entry.isDirectory) "Direktori" else formatBytes(entry.sizeBytes),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        WorkspaceTab.ENV_CONFIG -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item {
                                    ConfigBlock("box64.conf (Dynarec)", box64ConfText)
                                }
                                item {
                                    ConfigBlock("launch.env (Wine & DXVK)", launchEnvText)
                                }
                                item {
                                    ConfigBlock("user.reg (Direct3D & Audio)", regText)
                                }
                            }
                        }
                    }
                }

                // Live Interactive Virtual Controller Overlay
                if (showOverlay && controls.isNotEmpty()) {
                    val alphaVal = if (globalPrefs.highContrastHud) 0.92f else (inputProfile?.opacity ?: 0.72f)
                    controls.forEach { item ->
                        val baseSize = when (item.type) {
                            ControlElementType.DPAD,
                            ControlElementType.ANALOG_STICK,
                            ControlElementType.MOUSE_PAD -> 68.dp
                            else -> 46.dp
                        } * item.scale
                        val sizePx = with(density) { baseSize.toPx() }
                        val shape = if (item.type == ControlElementType.MOUSE_PAD ||
                            item.type == ControlElementType.TRIGGER_BUTTON ||
                            item.type == ControlElementType.KEY_BUTTON
                        ) RoundedCornerShape(12.dp) else CircleShape

                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (item.xFraction * areaWidthPx - sizePx / 2f)
                                            .roundToInt()
                                            .coerceIn(0, (areaWidthPx - sizePx).roundToInt().coerceAtLeast(0)),
                                        (item.yFraction * areaHeightPx - sizePx / 2f)
                                            .roundToInt()
                                            .coerceIn(0, (areaHeightPx - sizePx).roundToInt().coerceAtLeast(0))
                                    )
                                }
                                .size(baseSize)
                                .alpha(alphaVal)
                                .clip(shape)
                                .background(Obsidian950.copy(alpha = 0.55f))
                                .border(1.4.dp, Cyan400.copy(alpha = 0.85f), shape)
                                .pointerInput(item.id) {
                                    if (item.type == ControlElementType.MOUSE_PAD ||
                                        item.type == ControlElementType.ANALOG_STICK ||
                                        item.type == ControlElementType.DPAD
                                    ) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            cursorX = (cursorX + drag.x / areaWidthPx).coerceIn(0f, 1f)
                                            cursorY = (cursorY + drag.y / areaHeightPx).coerceIn(0f, 1f)
                                            lastInputEvent = "${item.keyBinding} (${(cursorX * 100).roundToInt()}%, ${(cursorY * 100).roundToInt()}%)"
                                        }
                                    } else {
                                        detectTapGestures(onPress = {
                                            if (globalPrefs.controllerHaptics) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            lastInputEvent = "KEY -> ${item.keyBinding}"
                                            tryAwaitRelease()
                                        })
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Cyan400
                            )
                        }
                    }

                    // Virtual desktop cursor indicator
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    (cursorX * areaWidthPx).roundToInt(),
                                    (cursorY * areaHeightPx).roundToInt()
                                )
                            }
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Emerald400)
                            .border(1.5.dp, Color.White, CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfigBlock(title: String, content: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Cyan400)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = content,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
