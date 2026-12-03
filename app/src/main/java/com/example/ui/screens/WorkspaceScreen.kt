package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.view.Choreographer
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material.icons.rounded.DeveloperBoard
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import com.example.emu.BundledPcGames
import com.example.emu.PeLoadResult
import com.example.emu.Win32Runtime
import com.example.emu.X86CpuEngine
import com.example.ui.components.TelemetryPill
import com.example.ui.components.formatBytes
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.Rose400
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private enum class WorkspaceTab { DISPLAY, TERMINAL, EXPLORER, CPU_INFO }

private fun mapBindingToVk(binding: String): Int = when (binding.uppercase()) {
    "SPACE" -> 0x20
    "ENTER" -> 0x0D
    "ESC" -> 0x1B
    "SHIFT" -> 0x10
    "CTRL" -> 0x11
    "TAB" -> 0x09
    "LEFT" -> 0x25
    "UP" -> 0x26
    "RIGHT" -> 0x27
    "DOWN" -> 0x28
    "A" -> 0x41
    "C" -> 0x43
    "D" -> 0x44
    "E" -> 0x45
    "F" -> 0x46
    "I" -> 0x49
    "Q" -> 0x51
    "R" -> 0x52
    "S" -> 0x53
    "W" -> 0x57
    else -> 0x20
}

