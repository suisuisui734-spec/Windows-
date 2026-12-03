package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.ContainerEntity
import com.example.data.InputProfileEntity
import com.example.data.WindowsAppEntity
import com.example.ui.WinCoreViewModel
import com.example.ui.components.TelemetryPill
import com.example.ui.navigation.AppsRoute
import com.example.ui.navigation.ContainerEditorRoute
import com.example.ui.navigation.ContainersRoute
import com.example.ui.navigation.ControlsRoute
import com.example.ui.navigation.TuningRoute
import com.example.ui.navigation.WorkspaceRoute
import com.example.ui.screens.AppsScreen
import com.example.ui.screens.ContainerEditorScreen
import com.example.ui.screens.ContainersScreen
import com.example.ui.screens.ControlsScreen
import com.example.ui.screens.TuningScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.WinCoreTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            WinCoreTheme(darkTheme = true, dynamicColor = false) {
                WinCoreApp()
            }
        }
    }
}

private data class TopLevelTab(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WinCoreApp(viewModel: WinCoreViewModel = viewModel()) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination

    val containers by viewModel.containers.collectAsStateWithLifecycle()
    val windowsApps by viewModel.windowsApps.collectAsStateWithLifecycle()
    val inputProfiles by viewModel.inputProfiles.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val containerSizes by viewModel.containerSizes.collectAsStateWithLifecycle()
    val pendingPeAnalysis by viewModel.pendingPeAnalysis.collectAsStateWithLifecycle()
    val isAnalyzingPe by viewModel.isAnalyzingPe.collectAsStateWithLifecycle()
    val pendingFolderScan by viewModel.pendingFolderScan.collectAsStateWithLifecycle()
    val isScanningFolder by viewModel.isScanningFolder.collectAsStateWithLifecycle()
    val folderImportProgress by viewModel.folderImportProgress.collectAsStateWithLifecycle()
    val globalPrefs by viewModel.globalPrefs.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val exePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeExecutableUri(uri)
            navController.navigate(AppsRoute) {
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeGameFolderUri(uri)
            navController.navigate(AppsRoute) {
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val topTabs = remember {
        listOf(
            TopLevelTab(
                route = ContainersRoute,
                labelRes = R.string.nav_containers,
                selectedIcon = Icons.Rounded.DeveloperBoard,
                unselectedIcon = Icons.Outlined.DeveloperBoard,
                testTag = "tab_containers"
            ),
            TopLevelTab(
                route = AppsRoute,
                labelRes = R.string.nav_apps,
                selectedIcon = Icons.Rounded.Apps,
                unselectedIcon = Icons.Outlined.Apps,
                testTag = "tab_apps"
            ),
            TopLevelTab(
                route = ControlsRoute,
                labelRes = R.string.nav_controls,
                selectedIcon = Icons.Rounded.Gamepad,
                unselectedIcon = Icons.Outlined.Gamepad,
                testTag = "tab_controls"
            ),
            TopLevelTab(
                route = TuningRoute,
                labelRes = R.string.nav_tuning,
                selectedIcon = Icons.Rounded.Speed,
                unselectedIcon = Icons.Outlined.Speed,
                testTag = "tab_tuning"
            )
        )
    }

    val isFullScreenRoute = currentDest?.hasRoute<ContainerEditorRoute>() == true ||
        currentDest?.hasRoute<WorkspaceRoute>() == true

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                if (!isFullScreenRoute) {
                    TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                TelemetryPill(
                                    label = "BOX64 + DXVK",
                                    accentColor = Cyan400
                                )
                            }
                        },
                        actions = {
                            telemetry?.let { hw ->
                                TelemetryPill(
                                    label = if (hw.gpu.vulkanSupported) "Vulkan" else "GLES",
                                    accentColor = Emerald400,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                }
            },
            bottomBar = {
                if (!isFullScreenRoute && !useRail) {
                    NavigationBar {
                        topTabs.forEach { tab ->
                            val selected = when (tab.route) {
                                ContainersRoute -> currentDest?.hasRoute<ContainersRoute>() == true
                                AppsRoute -> currentDest?.hasRoute<AppsRoute>() == true
                                ControlsRoute -> currentDest?.hasRoute<ControlsRoute>() == true
                                TuningRoute -> currentDest?.hasRoute<TuningRoute>() == true
                                else -> false
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(ContainersRoute) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!isFullScreenRoute && useRail) {
                    NavigationRail {
                        topTabs.forEach { tab ->
                            val selected = when (tab.route) {
                                ContainersRoute -> currentDest?.hasRoute<ContainersRoute>() == true
                                AppsRoute -> currentDest?.hasRoute<AppsRoute>() == true
                                ControlsRoute -> currentDest?.hasRoute<ControlsRoute>() == true
                                TuningRoute -> currentDest?.hasRoute<TuningRoute>() == true
                                else -> false
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(ContainersRoute) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentWidthModifier = if (isFullScreenRoute) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier.widthIn(max = 860.dp).fillMaxSize()
                    }

                    NavHost(
                        navController = navController,
                        startDestination = ContainersRoute,
                        modifier = contentWidthModifier
                    ) {
                        composable<ContainersRoute> {
                            ContainersScreen(
                                containers = containers,
                                containerSizes = containerSizes,
                                telemetry = telemetry,
                                onCreateContainer = {
                                    navController.navigate(ContainerEditorRoute(containerId = 0L))
                                },
                                onEditContainer = { id ->
                                    navController.navigate(ContainerEditorRoute(containerId = id))
                                },
                                onLaunchContainer = { id ->
                                    viewModel.markLaunched(id)
                                    navController.navigate(WorkspaceRoute(containerId = id, appId = 0L))
                                },
                                onCloneContainer = { viewModel.cloneContainer(it) },
                                onDeleteContainer = { viewModel.deleteContainer(it) },
                                onImportExe = { exePickerLauncher.launch(arrayOf("*/*")) },
                                onImportFolder = { folderPickerLauncher.launch(null) }
                            )
                        }

                        composable<AppsRoute> {
                            AppsScreen(
                                apps = windowsApps,
                                containers = containers,
                                pendingPeAnalysis = pendingPeAnalysis,
                                isAnalyzingPe = isAnalyzingPe,
                                pendingFolderScan = pendingFolderScan,
                                isScanningFolder = isScanningFolder,
                                folderImportProgress = folderImportProgress,
                                onPickExecutable = { exePickerLauncher.launch(arrayOf("*/*")) },
                                onPickGameFolder = { folderPickerLauncher.launch(null) },
                                onDismissAnalysis = { viewModel.dismissPendingPeAnalysis() },
                                onDismissFolderScan = { viewModel.dismissFolderScan() },
                                onRegisterApp = { uri, analysis, containerId, name, copy ->
                                    viewModel.registerAnalyzedApp(uri, analysis, containerId, name, copy)
                                },
                                onRegisterGameFolder = { scan, exe, containerId, name ->
                                    viewModel.registerScannedGameFolder(scan, exe, containerId, name)
                                },
                                onLaunchApp = { app ->
                                    viewModel.markLaunched(app.containerId, app.id)
                                    navController.navigate(WorkspaceRoute(containerId = app.containerId, appId = app.id))
                                },
                                onDeleteApp = { viewModel.deleteWindowsApp(it) }
                            )
                        }

                        composable<ControlsRoute> {
                            ControlsScreen(
                                profiles = inputProfiles,
                                onSaveProfile = { profile, controls, opacity ->
                                    viewModel.saveInputProfile(profile, controls, opacity)
                                },
                                onCreateProfile = { name, controls ->
                                    viewModel.createNewInputProfile(name, controls)
                                },
                                onDeleteProfile = { viewModel.deleteInputProfile(it) }
                            )
                        }

                        composable<TuningRoute> {
                            TuningScreen(
                                telemetry = telemetry,
                                globalPrefs = globalPrefs,
                                onRefreshTelemetry = { viewModel.refreshTelemetry() },
                                onToggleGlobalHud = { viewModel.setGlobalHud(it) },
                                onToggleHaptics = { viewModel.setControllerHaptics(it) },
                                onToggleAutoTune = { viewModel.setAutoTuneBox64(it) },
                                onToggleHighContrastHud = { viewModel.setHighContrastHud(it) },
                                onChangeTelemetryInterval = { viewModel.setTelemetryInterval(it) }
                            )
                        }

                        composable<ContainerEditorRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<ContainerEditorRoute>()
                            var loadedContainer by remember(route.containerId) {
                                mutableStateOf(containers.firstOrNull { it.id == route.containerId })
                            }
                            LaunchedEffect(route.containerId) {
                                if (route.containerId > 0L && loadedContainer == null) {
                                    loadedContainer = viewModel.getContainerById(route.containerId)
                                }
                            }
                            ContainerEditorScreen(
                                existingContainer = loadedContainer,
                                inputProfiles = inputProfiles,
                                telemetry = telemetry,
                                onBack = { navController.popBackStack() },
                                onSave = { updated ->
                                    viewModel.saveContainer(updated) {
                                        navController.popBackStack()
                                    }
                                }
                            )
                        }

                        composable<WorkspaceRoute> { backStackEntry ->
                            val route = backStackEntry.toRoute<WorkspaceRoute>()
                            var activeContainer by remember(route.containerId) {
                                mutableStateOf<ContainerEntity?>(containers.firstOrNull { it.id == route.containerId })
                            }
                            var activeApp by remember(route.appId) {
                                mutableStateOf<WindowsAppEntity?>(windowsApps.firstOrNull { it.id == route.appId })
                            }
                            var activeProfile by remember(activeContainer?.inputProfileId) {
                                mutableStateOf<InputProfileEntity?>(
                                    inputProfiles.firstOrNull { it.id == activeContainer?.inputProfileId }
                                        ?: inputProfiles.firstOrNull()
                                )
                            }

                            LaunchedEffect(route.containerId, route.appId) {
                                if (activeContainer == null) {
                                    activeContainer = viewModel.getContainerById(route.containerId)
                                }
                                if (route.appId > 0L && activeApp == null) {
                                    activeApp = viewModel.getAppById(route.appId)
                                }
                                activeContainer?.let { c ->
                                    activeProfile = viewModel.getInputProfileById(c.inputProfileId)
                                        ?: inputProfiles.firstOrNull()
                                }
                            }

                            WorkspaceScreen(
                                container = activeContainer,
                                launchedApp = activeApp,
                                inputProfile = activeProfile,
                                telemetry = telemetry,
                                globalPrefs = globalPrefs,
                                onExit = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
