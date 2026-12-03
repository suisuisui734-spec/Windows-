package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.content.Intent
import com.example.core.AppPreferences
import com.example.core.GlobalEmulatorPrefs
import com.example.core.HardwareProbe
import com.example.core.HardwareTelemetry
import com.example.core.PeAnalysisResult
import com.example.core.PeBinaryParser
import com.example.core.ScannedTreeFile
import com.example.core.SteamFolderScanResult
import com.example.core.SteamGameScanner
import com.example.core.WinePrefixManager
import com.example.data.ContainerEntity
import com.example.data.InputProfileEntity
import com.example.data.VirtualControlItem
import com.example.data.WinCoreDatabase
import com.example.data.WinCoreRepository
import com.example.data.WindowsAppEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class WinCoreViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val database = WinCoreDatabase.getInstance(appContext)
    private val repository = WinCoreRepository(appContext, database)
    private val preferences = AppPreferences(appContext)

    val containers: StateFlow<List<ContainerEntity>> = repository.containers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val windowsApps: StateFlow<List<WindowsAppEntity>> = repository.windowsApps
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val inputProfiles: StateFlow<List<InputProfileEntity>> = repository.inputProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val globalPrefs: StateFlow<GlobalEmulatorPrefs> = preferences.prefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GlobalEmulatorPrefs())

    private val _telemetry = MutableStateFlow<HardwareTelemetry?>(null)
    val telemetry: StateFlow<HardwareTelemetry?> = _telemetry.asStateFlow()

    private val _containerSizes = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val containerSizes: StateFlow<Map<Long, Long>> = _containerSizes.asStateFlow()

    private val _pendingPeAnalysis = MutableStateFlow<Pair<Uri, PeAnalysisResult>?>(null)
    val pendingPeAnalysis: StateFlow<Pair<Uri, PeAnalysisResult>?> = _pendingPeAnalysis.asStateFlow()

    private val _isAnalyzingPe = MutableStateFlow(false)
    val isAnalyzingPe: StateFlow<Boolean> = _isAnalyzingPe.asStateFlow()

    private val _pendingFolderScan = MutableStateFlow<SteamFolderScanResult?>(null)
    val pendingFolderScan: StateFlow<SteamFolderScanResult?> = _pendingFolderScan.asStateFlow()

    private val _isScanningFolder = MutableStateFlow(false)
    val isScanningFolder: StateFlow<Boolean> = _isScanningFolder.asStateFlow()

    private val _folderImportProgress = MutableStateFlow<String?>(null)
    val folderImportProgress: StateFlow<String?> = _folderImportProgress.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    init {
        viewModelScope.launch {
            repository.initializeDefaultsIfEmpty()
            refreshTelemetry()
            refreshContainerSizes()
        }
        viewModelScope.launch {
            while (isActive) {
                val interval = globalPrefs.value.telemetryIntervalMs.toLong().coerceIn(800L, 5000L)
                delay(interval)
                refreshTelemetry()
            }
        }
    }

    fun refreshTelemetry() {
        viewModelScope.launch {
            _telemetry.value = HardwareProbe.collectTelemetry(appContext)
        }
    }

    fun refreshContainerSizes() {
        viewModelScope.launch {
            val current = containers.value.ifEmpty { repository.containers.first() }
            val map = buildMap {
                for (c in current) {
                    put(c.id, WinePrefixManager.getContainerDiskUsageBytes(appContext, c.id))
                }
            }
            _containerSizes.value = map
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun postMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    suspend fun getContainerById(id: Long): ContainerEntity? = repository.getContainerById(id)

    suspend fun getAppById(id: Long): WindowsAppEntity? = repository.getAppById(id)

    suspend fun getInputProfileById(id: Long): InputProfileEntity? =
        repository.getInputProfileById(id)

    fun saveContainer(container: ContainerEntity, onDone: (Long) -> Unit = {}) {
        viewModelScope.launch {
            val id = repository.saveContainer(container)
            refreshContainerSizes()
            _snackbarMessage.value = "Kontainer '${container.name}' disimpan & disinkronkan."
            onDone(id)
        }
    }

    fun cloneContainer(container: ContainerEntity) {
        viewModelScope.launch {
            repository.cloneContainer(container)
            refreshContainerSizes()
            _snackbarMessage.value = "Kontainer '${container.name}' berhasil diduplikasi."
        }
    }

    fun deleteContainer(container: ContainerEntity) {
        viewModelScope.launch {
            repository.deleteContainer(container)
            refreshContainerSizes()
            _snackbarMessage.value = "Kontainer '${container.name}' dihapus."
        }
    }

    fun markLaunched(containerId: Long, appId: Long? = null) {
        viewModelScope.launch {
            repository.markContainerLaunched(containerId)
            if (appId != null && appId > 0L) {
                repository.markAppRun(appId)
            }
        }
    }

    fun analyzeExecutableUri(uri: Uri) {
        viewModelScope.launch {
            _isAnalyzingPe.value = true
            try {
                val result = PeBinaryParser.analyzeUri(appContext, uri)
                _pendingPeAnalysis.value = uri to result
            } catch (t: Throwable) {
                _snackbarMessage.value = "Gagal membaca berkas: ${t.localizedMessage ?: "Error I/O"}"
            } finally {
                _isAnalyzingPe.value = false
            }
        }
    }

    fun dismissPendingPeAnalysis() {
        _pendingPeAnalysis.value = null
    }

    fun analyzeGameFolderUri(uri: Uri) {
        viewModelScope.launch {
            _isScanningFolder.value = true
            try {
                try {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Throwable) {
                }
                val scan = SteamGameScanner.scanFolder(appContext, uri)
                _pendingFolderScan.value = scan
            } catch (t: Throwable) {
                _snackbarMessage.value = "Gagal memindai folder game: ${t.localizedMessage ?: "Error I/O"}"
            } finally {
                _isScanningFolder.value = false
            }
        }
    }

    fun dismissFolderScan() {
        _pendingFolderScan.value = null
    }

    fun registerScannedGameFolder(
        scanResult: SteamFolderScanResult,
        selectedExe: ScannedTreeFile,
        containerId: Long,
        displayName: String
    ) {
        viewModelScope.launch {
            _folderImportProgress.value = "Menyiapkan folder game..."
            try {
                val imported = WinePrefixManager.importGameFolderToContainer(
                    context = appContext,
                    containerId = containerId,
                    scanResult = scanResult,
                    selectedExeRelativePath = selectedExe.relativePath,
                    onProgress = { copied, total, name ->
                        _folderImportProgress.value = "Menyalin ($copied/$total): $name"
                    }
                )
                val analyzedPe = WinePrefixManager.let {
                    SteamGameScanner.analyzeLocalGameDirectory(
                        java.io.File(imported.gameDirPath),
                        selectedExe.relativePath
                    )
                } ?: scanResult.primaryPeAnalysis

                val entity = WindowsAppEntity(
                    containerId = containerId,
                    name = displayName.ifBlank { scanResult.folderName },
                    exeFileName = selectedExe.name,
                    sourceUri = selectedExe.documentUri.toString(),
                    localExePath = imported.exeLocalPath,
                    gameDirPath = imported.gameDirPath,
                    steamAppId = scanResult.steamAppId ?: "",
                    engineName = scanResult.detectedEngine,
                    isSteamPackage = scanResult.hasSteamApi || !scanResult.steamAppId.isNullOrBlank(),
                    architecture = analyzedPe?.architecture ?: "Unknown",
                    subsystem = analyzedPe?.subsystem ?: "Windows GUI",
                    graphicsApi = analyzedPe?.detectedGraphicsApi ?: scanResult.detectedEngine,
                    importedDllsCsv = analyzedPe?.importedDlls?.take(16)?.joinToString(",") ?: "",
                    fileSizeBytes = scanResult.totalSizeBytes.coerceAtLeast(imported.copiedBytes),
                    recommendedPreset = analyzedPe?.recommendedPreset ?: "Performance",
                    notes = scanResult.compatibilitySummary
                )
                repository.addWindowsApp(entity)
                refreshContainerSizes()
                _pendingFolderScan.value = null
                _snackbarMessage.value = "'${entity.name}' (${imported.copiedFilesCount} file) dipasang ke C:\\Steam\\..."
            } catch (t: Throwable) {
                _snackbarMessage.value = "Gagal mengimpor folder: ${t.localizedMessage ?: "Error"}"
            } finally {
                _folderImportProgress.value = null
            }
        }
    }

    fun registerAnalyzedApp(
        uri: Uri,
        analysis: PeAnalysisResult,
        containerId: Long,
        displayName: String,
        copyIntoDriveC: Boolean
    ) {
        viewModelScope.launch {
            val localPath = if (copyIntoDriveC) {
                WinePrefixManager.copyExecutableToContainer(
                    context = appContext,
                    containerId = containerId,
                    uri = uri,
                    fileName = analysis.fileName
                ) ?: ""
            } else {
                ""
            }

            val gameDir = if (localPath.isNotBlank()) java.io.File(localPath).parent ?: "" else ""
            val entity = WindowsAppEntity(
                containerId = containerId,
                name = displayName.ifBlank { analysis.fileName.substringBeforeLast('.') },
                exeFileName = analysis.fileName,
                sourceUri = uri.toString(),
                localExePath = localPath,
                gameDirPath = gameDir,
                steamAppId = "",
                engineName = analysis.detectedGraphicsApi,
                isSteamPackage = analysis.importedDlls.any { it.contains("steam_api", ignoreCase = true) },
                architecture = analysis.architecture,
                subsystem = analysis.subsystem,
                graphicsApi = analysis.detectedGraphicsApi,
                importedDllsCsv = analysis.importedDlls.take(16).joinToString(","),
                fileSizeBytes = analysis.fileSizeBytes,
                recommendedPreset = analysis.recommendedPreset,
                notes = analysis.diagnosticNote
            )
            repository.addWindowsApp(entity)
            refreshContainerSizes()
            _pendingPeAnalysis.value = null
            _snackbarMessage.value = "'${entity.name}' ditambahkan ke pustaka & kontainer."
        }
    }

    fun deleteWindowsApp(app: WindowsAppEntity) {
        viewModelScope.launch {
            repository.deleteWindowsApp(app)
            _snackbarMessage.value = "'${app.name}' dihapus dari daftar aplikasi."
        }
    }

    fun saveInputProfile(
        profile: InputProfileEntity,
        controls: List<VirtualControlItem>,
        opacity: Float
    ) {
        viewModelScope.launch {
            val updated = profile.copy(
                controlsJson = WinCoreRepository.encodeControls(controls),
                opacity = opacity.coerceIn(0.2f, 1.0f)
            )
            repository.saveInputProfile(updated)
            _snackbarMessage.value = "Profil kontrol '${updated.name}' disimpan."
        }
    }

    fun createNewInputProfile(name: String, baseControls: List<VirtualControlItem>) {
        viewModelScope.launch {
            val cleanName = name.ifBlank { "Custom Profile" }
            val entity = InputProfileEntity(
                name = cleanName,
                layoutType = "Custom",
                controlsJson = WinCoreRepository.encodeControls(baseControls),
                opacity = 0.72f
            )
            repository.saveInputProfile(entity)
            _snackbarMessage.value = "Profil kontrol '$cleanName' dibuat."
        }
    }

    fun deleteInputProfile(profile: InputProfileEntity) {
        viewModelScope.launch {
            repository.deleteInputProfile(profile)
            _snackbarMessage.value = "Profil '${profile.name}' dihapus."
        }
    }

    fun setGlobalHud(enabled: Boolean) {
        viewModelScope.launch { preferences.setGlobalHud(enabled) }
    }

    fun setControllerHaptics(enabled: Boolean) {
        viewModelScope.launch { preferences.setControllerHaptics(enabled) }
    }

    fun setAutoTuneBox64(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoTuneBox64(enabled) }
    }

    fun setHighContrastHud(enabled: Boolean) {
        viewModelScope.launch { preferences.setHighContrastHud(enabled) }
    }

    fun setTelemetryInterval(ms: Int) {
        viewModelScope.launch { preferences.setTelemetryInterval(ms) }
    }
}
