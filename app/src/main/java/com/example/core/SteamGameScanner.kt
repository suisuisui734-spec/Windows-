package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

enum class CompatibilityTier {
    BUILTIN_VM_READY,
    NEEDS_NATIVE_BOX64_DXVK
}

data class ScannedTreeFile(
    val relativePath: String,
    val name: String,
    val documentUri: Uri,
    val mimeType: String,
    val sizeBytes: Long
)

data class SteamFolderScanResult(
    val treeUri: Uri,
    val folderName: String,
    val totalFiles: Int,
    val totalSizeBytes: Long,
    val steamAppId: String?,
    val hasSteamApi: Boolean,
    val detectedEngine: String,
    val candidateExes: List<ScannedTreeFile>,
    val primaryExe: ScannedTreeFile?,
    val primaryPeAnalysis: PeAnalysisResult?,
    val allFiles: List<ScannedTreeFile>,
    val compatibilityTier: CompatibilityTier,
    val compatibilitySummary: String
)

object SteamGameScanner {

    private val IGNORED_EXE_PATTERNS = listOf(
        "unitycrashhandler",
        "crashreport",
        "unins",
        "uninstall",
        "vcredist",
        "vc_redist",
        "dxsetup",
        "dotnetfx",
        "ndp4",
        "ue4prereq",
        "ueprereq"
    )

