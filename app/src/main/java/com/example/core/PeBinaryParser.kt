package com.example.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class PeSectionInfo(
    val name: String,
    val virtualSize: Long,
    val virtualAddress: Long,
    val rawDataSize: Long,
    val rawDataPointer: Long
)

data class PeAnalysisResult(
    val fileName: String,
    val fileSizeBytes: Long,
    val isValidPe: Boolean,
    val isBatchOrScript: Boolean,
    val architecture: String,
    val subsystem: String,
    val entryPointRva: String,
    val imageBase: String,
    val isLargeAddressAware: Boolean,
    val isDll: Boolean,
    val sections: List<PeSectionInfo>,
    val importedDlls: List<String>,
    val detectedGraphicsApi: String,
    val recommendedPreset: String,
    val recommendedDxWrapper: String,
    val diagnosticNote: String
)

object PeBinaryParser {

    private const val MAX_READ_BYTES = 16 * 1024 * 1024 // Cap header/import scan at 16 MB

    suspend fun analyzeUri(context: Context, uri: Uri): PeAnalysisResult = withContext(Dispatchers.IO) {
        var fileName = "unknown.exe"
        var declaredSize = -1L

        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) declaredSize = cursor.getLong(sizeIdx)
            }
        }

        val lowerName = fileName.lowercase()
        if (lowerName.endsWith(".bat") || lowerName.endsWith(".cmd") || lowerName.endsWith(".reg")) {
            return@withContext PeAnalysisResult(
                fileName = fileName,
                fileSizeBytes = declaredSize.coerceAtLeast(0L),
                isValidPe = false,
                isBatchOrScript = true,
                architecture = "Wine Script",
                subsystem = "Console (cmd.exe)",
                entryPointRva = "N/A",
                imageBase = "N/A",
                isLargeAddressAware = false,
                isDll = false,
                sections = emptyList(),
                importedDlls = emptyList(),
                detectedGraphicsApi = "Console / CLI",
                recommendedPreset = "Balanced",
                recommendedDxWrapper = "WineD3D",
                diagnosticNote = "Skrip batch/registry Windows siap dieksekusi di konsol Wine."
            )
        }

        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            readUpTo(input, MAX_READ_BYTES)
        } ?: ByteArray(0)

        val actualSize = if (declaredSize > 0) declaredSize else bytes.size.toLong()
        parseBytes(fileName, actualSize, bytes)
    }

    fun parseBytes(fileName: String, totalSize: Long, bytes: ByteArray): PeAnalysisResult {
        if (bytes.size < 64 || bytes[0] != 'M'.code.toByte() || bytes[1] != 'Z'.code.toByte()) {
            return invalidResult(fileName, totalSize, "Header DOS 'MZ' tidak ditemukan. Bukan biner Windows PE valid.")
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val peOffset = buf.getInt(0x3C)
        if (peOffset < 0 || peOffset + 24 > bytes.size) {
            return invalidResult(fileName, totalSize, "Offset header PE tidak valid atau terpotong.")
        }

        val sig0 = bytes[peOffset].toInt() and 0xFF
        val sig1 = bytes[peOffset + 1].toInt() and 0xFF
        val sig2 = bytes[peOffset + 2].toInt() and 0xFF
        val sig3 = bytes[peOffset + 3].toInt() and 0xFF
        if (sig0 != 'P'.code || sig1 != 'E'.code || sig2 != 0 || sig3 != 0) {
            return invalidResult(fileName, totalSize, "Signature 'PE\\0\\0' tidak ditemukan (kemungkinan DOS 16-bit atau format lain).")
        }

        val coffOffset = peOffset + 4
        val machine = buf.getShort(coffOffset).toInt() and 0xFFFF
        val numberOfSections = (buf.getShort(coffOffset + 2).toInt() and 0xFFFF).coerceAtMost(96)
        val sizeOfOptionalHeader = buf.getShort(coffOffset + 16).toInt() and 0xFFFF
        val characteristics = buf.getShort(coffOffset + 18).toInt() and 0xFFFF

        val isDll = (characteristics and 0x2000) != 0
        val isLargeAddressAware = (characteristics and 0x0020) != 0

        val architecture = when (machine) {
            0x014C -> "x86 (32-bit)"
            0x8664 -> "x64 (64-bit)"
            0xAA64 -> "ARM64"
            0x01C4 -> "ARMv7"
            else -> "0x${machine.toString(16).uppercase()}"
        }

        val optOffset = coffOffset + 20
        if (optOffset + 24 > bytes.size) {
            return invalidResult(fileName, totalSize, "Optional Header PE terpotong.")
        }

        val magic = buf.getShort(optOffset).toInt() and 0xFFFF
        val isPe64 = magic == 0x020B
        val entryPointRva = buf.getInt(optOffset + 16).toLong() and 0xFFFFFFFFL

        val imageBaseLong: Long
        val subsystemCode: Int
        val importDirRva: Long
        val importDirSize: Long

        if (isPe64 && optOffset + 120 <= bytes.size) {
            imageBaseLong = buf.getLong(optOffset + 24)
            subsystemCode = buf.getShort(optOffset + 68).toInt() and 0xFFFF
            // DataDirectory[1] = Import Table at offset 112 + 8 = 120
            if (optOffset + 128 <= bytes.size) {
                importDirRva = buf.getInt(optOffset + 120).toLong() and 0xFFFFFFFFL
                importDirSize = buf.getInt(optOffset + 124).toLong() and 0xFFFFFFFFL
            } else {
                importDirRva = 0L
                importDirSize = 0L
            }
        } else if (!isPe64 && optOffset + 104 <= bytes.size) {
            imageBaseLong = buf.getInt(optOffset + 28).toLong() and 0xFFFFFFFFL
            subsystemCode = buf.getShort(optOffset + 68).toInt() and 0xFFFF
            // DataDirectory[1] = Import Table at offset 96 + 8 = 104
            if (optOffset + 112 <= bytes.size) {
                importDirRva = buf.getInt(optOffset + 104).toLong() and 0xFFFFFFFFL
                importDirSize = buf.getInt(optOffset + 108).toLong() and 0xFFFFFFFFL
            } else {
                importDirRva = 0L
                importDirSize = 0L
            }
        } else {
            imageBaseLong = 0L
            subsystemCode = 0
            importDirRva = 0L
            importDirSize = 0L
        }

        val subsystem = when (subsystemCode) {
            2 -> "Windows GUI"
            3 -> "Windows Console"
            9 -> "Windows CE GUI"
            10 -> "EFI Application"
            else -> "Subsystem #$subsystemCode"
        }

        val sectionsOffset = optOffset + sizeOfOptionalHeader
        val sections = mutableListOf<PeSectionInfo>()
        for (i in 0 until numberOfSections) {
            val secStart = sectionsOffset + i * 40
            if (secStart + 40 > bytes.size) break
            val nameBytes = bytes.copyOfRange(secStart, secStart + 8)
            val secName = String(nameBytes, Charsets.US_ASCII).trim('\u0000')
            val vSize = buf.getInt(secStart + 8).toLong() and 0xFFFFFFFFL
            val vAddr = buf.getInt(secStart + 12).toLong() and 0xFFFFFFFFL
            val rawSize = buf.getInt(secStart + 16).toLong() and 0xFFFFFFFFL
            val rawPtr = buf.getInt(secStart + 20).toLong() and 0xFFFFFFFFL
            sections.add(PeSectionInfo(secName, vSize, vAddr, rawSize, rawPtr))
        }

        val importedDlls = extractImportedDlls(bytes, buf, sections, importDirRva, importDirSize)
        val dllLower = importedDlls.map { it.lowercase() }

        val graphicsApi = when {
            dllLower.any { it.contains("d3d12") } -> "Direct3D 12"
            dllLower.any { it.contains("d3d11") || it.contains("dxgi") } -> "Direct3D 11"
            dllLower.any { it.contains("d3d10") } -> "Direct3D 10"
            dllLower.any { it.contains("d3d9") } -> "Direct3D 9"
            dllLower.any { it.contains("d3d8") || it.contains("ddraw") } -> "Direct3D 8 / DirectDraw"
            dllLower.any { it.contains("vulkan-1") } -> "Vulkan Native"
            dllLower.any { it.contains("opengl32") } -> "OpenGL"
            dllLower.any { it.contains("gdi32") || it.contains("user32") } -> "Win32 GDI / UI"
            else -> "Console / Native"
        }

        val recDxWrapper = when {
            graphicsApi.contains("Direct3D 12") -> "VKD3D-Proton 2.13"
            graphicsApi.contains("Direct3D 11") || graphicsApi.contains("Direct3D 10") ||
                graphicsApi.contains("Direct3D 9") -> "DXVK 2.4.1"
            else -> "WineD3D"
        }

        val recPreset = when {
            graphicsApi.startsWith("Direct3D") || graphicsApi.contains("Vulkan") -> "Performance"
            else -> "Balanced"
        }

        val archTip = if (machine == 0x014C) {
            "Biner 32-bit membutuhkan mode WoW64 / Box86+Box64."
        } else {
            "Biner 64-bit siap dijalankan dengan Box64 Dynarec."
        }

        return PeAnalysisResult(
            fileName = fileName,
            fileSizeBytes = totalSize,
            isValidPe = true,
            isBatchOrScript = false,
            architecture = architecture,
            subsystem = subsystem,
            entryPointRva = "0x${entryPointRva.toString(16).uppercase()}",
            imageBase = "0x${imageBaseLong.toULong().toString(16).uppercase()}",
            isLargeAddressAware = isLargeAddressAware,
            isDll = isDll,
            sections = sections,
            importedDlls = importedDlls,
            detectedGraphicsApi = graphicsApi,
            recommendedPreset = recPreset,
            recommendedDxWrapper = recDxWrapper,
            diagnosticNote = "$archTip Terdeteksi API grafis $graphicsApi dengan ${importedDlls.size} dependensi DLL."
        )
    }

    private fun extractImportedDlls(
        bytes: ByteArray,
        buf: ByteBuffer,
        sections: List<PeSectionInfo>,
        importRva: Long,
        importSize: Long
    ): List<String> {
        if (importRva == 0L || importSize == 0L) return emptyList()
        val tableOffset = rvaToFileOffset(importRva, sections) ?: return emptyList()
        val dlls = LinkedHashSet<String>()
        var cursor = tableOffset
        var guard = 0
        while (cursor + 20 <= bytes.size && guard < 128) {
            val originalFirstThunk = buf.getInt(cursor).toLong() and 0xFFFFFFFFL
            val nameRva = buf.getInt(cursor + 12).toLong() and 0xFFFFFFFFL
            val firstThunk = buf.getInt(cursor + 16).toLong() and 0xFFFFFFFFL
            if (originalFirstThunk == 0L && nameRva == 0L && firstThunk == 0L) break

            val nameOffset = rvaToFileOffset(nameRva, sections)
            if (nameOffset != null && nameOffset < bytes.size) {
                val dllName = readCString(bytes, nameOffset, 128)
                if (dllName.isNotBlank()) dlls.add(dllName)
            }
            cursor += 20
            guard++
        }
        return dlls.toList()
    }

    private fun rvaToFileOffset(rva: Long, sections: List<PeSectionInfo>): Int? {
        for (sec in sections) {
            val span = maxOf(sec.virtualSize, sec.rawDataSize)
            if (rva >= sec.virtualAddress && rva < sec.virtualAddress + span) {
                val delta = rva - sec.virtualAddress
                val offset = sec.rawDataPointer + delta
                if (offset in 0L until Int.MAX_VALUE) return offset.toInt()
            }
        }
        return null
    }

    private fun readCString(bytes: ByteArray, offset: Int, maxLen: Int): String {
        val sb = StringBuilder()
        var idx = offset
        while (idx < bytes.size && sb.length < maxLen) {
            val b = bytes[idx].toInt() and 0xFF
            if (b == 0) break
            if (b in 32..126) sb.append(b.toChar())
            idx++
        }
        return sb.toString()
    }

    private fun readUpTo(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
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

    private fun invalidResult(fileName: String, size: Long, note: String) = PeAnalysisResult(
        fileName = fileName,
        fileSizeBytes = size,
        isValidPe = false,
        isBatchOrScript = false,
        architecture = "Tidak Dikenal",
        subsystem = "N/A",
        entryPointRva = "N/A",
        imageBase = "N/A",
        isLargeAddressAware = false,
        isDll = false,
        sections = emptyList(),
        importedDlls = emptyList(),
        detectedGraphicsApi = "Tidak Terdeteksi",
        recommendedPreset = "Balanced",
        recommendedDxWrapper = "WineD3D",
        diagnosticNote = note
    )
}
