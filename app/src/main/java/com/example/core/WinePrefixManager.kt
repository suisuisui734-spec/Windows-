package com.example.core

import android.content.Context
import android.net.Uri
import com.example.data.ContainerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PrefixFileEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long
)

object WinePrefixManager {

    private fun rootDir(context: Context): File =
        File(context.filesDir, "containers").apply { if (!exists()) mkdirs() }

    fun containerDir(context: Context, containerId: Long): File =
        File(rootDir(context), "container_$containerId")

    fun driveCDir(context: Context, containerId: Long): File =
        File(containerDir(context, containerId), "drive_c")

    suspend fun ensureAndSyncPrefix(context: Context, container: ContainerEntity) =
        withContext(Dispatchers.IO) {
            val base = containerDir(context, container.id)
            val driveC = File(base, "drive_c")
            val dirs = listOf(
                File(driveC, "windows/system32"),
                File(driveC, "windows/syswow64"),
                File(driveC, "Program Files/WinCore"),
                File(driveC, "Program Files/Imported"),
                File(driveC, "Program Files/Games"),
                File(driveC, "Program Files (x86)"),
                File(driveC, "Program Files (x86)/Steam/steamapps/common"),
                File(driveC, "users/xuser/Desktop"),
                File(driveC, "users/xuser/Documents"),
                File(driveC, "users/xuser/AppData/Local")
            )
            dirs.forEach { if (!it.exists()) it.mkdirs() }

            // Write genuine Box64 configuration file
            File(base, "box64.conf").writeText(buildBox64Config(container))

            // Write genuine Wine environment manifest
            File(base, "launch.env").writeText(buildEnvironmentManifest(container))

            // Write Wine user.reg & system.reg snapshots
            File(base, "user.reg").writeText(buildUserRegistry(container))
            File(base, "system.reg").writeText(buildSystemRegistry(container))

            // Write genuine compiled x86-32 PE32 games into C:\Program Files\Games\
            val gamesDir = File(driveC, "Program Files/Games")
            com.example.emu.BundledPcGames.allGames.forEach { spec ->
                val exeFile = File(gamesDir, spec.fileName)
                if (!exeFile.exists()) {
                    exeFile.writeBytes(spec.builder())
                }
            }

            // Seed a diagnostic batch script in C:\Program Files\WinCore\diag.bat if absent
            val diagBat = File(driveC, "Program Files/WinCore/diag.bat")
            if (!diagBat.exists()) {
                diagBat.writeText(
                    """
                    @echo off
                    echo === WinCore Container Diagnostics ===
                    echo Container: ${container.name}
                    echo Resolution: ${container.screenResolution}
                    echo Graphics: ${container.graphicsDriver} + ${container.dxWrapper}
                    echo Box64 Preset: ${container.box64Preset}
                    """.trimIndent()
                )
            }
        }

    suspend fun deletePrefix(context: Context, containerId: Long) = withContext(Dispatchers.IO) {
        val dir = containerDir(context, containerId)
        if (dir.exists()) dir.deleteRecursively()
    }

