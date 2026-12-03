package com.example.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class CpuCoreTelemetry(
    val index: Int,
    val currentFreqKhz: Long,
    val maxFreqKhz: Long,
    val governor: String
) {
    val utilizationRatio: Float
        get() = if (maxFreqKhz > 0L) (currentFreqKhz.toFloat() / maxFreqKhz.toFloat()).coerceIn(0f, 1f) else 0f
}

data class GpuCapabilities(
    val renderer: String,
    val vendor: String,
    val glVersion: String,
    val vulkanSupported: Boolean,
    val vulkanVersionLabel: String,
    val recommendedDriver: String,
    val recommendedDxWrapper: String
)

data class HardwareTelemetry(
    val deviceModel: String,
    val socName: String,
    val supportedAbis: List<String>,
    val is64BitCapable: Boolean,
    val coreCount: Int,
    val cores: List<CpuCoreTelemetry>,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val lowMemory: Boolean,
    val totalStorageGb: Float,
    val availableStorageGb: Float,
    val batteryTempCelsius: Float,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val thermalStatusLabel: String,
    val thermalSeverity: Int,
    val gpu: GpuCapabilities,
    val readinessScore: Int
)

object HardwareProbe {

    private var cachedGpu: GpuCapabilities? = null

    suspend fun collectTelemetry(context: Context): HardwareTelemetry = withContext(Dispatchers.IO) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val availableRamMb = memInfo.availMem / (1024L * 1024L)

        val statFs = StatFs(context.filesDir.absolutePath)
        val totalBytes = statFs.totalBytes.toDouble()
        val availBytes = statFs.availableBytes.toDouble()
        val gb = 1024.0 * 1024.0 * 1024.0