private fun mapBindingToXInputMask(binding: String): Int = when (binding.uppercase()) {
    "SPACE" -> 0x1000 // XINPUT_GAMEPAD_A
    "ESC" -> 0x2000   // XINPUT_GAMEPAD_B
    "R" -> 0x4000     // XINPUT_GAMEPAD_X
    "I" -> 0x8000     // XINPUT_GAMEPAD_Y
    "Q" -> 0x0100     // XINPUT_GAMEPAD_LEFT_SHOULDER
    "E" -> 0x0200     // XINPUT_GAMEPAD_RIGHT_SHOULDER
    "ENTER" -> 0x0010 // XINPUT_GAMEPAD_START
    else -> 0
}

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
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(WorkspaceTab.DISPLAY) }
    var showOverlay by remember { mutableStateOf(true) }
    var showHud by remember(container?.showFpsHud, globalPrefs.globalTelemetryHud) {
        mutableStateOf((container?.showFpsHud ?: true) && globalPrefs.globalTelemetryHud)
    }

    // Real x86-32 + Win32 Execution Runtime
    var runtime by remember { mutableStateOf<Win32Runtime?>(null) }
    var cpuJob by remember { mutableStateOf<Job?>(null) }
    var runningProcessName by remember { mutableStateOf<String?>(null) }
    var runtimeErrorBanner by remember { mutableStateOf<String?>(null) }
    var fbTick by remember { mutableLongStateOf(0L) }
    var mipsRate by remember { mutableFloatStateOf(0f) }
    var totalInstructions by remember { mutableLongStateOf(0L) }
    var currentEipHex by remember { mutableStateOf("0x00000000") }
    var cpuRegsSnapshot by remember { mutableStateOf(IntArray(8)) }
    var apiTraceSnapshot by remember { mutableStateOf<List<String>>(emptyList()) }
    var messageBoxPopup by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun stopRunningProcess() {
        cpuJob?.cancel()
        cpuJob = null
        runningProcessName = null
    }

    DisposableEffect(Unit) {
        onDispose {
            cpuJob?.cancel()
        }
    }

    BackHandler {
        stopRunningProcess()
        onExit()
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

    var cursorX by remember { mutableFloatStateOf(0.5f) }
    var cursorY by remember { mutableFloatStateOf(0.45f) }
    var lastInputEvent by remember { mutableStateOf("Siap") }

    var currentRelPath by remember { mutableStateOf("Program Files/Games") }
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

    fun launchPeBytes(exeName: String, bytes: ByteArray, gameWorkingDir: File? = null) {
        stopRunningProcess()
        runtimeErrorBanner = null
        val rt = Win32Runtime(640, 480)
        when (val res = rt.loadPe32(exeName, bytes, gameWorkingDir)) {
            is PeLoadResult.Unsupported -> {
                runtimeErrorBanner = res.reason
                terminalLines.add("[ERROR] ${res.reason}")
                activeTab = WorkspaceTab.DISPLAY
            }
            is PeLoadResult.Ready -> {
                runtime = rt
                runningProcessName = res.title
                activeTab = WorkspaceTab.DISPLAY
                terminalLines.add(
                    "[EXEC] Memuat $exeName @ ImageBase=0x${res.imageBase.toUInt().toString(16).uppercase()}, " +
                        "Entry=0x${res.entryPoint.toUInt().toString(16).uppercase()}, IAT=${res.importedFunctionsCount} API"
                )
                cpuJob = scope.launch(Dispatchers.Default) {
                    var lastReportTime = System.nanoTime()
                    var lastInstCount = 0L
                    while (isActive && !rt.cpu.halted) {
                        rt.cpu.stepBatch(32_000)

                        val outLines = rt.consumeConsoleLines()
                        val msgBox = rt.lastMessageBox
                        if (msgBox != null) rt.lastMessageBox = null

                        val now = System.nanoTime()
                        val dtNs = now - lastReportTime
                        val curInst = rt.cpu.instructionsExecuted
                        val mips = if (dtNs > 250_000_000L) {
                            val calc = ((curInst - lastInstCount) / (dtNs / 1_000_000_000f)) / 1_000_000f
                            lastReportTime = now
                            lastInstCount = curInst
                            calc
                        } else null

                        val gen = rt.frameGeneration
                        val eipVal = rt.cpu.eip
                        val regsSnap = rt.cpu.regs.copyOf()
                        val traceSnap = rt.apiCallLog.toList()

                        withContext(Dispatchers.Main) {
                            fbTick = gen
                            totalInstructions = curInst
                            currentEipHex = "0x${eipVal.toUInt().toString(16).uppercase().padStart(8, '0')}"
                            cpuRegsSnapshot = regsSnap
                            apiTraceSnapshot = traceSnap
                            if (mips != null) mipsRate = mips
                            if (outLines.isNotEmpty()) terminalLines.addAll(outLines)
                            if (msgBox != null) messageBoxPopup = msgBox
                        }

                        delay(16L)
                    }
                    withContext(Dispatchers.Main) {
                        val fault = rt.cpu.faultReason
                        if (fault != null) {
                            runtimeErrorBanner = fault
                            terminalLines.add("[CPU FAULT] $fault")
                        } else {
                            terminalLines.add("[EXIT] $exeName selesai dengan kode ${rt.cpu.exitCode}")
                        }
                        runningProcessName = null
                    }
                }
            }
        }
    }

    fun launchExeFile(file: File) {
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                if (file.exists() && file.isFile) file.readBytes() else null
            }
            if (bytes != null) launchPeBytes(file.name, bytes, file.parentFile)
            else runtimeErrorBanner = "File tidak ditemukan: ${file.name}"
        }
    }

    fun launchWindowsApp(app: WindowsAppEntity) {
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                val localFile = if (app.localExePath.isNotBlank()) File(app.localExePath) else null
                when {
                    localFile != null && localFile.exists() -> localFile.readBytes()
                    app.sourceUri.isNotBlank() -> {
                        try {
                            context.contentResolver.openInputStream(Uri.parse(app.sourceUri))?.use { it.readBytes() }
                        } catch (_: Throwable) {
                            null
                        }
                    }
                    else -> null
                }
            }
            if (bytes != null) {
                val workDir = app.gameDirPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                    ?: app.localExePath.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
                launchPeBytes(app.exeFileName, bytes, workDir)
            } else {
                runtimeErrorBanner = "Tidak dapat membaca biner '${app.exeFileName}'. Pastikan file tersedia atau salin ke C:\\."
            }
        }
    }

    LaunchedEffect(container?.id, launchedApp?.id) {
        if (container != null) {
            WinePrefixManager.ensureAndSyncPrefix(context, container)
            driveCEntries = WinePrefixManager.listDriveCEntries(context, container.id, currentRelPath)
            box64ConfText = WinePrefixManager.readContainerConfigFile(context, container.id, "box64.conf")
            launchEnvText = WinePrefixManager.readContainerConfigFile(context, container.id, "launch.env")
            regText = WinePrefixManager.readContainerConfigFile(context, container.id, "user.reg")

            if (terminalLines.isEmpty()) {
                terminalLines.add("WinCore x86-32/Win32 Runtime [Prefix: ${container.wineVersion}]")
                terminalLines.add("Pipeline: ${container.graphicsDriver} | ${container.dxWrapper} | Box64=${container.box64Preset}")
                terminalLines.add("Ketik 'CyberBreak.exe', 'StarViper.exe', 'PlasmaBench.exe', atau 'help'.")
            }

            if (launchedApp != null && runningProcessName == null) {
                launchWindowsApp(launchedApp)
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
            when {
                verb == "help" -> {
                    terminalLines.add("Perintah tersedia:")
                    terminalLines.add("  <nama>.exe / start <file.exe> - Jalankan aplikasi/game Win32 x86")
                    terminalLines.add("  dir              - Lihat isi folder C:\\ saat ini")
                    terminalLines.add("  cd <folder>      - Pindah direktori (atau 'cd ..')")
                    terminalLines.add("  mkdir <nama>     - Buat folder di drive_c")
                    terminalLines.add("  type <file>      - Baca file teks")
                    terminalLines.add("  peinfo <file>    - Analisis header PE32/PE32+")
                    terminalLines.add("  box64 / env / sysinfo / cls")
                }
                verb == "cls" || verb == "clear" -> terminalLines.clear()
                verb == "stop" -> {
                    stopRunningProcess()
                    terminalLines.add("Proses dihentikan.")
                }
                verb == "start" || verb.endsWith(".exe") -> {
                    val targetName = if (verb == "start") arg else parts[0]
                    val driveC = WinePrefixManager.driveCDir(context, c.id)
                    val candidates = listOf(
                        File(driveC, if (currentRelPath.isEmpty()) targetName else "$currentRelPath/$targetName"),
                        File(driveC, "Program Files/Games/$targetName"),
                        File(driveC, "Program Files/Imported/$targetName")
                    )
                    val found = candidates.firstOrNull { it.exists() && it.isFile }
                    if (found != null) {
                        launchExeFile(found)
                    } else {
                        terminalLines.add("File tidak ditemukan: $targetName")
                    }
                }
                verb == "dir" || verb == "ls" -> {
                    val entries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath)
                    driveCEntries = entries
                    entries.forEach { entry ->
                        val tag = if (entry.isDirectory) "<DIR>" else formatBytes(entry.sizeBytes).padStart(8)
                        terminalLines.add("  $tag  ${entry.name}")
                    }
                }
                verb == "cd" -> {
                    if (arg.isEmpty() || arg == "\\") currentRelPath = ""
                    else if (arg == "..") {
                        currentRelPath = if (currentRelPath.contains('/')) currentRelPath.substringBeforeLast('/') else ""
                    } else {
                        val candidate = if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg"
                        val targetDir = File(WinePrefixManager.driveCDir(context, c.id), candidate)
                        if (targetDir.exists() && targetDir.isDirectory) currentRelPath = candidate.trim('/')
                        else terminalLines.add("Direktori tidak ditemukan: $arg")
                    }
                    driveCEntries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath)
                }
                verb == "mkdir" -> if (arg.isNotBlank()) {
                    val target = File(WinePrefixManager.driveCDir(context, c.id), if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg")
                    withContext(Dispatchers.IO) { target.mkdirs() }
                    driveCEntries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath)
                    terminalLines.add("Direktori '$arg' dibuat.")
                }
                verb == "type" || verb == "cat" -> {
                    val target = File(WinePrefixManager.driveCDir(context, c.id), if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg")
                    val content = withContext(Dispatchers.IO) { if (target.exists() && target.isFile) target.readText().take(2048) else null }
                    content?.lines()?.forEach { terminalLines.add(it) } ?: terminalLines.add("File tidak ditemukan: $arg")
                }
                verb == "box64" -> box64ConfText.lines().forEach { terminalLines.add(it) }
                verb == "env" || verb == "set" -> launchEnvText.lines().forEach { terminalLines.add(it) }
                verb == "sysinfo" -> telemetry?.let { hw ->
                    terminalLines.add("SoC: ${hw.socName} | Core: ${hw.coreCount} | RAM Bebas: ${hw.availableRamMb} MB")
                    terminalLines.add("GPU: ${hw.gpu.renderer} (${hw.gpu.vulkanVersionLabel})")
                }
                verb == "peinfo" -> {
                    val target = File(WinePrefixManager.driveCDir(context, c.id), if (currentRelPath.isEmpty()) arg else "$currentRelPath/$arg")
                    if (target.exists() && target.isFile) {
                        val res = withContext(Dispatchers.IO) {
                            PeBinaryParser.parseBytes(target.name, target.length(), target.readBytes().take(8 * 1024 * 1024).toByteArray())
                        }
                        terminalLines.add("PE Valid: ${res.isValidPe} | ${res.architecture} | ${res.detectedGraphicsApi}")
                        terminalLines.add("Entry: ${res.entryPointRva} | DLL: ${res.importedDlls.joinToString()}")
                    } else terminalLines.add("File tidak ditemukan: $arg")
                }
                else -> terminalLines.add("Perintah '$verb' tidak dikenal. Ketik 'help'.")
            }
        }
    }

    if (messageBoxPopup != null) {
        val (caption, msg) = messageBoxPopup!!
        AlertDialog(
            onDismissRequest = { messageBoxPopup = null },
            title = { Text(caption.ifBlank { "Win32 MessageBox" }) },
            text = { Text(msg) },
            confirmButton = {
                Button(onClick = { messageBoxPopup = null }) { Text("OK") }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Obsidian950, Color(0xFF0A1428))))
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Telemetry & Control Bar
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = {
                                stopRunningProcess()
                                onExit()
                            },
                            modifier = Modifier.testTag("workspace_exit_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Keluar Workspace")
                        }
                        Column {
                            Text(
                                text = runningProcessName ?: runtime?.windowTitle ?: container?.name ?: "WinCore Desktop",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (runningProcessName != null) {
                                    "x86 VM Aktif • ${String.format("%.2f", mipsRate)} MIPS • EIP $currentEipHex"
                                } else {
                                    "${container?.screenResolution ?: "640x480"} • ${container?.dxWrapper ?: "GDI/DXVK"}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (runningProcessName != null) Emerald400 else Cyan400,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimatedVisibility(visible = showHud) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TelemetryPill(label = "$currentFps FPS", accentColor = Emerald400)
                                telemetry?.let { hw ->
                                    TelemetryPill(label = "${hw.availableRamMb}M", accentColor = Cyan400)
                                }
                            }
                        }
                        if (runningProcessName != null) {
                            IconButton(
                                onClick = { stopRunningProcess() },
                                modifier = Modifier.testTag("stop_process_button")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = "Hentikan Proses", tint = Rose400)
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
                                val shareText = "=== WinCore Config: ${container?.name} ===\n$box64ConfText\n$launchEnvText"
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Bagikan Konfigurasi"))
                            }
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Ekspor Konfigurasi")
                        }
                    }
                }
            }

            // Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = activeTab == WorkspaceTab.DISPLAY,
                    onClick = { activeTab = WorkspaceTab.DISPLAY },
                    leadingIcon = { Icon(Icons.Rounded.DesktopWindows, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Layar PC") }
                )
                FilterChip(
                    selected = activeTab == WorkspaceTab.TERMINAL,
                    onClick = { activeTab = WorkspaceTab.TERMINAL },
                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("CMD") }
                )
                FilterChip(
                    selected = activeTab == WorkspaceTab.EXPLORER,
                    onClick = { activeTab = WorkspaceTab.EXPLORER },
                    leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Drive C:") }
                )
                FilterChip(
                    selected = activeTab == WorkspaceTab.CPU_INFO,
                    onClick = { activeTab = WorkspaceTab.CPU_INFO },
                    leadingIcon = { Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("CPU/Env") }
                )
            }

            // Main Surface + Floating Controller Overlay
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
                        WorkspaceTab.DISPLAY -> {
                            DisplayViewportContent(
                                runtime = runtime,
                                fbTick = fbTick,
                                runningProcessName = runningProcessName,
                                errorBanner = runtimeErrorBanner,
                                containerId = container?.id ?: 1L,
                                onLaunchBundledGame = { spec ->
                                    val cId = container?.id ?: 1L
                                    val file = File(WinePrefixManager.driveCDir(context, cId), "Program Files/Games/${spec.fileName}")
                                    if (file.exists()) launchExeFile(file)
                                    else launchPeBytes(spec.fileName, spec.builder())
                                },
                                onStopProcess = { stopRunningProcess() },
                                onDismissError = { runtimeErrorBanner = null }
                            )
                        }

                        WorkspaceTab.TERMINAL -> {
                            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("cmd.exe — Win32 Console", style = MaterialTheme.typography.labelMedium, color = Cyan400)
                                    Text("Input: $lastInputEvent", style = MaterialTheme.typography.labelSmall, color = Amber400)
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                LazyColumn(
                                    state = terminalListState,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    items(terminalLines) { line ->
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (line.startsWith("C:\\") || line.startsWith("[EXEC]")) Emerald400 else Color(0xFFD6E4FF)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("CyberBreak.exe", "StarViper.exe", "PlasmaBench.exe", "dir", "sysinfo").forEach { q ->
                                        FilterChip(selected = false, onClick = { executeCommand(q) }, label = { Text(q) })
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
                                        placeholder = { Text("Perintah atau nama .exe...") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = {
                                            executeCommand(cmdInput); cmdInput = ""
                                        }),
                                        modifier = Modifier.weight(1f).testTag("workspace_cmd_input")
                                    )
                                    IconButton(
                                        onClick = { executeCommand(cmdInput); cmdInput = "" },
                                        modifier = Modifier.testTag("workspace_cmd_send")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Kirim", tint = Cyan400)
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
                                                currentRelPath = if (currentRelPath.contains('/')) currentRelPath.substringBeforeLast('/') else ""
                                                container?.let { c ->
                                                    scope.launch { driveCEntries = WinePrefixManager.listDriveCEntries(context, c.id, currentRelPath) }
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
                                        val isExe = !entry.isDirectory && entry.name.endsWith(".exe", true)
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    if (entry.isDirectory && container != null) {
                                                        currentRelPath = entry.relativePath
                                                        scope.launch {
                                                            driveCEntries = WinePrefixManager.listDriveCEntries(context, container.id, currentRelPath)
                                                        }
                                                    } else if (isExe && container != null) {
                                                        val file = File(WinePrefixManager.driveCDir(context, container.id), entry.relativePath)
                                                        launchExeFile(file)
                                                    } else {
                                                        activeTab = WorkspaceTab.TERMINAL
                                                        executeCommand("type ${entry.name}")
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
                                                    imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                                                    contentDescription = null,
                                                    tint = if (entry.isDirectory) Amber400 else if (isExe) Emerald400 else Cyan400
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(entry.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                                    Text(
                                                        text = if (entry.isDirectory) "Direktori" else formatBytes(entry.sizeBytes),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (isExe) {
                                                    TelemetryPill(label = "Jalankan", icon = Icons.Rounded.PlayArrow, accentColor = Emerald400)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        WorkspaceTab.CPU_INFO -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item {
                                    ConfigBlock(
                                        "Status CPU x86-32 VM (${totalInstructions} instruksi | ${String.format("%.2f", mipsRate)} MIPS)",
                                        buildString {
                                            val names = listOf("EAX", "ECX", "EDX", "EBX", "ESP", "EBP", "ESI", "EDI")
                                            names.forEachIndexed { i, n ->
                                                append("$n=0x${cpuRegsSnapshot[i].toUInt().toString(16).uppercase().padStart(8, '0')}  ")
                                                if (i % 2 == 1) appendLine()
                                            }
                                            appendLine("EIP=$currentEipHex")
                                            if (apiTraceSnapshot.isNotEmpty()) {
                                                appendLine()
                                                appendLine("Win32 API Terpanggil:")
                                                appendLine(apiTraceSnapshot.takeLast(12).joinToString(" -> "))
                                            }
                                        }
                                    )
                                }
                                item { ConfigBlock("box64.conf (Dynarec)", box64ConfText) }
                                item { ConfigBlock("launch.env (Wine & DXVK)", launchEnvText) }
                                item { ConfigBlock("user.reg (Direct3D & Audio)", regText) }
                            }
                        }
                    }
                }

                // Live Interactive Virtual Controller Overlay feeding real Win32 GetAsyncKeyState & WM_KEY*!
                if (showOverlay && controls.isNotEmpty() && activeTab == WorkspaceTab.DISPLAY) {
                    val alphaVal = if (globalPrefs.highContrastHud) 0.92f else (inputProfile?.opacity ?: 0.72f)
                    controls.forEach { item ->
                        val baseSize = when (item.type) {
                            ControlElementType.DPAD,
                            ControlElementType.ANALOG_STICK,
                            ControlElementType.MOUSE_PAD -> 72.dp
                            else -> 48.dp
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
                                .background(Obsidian950.copy(alpha = 0.58f))
                                .border(1.4.dp, Cyan400.copy(alpha = 0.85f), shape)
                                .pointerInput(item.id, runtime) {
                                    if (item.type == ControlElementType.DPAD ||
                                        item.type == ControlElementType.ANALOG_STICK
                                    ) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val downChange = event.changes.firstOrNull { it.pressed }
                                                if (downChange != null) {
                                                    val dx = downChange.position.x - sizePx / 2f
                                                    val dy = downChange.position.y - sizePx / 2f
                                                    val goLeft = dx < -sizePx * 0.12f
                                                    val goRight = dx > sizePx * 0.12f
                                                    val goUp = dy < -sizePx * 0.12f
                                                    val goDown = dy > sizePx * 0.12f
                                                    runtime?.setKeyState(0x25, goLeft)
                                                    runtime?.setKeyState(0x41, goLeft)
                                                    runtime?.setKeyState(0x27, goRight)
                                                    runtime?.setKeyState(0x44, goRight)
                                                    runtime?.setKeyState(0x26, goUp)
                                                    runtime?.setKeyState(0x57, goUp)
                                                    runtime?.setKeyState(0x28, goDown)
                                                    runtime?.setKeyState(0x53, goDown)
                                                    runtime?.setXInputButton(0x0001, goUp)
                                                    runtime?.setXInputButton(0x0002, goDown)
                                                    runtime?.setXInputButton(0x0004, goLeft)
                                                    runtime?.setXInputButton(0x0008, goRight)
                                                    lastInputEvent = when {
                                                        goLeft -> "D-PAD KIRI"
                                                        goRight -> "D-PAD KANAN"
                                                        goUp -> "D-PAD ATAS"
                                                        goDown -> "D-PAD BAWAH"
                                                        else -> "D-PAD TENGAH"
                                                    }
                                                    downChange.consume()
                                                } else {
                                                    listOf(0x25, 0x26, 0x27, 0x28, 0x41, 0x44, 0x53, 0x57).forEach {
                                                        runtime?.setKeyState(it, false)
                                                    }
                                                    listOf(0x0001, 0x0002, 0x0004, 0x0008).forEach {
                                                        runtime?.setXInputButton(it, false)
                                                    }
                                                }
                                            }
                                        }
                                    } else if (item.type == ControlElementType.MOUSE_PAD) {
                                        detectDragGestures { change, drag ->
                                            change.consume()
                                            cursorX = (cursorX + drag.x / areaWidthPx).coerceIn(0f, 1f)
                                            cursorY = (cursorY + drag.y / areaHeightPx).coerceIn(0f, 1f)
                                            runtime?.setMousePosition(cursorX, cursorY)
                                            lastInputEvent = "MOUSE (${(cursorX * 640).roundToInt()}, ${(cursorY * 480).roundToInt()})"
                                        }
                                    } else {
                                        detectTapGestures(onPress = {
                                            if (globalPrefs.controllerHaptics) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            if (item.keyBinding == "MOUSE_L") {
                                                runtime?.postMouseButton(left = true, down = true)
                                                lastInputEvent = "CLICK KIRI"
                                                tryAwaitRelease()
                                                runtime?.postMouseButton(left = true, down = false)
                                            } else if (item.keyBinding == "MOUSE_R") {
                                                runtime?.postMouseButton(left = false, down = true)
                                                lastInputEvent = "CLICK KANAN"
                                                tryAwaitRelease()
                                                runtime?.postMouseButton(left = false, down = false)
                                            } else {
                                                val vk = mapBindingToVk(item.keyBinding)
                                                val xMask = mapBindingToXInputMask(item.keyBinding)
                                                runtime?.setKeyState(vk, true)
                                                if (xMask != 0) runtime?.setXInputButton(xMask, true)
                                                lastInputEvent = "KEY -> ${item.keyBinding}"
                                                tryAwaitRelease()
                                                runtime?.setKeyState(vk, false)
                                                if (xMask != 0) runtime?.setXInputButton(xMask, false)
                                            }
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
                }
            }
        }
    }
}

@Composable
private fun DisplayViewportContent(
    runtime: Win32Runtime?,
    fbTick: Long,
    runningProcessName: String?,
    errorBanner: String?,
    containerId: Long,
    onLaunchBundledGame: (com.example.emu.BundledGameSpec) -> Unit,
    onStopProcess: () -> Unit,
    onDismissError: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (errorBanner != null) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                shape = MaterialTheme.shapes.medium,
                color = Rose400.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, Rose400.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = Amber400)
                    Text(
                        text = errorBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = onDismissError) { Text("Tutup") }
                }
            }
        }

        if (runtime != null && runningProcessName != null) {
            // Live Win32 Framebuffer Output
            val bitmap = remember(runtime, fbTick) {
                runtime.framebuffer.asImageBitmap()
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Layar Output $runningProcessName",
                    filterQuality = FilterQuality.None,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.5.dp, Cyan400.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Gunakan D-Pad kiri & tombol A/B kanan (atau ketuk layar)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = onStopProcess,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Rose400)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tutup Game")
                }
            }
        } else {
            // Windows Desktop Launcher Grid
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = Cyan400.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Cyan400.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.DeveloperBoard, contentDescription = null, tint = Cyan400, modifier = Modifier.size(28.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Desktop Virtual WinCore (Kontainer #$containerId)", style = MaterialTheme.typography.titleSmall, color = Cyan400)
                                Text(
                                    "Pilih game PC x86-32 di bawah untuk langsung dieksekusi di CPU x86 & Win32 GDI engine, atau buka Drive C: untuk memilih .EXE.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                items(BundledPcGames.allGames) { spec ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(spec.title, style = MaterialTheme.typography.titleMedium)
                                Text(spec.genre, style = MaterialTheme.typography.labelSmall, color = Cyan400)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(spec.controlsHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Button(
                                onClick = { onLaunchBundledGame(spec) },
                                modifier = Modifier.testTag("launch_bundled_${spec.fileName}")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Mainkan")
                            }
                        }
                    }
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
