package com.example.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.di.AppContainer
import com.example.domain.model.StudioType
import com.example.ui.DausonViewModelFactory
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.library.MediaLibraryScreen
import com.example.ui.library.MediaLibraryViewModel
import com.example.ui.modes.ModeSelectionScreen
import com.example.ui.modes.ModeSelectionViewModel
import com.example.ui.photo.PhotoEditorScreen
import com.example.ui.photo.PhotoEditorViewModel
import com.example.ui.projects.ProjectsScreen
import com.example.ui.projects.ProjectsViewModel
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.studio.StudioWorkspaceScreen
import com.example.ui.studio.StudioWorkspaceViewModel
import com.example.ui.video.VideoTrimScreen
import com.example.ui.video.VideoTrimViewModel
import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data class StudiosRoute(
    val studioTypeName: String = StudioType.VIDEO.name,
    val projectId: String? = null,
)

@Serializable
data class PhotoEditorRoute(
    val projectId: String? = null,
)

@Serializable
data class VideoTrimRoute(
    val projectId: String? = null,
)

@Serializable
data object ProjectsRoute

@Serializable
data object LibraryRoute

@Serializable
data object SettingsRoute

@Serializable
data object ModeSelectionRoute

private data class TopLevelDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
    val route: Any,
    val isMatch: (androidx.navigation.NavDestination?) -> Boolean,
)

