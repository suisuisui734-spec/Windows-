package com.example.emu

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.sin

sealed class PeLoadResult {
    data class Ready(
        val title: String,
        val entryPoint: Int,
        val imageBase: Int,
        val importedFunctionsCount: Int
    ) : PeLoadResult()

    data class Unsupported(val reason: String) : PeLoadResult()
}

data class Win32EventMessage(
    val msg: Int,
    val wParam: Int,
    val lParam: Int
)

/**
 * Win32 PE32 Loader & High-Level API Emulation Runtime.
 * Bridges x86-32 machine code IAT calls (KERNEL32, USER32, GDI32, WINMM, XINPUT, STEAM_API, MSVCRT)
 * and local companion PE32 DLLs to an Android Bitmap/Canvas framebuffer, real game-folder File I/O,
 * XInput/keyboard input state table, and AudioTrack.
 */
class Win32Runtime(
    val width: Int = 640,
    val height: Int = 480
) {
    val memory = VirtualMemory()
    lateinit var cpu: X86CpuEngine
        private set

    val framebuffer: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val fbCanvas = Canvas(framebuffer)
    private val paint = Paint().apply {
        isAntiAlias = false
        typeface = Typeface.MONOSPACE
        textSize = 16f
    }

    @Volatile
    var frameGeneration: Long = 0L
        private set

    @Volatile
    var windowTitle: String = "Win32 Desktop"

    @Volatile
    var lastMessageBox: Pair<String, String>? = null

    @Volatile
    var cursorX: Int = width / 2

    @Volatile
    var cursorY: Int = height / 2

    @Volatile
    var xinputButtonsMask: Int = 0
        private set

    @Volatile
    var xinputPacketNumber: Int = 1
        private set

    private var workingDir: File? = null
    private var loadedExeName: String = "app.exe"
    private val keyStates = ConcurrentHashMap<Int, Boolean>()
    private val messageQueue = ConcurrentLinkedQueue<Win32EventMessage>()
    private val consoleOutput = ArrayList<String>()

    private val thunkMap = HashMap<Int, Pair<String, String>>()
    private var nextDynamicThunkIndex = 0x2000
    private val loadedModules = HashMap<String, LoadedModule>() // upper name -> info
    private var nextDllBase = 0x18000000

    private val brushes = HashMap<Int, Int>() // handle -> ARGB color
    private val pens = HashMap<Int, Int>() // handle -> ARGB color
    private val dibSections = HashMap<Int, DibSurface>() // handle -> DibSurface
    private val hdcSelectedBitmap = HashMap<Int, Int>() // hdc -> bitmap handle
    private val hdcSelectedPen = HashMap<Int, Int>()
    private val hdcPenPos = HashMap<Int, Pair<Int, Int>>()
    private val hdcTextColor = HashMap<Int, Int>()
    private val hdcBkColor = HashMap<Int, Int>()
    private val hdcBkMode = HashMap<Int, Int>() // 1 = TRANSPARENT, 2 = OPAQUE

    private val openFiles = HashMap<Int, RandomAccessFile>()
    private val openFileSizes = HashMap<Int, Long>()
    private val findHandles = HashMap<Int, Pair<List<File>, Int>>()
    private val tlsSlots = HashMap<Int, Int>()
    private var nextTlsIndex = 1

    private var nextHandle = 0x1000
    private var mainHdc = 0x0001
    private var wndProcAddr = 0
    private var lastError = 0
    private var startTimeMs = System.currentTimeMillis()
    private var rngState = 0x12345678
    private var pixelBufferScratch = IntArray(0)

    data class DibSurface(
        val width: Int,
        val height: Int,
        val bitsAddr: Int,
        val topDown: Boolean
    )

    private data class LoadedModule(
        val name: String,
        val baseAddress: Int,
        val exports: Map<String, Int>
    )

    val apiCallLog = ArrayList<String>()

    fun setKeyState(vkCode: Int, pressed: Boolean) {
        keyStates[vkCode] = pressed
        messageQueue.add(
            Win32EventMessage(
                msg = if (pressed) 0x0100 else 0x0101,
                wParam = vkCode,
                lParam = 0
            )
        )
    }

    fun setXInputButton(maskBit: Int, pressed: Boolean) {
        xinputButtonsMask = if (pressed) {
            xinputButtonsMask or maskBit
        } else {
            xinputButtonsMask and maskBit.inv()
        }
        xinputPacketNumber++
    }

    fun setMousePosition(normX: Float, normY: Float) {
        cursorX = (normX * width).toInt().coerceIn(0, width - 1)
        cursorY = (normY * height).toInt().coerceIn(0, height - 1)
        val lParam = (cursorY shl 16) or (cursorX and 0xFFFF)
        messageQueue.add(Win32EventMessage(0x0200, 0, lParam))
    }

    fun postMouseButton(left: Boolean, down: Boolean) {
        val msg = when {
            left && down -> 0x0201
            left && !down -> 0x0202
            !left && down -> 0x0204
            else -> 0x0205
        }
        val lParam = (cursorY shl 16) or (cursorX and 0xFFFF)
        messageQueue.add(Win32EventMessage(msg, if (left) 1 else 2, lParam))
    }

    fun consumeConsoleLines(): List<String> {
        synchronized(consoleOutput) {
            if (consoleOutput.isEmpty()) return emptyList()
            val copy = consoleOutput.toList()
            consoleOutput.clear()
            return copy
        }
    }

    fun loadPe32(fileName: String, bytes: ByteArray, gameWorkingDir: File? = null): PeLoadResult {
        workingDir = gameWorkingDir
        loadedExeName = fileName
        if (bytes.size < 128 || bytes[0] != 'M'.code.toByte() || bytes[1] != 'Z'.code.toByte()) {
            return PeLoadResult.Unsupported("Berkas '$fileName' bukan biner Windows PE yang valid.")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val peOff = buf.getInt(0x3C)
        if (peOff < 0 || peOff + 24 > bytes.size ||
            bytes[peOff] != 'P'.code.toByte() || bytes[peOff + 1] != 'E'.code.toByte()
        ) {
            return PeLoadResult.Unsupported("Header PE\\0\\0 tidak ditemukan pada '$fileName'.")
        }

        val coffOff = peOff + 4
        val machine = buf.getShort(coffOff).toInt() and 0xFFFF
        if (machine == 0x8664) {
            return PeLoadResult.Unsupported(
                "'$fileName' adalah biner x64 (64-bit). Engine VM bawaan mendukung biner x86 (32-bit) Win32/GDI; biner x64 & DirectX 9-12 memerlukan rootfs Box64+Wine+DXVK native."
            )
        }
        if (machine != 0x014C) {
            return PeLoadResult.Unsupported("Arsitektur mesin 0x${machine.toString(16)} belum didukung.")
        }

        val numSections = (buf.getShort(coffOff + 2).toInt() and 0xFFFF).coerceAtMost(96)
        val optSize = buf.getShort(coffOff + 16).toInt() and 0xFFFF
        val optOff = coffOff + 20
        val magic = buf.getShort(optOff).toInt() and 0xFFFF
        if (magic != 0x010B) {
            return PeLoadResult.Unsupported("Hanya PE32 (0x10B) yang didukung untuk eksekusi langsung.")
        }

        val entryRva = buf.getInt(optOff + 16)
        val imageBase = buf.getInt(optOff + 28)
        val sizeOfHeaders = buf.getInt(optOff + 60)

        val importRva = if (optOff + 108 <= bytes.size) buf.getInt(optOff + 104) else 0
        val importSize = if (optOff + 112 <= bytes.size) buf.getInt(optOff + 108) else 0

        // Copy PE headers into imageBase
        memory.writeBytes(imageBase, bytes, 0, minOf(sizeOfHeaders, bytes.size))

        // Map sections
        val secOff = optOff + optSize
        for (i in 0 until numSections) {
            val s = secOff + i * 40
            if (s + 40 > bytes.size) break
            val vSize = buf.getInt(s + 8)
            val vAddr = buf.getInt(s + 12)
            val rawSize = buf.getInt(s + 16)
            val rawPtr = buf.getInt(s + 20)
            val targetAddr = imageBase + vAddr
            val clearLen = maxOf(vSize, rawSize)
            if (clearLen > 0) memory.fillBytes(targetAddr, clearLen, 0)
            if (rawSize > 0 && rawPtr >= 0 && rawPtr < bytes.size) {
                val copyLen = minOf(rawSize, bytes.size - rawPtr)
                memory.writeBytes(targetAddr, bytes, rawPtr, copyLen)
            }
        }

        // Bind Imports (IAT patching) + detect unsupported heavy DirectX APIs
        thunkMap.clear()
        loadedModules.clear()
        nextDynamicThunkIndex = 0x2000
        var thunkIndex = 0
        val unsupportedDlls = mutableListOf<String>()

        if (importRva != 0 && importSize != 0) {
            var descAddr = imageBase + importRva
            var guard = 0
            while (guard < 96) {
                val origFirstThunk = memory.read32(descAddr)
                val nameRva = memory.read32(descAddr + 12)
                val firstThunk = memory.read32(descAddr + 16)
                if (origFirstThunk == 0 && nameRva == 0 && firstThunk == 0) break

                val dllName = memory.readCString(imageBase + nameRva).uppercase()
                if (dllName.contains("D3D9") || dllName.contains("D3D10") ||
                    dllName.contains("D3D11") || dllName.contains("D3D12") ||
                    dllName.contains("VULKAN") || dllName.contains("DXGI")
                ) {
                    unsupportedDlls.add(dllName)
                }

                // Attempt to resolve local companion 32-bit DLL from game folder if not a system Win32 DLL
                val localMod = if (!isSystemHleDll(dllName)) loadCompanionDll(dllName) else null

                val iltBase = imageBase + (if (origFirstThunk != 0) origFirstThunk else firstThunk)
                val iatBase = imageBase + firstThunk
                var idx = 0
                while (idx < 1024) {
                    val lookup = memory.read32(iltBase + idx * 4)
                    if (lookup == 0) break
                    val funcName = if ((lookup and Int.MIN_VALUE) != 0) {
                        "Ordinal#${lookup and 0xFFFF}"
                    } else {
                        memory.readCString(imageBase + lookup + 2)
                    }
                    val localExportAddr = localMod?.exports?.get(funcName)
                    if (localExportAddr != null) {
                        memory.write32(iatBase + idx * 4, localExportAddr)
                    } else {
                        val thunkAddr = X86CpuEngine.THUNK_BASE + thunkIndex * 4
                        thunkMap[thunkAddr] = dllName to funcName
                        memory.write32(iatBase + idx * 4, thunkAddr)
                        thunkIndex++
                    }
                    idx++
                }
                descAddr += 20
                guard++
            }
        }

        if (unsupportedDlls.isNotEmpty()) {
            return PeLoadResult.Unsupported(
                "'$fileName' mengimpor API grafis ${unsupportedDlls.joinToString()} yang membutuhkan DXVK/VKD3D-Proton native pada lingkungan Box64+Wine."
            )
        }

        // Initialize Win32 TEB & PEB structures for MSVC/MinGW CRT startup (FS:[0] SEH chain)
        val stackBase = 0x00200000
        memory.fillBytes(stackBase - 65536, 65536, 0)

        val tebAddr = 0x7FFDF000
        val pebAddr = 0x7FFDE000
        memory.fillBytes(tebAddr, 0x1000, 0)
        memory.fillBytes(pebAddr, 0x1000, 0)
        memory.write32(tebAddr + 0x00, 0xFFFFFFFF.toInt()) // SEH end of chain
        memory.write32(tebAddr + 0x04, stackBase)
        memory.write32(tebAddr + 0x08, stackBase - 65536)
        memory.write32(tebAddr + 0x18, tebAddr) // Self TEB linear address
        memory.write32(tebAddr + 0x30, pebAddr) // PEB pointer
        memory.write32(pebAddr + 0x08, imageBase) // ImageBaseAddress

        // Initialize CPU + Stack + Framebuffer
        cpu = X86CpuEngine(
            memory = memory,
            onWin32Syscall = { thunkAddr -> handleSyscall(thunkAddr) },
            onInterrupt = { intNo ->
                if (intNo == 3) {
                    cpu.halted = true
                }
            }
        )
        cpu.fsBase = tebAddr
        cpu.reset(entryPoint = imageBase + entryRva, stackTop = stackBase - 16)
        val exitSentinel = X86CpuEngine.THUNK_BASE + 0xFFFC
        thunkMap[exitSentinel] = "KERNEL32.DLL" to "ExitProcess"
        cpu.push32(exitSentinel)

        fbCanvas.drawColor(0xFF0A1020.toInt())
        frameGeneration++
        startTimeMs = System.currentTimeMillis()
        windowTitle = fileName

        return PeLoadResult.Ready(
            title = fileName,
            entryPoint = imageBase + entryRva,
            imageBase = imageBase,
            importedFunctionsCount = thunkIndex
        )
    }

    private fun isSystemHleDll(dllUpper: String): Boolean {
        return dllUpper.startsWith("KERNEL32") ||
            dllUpper.startsWith("USER32") ||
            dllUpper.startsWith("GDI32") ||
            dllUpper.startsWith("WINMM") ||
            dllUpper.startsWith("MSVCRT") ||
            dllUpper.startsWith("ADVAPI32") ||
            dllUpper.startsWith("SHELL32") ||
            dllUpper.startsWith("OLE32") ||
            dllUpper.startsWith("XINPUT") ||
            dllUpper.startsWith("STEAM_API") ||
            dllUpper.startsWith("API-MS-WIN-") ||
            dllUpper.startsWith("UCRTBASE") ||
            dllUpper.startsWith("VCRUNTIME")
    }

    private fun loadCompanionDll(dllName: String): LoadedModule? {
        loadedModules[dllName.uppercase()]?.let { return it }
        val dir = workingDir ?: return null
        val file = resolveFileInWorkingDir(dir, dllName) ?: return null
        return try {
            val bytes = file.readBytes()
            if (bytes.size < 128 || bytes[0] != 'M'.code.toByte() || bytes[1] != 'Z'.code.toByte()) return null
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val peOff = buf.getInt(0x3C)
            val coffOff = peOff + 4
            val machine = buf.getShort(coffOff).toInt() and 0xFFFF
            if (machine != 0x014C) return null
            val numSections = (buf.getShort(coffOff + 2).toInt() and 0xFFFF).coerceAtMost(96)
            val optSize = buf.getShort(coffOff + 16).toInt() and 0xFFFF
            val optOff = coffOff + 20
            if ((buf.getShort(optOff).toInt() and 0xFFFF) != 0x010B) return null

            val origBase = buf.getInt(optOff + 28)
            val sizeOfImage = buf.getInt(optOff + 56).coerceIn(0x1000, 32 * 1024 * 1024)
            val sizeOfHeaders = buf.getInt(optOff + 60)
            val baseAddr = nextDllBase
            nextDllBase += ((sizeOfImage + 0xFFFF) and 0xFFFF0000.toInt())

            memory.writeBytes(baseAddr, bytes, 0, minOf(sizeOfHeaders, bytes.size))
            val secOff = optOff + optSize
            for (i in 0 until numSections) {
                val s = secOff + i * 40
                if (s + 40 > bytes.size) break
                val vSize = buf.getInt(s + 8)
                val vAddr = buf.getInt(s + 12)
                val rawSize = buf.getInt(s + 16)
                val rawPtr = buf.getInt(s + 20)
                val clearLen = maxOf(vSize, rawSize)
                if (clearLen > 0) memory.fillBytes(baseAddr + vAddr, clearLen, 0)
                if (rawSize > 0 && rawPtr >= 0 && rawPtr < bytes.size) {
                    memory.writeBytes(baseAddr + vAddr, bytes, rawPtr, minOf(rawSize, bytes.size - rawPtr))
                }
            }

            // Apply base relocations (.reloc DataDirectory[5])
            val delta = baseAddr - origBase
            if (delta != 0 && optOff + 144 <= bytes.size) {
                val relocRva = buf.getInt(optOff + 136)
                val relocSize = buf.getInt(optOff + 140)
                if (relocRva != 0 && relocSize > 0) {
                    var cursor = baseAddr + relocRva
                    val end = cursor + relocSize
                    while (cursor < end) {
                        val pageRva = memory.read32(cursor)
                        val blockSize = memory.read32(cursor + 4)
                        if (blockSize < 8) break
                        val count = (blockSize - 8) / 2
                        for (j in 0 until count) {
                            val entry = memory.read16(cursor + 8 + j * 2)
                            val type = (entry ushr 12) and 0xF
                            val offset = entry and 0xFFF
                            if (type == 3) { // IMAGE_REL_BASED_HIGHLOW
                                val patchAddr = baseAddr + pageRva + offset
                                memory.write32(patchAddr, memory.read32(patchAddr) + delta)
                            }
                        }
                        cursor += blockSize
                    }
                }
            }

            // Parse exports (DataDirectory[0])
            val exports = HashMap<String, Int>()
            if (optOff + 104 <= bytes.size) {
                val expRva = buf.getInt(optOff + 96)
                if (expRva != 0) {
                    val expBase = baseAddr + expRva
                    val numNames = memory.read32(expBase + 24).coerceIn(0, 4096)
                    val addrFuncs = baseAddr + memory.read32(expBase + 28)
                    val addrNames = baseAddr + memory.read32(expBase + 32)
                    val addrOrds = baseAddr + memory.read32(expBase + 36)
                    for (i in 0 until numNames) {
                        val fnName = memory.readCString(baseAddr + memory.read32(addrNames + i * 4))
                        val ordIdx = memory.read16(addrOrds + i * 2)
                        val fnRva = memory.read32(addrFuncs + ordIdx * 4)
                        if (fnName.isNotBlank() && fnRva != 0) {
                            exports[fnName] = baseAddr + fnRva
                        }
                    }
                }
            }

            val mod = LoadedModule(dllName.uppercase(), baseAddr, exports)
            loadedModules[dllName.uppercase()] = mod
            mod
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveFileInWorkingDir(baseDir: File, winPath: String): File? {
        val normalized = winPath.trim().trim('"')
            .replace('\\', '/')
            .removePrefix("C:/")
            .removePrefix("c:/")
            .removePrefix("./")
        if (normalized.isEmpty()) return null
        val direct = File(baseDir, normalized)
        if (direct.exists()) return direct

        // Case-insensitive segment walk for Windows compatibility on Android
        var cur = baseDir
        for (part in normalized.split('/').filter { it.isNotEmpty() && it != "." }) {
            if (part == "..") {
                cur = cur.parentFile ?: cur
                continue
            }
            val exact = File(cur, part)
            if (exact.exists()) {
                cur = exact
            } else {
                val match = cur.listFiles()?.firstOrNull { it.name.equals(part, ignoreCase = true) }
                if (match != null) cur = match else return File(baseDir, normalized)
            }
        }
        return cur
    }

    private fun allocateDynamicThunk(dllName: String, procName: String): Int {
        val addr = X86CpuEngine.THUNK_BASE + nextDynamicThunkIndex * 4
        nextDynamicThunkIndex++
        thunkMap[addr] = dllName.uppercase() to procName
        return addr
    }

    private fun arg(index: Int): Int = memory.read32(cpu.regs[X86CpuEngine.ESP] + 4 + index * 4)

    private fun returnStdcall(argCount: Int, eaxValue: Int) {
        val retAddr = memory.read32(cpu.regs[X86CpuEngine.ESP])
        cpu.regs[X86CpuEngine.ESP] += 4 + argCount * 4
        cpu.regs[X86CpuEngine.EAX] = eaxValue
        cpu.eip = retAddr
    }

    private fun returnCdecl(eaxValue: Int) {
        val retAddr = memory.read32(cpu.regs[X86CpuEngine.ESP])
        cpu.regs[X86CpuEngine.ESP] += 4
        cpu.regs[X86CpuEngine.EAX] = eaxValue
        cpu.eip = retAddr
    }

    private fun readWideString(ptr: Int, maxChars: Int = 512): String {
        if (ptr == 0) return ""
        val sb = StringBuilder()
        for (i in 0 until maxChars) {
            val ch = memory.read16(ptr + i * 2)
            if (ch == 0) break
            sb.append(ch.toChar())
        }
        return sb.toString()
    }

    private fun writeWideString(ptr: Int, text: String) {
        for (i in text.indices) {
            memory.write16(ptr + i * 2, text[i].code)
        }
        memory.write16(ptr + text.length * 2, 0)
    }

    private fun handleSyscall(thunkAddr: Int) {
        val entry = thunkMap[thunkAddr]
        if (entry == null) {
            cpu.halted = true
            cpu.faultReason = "Syscall tidak dikenal di 0x${thunkAddr.toUInt().toString(16)}"
            return
        }
        val (dll, fn) = entry
        if (apiCallLog.size < 60) {
            val label = "$dll!$fn"
            if (apiCallLog.lastOrNull() != label) apiCallLog.add(label)
        }

        when (fn) {
            // --- KERNEL32 ---
            "ExitProcess", "ExitThread", "_exit", "exit" -> {
                cpu.exitCode = arg(0)
                cpu.halted = true
            }
            "GetTickCount" -> returnStdcall(0, (System.currentTimeMillis() - startTimeMs).toInt())
            "QueryPerformanceCounter" -> {
                val ptr = arg(0)
                val ns = System.nanoTime()
                memory.write32(ptr, ns.toInt())
                memory.write32(ptr + 4, (ns ushr 32).toInt())
                returnStdcall(1, 1)
            }
            "QueryPerformanceFrequency" -> {
                val ptr = arg(0)
                val freq = 1_000_000_000L
                memory.write32(ptr, freq.toInt())
                memory.write32(ptr + 4, (freq ushr 32).toInt())
                returnStdcall(1, 1)
            }
            "Sleep" -> {
                val ms = arg(0).coerceIn(0, 50)
                if (ms > 0) try { Thread.sleep(ms.toLong()) } catch (_: InterruptedException) {}
                returnStdcall(1, 0)
            }
            "GetModuleHandleA" -> {
                val ptr = arg(0)
                val name = if (ptr == 0) "" else memory.readCString(ptr).uppercase()
                val modBase = if (name.isEmpty()) 0x00400000
                else loadedModules[name]?.baseAddress ?: (0x70000000 + (name.hashCode() and 0x0FFF0000))
                returnStdcall(1, modBase)
            }
            "GetModuleHandleW" -> {
                val ptr = arg(0)
                val name = if (ptr == 0) "" else readWideString(ptr).uppercase()
                val modBase = if (name.isEmpty()) 0x00400000
                else loadedModules[name]?.baseAddress ?: (0x70000000 + (name.hashCode() and 0x0FFF0000))
                returnStdcall(1, modBase)
            }
            "LoadLibraryA" -> {
                val name = memory.readCString(arg(0)).uppercase()
                val mod = loadCompanionDll(name)
                returnStdcall(1, mod?.baseAddress ?: (0x70000000 + (name.hashCode() and 0x0FFF0000)))
            }
            "LoadLibraryW" -> {
                val name = readWideString(arg(0)).uppercase()
                val mod = loadCompanionDll(name)
                returnStdcall(1, mod?.baseAddress ?: (0x70000000 + (name.hashCode() and 0x0FFF0000)))
            }
            "FreeLibrary" -> returnStdcall(1, 1)
            "GetProcAddress" -> {
                val hMod = arg(0)
                val procName = memory.readCString(arg(1))
                val loaded = loadedModules.values.firstOrNull { it.baseAddress == hMod }
                val addr = loaded?.exports?.get(procName) ?: allocateDynamicThunk("DYNAMIC.DLL", procName)
                returnStdcall(2, addr)
            }
            "GetModuleFileNameA" -> {
                val outPtr = arg(1)
                val size = arg(2).coerceAtLeast(1)
                val path = "C:\\Program Files (x86)\\Steam\\steamapps\\common\\${workingDir?.name ?: "App"}\\$loadedExeName"
                val clipped = path.take(size - 1)
                memory.writeCString(outPtr, clipped)
                returnStdcall(3, clipped.length)
            }
            "GetCurrentDirectoryA" -> {
                val bufLen = arg(0)
                val outPtr = arg(1)
                val dirStr = "C:\\Program Files (x86)\\Steam\\steamapps\\common\\${workingDir?.name ?: "App"}"
                val clipped = dirStr.take((bufLen - 1).coerceAtLeast(0))
                if (outPtr != 0 && bufLen > 0) memory.writeCString(outPtr, clipped)
                returnStdcall(2, clipped.length)
            }
            "SetCurrentDirectoryA" -> {
                val path = memory.readCString(arg(0))
                val dir = workingDir?.let { resolveFileInWorkingDir(it, path) }
                if (dir != null && dir.exists() && dir.isDirectory) {
                    workingDir = dir
                    returnStdcall(1, 1)
                } else {
                    returnStdcall(1, 0)
                }
            }
            "CreateFileA", "CreateFileW" -> {
                val path = if (fn == "CreateFileW") readWideString(arg(0)) else memory.readCString(arg(0))
                val access = arg(1)
                val creationDisposition = arg(4) // 1=CREATE_NEW, 2=CREATE_ALWAYS, 3=OPEN_EXISTING, 4=OPEN_ALWAYS
                val dir = workingDir
                val target = if (dir != null) resolveFileInWorkingDir(dir, path) else null
                val writeRequested = (access and 0x40000000) != 0
                if (target != null) {
                    try {
                        if (creationDisposition == 3 && !target.exists()) {
                            lastError = 2 // ERROR_FILE_NOT_FOUND
                            returnStdcall(7, -1)
                        } else {
                            if (creationDisposition == 2 || creationDisposition == 4) {
                                target.parentFile?.mkdirs()
                                if (!target.exists()) target.createNewFile()
                            }
                            val mode = if (writeRequested) "rw" else "r"
                            val raf = RandomAccessFile(target, mode)
                            if (creationDisposition == 2 && writeRequested) raf.setLength(0L)
                            val handle = nextHandle++
                            openFiles[handle] = raf
                            openFileSizes[handle] = target.length()
                            returnStdcall(7, handle)
                        }
                    } catch (_: Throwable) {
                        lastError = 5
                        returnStdcall(7, -1)
                    }
                } else {
                    lastError = 2
                    returnStdcall(7, -1)
                }
            }
            "ReadFile" -> {
                val hFile = arg(0)
                val bufPtr = arg(1)
                val bytesToRead = arg(2).coerceIn(0, 8 * 1024 * 1024)
                val readPtr = arg(3)
                val raf = openFiles[hFile]
                if (raf != null) {
                    val tmp = ByteArray(bytesToRead)
                    val n = raf.read(tmp).coerceAtLeast(0)
                    if (n > 0) memory.writeBytes(bufPtr, tmp, 0, n)
                    if (readPtr != 0) memory.write32(readPtr, n)
                    returnStdcall(5, 1)
                } else {
                    if (readPtr != 0) memory.write32(readPtr, 0)
                    returnStdcall(5, 0)
                }
            }
            "GetFileSize" -> {
                val hFile = arg(0)
                val highPtr = arg(1)
                val size = openFiles[hFile]?.length() ?: openFileSizes[hFile] ?: -1L
                if (highPtr != 0 && size >= 0) memory.write32(highPtr, (size ushr 32).toInt())
                returnStdcall(2, size.toInt())
            }
            "GetFileSizeEx" -> {
                val hFile = arg(0)
                val outPtr = arg(1)
                val size = openFiles[hFile]?.length() ?: openFileSizes[hFile] ?: 0L
                memory.write32(outPtr, size.toInt())
                memory.write32(outPtr + 4, (size ushr 32).toInt())
                returnStdcall(2, 1)
            }
            "SetFilePointer" -> {
                val hFile = arg(0)
                val dist = arg(1).toLong()
                val method = arg(3) // 0=BEGIN, 1=CURRENT, 2=END
                val raf = openFiles[hFile]
                if (raf != null) {
                    val newPos = when (method) {
                        1 -> (raf.filePointer + dist).coerceAtLeast(0L)
                        2 -> (raf.length() + dist).coerceAtLeast(0L)
                        else -> dist.coerceAtLeast(0L)
                    }
                    raf.seek(newPos)
                    returnStdcall(4, newPos.toInt())
                } else {
                    returnStdcall(4, -1)
                }
            }
            "CloseHandle" -> {
                val h = arg(0)
                openFiles.remove(h)?.close()
                openFileSizes.remove(h)
                returnStdcall(1, 1)
            }
            "GetFileAttributesA" -> {
                val path = memory.readCString(arg(0))
                val target = workingDir?.let { resolveFileInWorkingDir(it, path) }
                val attr = when {
                    target == null || !target.exists() -> -1
                    target.isDirectory -> 0x10 // FILE_ATTRIBUTE_DIRECTORY
                    else -> 0x20 // FILE_ATTRIBUTE_ARCHIVE
                }
                returnStdcall(1, attr)
            }
            "FindFirstFileA" -> {
                val pattern = memory.readCString(arg(0))
                val dataPtr = arg(1)
                val dir = workingDir
                val list = dir?.listFiles()?.toList().orEmpty().filter {
                    pattern == "*" || pattern == "*.*" || it.name.contains(pattern.replace("*", ""), ignoreCase = true)
                }
                if (list.isEmpty()) {
                    lastError = 18
                    returnStdcall(2, -1)
                } else {
                    writeFindDataA(dataPtr, list[0])
                    val h = nextHandle++
                    findHandles[h] = list to 1
                    returnStdcall(2, h)
                }
            }
            "FindNextFileA" -> {
                val h = arg(0)
                val dataPtr = arg(1)
                val pair = findHandles[h]
                if (pair == null || pair.second >= pair.first.size) {
                    returnStdcall(2, 0)
                } else {
                    writeFindDataA(dataPtr, pair.first[pair.second])
                    findHandles[h] = pair.first to (pair.second + 1)
                    returnStdcall(2, 1)
                }
            }
            "FindClose" -> {
                findHandles.remove(arg(0))
                returnStdcall(1, 1)
            }
            "GetProcessHeap" -> returnStdcall(0, 0x2000)
            "HeapAlloc" -> returnStdcall(3, memory.allocHeap(arg(2)))
            "HeapReAlloc" -> returnStdcall(4, memory.allocHeap(arg(3)))
            "HeapFree" -> returnStdcall(3, 1)
            "HeapSize" -> returnStdcall(3, 4096)
            "VirtualAlloc" -> returnStdcall(4, memory.allocHeap(arg(1)))
            "VirtualFree" -> returnStdcall(3, 1)
            "VirtualProtect" -> {
                val oldProt = arg(3)
                if (oldProt != 0) memory.write32(oldProt, 0x40)
                returnStdcall(4, 1)
            }
            "GetLastError" -> returnStdcall(0, lastError)
            "SetLastError" -> { lastError = arg(0); returnStdcall(1, 0) }
            "GetStdHandle" -> returnStdcall(1, 0x10)
            "WriteConsoleA", "WriteFile" -> {
                val h = arg(0)
                val bufPtr = arg(1)
                val len = arg(2).coerceIn(0, 4096)
                val writtenPtr = arg(3)
                val raf = openFiles[h]
                if (raf != null) {
                    val data = ByteArray(len) { memory.read8(bufPtr + it).toByte() }
                    raf.write(data)
                    if (writtenPtr != 0) memory.write32(writtenPtr, len)
                } else {
                    val text = memory.readCString(bufPtr, len)
                    synchronized(consoleOutput) { consoleOutput.add(text.trimEnd('\r', '\n')) }
                    if (writtenPtr != 0) memory.write32(writtenPtr, len)
                }
                returnStdcall(5, 1)
            }
            "GetCommandLineA" -> {
                val ptr = memory.allocHeap(128)
                memory.writeCString(ptr, loadedExeName)
                returnStdcall(0, ptr)
            }
            "GetCommandLineW" -> {
                val ptr = memory.allocHeap(256)
                writeWideString(ptr, loadedExeName)
                returnStdcall(0, ptr)
            }
            "GetStartupInfoA", "GetStartupInfoW" -> {
                val ptr = arg(0)
                memory.fillBytes(ptr, 68, 0)
                memory.write32(ptr, 68)
                returnStdcall(1, 0)
            }
            "GetVersion" -> returnStdcall(0, 0x0A00000A) // Windows 10 signature
            "GetVersionExA" -> {
                val ptr = arg(0)
                memory.write32(ptr + 4, 10)
                memory.write32(ptr + 8, 0)
                memory.write32(ptr + 12, 19045)
                memory.write32(ptr + 16, 2)
                returnStdcall(1, 1)
            }
            "GetSystemInfo" -> {
                val ptr = arg(0)
                memory.fillBytes(ptr, 36, 0)
                memory.write32(ptr + 4, 4096) // dwPageSize
                memory.write32(ptr + 8, 0x00010000)
                memory.write32(ptr + 12, 0x7FFEFFFF)
                memory.write32(ptr + 20, 4) // dwNumberOfProcessors
                returnStdcall(1, 0)
            }
            "GetSystemTime", "GetLocalTime" -> {
                val ptr = arg(0)
                val cal = Calendar.getInstance()
                memory.write16(ptr + 0, cal.get(Calendar.YEAR))
                memory.write16(ptr + 2, cal.get(Calendar.MONTH) + 1)
                memory.write16(ptr + 4, cal.get(Calendar.DAY_OF_WEEK) - 1)
                memory.write16(ptr + 6, cal.get(Calendar.DAY_OF_MONTH))
                memory.write16(ptr + 8, cal.get(Calendar.HOUR_OF_DAY))
                memory.write16(ptr + 10, cal.get(Calendar.MINUTE))
                memory.write16(ptr + 12, cal.get(Calendar.SECOND))
                memory.write16(ptr + 14, cal.get(Calendar.MILLISECOND))
                returnStdcall(1, 0)
            }
            "GetACP", "GetOEMCP" -> returnStdcall(0, 1252)
            "GetCPInfo" -> returnStdcall(2, 1)
            "IsDebuggerPresent" -> returnStdcall(0, 0)
            "IsProcessorFeaturePresent" -> returnStdcall(1, 1)
            "InitializeCriticalSection", "EnterCriticalSection", "LeaveCriticalSection", "DeleteCriticalSection" -> returnStdcall(1, 0)
            "InitializeCriticalSectionAndSpinCount" -> returnStdcall(2, 1)
            "TlsAlloc" -> returnStdcall(0, nextTlsIndex++)
            "TlsGetValue" -> returnStdcall(1, tlsSlots[arg(0)] ?: 0)
            "TlsSetValue" -> { tlsSlots[arg(0)] = arg(1); returnStdcall(2, 1) }
            "TlsFree" -> { tlsSlots.remove(arg(0)); returnStdcall(1, 1) }
            "EncodePointer", "DecodePointer" -> returnStdcall(1, arg(0))
            "InterlockedIncrement" -> {
                val ptr = arg(0)
                val nv = memory.read32(ptr) + 1
                memory.write32(ptr, nv)
                returnStdcall(1, nv)
            }
            "InterlockedDecrement" -> {
                val ptr = arg(0)
                val nv = memory.read32(ptr) - 1
                memory.write32(ptr, nv)
                returnStdcall(1, nv)
            }
            "InterlockedExchange" -> {
                val ptr = arg(0)
                val prev = memory.read32(ptr)
                memory.write32(ptr, arg(1))
                returnStdcall(2, prev)
            }
            "InterlockedCompareExchange" -> {
                val ptr = arg(0)
                val cur = memory.read32(ptr)
                if (cur == arg(2)) memory.write32(ptr, arg(1))
                returnStdcall(3, cur)
            }
            "MultiByteToWideChar" -> {
                val src = memory.readCString(arg(2), arg(3).let { if (it <= 0) 1024 else it })
                val dst = arg(4)
                val dstLen = arg(5)
                if (dst != 0 && dstLen > 0) writeWideString(dst, src.take(dstLen - 1))
                returnStdcall(6, src.length + 1)
            }
            "WideCharToMultiByte" -> {
                val src = readWideString(arg(2), arg(3).let { if (it <= 0) 1024 else it })
                val dst = arg(4)
                val dstLen = arg(5)
                if (dst != 0 && dstLen > 0) memory.writeCString(dst, src.take(dstLen - 1))
                returnStdcall(8, src.length + 1)
            }
            "GetEnvironmentStringsA" -> {
                val ptr = memory.allocHeap(64)
                memory.writeCString(ptr, "PATH=C:\\windows\\system32")
                returnStdcall(0, ptr)
            }
            "FreeEnvironmentStringsA" -> returnStdcall(1, 1)

            // --- USER32 ---
            "RegisterClassA", "RegisterClassExA", "RegisterClassW", "RegisterClassExW" -> {
                val ptr = arg(0)
                wndProcAddr = memory.read32(ptr + if (fn.contains("Ex")) 8 else 4)
                returnStdcall(1, 1)
            }
            "CreateWindowExA", "CreateWindowExW" -> {
                val titlePtr = arg(2)
                if (titlePtr != 0) {
                    windowTitle = if (fn.endsWith("W")) readWideString(titlePtr) else memory.readCString(titlePtr)
                }
                returnStdcall(12, 0x00010001)
            }
            "ShowWindow" -> returnStdcall(2, 1)
            "UpdateWindow" -> returnStdcall(1, 1)
            "SetWindowTextA", "SetWindowTextW" -> {
                windowTitle = if (fn.endsWith("W")) readWideString(arg(1)) else memory.readCString(arg(1))
                returnStdcall(2, 1)
            }
            "MoveWindow" -> returnStdcall(6, 1)
            "SetWindowPos" -> returnStdcall(7, 1)
            "GetSystemMetrics" -> {
                val idx = arg(0)
                val v = when (idx) {
                    0 -> width
                    1 -> height
                    else -> 0
                }
                returnStdcall(1, v)
            }
            "SetTimer" -> returnStdcall(4, 1)
            "KillTimer" -> returnStdcall(2, 1)
            "PeekMessageA", "PeekMessageW" -> {
                val msgPtr = arg(0)
                val removeFlag = arg(4)
                val event = if ((removeFlag and 1) != 0) messageQueue.poll() else messageQueue.peek()
                if (event != null) {
                    memory.write32(msgPtr, 0x00010001)
                    memory.write32(msgPtr + 4, event.msg)
                    memory.write32(msgPtr + 8, event.wParam)
                    memory.write32(msgPtr + 12, event.lParam)
                    memory.write32(msgPtr + 16, (System.currentTimeMillis() - startTimeMs).toInt())
                    memory.write32(msgPtr + 20, cursorX)
                    memory.write32(msgPtr + 24, cursorY)
                    returnStdcall(5, 1)
                } else {
                    returnStdcall(5, 0)
                }
            }
            "GetMessageA", "GetMessageW" -> {
                val msgPtr = arg(0)
                val event = messageQueue.poll() ?: Win32EventMessage(0x000F, 0, 0)
                memory.write32(msgPtr, 0x00010001)
                memory.write32(msgPtr + 4, event.msg)
                memory.write32(msgPtr + 8, event.wParam)
                memory.write32(msgPtr + 12, event.lParam)
                returnStdcall(4, if (event.msg == 0x0012) 0 else 1)
            }
            "TranslateMessage" -> returnStdcall(1, 1)
            "DispatchMessageA", "DispatchMessageW" -> {
                val msgPtr = arg(0)
                if (wndProcAddr != 0) {
                    val hwnd = memory.read32(msgPtr)
                    val msg = memory.read32(msgPtr + 4)
                    val wp = memory.read32(msgPtr + 8)
                    val lp = memory.read32(msgPtr + 12)
                    val retToDispatch = memory.read32(cpu.regs[X86CpuEngine.ESP])
                    cpu.regs[X86CpuEngine.ESP] += 8
                    cpu.push32(lp)
                    cpu.push32(wp)
                    cpu.push32(msg)
                    cpu.push32(hwnd)
                    cpu.push32(retToDispatch)
                    cpu.eip = wndProcAddr
                } else {
                    returnStdcall(1, 0)
                }
            }
            "DefWindowProcA", "DefWindowProcW" -> returnStdcall(4, 0)
            "PostQuitMessage" -> {
                messageQueue.add(Win32EventMessage(0x0012, arg(0), 0))
                returnStdcall(1, 0)
            }
            "GetDC", "BeginPaint" -> returnStdcall(if (fn == "GetDC") 1 else 2, mainHdc)
            "ReleaseDC", "EndPaint" -> returnStdcall(2, 1)
            "InvalidateRect" -> returnStdcall(3, 1)
            "GetAsyncKeyState" -> {
                val vk = arg(0)
                returnStdcall(1, if (keyStates[vk] == true) 0x8000 else 0)
            }
            "GetKeyboardState" -> {
                val ptr = arg(0)
                for (vk in 0..255) {
                    memory.write8(ptr + vk, if (keyStates[vk] == true) 0x80 else 0)
                }
                returnStdcall(1, 1)
            }
            "MapVirtualKeyA" -> returnStdcall(2, arg(0))
            "GetCursorPos" -> {
                val ptPtr = arg(0)
                memory.write32(ptPtr, cursorX)
                memory.write32(ptPtr + 4, cursorY)
                returnStdcall(1, 1)
            }
            "GetClientRect", "GetWindowRect" -> {
                val rectPtr = arg(1)
                memory.write32(rectPtr, 0)
                memory.write32(rectPtr + 4, 0)
                memory.write32(rectPtr + 8, width)
                memory.write32(rectPtr + 12, height)
                returnStdcall(2, 1)
            }
            "MessageBoxA", "MessageBoxW" -> {
                val text = if (fn.endsWith("W")) readWideString(arg(1)) else memory.readCString(arg(1))
                val caption = if (fn.endsWith("W")) readWideString(arg(2)) else memory.readCString(arg(2))
                lastMessageBox = caption to text
                returnStdcall(4, 1)
            }
            "FillRect" -> {
                val rectPtr = arg(1)
                val hBrush = arg(2)
                val left = memory.read32(rectPtr).toFloat()
                val top = memory.read32(rectPtr + 4).toFloat()
                val right = memory.read32(rectPtr + 8).toFloat()
                val bottom = memory.read32(rectPtr + 12).toFloat()
                paint.style = Paint.Style.FILL
                paint.color = brushes[hBrush] ?: 0xFF000000.toInt()
                fbCanvas.drawRect(left, top, right, bottom, paint)
                frameGeneration++
                returnStdcall(3, 1)
            }
            "DrawTextA" -> {
                val text = memory.readCString(arg(1), arg(2).let { if (it <= 0) 256 else it })
                val rectPtr = arg(3)
                val left = memory.read32(rectPtr).toFloat()
                val top = memory.read32(rectPtr + 4).toFloat()
                paint.style = Paint.Style.FILL
                paint.textSize = 18f
                paint.color = hdcTextColor[arg(0)] ?: 0xFFE5EEFF.toInt()
                fbCanvas.drawText(text, left + 4f, top + 18f, paint)
                frameGeneration++
                returnStdcall(5, 18)
            }

            // --- GDI32 ---
            "CreateCompatibleDC" -> returnStdcall(1, nextHandle++)
            "DeleteDC", "DeleteObject" -> returnStdcall(1, 1)
            "CreateSolidBrush" -> {
                val handle = nextHandle++
                brushes[handle] = colorRefToArgb(arg(0))
                returnStdcall(1, handle)
            }
            "CreatePen" -> {
                val handle = nextHandle++
                pens[handle] = colorRefToArgb(arg(2))
                returnStdcall(3, handle)
            }
            "CreateFontA" -> returnStdcall(14, nextHandle++)
            "SelectObject" -> {
                val hdc = arg(0)
                val hObj = arg(1)
                if (pens.containsKey(hObj)) {
                    val prev = hdcSelectedPen[hdc] ?: 0
                    hdcSelectedPen[hdc] = hObj
                    returnStdcall(2, prev)
                } else {
                    val prev = hdcSelectedBitmap[hdc] ?: 0
                    hdcSelectedBitmap[hdc] = hObj
                    returnStdcall(2, prev)
                }
            }
            "CreateDIBSection" -> {
                val bmiPtr = arg(1)
                val ppvBits = arg(3)
                val biWidth = memory.read32(bmiPtr + 4)
                val biHeightRaw = memory.read32(bmiPtr + 8)
                val topDown = biHeightRaw < 0
                val biHeight = kotlin.math.abs(biHeightRaw).coerceIn(1, 1080)
                val w = biWidth.coerceIn(1, 1920)
                val bitsAddr = memory.allocHeap(w * biHeight * 4)
                val handle = nextHandle++
                dibSections[handle] = DibSurface(w, biHeight, bitsAddr, topDown)
                if (ppvBits != 0) memory.write32(ppvBits, bitsAddr)
                returnStdcall(6, handle)
            }
            "BitBlt" -> {
                val dstX = arg(1)
                val dstY = arg(2)
                val cx = arg(3)
                val cy = arg(4)
                val hdcSrc = arg(5)
                val dib = dibSections[hdcSelectedBitmap[hdcSrc]]
                if (dib != null) blitDibToFramebuffer(dib, dstX, dstY, cx, cy)
                returnStdcall(9, 1)
            }
            "StretchBlt" -> {
                val dstX = arg(1)
                val dstY = arg(2)
                val dstW = arg(3)
                val dstH = arg(4)
                val hdcSrc = arg(5)
                val dib = dibSections[hdcSelectedBitmap[hdcSrc]]
                if (dib != null) blitDibToFramebuffer(dib, dstX, dstY, dstW, dstH)
                returnStdcall(11, 1)
            }
            "SetDIBitsToDevice" -> {
                val xDest = arg(1)
                val yDest = arg(2)
                val w = arg(3).coerceIn(1, 1920)
                val h = arg(4).coerceIn(1, 1080)
                val bitsAddr = arg(9)
                val bmiPtr = arg(10)
                val biHeight = memory.read32(bmiPtr + 8)
                blitRawToFramebuffer(bitsAddr, w, h, xDest, yDest, biHeight < 0)
                returnStdcall(12, h)
            }
            "StretchDIBits" -> {
                val xDest = arg(1)
                val yDest = arg(2)
                val wSrc = arg(7).coerceIn(1, 1920)
                val hSrc = arg(8).coerceIn(1, 1080)
                val bitsAddr = arg(9)
                val bmiPtr = arg(10)
                val biHeight = memory.read32(bmiPtr + 8)
                blitRawToFramebuffer(bitsAddr, wSrc, hSrc, xDest, yDest, biHeight < 0)
                returnStdcall(13, hSrc)
            }
            "SetPixel" -> {
                paint.color = colorRefToArgb(arg(3))
                fbCanvas.drawPoint(arg(1).toFloat(), arg(2).toFloat(), paint)
                frameGeneration++
                returnStdcall(4, arg(3))
            }
            "MoveToEx" -> {
                hdcPenPos[arg(0)] = arg(1) to arg(2)
                returnStdcall(4, 1)
            }
            "LineTo" -> {
                val hdc = arg(0)
                val x2 = arg(1).toFloat()
                val y2 = arg(2).toFloat()
                val (x1, y1) = hdcPenPos[hdc] ?: (0 to 0)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f
                paint.color = pens[hdcSelectedPen[hdc]] ?: hdcTextColor[hdc] ?: 0xFFFFFFFF.toInt()
                fbCanvas.drawLine(x1.toFloat(), y1.toFloat(), x2, y2, paint)
                hdcPenPos[hdc] = arg(1) to arg(2)
                frameGeneration++
                returnStdcall(3, 1)
            }
            "Rectangle" -> {
                val hBrush = hdcSelectedBitmap[arg(0)]
                paint.style = Paint.Style.FILL
                paint.color = brushes[hBrush] ?: 0xFF22D3EE.toInt()
                fbCanvas.drawRect(arg(1).toFloat(), arg(2).toFloat(), arg(3).toFloat(), arg(4).toFloat(), paint)
                frameGeneration++
                returnStdcall(5, 1)
            }
            "Ellipse" -> {
                val hBrush = hdcSelectedBitmap[arg(0)]
                paint.style = Paint.Style.FILL
                paint.color = brushes[hBrush] ?: 0xFF22D3EE.toInt()
                fbCanvas.drawOval(RectF(arg(1).toFloat(), arg(2).toFloat(), arg(3).toFloat(), arg(4).toFloat()), paint)
                frameGeneration++
                returnStdcall(5, 1)
            }
            "SetTextColor" -> {
                val hdc = arg(0)
                val prev = hdcTextColor[hdc] ?: 0x00FFFFFF
                hdcTextColor[hdc] = colorRefToArgb(arg(1))
                returnStdcall(2, prev)
            }
            "SetBkColor" -> {
                val hdc = arg(0)
                val prev = hdcBkColor[hdc] ?: 0
                hdcBkColor[hdc] = colorRefToArgb(arg(1))
                returnStdcall(2, prev)
            }
            "SetBkMode" -> {
                val hdc = arg(0)
                val prev = hdcBkMode[hdc] ?: 2
                hdcBkMode[hdc] = arg(1)
                returnStdcall(2, prev)
            }
            "TextOutA" -> {
                val hdc = arg(0)
                val str = memory.readCString(arg(3), arg(4).coerceIn(0, 256))
                paint.style = Paint.Style.FILL
                paint.textSize = 18f
                paint.color = hdcTextColor[hdc] ?: 0xFFE5EEFF.toInt()
                fbCanvas.drawText(str, arg(1).toFloat(), arg(2).toFloat() + 15f, paint)
                frameGeneration++
                returnStdcall(5, 1)
            }

            // --- WINMM & XINPUT ---
            "timeGetTime" -> returnStdcall(0, (System.currentTimeMillis() - startTimeMs).toInt())
            "timeBeginPeriod", "timeEndPeriod" -> returnStdcall(1, 0)
            "Beep" -> {
                playToneAsync(arg(0).coerceIn(80, 4000), arg(1).coerceIn(10, 300))
                returnStdcall(2, 1)
            }
            "XInputGetState" -> {
                val userIdx = arg(0)
                val statePtr = arg(1)
                if (userIdx == 0 && statePtr != 0) {
                    memory.write32(statePtr, xinputPacketNumber)
                    memory.write16(statePtr + 4, xinputButtonsMask)
                    memory.write8(statePtr + 6, 0)
                    memory.write8(statePtr + 7, 0)
                    memory.fillBytes(statePtr + 8, 8, 0)
                    returnStdcall(2, 0) // ERROR_SUCCESS
                } else {
                    returnStdcall(2, 1167) // ERROR_DEVICE_NOT_CONNECTED
                }
            }

            // --- STEAMWORKS OFFLINE BRIDGE (STEAM_API.DLL) ---
            "SteamAPI_Init", "SteamAPI_IsSteamRunning" -> returnCdecl(1)
            "SteamAPI_RestartAppIfNecessary" -> returnCdecl(0)
            "SteamAPI_Shutdown", "SteamAPI_RunCallbacks" -> returnCdecl(0)
            "SteamUser", "SteamFriends", "SteamApps", "SteamUtils" -> returnCdecl(memory.allocHeap(64))

            // --- MSVCRT (cdecl) ---
            "malloc" -> returnCdecl(memory.allocHeap(arg(0)))
            "calloc" -> returnCdecl(memory.allocHeap(arg(0) * arg(1)))
            "realloc" -> {
                val oldPtr = arg(0)
                val newSize = arg(1)
                val np = memory.allocHeap(newSize)
                if (oldPtr != 0) memory.copyBlock(np, oldPtr, newSize)
                returnCdecl(np)
            }
            "free" -> returnCdecl(0)
            "memset" -> {
                val dst = arg(0)
                memory.fillBytes(dst, arg(2), arg(1).toByte())
                returnCdecl(dst)
            }
            "memcpy", "memmove" -> {
                val dst = arg(0)
                memory.copyBlock(dst, arg(1), arg(2))
                returnCdecl(dst)
            }
            "memcmp" -> {
                val a = arg(0); val b = arg(1); val len = arg(2).coerceIn(0, 1_000_000)
                var diff = 0
                for (i in 0 until len) {
                    val ba = memory.read8(a + i)
                    val bb = memory.read8(b + i)
                    if (ba != bb) { diff = ba - bb; break }
                }
                returnCdecl(diff)
            }
            "strlen" -> returnCdecl(memory.readCString(arg(0), 65536).length)
            "strcpy" -> {
                val dst = arg(0)
                val s = memory.readCString(arg(1), 65536)
                memory.writeCString(dst, s)
                returnCdecl(dst)
            }
            "strncpy" -> {
                val dst = arg(0)
                val n = arg(2).coerceIn(0, 65536)
                val s = memory.readCString(arg(1), n)
                memory.fillBytes(dst, n, 0)
                memory.writeCString(dst, s)
                returnCdecl(dst)
            }
            "strcat" -> {
                val dst = arg(0)
                val existing = memory.readCString(dst, 65536)
                val add = memory.readCString(arg(1), 65536)
                memory.writeCString(dst, existing + add)
                returnCdecl(dst)
            }
            "strcmp" -> returnCdecl(memory.readCString(arg(0), 65536).compareTo(memory.readCString(arg(1), 65536)))
            "_stricmp", "stricmp" -> returnCdecl(memory.readCString(arg(0), 65536).compareTo(memory.readCString(arg(1), 65536), ignoreCase = true))
            "atoi" -> returnCdecl(memory.readCString(arg(0)).trim().toIntOrNull() ?: 0)
            "srand" -> { rngState = arg(0); returnCdecl(0) }
            "rand" -> { rngState = rngState * 1103515245 + 12345; returnCdecl((rngState ushr 16) and 0x7FFF) }
            "fopen" -> {
                val path = memory.readCString(arg(0))
                val modeStr = memory.readCString(arg(1))
                val target = workingDir?.let { resolveFileInWorkingDir(it, path) }
                if (target != null && (target.exists() || modeStr.contains('w'))) {
                    try {
                        if (modeStr.contains('w')) { target.parentFile?.mkdirs(); target.createNewFile() }
                        val raf = RandomAccessFile(target, if (modeStr.contains('w') || modeStr.contains('+')) "rw" else "r")
                        val handle = nextHandle++
                        openFiles[handle] = raf
                        openFileSizes[handle] = target.length()
                        returnCdecl(handle)
                    } catch (_: Throwable) {
                        returnCdecl(0)
                    }
                } else {
                    returnCdecl(0)
                }
            }
            "fread" -> {
                val dst = arg(0); val elemSize = arg(1); val count = arg(2); val fp = arg(3)
                val total = (elemSize * count).coerceIn(0, 8 * 1024 * 1024)
                val raf = openFiles[fp]
                if (raf != null && elemSize > 0) {
                    val buf = ByteArray(total)
                    val n = raf.read(buf).coerceAtLeast(0)
                    if (n > 0) memory.writeBytes(dst, buf, 0, n)
                    returnCdecl(n / elemSize)
                } else returnCdecl(0)
            }
            "fseek" -> {
                val fp = arg(0); val offset = arg(1).toLong(); val origin = arg(2)
                val raf = openFiles[fp]
                if (raf != null) {
                    val pos = when (origin) {
                        1 -> raf.filePointer + offset
                        2 -> raf.length() + offset
                        else -> offset
                    }.coerceAtLeast(0L)
                    raf.seek(pos)
                    returnCdecl(0)
                } else returnCdecl(-1)
            }
            "ftell" -> returnCdecl((openFiles[arg(0)]?.filePointer ?: -1L).toInt())
            "fclose" -> {
                openFiles.remove(arg(0))?.close()
                returnCdecl(0)
            }
            "printf" -> {
                val fmt = memory.readCString(arg(0))
                synchronized(consoleOutput) { consoleOutput.add(fmt.trimEnd('\r', '\n')) }
                returnCdecl(fmt.length)
            }
            "_initterm" -> returnCdecl(0)
            else -> {
                if (dll.contains("MSVCRT") || dll.contains("STEAM_API") || dll.contains("UCRT")) {
                    returnCdecl(0)
                } else {
                    returnStdcall(0, 0)
                }
            }
        }
    }

    private fun writeFindDataA(ptr: Int, file: File) {
        memory.fillBytes(ptr, 320, 0)
        memory.write32(ptr, if (file.isDirectory) 0x10 else 0x20)
        val len = file.length()
        memory.write32(ptr + 28, (len ushr 32).toInt())
        memory.write32(ptr + 32, len.toInt())
        memory.writeCString(ptr + 44, file.name.take(259))
    }

    private fun blitDibToFramebuffer(dib: DibSurface, dstX: Int, dstY: Int, cx: Int, cy: Int) {
        val w = minOf(dib.width, cx, width - dstX).coerceAtLeast(0)
        val h = minOf(dib.height, cy, height - dstY).coerceAtLeast(0)
        blitRawToFramebuffer(dib.bitsAddr, w, h, dstX, dstY, dib.topDown)
    }

    private fun blitRawToFramebuffer(
        bitsAddr: Int,
        w: Int,
        h: Int,
        dstX: Int,
        dstY: Int,
        topDown: Boolean
    ) {
        if (w <= 0 || h <= 0) return
        val total = w * h
        if (pixelBufferScratch.size < total) pixelBufferScratch = IntArray(total)
        for (row in 0 until h) {
            val srcRow = if (topDown) row else (h - 1 - row)
            val rowAddr = bitsAddr + srcRow * w * 4
            val dstOffset = row * w
            for (col in 0 until w) {
                val px = memory.read32(rowAddr + col * 4)
                pixelBufferScratch[dstOffset + col] = px or 0xFF000000.toInt()
            }
        }
        framebuffer.setPixels(pixelBufferScratch, 0, w, dstX.coerceIn(0, width - w), dstY.coerceIn(0, height - h), w, h)
        frameGeneration++
    }

    private fun colorRefToArgb(colorRef: Int): Int {
        val r = colorRef and 0xFF
        val g = (colorRef ushr 8) and 0xFF
        val b = (colorRef ushr 16) and 0xFF
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun playToneAsync(freqHz: Int, durationMs: Int) {
        Thread {
            try {
                val sampleRate = 22050
                val count = (sampleRate * durationMs) / 1000
                val samples = ShortArray(count)
                for (i in 0 until count) {
                    val angle = 2.0 * Math.PI * i * freqHz / sampleRate
                    samples[i] = (sin(angle) * 6000.0).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(durationMs.toLong() + 30L)
                track.release()
            } catch (_: Throwable) {
            }
        }.start()
    }
}
