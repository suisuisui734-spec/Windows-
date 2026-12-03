package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "containers")
data class ContainerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val wineVersion: String = "Wine 9.2 (WoW64)",
    val screenResolution: String = "1280x720",
    val graphicsDriver: String = "Turnip (Adreno Vulkan)",
    val dxWrapper: String = "DXVK 2.4.1",
    val audioDriver: String = "PulseAudio",
    val box64Preset: String = "Performance",
    val box64SafeFlags: Int = 1,
    val box64FastNan: Boolean = true,
    val box64FastRound: Boolean = true,
    val box64BigBlock: Int = 3,
    val box64StrongMem: Int = 0,
    val box64CallRet: Boolean = true,
    val esyncEnabled: Boolean = true,
    val fsyncEnabled: Boolean = true,
    val dxvkAsync: Boolean = true,
    val cpuAffinityMask: String = "F0",
    val videoMemoryMb: Int = 2048,
    val startupSelection: String = "Aggressive",
    val showFpsHud: Boolean = true,
    val inputProfileId: Long = 1L,
    val lastLaunchedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "windows_apps",
    foreignKeys = [
        ForeignKey(
            entity = ContainerEntity::class,
            parentColumns = ["id"],
            childColumns = ["containerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("containerId")]
)
data class WindowsAppEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val containerId: Long,
    val name: String,
    val exeFileName: String,
    val sourceUri: String,
    val localExePath: String,
    val gameDirPath: String = "",
    val steamAppId: String = "",
    val engineName: String = "",
    val isSteamPackage: Boolean = false,
    val architecture: String,
    val subsystem: String,
    val graphicsApi: String,
    val importedDllsCsv: String,
    val fileSizeBytes: Long,
    val recommendedPreset: String,
    val notes: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long = 0L
)

@Entity(tableName = "input_profiles")
data class InputProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val layoutType: String,
    val controlsJson: String,
    val opacity: Float = 0.72f,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
enum class ControlElementType {
    DPAD,
    ANALOG_STICK,
    ACTION_BUTTON,
    TRIGGER_BUTTON,
    MOUSE_PAD,
    KEY_BUTTON
}

@Serializable
data class VirtualControlItem(
    val id: String,
    val label: String,
    val type: ControlElementType,
    val keyBinding: String,
    val xFraction: Float,
    val yFraction: Float,
    val scale: Float = 1.0f
)
