package com.example.ui.screens

import com.example.R
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerOff
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.OperatingMode
import com.example.model.AppState
import com.example.model.BatchFreezeProgress
import com.example.model.InstalledAppItem
import com.example.ui.components.AppIconImage
import com.example.ui.components.BadgeShape
import com.example.ui.components.ExpressiveIconButton
import com.example.ui.components.ExpressiveLoader
import com.example.ui.components.ExpressiveMenu
import com.example.ui.components.ExpressiveMenuDivider
import com.example.ui.components.ExpressiveMenuGroup
import com.example.ui.components.ExpressiveMenuItem
import com.example.ui.components.ExpressiveProgress
import com.example.ui.components.ExpressiveSearchField
import com.example.ui.components.SectionHeader
import com.example.ui.components.TonalPill
import com.example.ui.components.ZzGlyph
import com.example.ui.components.badgeShape
import com.example.ui.components.rememberGroupedShape
import com.example.ui.components.stateColors
import com.example.ui.theme.StateEvading
import com.example.ui.theme.StateFree
import com.example.ui.theme.StateFreeBg
import com.example.ui.theme.StateWorking
import com.example.ui.theme.StateWorkingBg
import com.example.ui.viewmodel.PureStopViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DashboardScreen(viewModel: PureStopViewModel) {
    val operatingMode by viewModel.operatingMode.collectAsState()
    val allManagedApps by viewModel.allManagedApps.collectAsState()
    val pendingApps by viewModel.pendingApps.collectAsState()
    val notHibernatingApps by viewModel.notHibernatingApps.collectAsState()
    val willHibernateSoonApps by viewModel.willHibernateSoonApps.collectAsState()
    val hibernatedApps by viewModel.hibernatedApps.collectAsState()
    val allInstalledApps by viewModel.allInstalledApps.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isLoadingAddApps by viewModel.isLoadingAddApps.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val showAddAppsSheet by viewModel.showAddAppsSheet.collectAsState()
    val showCutBootDialog by viewModel.showCutBootDialog.collectAsState()
    val isInitialScanCompleted by viewModel.isInitialScanCompleted.collectAsState()
    val hideSystemAppsInAddList by viewModel.hideSystemAppsInAddList.collectAsState()
    val addAppSortOption by viewModel.addAppSortOption.collectAsState()
    val selectedAppForWakeup by viewModel.selectedAppForWakeup.collectAsState()
    val pathsLoading by viewModel.pathsLoading.collectAsState()
    val batchProgress by viewModel.batchProgress.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val showWakeUpManagerDialog by viewModel.showWakeUpManagerDialog.collectAsState()
    val showRamUsageDialog by viewModel.showRamUsageDialog.collectAsState()
    val systemRamOverview by viewModel.systemRamOverview.collectAsState()
    val appsRamList by viewModel.appsRamList.collectAsState()
    val isLoadingRam by viewModel.isLoadingRam.collectAsState()
    val hideSystemAppsInRam by viewModel.hideSystemAppsInRam.collectAsState()
    val hibernatedPackageNames by viewModel.hibernatedPackageNames.collectAsState()
    val showExportDialog by viewModel.showExportDialog.collectAsState()
    val showImportDialog by viewModel.showImportDialog.collectAsState()
    val detectedWakeUpEvents by viewModel.detectedWakeUpEvents.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    var showMenu by remember { mutableStateOf(false) }
    var showSelectionMenu by remember { mutableStateOf(false) }
    var showModeDialog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var isSearchExpanded by remember { mutableStateOf(false) }
    var isHibernatedSectionExpanded by remember { mutableStateOf(true) }

    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // requestFocus throws when the field is not attached yet (it sits inside AnimatedVisibility).
    fun focusSearchSafely() {
        try {
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        } catch (e: Exception) {
            // Field not attached yet
        }
    }

    LaunchedEffect(isSearchExpanded) {
        if (isSearchExpanded) {
            kotlinx.coroutines.delay(120)
            focusSearchSafely()
        }
    }

    var selected by remember { mutableStateOf(setOf<String>()) }
    val isMultiSelectMode = selected.isNotEmpty()

    // Drop selections of apps that disappeared from the list
    LaunchedEffect(allManagedApps) {
        val known = allManagedApps.map { it.packageName }.toSet()
        if (selected.any { !known.contains(it) }) selected = selected.intersect(known)
    }

    BackHandler(enabled = isMultiSelectMode) { selected = emptySet() }
    BackHandler(enabled = showSettings && !isMultiSelectMode) { showSettings = false }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    fun matches(app: InstalledAppItem): Boolean =
        searchQuery.isBlank() ||
            app.appName.contains(searchQuery, ignoreCase = true) ||
            app.packageName.contains(searchQuery, ignoreCase = true)

    val filteredNotHibernating = remember(notHibernatingApps, searchQuery) { notHibernatingApps.filter { matches(it) } }
    val filteredWillHibernateSoon = remember(willHibernateSoonApps, searchQuery) { willHibernateSoonApps.filter { matches(it) } }
    val filteredHibernated = remember(hibernatedApps, searchQuery) { hibernatedApps.filter { matches(it) } }

    val stoppableCount = remember(pendingApps) {
        pendingApps.count { it.state != AppState.WORKING_STATE || it.ignoreWorkingState }
    }
    val protectedWorkingCount = remember(pendingApps) {
        pendingApps.count { it.state == AppState.WORKING_STATE && !it.ignoreWorkingState }
    }

    val listState = rememberLazyListState()
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (isMultiSelectMode) {
                    val selectedApps = allManagedApps.filter { selected.contains(it.packageName) }
                    val selectable = if (searchQuery.isBlank()) pendingApps else (filteredNotHibernating + filteredWillHibernateSoon)
                    val allSelected = selectable.isNotEmpty() && selectable.all { selected.contains(it.packageName) }
                    SelectionTopBar(
                        selectedApps = selectedApps,
                        allSelected = allSelected,
                        menuExpanded = showSelectionMenu,
                        onMenuExpandedChange = { showSelectionMenu = it },
                        onClose = { selected = emptySet() },
                        onSelectAll = {
                            selected = if (allSelected) emptySet() else selectable.map { it.packageName }.toSet()
                        },
                        onHibernate = {
                            viewModel.forceStopSelected(selectedApps)
                            selected = emptySet()
                        },
                        viewModel = viewModel,
                        operatingMode = operatingMode,
                        onDone = { selected = emptySet() }
                    )
                } else {
                    CenterAlignedTopAppBar(
                        navigationIcon = {
                            ModePill(
                                isRoot = operatingMode == OperatingMode.ROOT,
                                onClick = { showModeDialog = true },
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        },
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            Brush.linearGradient(
                                                listOf(Color(0xFF2563EB), Color(0xFF4F46E5), Color(0xFF7C3AED))
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_launcher_foreground),
                                        contentDescription = null,
                                        modifier = Modifier.requiredSize(46.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "ForCify",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        },
                        actions = {
                            ExpressiveIconButton(
                                icon = Icons.Rounded.Search,
                                contentDescription = "Search apps",
                                onClick = {
                                    isSearchExpanded = !isSearchExpanded
                                    if (!isSearchExpanded) {
                                        viewModel.setSearchQuery("")
                                        keyboardController?.hide()
                                    }
                                },
                                container = if (isSearchExpanded) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                content = if (isSearchExpanded) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val cookie = badgeShape(BadgeShape.COOKIE)
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .size(42.dp)
                                    .testTag("add_apps_top_button")
                                    .clip(cookie)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable { viewModel.openAddApps() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Add apps to freeze list",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Box(modifier = Modifier.padding(end = 8.dp)) {
                                ExpressiveIconButton(
                                    icon = Icons.Rounded.MoreVert,
                                    contentDescription = "Options",
                                    onClick = { showMenu = true }
                                )
                                ExpressiveMenu(
                                    expanded = showMenu,
                                    onDismissRequest = { showMenu = false }
                                ) {
                                    ExpressiveMenuGroup {
                                        MenuRow(Icons.Default.Refresh, "Refresh status", "Scan all apps again") {
                                            showMenu = false
                                            viewModel.refreshApps()
                                        }
                                        MenuRow(Icons.Default.PowerOff, "Cut boot receivers", "Stop apps starting at boot") {
                                            showMenu = false
                                            viewModel.openCutBootDialog()
                                        }
                                        MenuRow(Icons.Default.Memory, "RAM usage", "See which apps use memory") {
                                            showMenu = false
                                            viewModel.openRamUsageDialog()
                                        }
                                    }
                                    ExpressiveMenuDivider()
                                    ExpressiveMenuGroup {
                                        MenuRow(Icons.Default.Settings, "Settings", "Hibernation, mode and lists") {
                                            showMenu = false
                                            showSettings = true
                                        }
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                }
            },
            floatingActionButton = {
                if (!isMultiSelectMode && allManagedApps.isNotEmpty()) {
                    val hasStoppable = stoppableCount > 0
                    val label = when {
                        stoppableCount > 0 -> "Force stop ($stoppableCount)"
                        protectedWorkingCount > 0 -> "Protected ($protectedWorkingCount)"
                        else -> "All hibernated"
                    }
                    CompactStopButton(
                        label = label,
                        highlighted = hasStoppable,
                        expanded = fabExpanded,
                        onClick = { viewModel.forceStopAllRunning() },
                        modifier = Modifier
                            .testTag("force_stop_fab_button")
                            .navigationBarsPadding()
                            .padding(bottom = 8.dp, end = 4.dp)
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AnimatedVisibility(visible = isSearchExpanded && !isMultiSelectMode) {
                    ExpressiveSearchField(
                        value = searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = "Filter apps",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        inputModifier = Modifier.focusRequester(searchFocusRequester)
                    )
                }

                if (isLoading && allManagedApps.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ExpressiveLoader(size = 56.dp)
                    }
                } else if (allManagedApps.isEmpty()) {
                    if (!isInitialScanCompleted) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            ExpressiveLoader(size = 56.dp)
                        }
                    } else {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            EmptyStateView(
                                isSearchActive = searchQuery.isNotBlank(),
                                onAddApps = { viewModel.openAddApps() },
                                onImportApps = { viewModel.openImportDialog() }
                            )
                        }
                    }
                } else if (searchQuery.isNotBlank() && filteredNotHibernating.isEmpty() &&
                    filteredWillHibernateSoon.isEmpty() && filteredHibernated.isEmpty()
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No apps match \"$searchQuery\"",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (isInitialScanCompleted && filteredNotHibernating.isEmpty() &&
                            filteredWillHibernateSoon.isEmpty() && searchQuery.isBlank()
                        ) {
                            item(key = "all_clean_banner") {
                                AllHibernatedBanner(count = allManagedApps.size)
                            }
                        }

                        if (filteredNotHibernating.isNotEmpty()) {
                            item(key = "header_not_hibernating") {
                                SectionHeader(
                                    title = if (isMultiSelectMode) "Long press or tap apps to select"
                                    else "Not hibernating automatically (${filteredNotHibernating.size})",
                                    trailing = if (!isMultiSelectMode && protectedWorkingCount > 0)
                                        "$protectedWorkingCount working protected"
                                    else "${filteredNotHibernating.size} running",
                                    trailingColor = if (!isMultiSelectMode && protectedWorkingCount > 0) StateWorking
                                    else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 0.dp)
                                )
                            }
                            items(filteredNotHibernating.size, key = { filteredNotHibernating[it].packageName }) { index ->
                                val app = filteredNotHibernating[index]
                                AppRowItem(
                                    app = app,
                                    index = index,
                                    count = filteredNotHibernating.size,
                                    selected = selected.contains(app.packageName),
                                    selectionMode = isMultiSelectMode,
                                    detectedWakeUpCount = remember(detectedWakeUpEvents, app.packageName, app.isWakeUpMonitoringEnabled) {
                                        if (app.isWakeUpMonitoringEnabled) detectedWakeUpEvents.count { it.packageName == app.packageName && !it.isCut } else 0
                                    },
                                    onToggleSelect = {
                                        selected = if (selected.contains(app.packageName)) selected - app.packageName else selected + app.packageName
                                    },
                                    onOpen = { viewModel.selectAppForWakeup(app) }
                                )
                            }
                        }

                        if (filteredWillHibernateSoon.isNotEmpty()) {
                            item(key = "header_will_hibernate") {
                                SectionHeader(
                                    title = "Will hibernate soon after screen goes off (${filteredWillHibernateSoon.size})",
                                    trailing = "${filteredWillHibernateSoon.size} pending",
                                    trailingColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(filteredWillHibernateSoon.size, key = { filteredWillHibernateSoon[it].packageName }) { index ->
                                val app = filteredWillHibernateSoon[index]
                                AppRowItem(
                                    app = app,
                                    index = index,
                                    count = filteredWillHibernateSoon.size,
                                    selected = selected.contains(app.packageName),
                                    selectionMode = isMultiSelectMode,
                                    detectedWakeUpCount = remember(detectedWakeUpEvents, app.packageName, app.isWakeUpMonitoringEnabled) {
                                        if (app.isWakeUpMonitoringEnabled) detectedWakeUpEvents.count { it.packageName == app.packageName && !it.isCut } else 0
                                    },
                                    onToggleSelect = {
                                        selected = if (selected.contains(app.packageName)) selected - app.packageName else selected + app.packageName
                                    },
                                    onOpen = { viewModel.selectAppForWakeup(app) }
                                )
                            }
                        }

                        if (filteredHibernated.isNotEmpty()) {
                            item(key = "header_hibernated") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .clickable { isHibernatedSectionExpanded = !isHibernatedSectionExpanded }
                                        .padding(horizontal = 20.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = if (isHibernatedSectionExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Hibernated (${filteredHibernated.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = if (isHibernatedSectionExpanded) "Collapse" else "Expand",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (isHibernatedSectionExpanded) {
                                items(filteredHibernated.size, key = { filteredHibernated[it].packageName }) { index ->
                                    val app = filteredHibernated[index]
                                    AppRowItem(
                                        app = app,
                                        index = index,
                                        count = filteredHibernated.size,
                                        selected = selected.contains(app.packageName),
                                        selectionMode = isMultiSelectMode,
                                        hibernated = true,
                                        detectedWakeUpCount = remember(detectedWakeUpEvents, app.packageName, app.isWakeUpMonitoringEnabled) {
                                            if (app.isWakeUpMonitoringEnabled) detectedWakeUpEvents.count { it.packageName == app.packageName && !it.isCut } else 0
                                        },
                                        onToggleSelect = {
                                            selected = if (selected.contains(app.packageName)) selected - app.packageName else selected + app.packageName
                                        },
                                        onOpen = { viewModel.selectAppForWakeup(app) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Settings page, slides over the dashboard
        AnimatedVisibility(
            visible = showSettings,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(tween(150)),
            exit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
            ) + fadeOut(tween(120))
        ) {
            SettingsScreen(
                viewModel = viewModel,
                onBack = { showSettings = false }
            )
        }
    }

    if (showAddAppsSheet) {
        AddAppsDialog(
            allApps = allInstalledApps,
            managedPackageNames = allManagedApps.map { it.packageName }.toSet(),
            hideSystemApps = hideSystemAppsInAddList,
            onToggleHideSystemApps = { viewModel.setHideSystemAppsInAddList(it) },
            sortOption = addAppSortOption,
            onSelectSortOption = { viewModel.setAddAppSortOption(it) },
            isLoading = isLoadingAddApps,
            onDismiss = { viewModel.closeAddApps() },
            onConfirmAdd = { picked -> viewModel.addAppsToFreezeList(picked) }
        )
    }

    if (showCutBootDialog) {
        CutBootReceiversDialog(
            viewModel = viewModel,
            onDismiss = { viewModel.closeCutBootDialog() }
        )
    }

    if (showWakeUpManagerDialog) {
        WakeUpPathsManagerDialog(
            viewModel = viewModel,
            onDismiss = { viewModel.closeWakeUpManager() }
        )
    }

    selectedAppForWakeup?.let { app ->
        WakeUpCutDialog(
            app = app,
            operatingMode = operatingMode,
            isLoading = pathsLoading,
            events = detectedWakeUpEvents.filter { it.packageName == app.packageName },
            onDismiss = { viewModel.selectAppForWakeup(null) },
            onTogglePath = { item, path, cut -> viewModel.toggleSpecificWakeUpPath(item, path, cut) },
            onCutSafePaths = { item -> viewModel.cutSafeWakeUpPaths(item) },
            onCutAllPaths = { item -> viewModel.cutAllWakeUpPaths(item) },
            onRestoreAllPaths = { item -> viewModel.restoreAllWakeUpPaths(item) },
            onForceStop = { item -> viewModel.forceStopSingle(item) },
            onToggleMonitor = { enabled -> viewModel.setWakeUpMonitoring(app.packageName, enabled) },
            onCutDetectedEvent = { event -> viewModel.cutDetectedWakeUpEvent(event) },
            onRestoreDetectedEvent = { event -> viewModel.restoreDetectedWakeUpEvent(event) },
            onDismissDetectedEvent = { event -> viewModel.dismissDetectedWakeUpEvent(event) },
            onOpenAppSettings = { viewModel.openAppSettingsScreen(app.packageName) }
        )
    }

    if (batchProgress.isRunning) {
        BatchProgressDialog(
            progress = batchProgress,
            onDismiss = { viewModel.engine.dismissBatchProgress() }
        )
    }

    if (showModeDialog) {
        ModeSwitchDialog(
            currentMode = operatingMode,
            onSelectMode = { newMode ->
                viewModel.selectOperatingMode(newMode)
                showModeDialog = false
            },
            onDismiss = { showModeDialog = false }
        )
    }

    if (showRamUsageDialog) {
        RamUsageBottomSheet(
            ramOverview = systemRamOverview,
            appsRamList = appsRamList,
            hibernatedPackages = hibernatedPackageNames,
            hideSystemApps = hideSystemAppsInRam,
            onToggleHideSystemApps = { viewModel.setHideSystemAppsInRam(it) },
            isLoading = isLoadingRam,
            onDismiss = { viewModel.closeRamUsageDialog() },
            onRefresh = { viewModel.refreshRamUsage() },
            onStopApp = { pkg -> viewModel.stopAppFromRam(pkg) }
        )
    }

    if (showExportDialog) {
        AppListExportDialog(viewModel = viewModel, onDismiss = { viewModel.closeExportDialog() })
    }

    if (showImportDialog) {
        AppListImportDialog(viewModel = viewModel, onDismiss = { viewModel.closeImportDialog() })
    }
}

// ---------------------------------------------------------------------------------------------
// Top bars and menus
// ---------------------------------------------------------------------------------------------

@Composable
private fun ModePill(isRoot: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val container = if (isRoot) MaterialTheme.colorScheme.primaryContainer else StateFreeBg
    val content = if (isRoot) MaterialTheme.colorScheme.onPrimaryContainer else StateFree
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isRoot) Icons.Default.Bolt else Icons.Default.Shield,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = if (isRoot) "Root" else "Non-root",
            style = MaterialTheme.typography.labelMedium,
            color = content
        )
    }
}

@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    ExpressiveMenuItem(
        icon = icon,
        title = title,
        onClick = onClick,
        subtitle = subtitle,
        checked = checked == true,
        enabled = enabled,
        destructive = destructive
    )
}

/**
 * Greenify style selection bar: a solid bar with the selection count, the zZ hibernate button
 * and one overflow menu. It replaces the per-app Stop buttons and 3-dot menus.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(
    selectedApps: List<InstalledAppItem>,
    allSelected: Boolean,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onHibernate: () -> Unit,
    viewModel: PureStopViewModel,
    operatingMode: OperatingMode,
    onDone: () -> Unit
) {
    val single = selectedApps.singleOrNull()
    val pkgs = selectedApps.map { it.packageName }.toSet()
    val isRoot = operatingMode == OperatingMode.ROOT

    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Clear selection")
            }
        },
        title = {
            Text(
                text = single?.appName ?: "${selectedApps.size} selected",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        actions = {
            IconButton(onClick = onSelectAll) {
                Icon(
                    imageVector = Icons.Rounded.SelectAll,
                    contentDescription = if (allSelected) "Deselect all" else "Select all"
                )
            }
            IconButton(onClick = onHibernate) {
                ZzGlyph(color = MaterialTheme.colorScheme.onPrimaryContainer, size = 20.sp)
            }
            Box {
                IconButton(onClick = { onMenuExpandedChange(true) }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Options")
                }
                ExpressiveMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { onMenuExpandedChange(false) },
                    minWidth = 270.dp
                ) {
                    val monitorAllOn = selectedApps.isNotEmpty() && selectedApps.all { it.isWakeUpMonitoringEnabled }
                    val ignoreAllOn = selectedApps.isNotEmpty() && selectedApps.all { it.ignoreWorkingState }
                    val restrictAllOn = selectedApps.isNotEmpty() && selectedApps.all { it.isRestrictedForeground }

                    ExpressiveMenuGroup {
                    if (single != null) {
                        MenuRow(Icons.Default.PlayArrow, "Run", "Open app in foreground") {
                            onMenuExpandedChange(false)
                            viewModel.launchApp(single.packageName)
                        }
                        MenuRow(Icons.Default.Sensors, "Inspect wake-ups", "See what can start this app") {
                            onMenuExpandedChange(false)
                            viewModel.selectAppForWakeup(single)
                            onDone()
                        }
                    }
                    MenuRow(
                        icon = Icons.Default.Bolt,
                        title = "Monitor wake-up path",
                        subtitle = if (isRoot) "Catch what starts the app in the background" else "Needs root",
                        checked = monitorAllOn,
                        enabled = isRoot
                    ) {
                        onMenuExpandedChange(false)
                        viewModel.setWakeUpMonitoringBatch(pkgs, !monitorAllOn)
                    }
                    }
                    ExpressiveMenuDivider()
                    ExpressiveMenuGroup {
                    MenuRow(
                        icon = Icons.Default.HourglassTop,
                        title = "Ignore working state",
                        subtitle = "Hibernate even if in recent tasks or playing media",
                        checked = ignoreAllOn
                    ) {
                        onMenuExpandedChange(false)
                        viewModel.setIgnoreWorkingStateBatch(pkgs, !ignoreAllOn)
                    }
                    MenuRow(
                        icon = Icons.Default.Block,
                        title = "Restrict running as foreground",
                        subtitle = "Prevent sticky background notifications",
                        checked = restrictAllOn
                    ) {
                        onMenuExpandedChange(false)
                        viewModel.setRestrictForegroundBatch(pkgs, !restrictAllOn)
                    }
                    }
                    ExpressiveMenuDivider()
                    ExpressiveMenuGroup {
                    MenuRow(Icons.Default.Delete, "Remove from ForCify", destructive = true) {
                        onMenuExpandedChange(false)
                        viewModel.removeAppsFromFreezeList(pkgs)
                        onDone()
                    }
                    }
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            actionIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}

/** Compact floating pill. The label folds away when the list is scrolled. */
@Composable
private fun CompactStopButton(
    label: String,
    highlighted: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        label = "fabContainer"
    )
    val content = if (highlighted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(22.dp),
        color = container,
        contentColor = content,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.PowerSettingsNew,
                contentDescription = "Force stop",
                modifier = Modifier.size(18.dp)
            )
            AnimatedVisibility(visible = expanded) {
                Row {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// List rows
// ---------------------------------------------------------------------------------------------

/**
 * One app. Tap opens the wake-up sheet, long press starts selection (Greenify style).
 * Rows of one section are joined: big outer corners, small corners between neighbours.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.AppRowItem(
    app: InstalledAppItem,
    index: Int,
    count: Int,
    selected: Boolean,
    selectionMode: Boolean,
    detectedWakeUpCount: Int,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    hibernated: Boolean = false
) {
    val shape: Shape = rememberGroupedShape(index = index, count = count, expanded = selected)
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        label = "rowContainer"
    )

    val isActuallyHibernated = hibernated || app.isStoppedState ||
        app.state == AppState.BACKGROUND_FREE || app.stateDetail.equals("Hibernated", ignoreCase = true)
    val stateText = when {
        app.stateDetail.isNotBlank() && app.stateDetail != "Hibernated" && app.stateDetail != "Pending Hibernation" -> app.stateDetail
        app.state == AppState.EVADING_RESTRICTIONS -> "Running as foreground (evading restrictions)"
        app.state == AppState.FOREGROUND -> "Foreground"
        app.state == AppState.WORKING_STATE ->
            if (app.secondaryDetail.contains("recent", ignoreCase = true)) "In recent tasks (protected)" else "Working state"
        else -> ""
    }
    val stateColor = when (app.state) {
        AppState.EVADING_RESTRICTIONS -> StateEvading
        AppState.WORKING_STATE -> StateWorking
        AppState.FOREGROUND -> stateColors(AppState.FOREGROUND).second
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier
            .animateItem()
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(
                onClick = { if (selectionMode) onToggleSelect() else onOpen() },
                onLongClick = onToggleSelect
            ),
        shape = shape,
        color = container
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(48.dp)) {
                AppIconImage(
                    drawable = app.icon,
                    appName = app.appName,
                    size = 48.dp,
                    packageName = app.packageName
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = selected,
                    modifier = Modifier.align(Alignment.BottomEnd),
                    enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
                    exit = scaleOut() + fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .border(2.dp, container, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (stateText.isNotBlank()) {
                    Text(
                        text = stateText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = stateColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (isActuallyHibernated) {
                    Text(
                        text = "Hibernated",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StateFree
                    )
                }
                for (line in app.secondaryDetail.lines()) {
                    val trimmed = line.trim()
                    if (trimmed.isNotBlank() && trimmed != "Will hibernate after screen off" && trimmed != "Pending Hibernation") {
                        Text(
                            text = trimmed,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (detectedWakeUpCount > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                TonalPill(
                    text = "$detectedWakeUpCount wake-up${if (detectedWakeUpCount > 1) "s" else ""}",
                    container = StateWorkingBg,
                    content = StateWorking,
                    icon = Icons.Default.Bolt
                )
            } else if (app.isWakeUpMonitoringEnabled) {
                Spacer(modifier = Modifier.width(8.dp))
                TonalPill(
                    text = "Monitoring",
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                    icon = Icons.Default.Sensors
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Empty and info states
// ---------------------------------------------------------------------------------------------

@Composable
private fun AllHibernatedBanner(count: Int) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        shape = RoundedCornerShape(26.dp),
        color = StateFreeBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(badgeShape(BadgeShape.COOKIE))
                    .background(StateFree),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "All apps hibernated",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$count apps are background free. No RAM or battery wasted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyStateView(
    isSearchActive: Boolean,
    onAddApps: () -> Unit,
    onImportApps: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(badgeShape(BadgeShape.SUNNY))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(44.dp)
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = if (isSearchActive) "No matching apps" else "Add apps to hibernate",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (isSearchActive)
                "Try another name or clear the search."
            else
                "Pick the apps you want to control. ForCify shows what is running and hibernates them for you.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(onClick = onAddApps) {
                Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add apps")
            }
            if (!isSearchActive) {
                OutlinedButton(onClick = onImportApps) {
                    Icon(imageVector = Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import list")
                }
            }
        }
    }
}

@Composable
private fun BatchProgressDialog(
    progress: BatchFreezeProgress,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {},
        shape = RoundedCornerShape(32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(text = "Hibernating apps", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = progress.currentAppName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = progress.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(18.dp))
                ExpressiveProgress(
                    progress = if (progress.totalCount > 0) progress.completedCount.toFloat() / progress.totalCount.toFloat() else null
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    )
}
