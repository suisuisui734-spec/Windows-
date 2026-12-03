package com.example.data

import android.content.Context
import com.example.core.HardwareProbe
import com.example.core.WinePrefixManager
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class WinCoreRepository(
    private val context: Context,
    private val database: WinCoreDatabase
) {
    private val containerDao = database.containerDao()
    private val appDao = database.windowsAppDao()
    private val profileDao = database.inputProfileDao()

    val containers: Flow<List<ContainerEntity>> = containerDao.observeAll()
    val windowsApps: Flow<List<WindowsAppEntity>> = appDao.observeAll()
    val inputProfiles: Flow<List<InputProfileEntity>> = profileDao.observeAll()

    fun observeContainer(id: Long): Flow<ContainerEntity?> = containerDao.observeById(id)
    fun observeAppsForContainer(containerId: Long): Flow<List<WindowsAppEntity>> =
        appDao.observeByContainer(containerId)

    suspend fun initializeDefaultsIfEmpty() {
        val existingProfiles = profileDao.count()
        var firstProfileId = 1L
        if (existingProfiles == 0) {
            firstProfileId = profileDao.insert(defaultGamepadProfile())
            profileDao.insert(defaultRtsProfile())
            profileDao.insert(defaultFpsProfile())
        }

        if (containerDao.count() == 0) {
            val telemetry = HardwareProbe.collectTelemetry(context)
            val coreMask = HardwareProbe.buildDefaultCoreAffinityMask(telemetry.coreCount)
            val vram = ((telemetry.totalRamMb / 4).coerceIn(1024L, 4096L)).toInt()

            val gamingContainer = ContainerEntity(
                name = "Win11 x64 — Gaming Boost",
                wineVersion = "Wine 9.2 (WoW64)",
                screenResolution = "1280x720",
                graphicsDriver = telemetry.gpu.recommendedDriver,
                dxWrapper = telemetry.gpu.recommendedDxWrapper,
                audioDriver = "PulseAudio",
                box64Preset = "Performance",
                box64SafeFlags = 1,
                box64FastNan = true,
                box64FastRound = true,
                box64BigBlock = 3,
                box64StrongMem = 0,
                box64CallRet = true,
                esyncEnabled = true,
                fsyncEnabled = true,
                dxvkAsync = true,
                cpuAffinityMask = coreMask,
                videoMemoryMb = vram,
                startupSelection = "Aggressive",
                showFpsHud = true,
                inputProfileId = firstProfileId
            )
            val id1 = containerDao.insert(gamingContainer)
            WinePrefixManager.ensureAndSyncPrefix(context, gamingContainer.copy(id = id1))

            val desktopContainer = ContainerEntity(
                name = "Win10 WoW64 — Desktop & Tools",
                wineVersion = "Wine 9.0 (Stable)",
                screenResolution = "1600x900",
                graphicsDriver = "VirGL (OpenGL ES)",
                dxWrapper = "WineD3D",
                audioDriver = "PulseAudio",
                box64Preset = "Stability",
                box64SafeFlags = 2,
                box64FastNan = false,
                box64FastRound = false,
                box64BigBlock = 1,
                box64StrongMem = 1,
                box64CallRet = true,
                esyncEnabled = true,
                fsyncEnabled = false,
                dxvkAsync = false,
                cpuAffinityMask = coreMask,
                videoMemoryMb = 1024,
                startupSelection = "Essential",
                showFpsHud = false,
                inputProfileId = firstProfileId + 1
            )
            val id2 = containerDao.insert(desktopContainer)
            WinePrefixManager.ensureAndSyncPrefix(context, desktopContainer.copy(id = id2))

            // Register bundled playable x86-32 PE32 games from C:\Program Files\Games\
            val gamesDir = java.io.File(WinePrefixManager.driveCDir(context, id1), "Program Files/Games")
            com.example.emu.BundledPcGames.allGames.forEach { spec ->
                val exeFile = java.io.File(gamesDir, spec.fileName)
                if (exeFile.exists()) {
                    val analysis = com.example.core.PeBinaryParser.parseBytes(
                        fileName = spec.fileName,
                        totalSize = exeFile.length(),
                        bytes = exeFile.readBytes()
                    )
                    appDao.insert(
                        WindowsAppEntity(
                            containerId = id1,
                            name = spec.title,
                            exeFileName = spec.fileName,
                            sourceUri = "",
                            localExePath = exeFile.absolutePath,
                            architecture = analysis.architecture,
                            subsystem = analysis.subsystem,
                            graphicsApi = analysis.detectedGraphicsApi,
                            importedDllsCsv = analysis.importedDlls.joinToString(","),
                            fileSizeBytes = exeFile.length(),
                            recommendedPreset = analysis.recommendedPreset,
                            notes = "${spec.genre} — ${spec.controlsHint}"
                        )
                    )
                }
            }
        }
    }

    suspend fun saveContainer(container: ContainerEntity): Long {
        val savedId = if (container.id == 0L) {
            containerDao.insert(container)
        } else {
            containerDao.update(container)
            container.id
        }
        WinePrefixManager.ensureAndSyncPrefix(context, container.copy(id = savedId))
        return savedId
    }

    suspend fun cloneContainer(source: ContainerEntity): Long {
        val copy = source.copy(
            id = 0L,
            name = "${source.name} (Salinan)",
            lastLaunchedAt = 0L,
            createdAt = System.currentTimeMillis()
        )
        val newId = containerDao.insert(copy)
        WinePrefixManager.ensureAndSyncPrefix(context, copy.copy(id = newId))
        return newId
    }

    suspend fun deleteContainer(container: ContainerEntity) {
        containerDao.delete(container)
        WinePrefixManager.deletePrefix(context, container.id)
    }

    suspend fun markContainerLaunched(containerId: Long) {
        containerDao.updateLastLaunched(containerId, System.currentTimeMillis())
    }

    suspend fun getContainerById(id: Long): ContainerEntity? = containerDao.getById(id)

    suspend fun addWindowsApp(app: WindowsAppEntity): Long = appDao.insert(app)

    suspend fun deleteWindowsApp(app: WindowsAppEntity) = appDao.delete(app)

    suspend fun markAppRun(appId: Long) = appDao.updateLastRun(appId, System.currentTimeMillis())

    suspend fun getAppById(appId: Long): WindowsAppEntity? = appDao.getById(appId)

    suspend fun saveInputProfile(profile: InputProfileEntity): Long {
        return if (profile.id == 0L) {
            profileDao.insert(profile)
        } else {
            profileDao.update(profile)
            profile.id
        }
    }

    suspend fun deleteInputProfile(profile: InputProfileEntity) {
        profileDao.delete(profile)
    }

    suspend fun getInputProfileById(id: Long): InputProfileEntity? = profileDao.getById(id)

    companion object {
        private val json = Json { encodeDefaults = true }

        fun encodeControls(items: List<VirtualControlItem>): String = json.encodeToString(items)

        fun decodeControls(raw: String): List<VirtualControlItem> {
            return try {
                json.decodeFromString(raw)
            } catch (_: Throwable) {
                emptyList()
            }
        }

        private fun defaultGamepadProfile(): InputProfileEntity {
            val controls = listOf(
                VirtualControlItem("dpad", "D-PAD", ControlElementType.DPAD, "WASD", 0.14f, 0.62f, 1.15f),
                VirtualControlItem("l1", "LB", ControlElementType.TRIGGER_BUTTON, "Q", 0.12f, 0.24f, 0.95f),
                VirtualControlItem("l2", "LT", ControlElementType.TRIGGER_BUTTON, "SHIFT", 0.24f, 0.24f, 0.95f),
                VirtualControlItem("r1", "RB", ControlElementType.TRIGGER_BUTTON, "E", 0.88f, 0.24f, 0.95f),
                VirtualControlItem("r2", "RT", ControlElementType.TRIGGER_BUTTON, "MOUSE_L", 0.76f, 0.24f, 0.95f),
                VirtualControlItem("btn_y", "Y", ControlElementType.ACTION_BUTTON, "I", 0.84f, 0.50f, 1.0f),
                VirtualControlItem("btn_x", "X", ControlElementType.ACTION_BUTTON, "R", 0.76f, 0.62f, 1.0f),
                VirtualControlItem("btn_b", "B", ControlElementType.ACTION_BUTTON, "ESC", 0.92f, 0.62f, 1.0f),
                VirtualControlItem("btn_a", "A", ControlElementType.ACTION_BUTTON, "SPACE", 0.84f, 0.74f, 1.0f),
                VirtualControlItem("start", "START", ControlElementType.KEY_BUTTON, "ENTER", 0.50f, 0.86f, 0.9f)
            )
            return InputProfileEntity(
                name = "Gamepad Pro (XInput)",
                layoutType = "Gamepad Classic",
                controlsJson = encodeControls(controls),
                opacity = 0.74f
            )
        }

        private fun defaultRtsProfile(): InputProfileEntity {
            val controls = listOf(
                VirtualControlItem("pad", "TRACKPAD", ControlElementType.MOUSE_PAD, "MOUSE", 0.22f, 0.65f, 1.25f),
                VirtualControlItem("lclick", "L-CLK", ControlElementType.ACTION_BUTTON, "MOUSE_L", 0.78f, 0.72f, 1.05f),
                VirtualControlItem("rclick", "R-CLK", ControlElementType.ACTION_BUTTON, "MOUSE_R", 0.90f, 0.62f, 1.05f),
                VirtualControlItem("ctrl", "CTRL", ControlElementType.KEY_BUTTON, "CTRL", 0.12f, 0.28f, 0.9f),
                VirtualControlItem("shift", "SHIFT", ControlElementType.KEY_BUTTON, "SHIFT", 0.24f, 0.28f, 0.9f),
                VirtualControlItem("tab", "TAB", ControlElementType.KEY_BUTTON, "TAB", 0.88f, 0.28f, 0.9f)
            )
            return InputProfileEntity(
                name = "RTS Mouse & Hotkeys",
                layoutType = "RTS / Mouse",
                controlsJson = encodeControls(controls),
                opacity = 0.68f
            )
        }

        private fun defaultFpsProfile(): InputProfileEntity {
            val controls = listOf(
                VirtualControlItem("stick_l", "MOVE", ControlElementType.ANALOG_STICK, "WASD", 0.16f, 0.64f, 1.2f),
                VirtualControlItem("pad_aim", "AIM", ControlElementType.MOUSE_PAD, "MOUSE", 0.78f, 0.56f, 1.25f),
                VirtualControlItem("fire", "FIRE", ControlElementType.ACTION_BUTTON, "MOUSE_L", 0.88f, 0.34f, 1.1f),
                VirtualControlItem("jump", "JUMP", ControlElementType.ACTION_BUTTON, "SPACE", 0.90f, 0.78f, 1.0f),
                VirtualControlItem("reload", "R", ControlElementType.KEY_BUTTON, "R", 0.70f, 0.78f, 0.9f),
                VirtualControlItem("crouch", "C", ControlElementType.KEY_BUTTON, "C", 0.16f, 0.28f, 0.9f)
            )
            return InputProfileEntity(
                name = "FPS Dual-Control",
                layoutType = "FPS / Action",
                controlsJson = encodeControls(controls),
                opacity = 0.70f
            )
        }
    }
}