        val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cores = (0 until coreCount).map { idx -> readCoreTelemetry(idx) }

        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawTemp = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = if (rawTemp > 0) rawTemp / 10f else 0f
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt() else 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val (thermalLabel, thermalSeverity) = readThermalStatus(context)
        val gpu = cachedGpu ?: queryGpuCapabilities(context).also { cachedGpu = it }

        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val is64Bit = abis.any { it.contains("64") }
        val socName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { !it.isNullOrBlank() && it != Build.UNKNOWN } ?: Build.HARDWARE
        } else {
            Build.HARDWARE
        }

        val score = computeReadinessScore(
            is64Bit = is64Bit,
            totalRamMb = totalRamMb,
            vulkanSupported = gpu.vulkanSupported,
            coreCount = coreCount,
            thermalSeverity = thermalSeverity
        )

        HardwareTelemetry(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            socName = socName,
            supportedAbis = abis,
            is64BitCapable = is64Bit,
            coreCount = coreCount,
            cores = cores,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            lowMemory = memInfo.lowMemory,
            totalStorageGb = (totalBytes / gb).toFloat(),
            availableStorageGb = (availBytes / gb).toFloat(),
            batteryTempCelsius = tempC,
            batteryPercent = batteryPct,
            isCharging = isCharging,
            thermalStatusLabel = thermalLabel,
            thermalSeverity = thermalSeverity,
            gpu = gpu,
            readinessScore = score
        )
    }

    private fun readCoreTelemetry(index: Int): CpuCoreTelemetry {
        val base = "/sys/devices/system/cpu/cpu$index/cpufreq"
        val curFreq = readLongSysFile("$base/scaling_cur_freq")
        val maxFreq = readLongSysFile("$base/cpuinfo_max_freq").takeIf { it > 0L }
            ?: readLongSysFile("$base/scaling_max_freq")
        val governor = readStringSysFile("$base/scaling_governor") ?: "schedutil"
        return CpuCoreTelemetry(
            index = index,
            currentFreqKhz = curFreq,
            maxFreqKhz = maxFreq,
            governor = governor
        )
    }

    private fun readLongSysFile(path: String): Long {
        return try {
            val file = File(path)
            if (file.canRead()) file.readText().trim().toLongOrNull() ?: 0L else 0L
        } catch (_: Throwable) {
            0L
        }
    }

    private fun readStringSysFile(path: String): String? {
        return try {
            val file = File(path)
            if (file.canRead()) file.readText().trim().takeIf { it.isNotEmpty() } else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun readThermalStatus(context: Context): Pair<String, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Nominal (Dingin)" to 0
                PowerManager.THERMAL_STATUS_LIGHT -> "Hangat Ringan" to 1
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderat" to 2
                PowerManager.THERMAL_STATUS_SEVERE -> "Tinggi (Throttling)" to 3
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Kritis" to 4
                else -> "Nominal" to 0
            }
        }
        return "Stabil" to 0
    }

    private fun queryGpuCapabilities(context: Context): GpuCapabilities {
        val pm = context.packageManager
        val hasVulkan = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)

        var vulkanVersionLabel = "Tidak Terdeteksi"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && hasVulkan) {
            val featureInfo = pm.systemAvailableFeatures
                .firstOrNull { it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
            val v = featureInfo?.version ?: 0
            if (v > 0) {
                val major = (v shr 22) and 0x3FF
                val minor = (v shr 12) and 0x3FF
                vulkanVersionLabel = "Vulkan $major.$minor"
            } else {
                vulkanVersionLabel = "Vulkan 1.1+"
            }
        }

        val (renderer, vendor, glVersion) = queryEglStrings()
        val combined = "$renderer $vendor".lowercase()

        val (recDriver, recDx) = when {
            combined.contains("adreno") -> "Turnip (Adreno Vulkan)" to "DXVK 2.4.1"
            combined.contains("mali") || combined.contains("immortalis") -> {
                if (hasVulkan) "Vortek (Universal Vulkan)" to "DXVK 2.4.1"
                else "VirGL (OpenGL ES)" to "WineD3D"
            }
            hasVulkan -> "Vortek (Universal Vulkan)" to "DXVK 2.4.1"
            else -> "VirGL (OpenGL ES)" to "WineD3D"
        }

        return GpuCapabilities(
            renderer = renderer,
            vendor = vendor,
            glVersion = glVersion,
            vulkanSupported = hasVulkan,
            vulkanVersionLabel = vulkanVersionLabel,
            recommendedDriver = recDriver,
            recommendedDxWrapper = recDx
        )
    }

    private fun queryEglStrings(): Triple<String, String, String> {
        var display = EGL14.EGL_NO_DISPLAY
        var surface = EGL14.EGL_NO_SURFACE
        var context = EGL14.EGL_NO_CONTEXT
        return try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) {
                return Triple("Unknown GPU", "Unknown Vendor", "OpenGL ES")
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                return Triple("Unknown GPU", "Unknown Vendor", "OpenGL ES")
            }
            val attribList = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, numConfigs, 0)
            val config = configs[0] ?: return Triple("Unknown GPU", "Unknown Vendor", "OpenGL ES")

            val surfAttribs = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
            surface = EGL14.eglCreatePbufferSurface(display, config, surfAttribs, 0)

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)

            if (surface != EGL14.EGL_NO_SURFACE && context != EGL14.EGL_NO_CONTEXT &&
                EGL14.eglMakeCurrent(display, surface, surface, context)
            ) {
                val renderer = GLES20.glGetString(GLES20.GL_RENDERER) ?: "Unknown GPU"
                val vendor = GLES20.glGetString(GLES20.GL_VENDOR) ?: "Unknown Vendor"
                val glVer = GLES20.glGetString(GLES20.GL_VERSION) ?: "OpenGL ES 2.0+"
                Triple(renderer, vendor, glVer)
            } else {
                Triple("Unknown GPU", "Unknown Vendor", "OpenGL ES")
            }
        } catch (_: Throwable) {
            Triple("Unknown GPU", "Unknown Vendor", "OpenGL ES")
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    display,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }
    }

    private fun computeReadinessScore(
        is64Bit: Boolean,
        totalRamMb: Long,
        vulkanSupported: Boolean,
        coreCount: Int,
        thermalSeverity: Int
    ): Int {
        var score = 30
        if (is64Bit) score += 25
        if (vulkanSupported) score += 20
        score += when {
            totalRamMb >= 7500 -> 15
            totalRamMb >= 5500 -> 12
            totalRamMb >= 3500 -> 8
            else -> 4
        }
        score += when {
            coreCount >= 8 -> 10
            coreCount >= 6 -> 7
            else -> 4
        }
        score -= thermalSeverity * 5
        return score.coerceIn(20, 100)
    }

    fun buildDefaultCoreAffinityMask(coreCount: Int): String {
        val count = coreCount.coerceIn(1, 16)
        // Prefer performance/big cores (upper half of cores on big.LITTLE) if >= 6 cores
        val start = if (count >= 6) count / 2 else 0
        var mask = 0
        for (i in start until count) {
            mask = mask or (1 shl i)
        }
        return mask.toString(16).uppercase().padStart(2, '0')
    }
}