    suspend fun scanFolder(context: Context, treeUri: Uri): SteamFolderScanResult =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)

            var folderName = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "PC_Game" }
            resolver.query(
                rootDocUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) folderName = n
                }
            }

            val collected = ArrayList<ScannedTreeFile>()
            val queue = ArrayDeque<Pair<String, String>>() // (docId, relPath)
            queue.add(rootDocId to "")

            var scannedDirs = 0
            while (queue.isNotEmpty() && collected.size < 4000 && scannedDirs < 350) {
                val (dirId, relPrefix) = queue.removeFirst()
                scannedDirs++
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
                resolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext() && collected.size < 4000) {
                        val childId = cursor.getString(0) ?: continue
                        val name = cursor.getString(1) ?: continue
                        val mime = cursor.getString(2) ?: ""
                        val size = if (!cursor.isNull(3)) cursor.getLong(3) else 0L
                        val relPath = if (relPrefix.isEmpty()) name else "$relPrefix/$name"

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(childId to relPath)
                        } else {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            collected.add(
                                ScannedTreeFile(
                                    relativePath = relPath,
                                    name = name,
                                    documentUri = docUri,
                                    mimeType = mime,
                                    sizeBytes = size
                                )
                            )
                        }
                    }
                }
            }

            val totalSize = collected.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            val lowerNames = collected.map { it.name.lowercase() }

            // Check steam_appid.txt
            val appIdFile = collected.firstOrNull { it.name.equals("steam_appid.txt", ignoreCase = true) }
            val steamAppId = appIdFile?.let { file ->
                try {
                    resolver.openInputStream(file.documentUri)?.bufferedReader()?.use {
                        it.readText().trim().lines().firstOrNull()?.trim()?.take(16)
                    }?.takeIf { it.isNotBlank() }
                } catch (_: Throwable) {
                    null
                }
            }

            val hasSteamApi = lowerNames.any { it.startsWith("steam_api") && it.endsWith(".dll") }

            val candidateExes = collected
                .filter { it.name.endsWith(".exe", ignoreCase = true) }
                .sortedWith(
                    compareBy<ScannedTreeFile> { file ->
                        val low = file.name.lowercase()
                        when {
                            IGNORED_EXE_PATTERNS.any { low.contains(it) } -> 3
                            file.relativePath.contains('/') -> 2
                            else -> 0
                        }
                    }.thenByDescending { it.sizeBytes }
                )

            val primaryExe = candidateExes.firstOrNull()
            val primaryPe = primaryExe?.let { exe ->
                try {
                    val bytes = resolver.openInputStream(exe.documentUri)?.use { input ->
                        readUpTo(input, 16 * 1024 * 1024)
                    } ?: ByteArray(0)
                    PeBinaryParser.parseBytes(exe.name, exe.sizeBytes.coerceAtLeast(bytes.size.toLong()), bytes)
                } catch (_: Throwable) {
                    null
                }
            }

            val detectedEngine = detectGameEngine(collected, primaryPe)
            val is32BitVmCompatible = primaryPe != null &&
                primaryPe.isValidPe &&
                primaryPe.architecture.contains("32-bit") &&
                !primaryPe.detectedGraphicsApi.contains("Direct3D 11") &&
                !primaryPe.detectedGraphicsApi.contains("Direct3D 12") &&
                !primaryPe.detectedGraphicsApi.contains("Direct3D 10") &&
                !primaryPe.detectedGraphicsApi.contains("Direct3D 9") &&
                !detectedEngine.contains("Unity") &&
                !detectedEngine.contains("Unreal")

            val compatibilityTier = if (is32BitVmCompatible) {
                CompatibilityTier.BUILTIN_VM_READY
            } else {
                CompatibilityTier.NEEDS_NATIVE_BOX64_DXVK
            }

            val summary = when {
                primaryExe == null ->
                    "Tidak ada file .exe ditemukan di folder '$folderName'. Pastikan Anda memilih folder instalasi game PC yang benar."
                compatibilityTier == CompatibilityTier.BUILTIN_VM_READY ->
                    "Game x86 (32-bit) terdeteksi (${primaryPe?.detectedGraphicsApi}). Siap dijalankan langsung di Engine x86-32 + Win32 WinCore bersama seluruh aset & DLL folder ini."
                else ->
                    "Terdeteksi game PC ($detectedEngine • ${primaryPe?.architecture ?: "PE"} • ${primaryPe?.detectedGraphicsApi ?: "DirectX"}). Folder game akan dipasang ke C:\\Program Files (x86)\\Steam\\steamapps\\common\\$folderName dengan profil Box64 + DXVK, namun eksekusi grafis ${primaryPe?.detectedGraphicsApi ?: "Direct3D"}/x64 penuh membutuhkan rootfs Wine+Box64+DXVK native."
            }

            SteamFolderScanResult(
                treeUri = treeUri,
                folderName = folderName,
                totalFiles = collected.size,
                totalSizeBytes = totalSize,
                steamAppId = steamAppId,
                hasSteamApi = hasSteamApi,
                detectedEngine = detectedEngine,
                candidateExes = candidateExes,
                primaryExe = primaryExe,
                primaryPeAnalysis = primaryPe,
                allFiles = collected,
                compatibilityTier = compatibilityTier,
                compatibilitySummary = summary
            )
        }

    fun analyzeLocalGameDirectory(gameDir: File, fallbackExeName: String): PeAnalysisResult? {
        if (!gameDir.exists() || !gameDir.isDirectory) return null
        val exe = File(gameDir, fallbackExeName).takeIf { it.exists() && it.isFile } ?: return null
        val bytes = exe.inputStream().use { readUpTo(it, 16 * 1024 * 1024) }
        return PeBinaryParser.parseBytes(exe.name, exe.length(), bytes)
    }

    private fun detectGameEngine(files: List<ScannedTreeFile>, pe: PeAnalysisResult?): String {
        val names = files.map { it.name.lowercase() }
        val dlls = pe?.importedDlls?.map { it.lowercase() } ?: emptyList()
        return when {
            names.any { it == "unityplayer.dll" || it.endsWith("_data") } ||
                files.any { it.relativePath.contains("_Data/", ignoreCase = true) } -> "Unity Engine"
            names.any { it.startsWith("ue4") || it.startsWith("ue5") || it.contains("unreal") } ||
                files.any { it.relativePath.contains("Engine/Binaries", ignoreCase = true) } -> "Unreal Engine"
            names.any { it.endsWith(".pck") && it.contains("godot") } ||
                names.any { it == "project.godot" } -> "Godot Engine"
            names.any { it == "data.win" } -> "GameMaker Studio"
            names.any { it == "nw.dll" || it.startsWith("rgss") || it == "rpg_rt.exe" } -> "RPG Maker"
            names.any { it == "tier0.dll" || it == "vstdlib.dll" } -> "Valve Source Engine"
            dlls.any { it.contains("sdl2") } || names.any { it == "sdl2.dll" } -> "SDL2 / Native C++"
            dlls.any { it.contains("d3d12") || it.contains("d3d11") || it.contains("d3d9") } ->
                pe?.detectedGraphicsApi ?: "DirectX Native"
            else -> pe?.detectedGraphicsApi ?: "Win32 / Native"
        }
    }

    private fun readUpTo(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buffer.size, maxBytes - total)
            val read = input.read(buffer, 0, toRead)
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}