    suspend fun copyExecutableToContainer(
        context: Context,
        containerId: Long,
        uri: Uri,
        fileName: String
    ): String? = withContext(Dispatchers.IO) {
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val destDir = File(driveCDir(context, containerId), "Program Files/Imported")
        if (!destDir.exists()) destDir.mkdirs()
        val destFile = File(destDir, safeName)
        return@withContext try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            destFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    data class FolderImportResult(
        val gameDirPath: String,
        val exeLocalPath: String,
        val copiedFilesCount: Int,
        val copiedBytes: Long
    )

    suspend fun importGameFolderToContainer(
        context: Context,
        containerId: Long,
        scanResult: SteamFolderScanResult,
        selectedExeRelativePath: String,
        maxTotalCopyBytes: Long = 512L * 1024L * 1024L,
        onProgress: (copiedCount: Int, totalCount: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): FolderImportResult = withContext(Dispatchers.IO) {
        val safeFolder = scanResult.folderName.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "SteamGame" }
        val steamCommonDir = File(driveCDir(context, containerId), "Program Files (x86)/Steam/steamapps/common")
        val targetGameDir = File(steamCommonDir, safeFolder)
        if (!targetGameDir.exists()) targetGameDir.mkdirs()

        var copiedCount = 0
        var copiedBytes = 0L
        val totalFiles = scanResult.allFiles.size

        // Prioritize selected .exe, .dll, config/text, and smaller data files first
        val sortedFiles = scanResult.allFiles.sortedWith(
            compareBy<ScannedTreeFile> { file ->
                val low = file.name.lowercase()
                when {
                    file.relativePath == selectedExeRelativePath -> 0
                    low.endsWith(".dll") || low == "steam_appid.txt" -> 1
                    low.endsWith(".exe") || low.endsWith(".ini") || low.endsWith(".cfg") || low.endsWith(".json") -> 2
                    else -> 3
                }
            }.thenBy { it.sizeBytes }
        )

        val resolver = context.contentResolver
        for (entry in sortedFiles) {
            val cleanRel = entry.relativePath.trim('/').replace("..", "")
            if (cleanRel.isEmpty()) continue
            val isCritical = entry.relativePath == selectedExeRelativePath ||
                entry.name.endsWith(".dll", true) ||
                entry.name.equals("steam_appid.txt", true)

            if (!isCritical && copiedBytes + entry.sizeBytes > maxTotalCopyBytes) {
                continue
            }

            val destFile = File(targetGameDir, cleanRel)
            destFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            try {
                resolver.openInputStream(entry.documentUri)?.use { input ->
                    destFile.outputStream().use { output ->
                        val n = input.copyTo(output, bufferSize = 32768)
                        copiedBytes += n
                    }
                }
                copiedCount++
                onProgress(copiedCount, totalFiles, entry.name)
            } catch (_: Throwable) {
            }
        }

        val exeRelClean = selectedExeRelativePath.trim('/').replace("..", "")
        val localExe = File(targetGameDir, exeRelClean).absolutePath
        FolderImportResult(
            gameDirPath = targetGameDir.absolutePath,
            exeLocalPath = localExe,
            copiedFilesCount = copiedCount,
            copiedBytes = copiedBytes
        )
    }

    suspend fun getContainerDiskUsageBytes(context: Context, containerId: Long): Long =
        withContext(Dispatchers.IO) {
            val dir = containerDir(context, containerId)
            if (!dir.exists()) return@withContext 0L
            dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }

    suspend fun listDriveCEntries(
        context: Context,
        containerId: Long,
        relativePath: String
    ): List<PrefixFileEntry> = withContext(Dispatchers.IO) {
        val root = driveCDir(context, containerId)
        val cleanRel = relativePath.trim('/').replace("..", "")
        val target = if (cleanRel.isEmpty()) root else File(root, cleanRel)
        if (!target.exists() || !target.isDirectory) return@withContext emptyList()
        target.listFiles()?.map { file ->
            val rel = file.relativeTo(root).path
            PrefixFileEntry(
                name = file.name,
                relativePath = rel,
                isDirectory = file.isDirectory,
                sizeBytes = if (file.isFile) file.length() else 0L,
                lastModified = file.lastModified()
            )
        }?.sortedWith(compareBy<PrefixFileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
            ?: emptyList()
    }

    suspend fun readContainerConfigFile(
        context: Context,
        containerId: Long,
        fileName: String
    ): String = withContext(Dispatchers.IO) {
        val file = File(containerDir(context, containerId), fileName)
        if (file.exists() && file.isFile) file.readText() else "File tidak ditemukan."
    }

    fun buildBox64Config(container: ContainerEntity): String {
        val activeCores = parseAffinityCores(container.cpuAffinityMask)
        return buildString {
            appendLine("# WinCore Box64 Dynamic Recompiler Configuration")
            appendLine("BOX64_DYNAREC=1")
            appendLine("BOX64_DYNAREC_BIGBLOCK=${container.box64BigBlock}")
            appendLine("BOX64_DYNAREC_STRONGMEM=${container.box64StrongMem}")
            appendLine("BOX64_DYNAREC_SAFEFLAGS=${container.box64SafeFlags}")
            appendLine("BOX64_DYNAREC_FASTNAN=${if (container.box64FastNan) 1 else 0}")
            appendLine("BOX64_DYNAREC_FASTROUND=${if (container.box64FastRound) 1 else 0}")
            appendLine("BOX64_DYNAREC_CALLRET=${if (container.box64CallRet) 1 else 0}")
            appendLine("BOX64_DYNAREC_BLEEDING_EDGE=0")
            appendLine("BOX64_LOG=1")
            appendLine("BOX64_MAXCPU=${activeCores.size.coerceAtLeast(1)}")
        }
    }

    fun buildEnvironmentManifest(container: ContainerEntity): String {
        val resParts = container.screenResolution.split("x")
        val width = resParts.getOrNull(0) ?: "1280"
        val height = resParts.getOrNull(1) ?: "720"
        return buildString {
            appendLine("# WinCore Runtime Environment")
            appendLine("WINECORE_CONTAINER=${container.name}")
            appendLine("WINE_VERSION=${container.wineVersion}")
            appendLine("WINEPREFIX=/data/user/0/com.aistudio.wincore.vmxpkq/files/containers/container_${container.id}")
            appendLine("WINEARCH=win64")
            appendLine("WINEDEBUG=-all")
            appendLine("WINEESYNC=${if (container.esyncEnabled) 1 else 0}")
            appendLine("WINEFSYNC=${if (container.fsyncEnabled) 1 else 0}")
            appendLine("DISPLAY=:0")
            appendLine("WINECORE_RESOLUTION=${width}x${height}")
            appendLine("GRAPHICS_DRIVER=${container.graphicsDriver}")
            appendLine("DX_WRAPPER=${container.dxWrapper}")
            appendLine("DXVK_ASYNC=${if (container.dxvkAsync) 1 else 0}")
            appendLine("DXVK_HUD=${if (container.showFpsHud) "fps,memory,gpuload,api" else "0"}")
            appendLine("MESA_VK_WSI_PRESENT_MODE=mailbox")
            appendLine("AUDIO_DRIVER=${container.audioDriver}")
            appendLine("VRAM_MB=${container.videoMemoryMb}")
            appendLine("TASKSET_MASK=0x${container.cpuAffinityMask}")
            appendLine("STARTUP_MODE=${container.startupSelection}")
        }
    }

    private fun buildUserRegistry(container: ContainerEntity): String {
        val vramBytesHex = (container.videoMemoryMb.toLong() * 1024L * 1024L).toString(16)
        return buildString {
            appendLine("WINE REGISTRY Version 2")
            appendLine(";; WinCore Generated User Registry")
            appendLine()
            appendLine("[Software\\\\Wine\\\\Direct3D]")
            appendLine("\"VideoMemorySize\"=\"${container.videoMemoryMb}\"")
            appendLine("\"csmt\"=dword:00000001")
            appendLine("\"renderer\"=\"${if (container.dxWrapper.contains("WineD3D")) "gl" else "vulkan"}\"")
            appendLine("\"MaxVersionGL\"=dword:00040006")
            appendLine()
            appendLine("[Software\\\\Wine\\\\Drivers]")
            appendLine("\"Audio\"=\"${if (container.audioDriver == "ALSA") "alsa" else "pulse"}\"")
            appendLine()
            appendLine("[Software\\\\Wine\\\\Explorer\\\\Desktops]")
            appendLine("\"Default\"=\"${container.screenResolution}\"")
            appendLine(";; VRAM Hex Hint: 0x$vramBytesHex")
        }
    }

    private fun buildSystemRegistry(container: ContainerEntity): String {
        return buildString {
            appendLine("WINE REGISTRY Version 2")
            appendLine(";; WinCore Generated System Registry")
            appendLine()
            appendLine("[System\\\\CurrentControlSet\\\\Control\\\\Session Manager\\\\Environment]")
            appendLine("\"PROCESSOR_ARCHITECTURE\"=\"AMD64\"")
            appendLine("\"WINECORE_RUNTIME\"=\"${container.wineVersion}\"")
            appendLine("\"NUMBER_OF_PROCESSORS\"=\"${parseAffinityCores(container.cpuAffinityMask).size}\"")
        }
    }

    fun parseAffinityCores(hexMask: String): List<Int> {
        val value = hexMask.toLongOrNull(16) ?: 0xF0L
        val cores = mutableListOf<Int>()
        for (i in 0 until 16) {
            if ((value and (1L shl i)) != 0L) cores.add(i)
        }
        return if (cores.isEmpty()) listOf(0, 1, 2, 3) else cores
    }
}
