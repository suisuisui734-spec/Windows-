package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
object ContainersRoute

@Serializable
object AppsRoute

@Serializable
object ControlsRoute

@Serializable
object TuningRoute

@Serializable
data class ContainerEditorRoute(val containerId: Long = 0L)

@Serializable
data class WorkspaceRoute(val containerId: Long, val appId: Long = 0L)