@Composable
fun DausonAppRoot(
    appContainer: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val destinations = listOf(
        TopLevelDestination(
            labelRes = R.string.nav_home,
            selectedIcon = Icons.Rounded.Home,
            unselectedIcon = Icons.Outlined.Home,
            testTag = "nav_home",
            route = HomeRoute,
            isMatch = { it?.hasRoute<HomeRoute>() == true },
        ),
        TopLevelDestination(
            labelRes = R.string.nav_studios,
            selectedIcon = Icons.Rounded.Layers,
            unselectedIcon = Icons.Outlined.Layers,
            testTag = "nav_studios",
            route = StudiosRoute(),
            isMatch = {
                it?.hasRoute<StudiosRoute>() == true ||
                    it?.hasRoute<PhotoEditorRoute>() == true ||
                    it?.hasRoute<VideoTrimRoute>() == true
            },
        ),
        TopLevelDestination(
            labelRes = R.string.nav_projects,
            selectedIcon = Icons.Rounded.FolderCopy,
            unselectedIcon = Icons.Outlined.FolderCopy,
            testTag = "nav_projects",
            route = ProjectsRoute,
            isMatch = { it?.hasRoute<ProjectsRoute>() == true },
        ),
        TopLevelDestination(
            labelRes = R.string.nav_library,
            selectedIcon = Icons.Rounded.PermMedia,
            unselectedIcon = Icons.Outlined.PermMedia,
            testTag = "nav_library",
            route = LibraryRoute,
            isMatch = { it?.hasRoute<LibraryRoute>() == true },
        ),
        TopLevelDestination(
            labelRes = R.string.nav_settings,
            selectedIcon = Icons.Rounded.Tune,
            unselectedIcon = Icons.Outlined.Tune,
            testTag = "nav_settings",
            route = SettingsRoute,
            isMatch = {
                it?.hasRoute<SettingsRoute>() == true || it?.hasRoute<ModeSelectionRoute>() == true
            },
        ),
    )

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        destinations.forEach { dest ->
                            val selected = dest.isMatch(currentDestination)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        destinations.forEach { dest ->
                            val selected = dest.isMatch(currentDestination)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier.weight(1f),
                ) {
                    composable<HomeRoute> {
                        val homeViewModel: HomeViewModel = viewModel(
                            factory = DausonViewModelFactory(appContainer),
                        )
                        val state by homeViewModel.uiState.collectAsStateWithLifecycle()
                        HomeScreen(
                            state = state,
                            onOpenStudio = { studio, projectId ->
                                if (studio == StudioType.PHOTO) {
                                    navController.navigate(PhotoEditorRoute(projectId = projectId)) {
                                        launchSingleTop = true
                                    }
                                } else {
                                    navController.navigate(
                                        StudiosRoute(
                                            studioTypeName = studio.name,
                                            projectId = projectId,
                                        )
                                    ) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onOpenProjects = { navigateTopLevel(ProjectsRoute) },
                            onOpenMediaLibrary = { navigateTopLevel(LibraryRoute) },
                            onOpenSettings = { navigateTopLevel(SettingsRoute) },
                            onOpenModeSelection = {
                                navController.navigate(ModeSelectionRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onSelectMode = homeViewModel::selectEditingMode,
                            onCreateProject = { name, studioType, width, height, fps, useProxy ->
                                homeViewModel.createProject(name, studioType, width, height, fps, useProxy) { created ->
                                    if (created.studioType == StudioType.PHOTO) {
                                        navController.navigate(PhotoEditorRoute(projectId = created.id)) {
                                            launchSingleTop = true
                                        }
                                    } else {
                                        navController.navigate(
                                            StudiosRoute(
                                                studioTypeName = created.studioType.name,
                                                projectId = created.id,
                                            )
                                        )
                                    }
                                }
                            },
                            onRenameProject = homeViewModel::renameProject,
                            onDeleteProject = homeViewModel::deleteProject,
                            onClearStatus = homeViewModel::clearStatusMessage,
                        )
                    }

                    composable<StudiosRoute> { entry ->
                        val args = entry.toRoute<StudiosRoute>()
                        val initialStudio = StudioType.fromStorageKey(args.studioTypeName)
                        val workspaceViewModel: StudioWorkspaceViewModel = viewModel(
                            key = "studio_${args.studioTypeName}_${args.projectId}",
                            factory = DausonViewModelFactory(
                                container = appContainer,
                                initialProjectId = args.projectId,
                                initialStudioType = initialStudio,
                            ),
                        )
                        val state by workspaceViewModel.uiState.collectAsStateWithLifecycle()
                        StudioWorkspaceScreen(
                            state = state,
                            onSwitchStudio = workspaceViewModel::switchStudio,
                            onOpenProject = workspaceViewModel::openProject,
                            onCloseProject = workspaceViewModel::closeActiveProject,
                            onSelectMode = workspaceViewModel::selectEditingMode,
                            onOpenModeSelection = {
                                navController.navigate(ModeSelectionRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenPhotoEditor = { projectId ->
                                navController.navigate(PhotoEditorRoute(projectId = projectId)) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenVideoTrimmer = { projectId ->
                                navController.navigate(VideoTrimRoute(projectId = projectId)) {
                                    launchSingleTop = true
                                }
                            },
                            onCreateProject = workspaceViewModel::createProjectAndOpen,
                            onImportAndLinkMedia = workspaceViewModel::importAndLinkMedia,
                            onLinkExistingAsset = workspaceViewModel::linkExistingAsset,
                            onUnlinkAsset = workspaceViewModel::unlinkAsset,
                            onSaveSnapshot = workspaceViewModel::saveProjectSnapshot,
                            onClearStatus = workspaceViewModel::clearStatusMessage,
                        )
                    }

                    composable<PhotoEditorRoute> { entry ->
                        val args = entry.toRoute<PhotoEditorRoute>()
                        val photoViewModel: PhotoEditorViewModel = viewModel(
                            key = "photo_editor_${args.projectId ?: "new"}",
                            factory = DausonViewModelFactory(
                                container = appContainer,
                                initialProjectId = args.projectId,
                                initialStudioType = StudioType.PHOTO,
                            ),
                        )
                        val state by photoViewModel.uiState.collectAsStateWithLifecycle()
                        PhotoEditorScreen(
                            state = state,
                            viewModel = photoViewModel,
                            onNavigateBack = {
                                if (!navController.popBackStack()) {
                                    navigateTopLevel(HomeRoute)
                                }
                            },
                            onOpenModeSelection = {
                                navController.navigate(ModeSelectionRoute) {
                                    launchSingleTop = true
                                }
                            },
                        )
                    }

                    composable<VideoTrimRoute> { entry ->
                        val args = entry.toRoute<VideoTrimRoute>()
                        val videoTrimViewModel: VideoTrimViewModel = viewModel(
                            key = "video_trim_${args.projectId ?: "new"}",
                            factory = DausonViewModelFactory(
                                container = appContainer,
                                initialProjectId = args.projectId,
                                initialStudioType = StudioType.VIDEO,
                            ),
                        )
                        val state by videoTrimViewModel.uiState.collectAsStateWithLifecycle()
                        VideoTrimScreen(
                            state = state,
                            viewModel = videoTrimViewModel,
                            onNavigateBack = {
                                if (!navController.popBackStack()) {
                                    navigateTopLevel(HomeRoute)
                                }
                            },
                        )
                    }

                    composable<ProjectsRoute> {
                        val projectsViewModel: ProjectsViewModel = viewModel(
                            factory = DausonViewModelFactory(appContainer),
                        )
                        val state by projectsViewModel.uiState.collectAsStateWithLifecycle()
                        ProjectsScreen(
                            state = state,
                            onReturnHome = { navigateTopLevel(HomeRoute) },
                            onOpenProject = { studio, projectId ->
                                if (studio == StudioType.PHOTO) {
                                    navController.navigate(PhotoEditorRoute(projectId = projectId)) {
                                        launchSingleTop = true
                                    }
                                } else {
                                    navController.navigate(
                                        StudiosRoute(
                                            studioTypeName = studio.name,
                                            projectId = projectId,
                                        )
                                    )
                                }
                            },
                            onSelectStudioFilter = projectsViewModel::setStudioFilter,
                            onSelectStatusFilter = projectsViewModel::setStatusFilter,
                            onCreateProject = { name, studioType, width, height, fps, useProxy ->
                                projectsViewModel.createProject(name, studioType, width, height, fps, useProxy) { created ->
                                    if (created.studioType == StudioType.PHOTO) {
                                        navController.navigate(PhotoEditorRoute(projectId = created.id)) {
                                            launchSingleTop = true
                                        }
                                    } else {
                                        navController.navigate(
                                            StudiosRoute(
                                                studioTypeName = created.studioType.name,
                                                projectId = created.id,
                                            )
                                        )
                                    }
                                }
                            },
                            onUpdateStatus = projectsViewModel::updateStatus,
                            onRenameProject = projectsViewModel::renameProject,
                            onDeleteProject = projectsViewModel::deleteProject,
                        )
                    }

                    composable<LibraryRoute> {
                        val libraryViewModel: MediaLibraryViewModel = viewModel(
                            factory = DausonViewModelFactory(appContainer),
                        )
                        val state by libraryViewModel.uiState.collectAsStateWithLifecycle()
                        MediaLibraryScreen(
                            state = state,
                            onSelectFilter = libraryViewModel::setFilter,
                            onImportMedia = libraryViewModel::importMedia,
                            onImportCancelled = libraryViewModel::onImportCancelled,
                            onRelinkMedia = libraryViewModel::relinkMedia,
                            onVerifyLinks = libraryViewModel::verifyAllLinks,
                            onDeleteAsset = libraryViewModel::deleteAsset,
                            onClearStatus = libraryViewModel::clearStatusMessage,
                        )
                    }

                    composable<SettingsRoute> {
                        val settingsViewModel: SettingsViewModel = viewModel(
                            factory = DausonViewModelFactory(appContainer),
                        )
                        val state by settingsViewModel.uiState.collectAsStateWithLifecycle()
                        SettingsScreen(
                            state = state,
                            onSelectMode = settingsViewModel::setEditingMode,
                            onOpenModeSelection = {
                                navController.navigate(ModeSelectionRoute) {
                                    launchSingleTop = true
                                }
                            },
                            onToggleDarkTheme = settingsViewModel::setDarkTheme,
                            onToggleProxyEditing = settingsViewModel::setProxyEditing,
                            onToggleAutosave = settingsViewModel::setAutosave,
                            onRefreshDiagnostics = settingsViewModel::refreshDiagnostics,
                            onClearCache = settingsViewModel::clearCaches,
                            onClearStatus = settingsViewModel::clearStatusMessage,
                        )
                    }

                    composable<ModeSelectionRoute> {
                        val modeViewModel: ModeSelectionViewModel = viewModel(
                            factory = DausonViewModelFactory(appContainer),
                        )
                        val state by modeViewModel.uiState.collectAsStateWithLifecycle()
                        ModeSelectionScreen(
                            state = state,
                            onSelectMode = modeViewModel::selectMode,
                            onToggleProxyEditing = modeViewModel::setProxyEditing,
                            onRefreshDiagnostics = modeViewModel::refreshDiagnostics,
                            onClearFeedback = modeViewModel::clearFeedback,
                            onNavigateBack = {
                                if (!navController.popBackStack()) {
                                    navigateTopLevel(HomeRoute)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
