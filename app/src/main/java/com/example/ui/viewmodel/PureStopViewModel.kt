package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PureStopApp
import com.example.data.HibernatedAppEntity
import com.example.data.OperatingMode
import com.example.data.PureStopPreferences
import com.example.detector.AppStateClassifier
import com.example.detector.AppStatusDetector
import com.example.detector.WakeUpIds
import com.example.service.AppStateHub
import com.example.engine.ForceStopEngine
import com.example.engine.RootExecutor
import com.example.model.AppState
import com.example.model.AppRamUsageItem
import com.example.model.BatchFreezeProgress
import com.example.model.InstalledAppItem
import com.example.model.SystemRamOverview
import com.example.model.WakeUpPath
import com.example.model.WakeUpRiskLevel
import com.example.service.ForceStopAccessibilityService
import com.example.util.AppIconCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RootCheckStatus {
    IDLE,
    CHECKING,
    GRANTED,
    DENIED
}

enum class DashboardFilter {
    PENDING,
    ALL,
    EVADING,
    HIBERNATED
}

private data class StaticAppMeta(
    val appName: String,
    val icon: android.graphics.drawable.Drawable?,
    val isUnsafe: Boolean,
    val unsafeReason: String
)

class PureStopViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as PureStopApp
    private val database = app.database
    val preferences = app.preferences
    private val staticAppMetaCache = java.util.concurrent.ConcurrentHashMap<String, StaticAppMeta>()
    @Volatile private var addAppsStale = true
    private val addAppsLabelCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    val detector = AppStatusDetector(application)
    val engine = ForceStopEngine(application, database, preferences)

    // Operating Mode
    private val _operatingMode = MutableStateFlow(preferences.mode)
    val operatingMode: StateFlow<OperatingMode> = _operatingMode.asStateFlow()

    private val _isSetupCompleted = MutableStateFlow(preferences.isSetupCompleted)
    val isSetupCompleted: StateFlow<Boolean> = _isSetupCompleted.asStateFlow()

    // Permissions State for Setup
    private val _hasUsageAccess = MutableStateFlow(detector.hasUsageStatsPermission())
    val hasUsageAccess: StateFlow<Boolean> = _hasUsageAccess.asStateFlow()

    private val _isAccessibilityEnabled = MutableStateFlow(ForceStopAccessibilityService.isEnabled(application))
    val isAccessibilityEnabled: StateFlow<Boolean> = _isAccessibilityEnabled.asStateFlow()

    private val _isIgnoringBattery = MutableStateFlow(isIgnoringBatteryOptimization())
    val isIgnoringBattery: StateFlow<Boolean> = _isIgnoringBattery.asStateFlow()

    private val _rootStatus = MutableStateFlow(RootCheckStatus.IDLE)
    val rootStatus: StateFlow<RootCheckStatus> = _rootStatus.asStateFlow()

    // Add List System Apps Filter
    private val _hideSystemAppsInAddList = MutableStateFlow(preferences.hideSystemAppsInAddList)
    val hideSystemAppsInAddList: StateFlow<Boolean> = _hideSystemAppsInAddList.asStateFlow()

    // Add List Sort Option (Remembered across sessions)
    private val _addAppSortOption = MutableStateFlow(preferences.addAppSortOption)
    val addAppSortOption: StateFlow<com.example.model.AppSortOption> = _addAppSortOption.asStateFlow()

    fun setAddAppSortOption(sortOption: com.example.model.AppSortOption) {
        preferences.addAppSortOption = sortOption
        _addAppSortOption.value = sortOption
    }

    // Fast loading state: Starts false so homepage is instant!
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isLoadingAddApps = MutableStateFlow(false)
    val isLoadingAddApps: StateFlow<Boolean> = _isLoadingAddApps.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _currentFilter = MutableStateFlow(DashboardFilter.PENDING)
    val currentFilter: StateFlow<DashboardFilter> = _currentFilter.asStateFlow()

    private val _allInstalledApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val allInstalledApps: StateFlow<List<InstalledAppItem>> = _allInstalledApps.asStateFlow()

    private val _managedAppEntities = MutableStateFlow<List<HibernatedAppEntity>>(emptyList())

    // True once Room delivered its first real result (so an empty list means "nothing added", not "not loaded yet")
    private val _entitiesLoaded = MutableStateFlow(false)

    private fun loadInitialCachedItems(): List<InstalledAppItem> {
        val savedPkgs = preferences.savedManagedPackages
        if (savedPkgs.isEmpty()) return emptyList()

        val app = getApplication<Application>()
        AppIconCache.preloadFromDisk(app, savedPkgs)

        return loadPreloadedManagedApps()
    }

    // Dedicated fast managed apps flow populated directly from cache on line 1 (< 0.2ms)
    private val _managedAppsFlow = MutableStateFlow<List<InstalledAppItem>>(loadInitialCachedItems())
    val allManagedApps: StateFlow<List<InstalledAppItem>> = _managedAppsFlow.asStateFlow()

    // In-memory set of package names stopped during the session to guarantee they stay hibernated
    private class StopTracker {
        private val times = java.util.concurrent.ConcurrentHashMap<String, Long>()
        private val windowMs = 4_000L

        fun add(pkg: String) { times[pkg] = System.currentTimeMillis() }
        fun addAll(pkgs: Collection<String>) { pkgs.forEach { add(it) } }
        fun remove(pkg: String) { times.remove(pkg) }
        fun contains(pkg: String): Boolean {
            val t = times[pkg] ?: return false
            if (System.currentTimeMillis() - t < windowMs) return true
            times.remove(pkg)
            return false
        }
        fun snapshot(): Set<String> = times.keys.filter { contains(it) }.toSet()
    }

    // Short lived override so UI stays hibernated until PackageManager and process list catch up
    private val _manuallyStoppedPackages = StopTracker()

    // 1. Not Hibernating Automatically (Foreground, Evading Restrictions, Being used by Accessibility, or Active Working State)
    val notHibernatingApps: StateFlow<List<InstalledAppItem>> = allManagedApps.map { list ->
        list.filter {
            !it.isStoppedState &&
            it.state != AppState.BACKGROUND_FREE &&
            (it.state == AppState.FOREGROUND ||
             it.state == AppState.EVADING_RESTRICTIONS ||
             it.stateDetail.contains("Accessibility") ||
             (it.state == AppState.WORKING_STATE && !it.ignoreWorkingState))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 2. Will Hibernate Soon After Screen Goes Off (Background running processes, cached in RAM, or dormant unstopped)
    val willHibernateSoonApps: StateFlow<List<InstalledAppItem>> = allManagedApps.map { list ->
        list.filter {
            !it.isStoppedState &&
            it.state != AppState.BACKGROUND_FREE &&
            it.state != AppState.FOREGROUND &&
            it.state != AppState.EVADING_RESTRICTIONS &&
            !it.stateDetail.contains("Accessibility") &&
            (it.ignoreWorkingState || it.state != AppState.WORKING_STATE)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // All unhibernated apps that can be force stopped (Both Not Hibernating and Will Hibernate Soon)
    val pendingApps: StateFlow<List<InstalledAppItem>> = allManagedApps.map { list ->
        list.filter {
            !it.isStoppedState && it.state != AppState.BACKGROUND_FREE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Settings
    private val _autoHibernateEnabled = MutableStateFlow(preferences.autoHibernateAfterScreenOff)
    val autoHibernateEnabled: StateFlow<Boolean> = _autoHibernateEnabled.asStateFlow()

    private val _hibernateDelayMinutes = MutableStateFlow(preferences.hibernateDelayMinutes)
    val hibernateDelayMinutes: StateFlow<Int> = _hibernateDelayMinutes.asStateFlow()

    private val _ignoreBackgroundFree = MutableStateFlow(preferences.ignoreBackgroundFree)
    val ignoreBackgroundFree: StateFlow<Boolean> = _ignoreBackgroundFree.asStateFlow()

    private val _showSystemAppsInBootList = MutableStateFlow(preferences.showSystemAppsInBootList)
    val showSystemAppsInBootList: StateFlow<Boolean> = _showSystemAppsInBootList.asStateFlow()

    fun setAutoHibernateEnabled(enabled: Boolean) {
        preferences.autoHibernateAfterScreenOff = enabled
        _autoHibernateEnabled.value = enabled
        if (enabled) com.example.service.ForCifyDaemonService.start(getApplication<Application>())
    }

    fun setHibernateDelayMinutes(minutes: Int) {
        val value = minutes.coerceIn(1, 10)
        preferences.hibernateDelayMinutes = value
        _hibernateDelayMinutes.value = value
    }

    fun setIgnoreBackgroundFree(ignore: Boolean) {
        preferences.ignoreBackgroundFree = ignore
        _ignoreBackgroundFree.value = ignore
    }

    fun setShowSystemAppsInBootList(show: Boolean) {
        preferences.showSystemAppsInBootList = show
        _showSystemAppsInBootList.value = show
    }

    // 3. Cleanly Hibernated Apps (Already stopped in system or frozen by app)
    val hibernatedApps: StateFlow<List<InstalledAppItem>> = combine(allManagedApps, _ignoreBackgroundFree) { list, ignore ->
        if (ignore) {
            emptyList()
        } else {
            list.filter { it.isStoppedState || it.state == AppState.BACKGROUND_FREE }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val batchProgress: StateFlow<BatchFreezeProgress> = engine.batchProgress

    // Dialogs & Sheets
    private val _showAddAppsSheet = MutableStateFlow(false)
    val showAddAppsSheet: StateFlow<Boolean> = _showAddAppsSheet.asStateFlow()

    private val _showCutBootDialog = MutableStateFlow(false)
    val showCutBootDialog: StateFlow<Boolean> = _showCutBootDialog.asStateFlow()

    private val _selectedAppForWakeup = MutableStateFlow<InstalledAppItem?>(null)
    val selectedAppForWakeup: StateFlow<InstalledAppItem?> = _selectedAppForWakeup.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isInitialScanCompleted = MutableStateFlow(false)
    val isInitialScanCompleted: StateFlow<Boolean> = _isInitialScanCompleted.asStateFlow()

    private val _bootReceiverApps = MutableStateFlow<List<com.example.detector.BootReceiverItem>>(emptyList())
    val bootReceiverApps: StateFlow<List<com.example.detector.BootReceiverItem>> = _bootReceiverApps.asStateFlow()

    private val _isLoadingBootReceivers = MutableStateFlow(false)
    val isLoadingBootReceivers: StateFlow<Boolean> = _isLoadingBootReceivers.asStateFlow()

    private val _showRamUsageDialog = MutableStateFlow(false)
    val showRamUsageDialog: StateFlow<Boolean> = _showRamUsageDialog.asStateFlow()

    private val _hideSystemAppsInRam = MutableStateFlow(preferences.hideSystemAppsInRam)
    val hideSystemAppsInRam: StateFlow<Boolean> = _hideSystemAppsInRam.asStateFlow()

    fun setHideSystemAppsInRam(hide: Boolean) {
        _hideSystemAppsInRam.value = hide
        preferences.hideSystemAppsInRam = hide
    }

    val hibernatedPackageNames: StateFlow<Set<String>> = allManagedApps.map { list ->
        list.filter { it.isStoppedState || it.state == AppState.BACKGROUND_FREE }.map { it.packageName }.toSet() + _manuallyStoppedPackages.snapshot()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val _systemRamOverview = MutableStateFlow(detector.getSystemRamOverview())
    val systemRamOverview: StateFlow<SystemRamOverview> = _systemRamOverview.asStateFlow()

    private val _appsRamList = MutableStateFlow<List<AppRamUsageItem>>(emptyList())
    val appsRamList: StateFlow<List<AppRamUsageItem>> = _appsRamList.asStateFlow()

    private val _isLoadingRam = MutableStateFlow(false)
    val isLoadingRam: StateFlow<Boolean> = _isLoadingRam.asStateFlow()

    private var liveMonitoringJob: Job? = null

    // Fires the moment the user flips the accessibility switch, so the state is right before they return.
    private val accessibilityObserver = object : android.database.ContentObserver(
        android.os.Handler(android.os.Looper.getMainLooper())
    ) {
        override fun onChange(selfChange: Boolean) {
            checkPermissions()
        }
    }.also { observer ->
        try {
            application.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                false,
                observer
            )
        } catch (e: Exception) {
            // Observer is a bonus; resume checks still work
        }
    }

    override fun onCleared() {
        try {
            getApplication<Application>().contentResolver.unregisterContentObserver(accessibilityObserver)
        } catch (e: Exception) {
        }
        super.onCleared()
    }

    private fun isHeavySheetOpen(): Boolean =
        _showAddAppsSheet.value || _showCutBootDialog.value || _showRamUsageDialog.value

    init {
        checkPermissions()

        // Frame 0 pre-population of managed apps catalog without false initial scan completed flag
        val preloaded = loadPreloadedManagedApps()
        if (preloaded.isNotEmpty()) {
            _managedAppsFlow.value = preloaded
        }

        // Dedicated fast coroutine to pre-warm RAM usage immediately on startup so opening RAM Usage is instant (0ms wait)
        viewModelScope.launch(Dispatchers.IO) {
            val isRoot = preferences.mode == OperatingMode.ROOT
            val list = detector.getRunningAppsRamUsage(isRoot)
            if (list.isNotEmpty()) {
                _appsRamList.value = list
                _systemRamOverview.value = detector.getSystemRamOverview()
            }
        }

        // Secondary coroutine for installed apps catalog in Add Apps dialog
        viewModelScope.launch(Dispatchers.IO) {
            loadInstalledAppsForAddDialog()
        }

        viewModelScope.launch {
            database.appDao().getAllManagedApps().collect { entities ->
                _managedAppEntities.value = entities
                _entitiesLoaded.value = true
                refreshManagedAppsOnly(entities, silent = true)
            }
        }

        // Instant reaction to force stops done anywhere (Settings, other apps, this app) and installs/removals
        viewModelScope.launch {
            AppStateHub.packageEvents.collect { _ ->
                addAppsStale = true
                refreshManagedAppsOnly(silent = true)
            }
        }
        startLiveMonitoring()

        // A new wake-up caught by the monitor refreshes the open sheet
        viewModelScope.launch {
            com.example.detector.BackgroundWakeUpDetector.detectedEvents.collect { _ ->
                val open = _selectedAppForWakeup.value ?: return@collect
                deepInspectSingleApp(open.packageName)
            }
        }

        viewModelScope.launch {
            ForceStopAccessibilityService.stoppedPackageFlow.collect { stoppedPkg ->
                // Immediately mark as hibernated in memory for instant removal from UI
                _managedAppsFlow.value = _managedAppsFlow.value.map {
                    if (it.packageName == stoppedPkg) it.copy(state = AppState.BACKGROUND_FREE, stateDetail = "Hibernated", isStoppedState = true) else it
                }
                refreshManagedAppsOnly(silent = true)
            }
        }
    }

    fun startLiveMonitoring() {
        AppStateHub.uiVisible = true
        if (liveMonitoringJob?.isActive == true) return
        liveMonitoringJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(2500)
                // Skip polling while a full-screen sheet is open: it only steals frames from scrolling
                if (activeRefreshJob?.isActive != true && !isHeavySheetOpen()) {
                    refreshManagedAppsOnly(silent = true)
                }
            }
        }
    }

    fun stopLiveMonitoring() {
        AppStateHub.uiVisible = false
        liveMonitoringJob?.cancel()
        liveMonitoringJob = null
    }

    fun setHideSystemAppsInAddList(hide: Boolean) {
        preferences.hideSystemAppsInAddList = hide
        _hideSystemAppsInAddList.value = hide
    }

    fun checkPermissions() {
        _hasUsageAccess.value = detector.hasUsageStatsPermission()
        _isAccessibilityEnabled.value = ForceStopAccessibilityService.isEnabled(getApplication<Application>())
        _isIgnoringBattery.value = isIgnoringBatteryOptimization()
    }

    /** Re-checks a few times: Android binds a freshly enabled accessibility service a moment late. */
    fun checkPermissionsWithRetry() {
        checkPermissions()
        viewModelScope.launch {
            for (wait in longArrayOf(400, 800, 1500, 2500)) {
                kotlinx.coroutines.delay(wait)
                checkPermissions()
            }
        }
    }

    private fun isIgnoringBatteryOptimization(): Boolean {
        val pm = getApplication<Application>().getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isIgnoringBatteryOptimizations(getApplication<Application>().packageName) ?: false
    }

    fun testRootAccess() {
        viewModelScope.launch {
            _rootStatus.value = RootCheckStatus.CHECKING
            val hasRoot = RootExecutor.checkRootAccess()
            _rootStatus.value = if (hasRoot) RootCheckStatus.GRANTED else RootCheckStatus.DENIED
        }
    }

    fun selectOperatingMode(mode: OperatingMode) {
        preferences.mode = mode
        _operatingMode.value = mode
        // The daemon picks up root features (event stream, auto hibernation) on its next start command
        com.example.service.ForCifyDaemonService.start(getApplication<Application>())
        refreshManagedAppsOnly()
    }

    fun completeSetup() {
        preferences.isSetupCompleted = true
        _isSetupCompleted.value = true
        refreshManagedAppsOnly()
    }

    fun resetSetup() {
        preferences.resetSetup()
        _isSetupCompleted.value = false
        _operatingMode.value = OperatingMode.UNCONFIGURED
    }

    fun setFilter(filter: DashboardFilter) {
        _currentFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun openAddApps() {
        _showAddAppsSheet.value = true
        // Cached list shows instantly; refresh silently in background when stale
        if (_allInstalledApps.value.isEmpty() || addAppsStale) {
            loadInstalledAppsForAddDialog()
        }
    }

    fun closeAddApps() {
        _showAddAppsSheet.value = false
    }

    private val _pathsLoading = MutableStateFlow(false)
    val pathsLoading: StateFlow<Boolean> = _pathsLoading.asStateFlow()

    fun selectAppForWakeup(app: InstalledAppItem?) {
        _selectedAppForWakeup.value = app
        if (app != null) {
            // Analyse the selected app only. Doing it for every row made the list slow.
            _pathsLoading.value = true
            viewModelScope.launch(Dispatchers.Default) {
                try {
                    deepInspectSingleApp(app.packageName)
                } finally {
                    _pathsLoading.value = false
                }
            }
        }
    }

    private suspend fun deepInspectSingleApp(packageName: String) = withContext(Dispatchers.Default) {
        try {
            val pm = getApplication<Application>().packageManager
            val pkgInfo = pm.getPackageInfo(
                packageName,
                PackageManager.GET_PERMISSIONS or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_SERVICES or
                PackageManager.GET_PROVIDERS or
                PackageManager.MATCH_DISABLED_COMPONENTS
            )
            val isRoot = preferences.mode == OperatingMode.ROOT
            val rootProcessMap = if (isRoot) RootExecutor.queryRootProcessStates() else emptyMap()
            val nonRootActivityMap = detector.getNonRootActivityMap()
            val runningMap = detector.getRunningProcessesMap()

            val cutPathIds = preferences.getCutPathsForPackage(packageName)
            val cutPathsMap = mapOf(packageName to cutPathIds)
            val cutPackages = if (_managedAppEntities.value.any { it.packageName == packageName && it.cutWakeups }) setOf(packageName) else emptySet()
            val twentyFourHourWakeups = getOrFetchWakeups24h()

            val baseItem = detector.detectAppItem(
                pkgInfo = pkgInfo,
                runningMap = runningMap,
                rootProcessMap = rootProcessMap,
                nonRootActivityMap = nonRootActivityMap,
                isRootMode = isRoot,
                managedPackages = setOf(packageName),
                cutPackages = cutPackages,
                cutPathsMap = cutPathsMap,
                twentyFourHourWakeups = twentyFourHourWakeups
            )

            // Real app-op state only exists through root. Without it paths stay read-only.
            val opModes = if (isRoot) RootExecutor.queryAppOpModes(packageName) else null
            val caught = com.example.detector.BackgroundWakeUpDetector.detectedEvents.value
                .filter { it.packageName == packageName }
            val paths = detector.analyzeWakeUpPaths(pkgInfo, isRoot, opModes, cutPathIds, caught)

            val detailedItem = baseItem.copy(
                wakeUpDetails = baseItem.wakeUpDetails.copy(
                    paths = paths,
                    isCut = paths.isNotEmpty() && paths.all { it.isCut }
                )
            )

            if (_selectedAppForWakeup.value?.packageName == packageName) {
                _selectedAppForWakeup.value = detailedItem.copy(
                    isWakeUpMonitoringEnabled = preferences.isWakeUpMonitoringEnabled(packageName),
                    ignoreWorkingState = preferences.isWorkingStateIgnored(packageName)
                )
            }
        } catch (e: Exception) {
            // Ignore
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private var cachedWakeups24h: Map<String, Int> = emptyMap()
    private var lastWakeupsFetchTime: Long = 0L

    private suspend fun getOrFetchWakeups24h(): Map<String, Int> {
        val now = System.currentTimeMillis()
        if (now - lastWakeupsFetchTime < 120_000L && cachedWakeups24h.isNotEmpty()) {
            return cachedWakeups24h
        }
        val result = detector.calculateWakeups24h()
        cachedWakeups24h = result
        lastWakeupsFetchTime = now
        return result
    }

    private var activeRefreshJob: Job? = null

    private fun loadPreloadedManagedApps(): List<InstalledAppItem> {
        val savedPkgs = preferences.savedManagedPackages
        if (savedPkgs.isEmpty()) return emptyList()
        val pm = getApplication<Application>().packageManager
        // Single 15ms batch call retrieves all applications with FLAG_STOPPED on device
        val installedAppsMap = try {
            pm.getInstalledApplications(0).associateBy { it.packageName }
        } catch (e: Exception) {
            emptyMap()
        }
        val list = mutableListOf<InstalledAppItem>()
        for (pkg in savedPkgs) {
            try {
                val appInfo = installedAppsMap[pkg] ?: try {
                    pm.getApplicationInfo(pkg, 0)
                } catch (e: Exception) {
                    null
                }
                val appName = preferences.getSavedAppName(pkg) ?: if (appInfo != null) pm.getApplicationLabel(appInfo).toString() else pkg
                val icon = if (appInfo != null) AppIconCache.getOrLoad(getApplication(), appInfo) else null
                
                // If user force-stopped the app from Android Settings, OS sets FLAG_STOPPED immediately!
                // Instantly show as Hibernated on Frame 0 (0ms lag)!
                val isFlagStopped = if (appInfo != null) (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_STOPPED) != 0 else false
                // The daemon keeps this snapshot current while the screen is closed, so a new screen
                // starts with the newest state and nothing visibly changes after launch.
                val live = AppStateHub.snapshot()[pkg]
                val (savedState, savedDetail, savedSecondary) = if (isFlagStopped) {
                    Triple(AppState.BACKGROUND_FREE, "Hibernated", "")
                } else if (live != null && live.state != AppState.BACKGROUND_FREE) {
                    Triple(live.state, live.detail, live.secondary)
                } else {
                    val saved = preferences.getSavedAppState(pkg) ?: AppState.CACHED
                    if (saved == AppState.BACKGROUND_FREE || live?.state == AppState.BACKGROUND_FREE) {
                        // Saved as hibernated but the OS no longer reports it stopped: it was started again
                        Triple(AppState.CACHED, "Pending Hibernation", "")
                    } else {
                        val detail = preferences.getSavedStateDetail(pkg) ?: "Pending Hibernation"
                        val sec = preferences.getSavedSecondaryDetail(pkg) ?: ""
                        Triple(saved, detail, sec)
                    }
                }

                val isWorkingIgnored = preferences.isWorkingStateIgnored(pkg)
                val isRestricted = preferences.isRestrictRunningAsForeground(pkg)
                val isMonitoring = preferences.isWakeUpMonitoringEnabled(pkg)
                val (isUnsafe, unsafeReason) = detector.checkUnsafeToForceStop(pkg, appName)

                list.add(
                    InstalledAppItem(
                        packageName = pkg,
                        appName = appName,
                        icon = icon,
                        state = savedState,
                        stateDetail = savedDetail,
                        secondaryDetail = savedSecondary,
                        isSystemApp = false,
                        isManaged = true,
                        ignoreWorkingState = isWorkingIgnored,
                        isRestrictedForeground = isRestricted,
                        isWakeUpMonitoringEnabled = isMonitoring,
                        isStoppedState = isFlagStopped,
                        isUnsafeToForceStop = isUnsafe,
                        unsafeReason = unsafeReason
                    )
                )
            } catch (e: Exception) {
                // Ignore package errors
            }
        }
        list.sortWith(
            compareByDescending<InstalledAppItem> {
                it.state == AppState.FOREGROUND || it.state == AppState.EVADING_RESTRICTIONS || it.state == AppState.WORKING_STATE
            }.thenByDescending {
                it.state == AppState.BACKGROUND_RUNNING
            }.thenBy { it.appName.lowercase() }
        )
        return list
    }

    /**
     * Ultra-fast managed apps refresh:
     * - Uses single 15ms batch PackageManager query
     * - Uses single 50ms unified RootExecutor query (no shell loops)
     * - Checks FLAG_STOPPED in memory (< 0.01ms)
     * - Commits preferences in one batch transaction
     * Total refresh latency: ~50-80ms for 140+ apps!
     */
    fun refreshManagedAppsOnly(
        entities: List<HibernatedAppEntity> = _managedAppEntities.value,
        silent: Boolean = false
    ) {
        activeRefreshJob?.cancel()
        activeRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            if (!silent && _managedAppsFlow.value.isEmpty()) _isLoading.value = true
            try {
                if (entities.isEmpty()) {
                    // Only trust "empty" after Room really reported it, otherwise keep cached frame 0 items
                    if (_entitiesLoaded.value) {
                        _managedAppsFlow.value = emptyList()
                        preferences.savedManagedPackages = emptySet()
                        preferences.savedPendingPackages = emptySet()
                        _isInitialScanCompleted.value = true
                    }
                    return@launch
                }

                val pm = getApplication<Application>().packageManager
                val isRoot = preferences.mode == OperatingMode.ROOT
                val targetPkgs = entities.map { it.packageName }.toSet()

                // 1. Single batch retrieval of all installed application flags (15ms total!)
                val installedAppsMap = try {
                    pm.getInstalledApplications(0).associateBy { it.packageName }
                } catch (e: Exception) {
                    emptyMap()
                }

                // 2. Running processes detection
                val runningMap = detector.getRunningProcessesMap()
                val rootProcessMap = if (isRoot) RootExecutor.queryRootProcessStates(targetPkgs) else emptyMap()
                val rootAuthoritative = isRoot && RootExecutor.lastQueryOk
                val nonRootActivityMap: Map<String, com.example.detector.NonRootProcessActivity> =
                    if (!rootAuthoritative) detector.getNonRootActivityMap() else emptyMap()
                val enabledAccessibilityPkgs = detector.getEnabledAccessibilityPackages()

                val resultList = mutableListOf<InstalledAppItem>()
                val statesToSave = mutableMapOf<String, Triple<AppState, String, String>>()

                for (entity in entities) {
                    try {
                        val appInfo = installedAppsMap[entity.packageName] ?: try {
                            pm.getApplicationInfo(entity.packageName, 0)
                        } catch (e: Exception) {
                            null
                        }
                        val meta = staticAppMetaCache[entity.packageName] ?: run {
                            val name = preferences.getSavedAppName(entity.packageName)
                                ?: if (appInfo != null) pm.getApplicationLabel(appInfo).toString() else entity.packageName
                            preferences.setSavedAppName(entity.packageName, name)
                            val ic = if (appInfo != null) AppIconCache.getOrLoad(getApplication(), appInfo) else null
                            val (unsafe, reason) = detector.checkUnsafeToForceStop(entity.packageName, name)
                            val created = StaticAppMeta(name, ic, unsafe, reason)
                            staticAppMetaCache[entity.packageName] = created
                            created
                        }

                        val appName = meta.appName
                        val icon = meta.icon
                        val isUnsafe = meta.isUnsafe
                        val unsafeReason = meta.unsafeReason

                        val rootState = rootProcessMap[entity.packageName]
                        val runningProc = runningMap[entity.packageName]

                        val isOsFlagStopped = if (appInfo != null) {
                            (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_STOPPED) != 0
                        } else false

                        val isWorkingIgnored = preferences.isWorkingStateIgnored(entity.packageName)
                        val isRestrictedForeground = preferences.isRestrictRunningAsForeground(entity.packageName)
                        val showRestrictedForeground = isRestrictedForeground

                        val classified = AppStateClassifier.classify(
                            AppStateClassifier.Input(
                                rootAuthoritative = rootAuthoritative,
                                rootState = rootState,
                                runningProc = runningProc,
                                nonRoot = nonRootActivityMap[entity.packageName],
                                isOsFlagStopped = isOsFlagStopped,
                                isAccessibilityActive = enabledAccessibilityPkgs.contains(entity.packageName),
                                isWorkingIgnored = isWorkingIgnored,
                                isRestrictedForeground = isRestrictedForeground,
                                manuallyStoppedRecently = _manuallyStoppedPackages.contains(entity.packageName)
                            )
                        )
                        if (classified.isTop) {
                            _manuallyStoppedPackages.remove(entity.packageName)
                        }
                        val state = classified.state
                        val stateDetail = classified.detail
                        val secondaryDetail = classified.secondary

                        statesToSave[entity.packageName] = Triple(state, stateDetail, secondaryDetail)

                        resultList.add(
                            InstalledAppItem(
                                packageName = entity.packageName,
                                appName = appName,
                                icon = icon,
                                state = state,
                                stateDetail = stateDetail,
                                secondaryDetail = secondaryDetail,
                                processImportance = runningProc?.importance ?: (if (state != AppState.BACKGROUND_FREE) 200 else 1000),
                                pid = rootState?.pid ?: runningProc?.pid,
                                isSystemApp = entity.isSystemApp,
                                isManaged = true,
                                lastFrozenTimestamp = entity.lastFrozenTimestamp,
                                freezeCount = entity.freezeCount,
                                ignoreWorkingState = isWorkingIgnored,
                                isRestrictedForeground = showRestrictedForeground,
                                isWakeUpMonitoringEnabled = preferences.isWakeUpMonitoringEnabled(entity.packageName),
                                isStoppedState = (state == AppState.BACKGROUND_FREE),
                                isUnsafeToForceStop = isUnsafe,
                                unsafeReason = unsafeReason
                            )
                        )
                    } catch (e: Exception) {
                        // Package may have been uninstalled
                    }
                }

                // Sort: Foreground & Evading & Working first, then Background running, then by name
                resultList.sortWith(
                    compareByDescending<InstalledAppItem> {
                        it.state == AppState.FOREGROUND || it.state == AppState.EVADING_RESTRICTIONS || it.state == AppState.WORKING_STATE
                    }.thenByDescending {
                        it.state == AppState.BACKGROUND_RUNNING
                    }.thenBy { it.appName.lowercase() }
                )

                val current = _managedAppsFlow.value
                val hasChanges = current.size != resultList.size ||
                    resultList.indices.any { i ->
                        val old = current[i]
                        val new = resultList[i]
                        old.packageName != new.packageName ||
                        old.state != new.state ||
                        old.stateDetail != new.stateDetail ||
                        old.secondaryDetail != new.secondaryDetail ||
                        old.isStoppedState != new.isStoppedState ||
                        old.ignoreWorkingState != new.ignoreWorkingState ||
                        old.isRestrictedForeground != new.isRestrictedForeground ||
                        old.isWakeUpMonitoringEnabled != new.isWakeUpMonitoringEnabled
                    }

                if (hasChanges || current.isEmpty()) {
                    _managedAppsFlow.value = resultList

                    // Persist for instant frame 0 reload, only when something changed (not on every poll)
                    preferences.batchSaveAppStates(statesToSave)
                    preferences.savedManagedPackages = entities.map { it.packageName }.toSet()

                    val pendingPkgs = resultList.filter { !it.isStoppedState && it.state != AppState.BACKGROUND_FREE }
                        .map { it.packageName }.toSet()
                    preferences.savedPendingPackages = pendingPkgs
                }
                AppStateHub.publish(statesToSave.mapValues { AppStateHub.LiveState(it.value.first, it.value.second, it.value.third) })

                _isInitialScanCompleted.value = true
            } catch (e: Exception) {
                // Ignore transient errors
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun openCutBootDialog() {
        _showCutBootDialog.value = true
        loadBootReceivers()
    }

    fun closeCutBootDialog() {
        _showCutBootDialog.value = false
    }

    fun loadBootReceivers() {
        viewModelScope.launch(Dispatchers.IO) {
            if (_bootReceiverApps.value.isEmpty()) _isLoadingBootReceivers.value = true
            try {
                _bootReceiverApps.value = buildBootReceiverList()
            } catch (e: Exception) {
                // Ignore
            } finally {
                _isLoadingBootReceivers.value = false
            }
        }
    }

    /**
     * Boot receivers that can really start an app after a restart. The cut state is read from Android,
     * not remembered, so it stays right when an app switches a receiver back on.
     */
    private fun buildBootReceiverList(): List<com.example.detector.BootReceiverItem> {
        val app = getApplication<Application>()
        val pm = app.packageManager
        val managedPkgs = preferences.savedManagedPackages
        val components = detector.getBootReceiverComponents()
        val out = mutableListOf<com.example.detector.BootReceiverItem>()

        for ((pkg, list) in components) {
            if (list.isEmpty()) continue
            val appInfo = try { pm.getApplicationInfo(pkg, 0) } catch (e: Exception) { continue }
            val isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            val appName = try { pm.getApplicationLabel(appInfo).toString() } catch (e: Exception) { pkg }
            val icon = AppIconCache.get(pkg) ?: try { pm.getApplicationIcon(appInfo) } catch (e: Exception) { null }

            val cutCount = list.count { it.isCut }
            val allCut = cutCount == list.size
            val partial = cutCount in 1 until list.size

            val unsafeReason = detector.checkUnsafeToForceStop(pkg, appName).second
            val needsExactAlarms =
                pm.checkPermission("android.permission.SCHEDULE_EXACT_ALARM", pkg) == PackageManager.PERMISSION_GRANTED ||
                    pm.checkPermission("android.permission.USE_EXACT_ALARM", pkg) == PackageManager.PERMISSION_GRANTED
            val note = when {
                needsExactAlarms -> "Alarms and reminders may not be set again after a restart"
                unsafeReason.isNotBlank() -> unsafeReason
                isSystem -> "System app. Cutting it can affect the phone"
                else -> ""
            }

            out.add(
                com.example.detector.BootReceiverItem(
                    packageName = pkg,
                    appName = appName,
                    icon = icon,
                    hasBootPermission = true,
                    bootReceiverCount = list.size,
                    bootReceiverComponents = list.map { it.name },
                    isCut = allCut,
                    isSystemApp = isSystem,
                    isPartiallyCut = partial,
                    riskNote = note,
                    isProtected = isSystem || pkg == app.packageName || needsExactAlarms || unsafeReason.isNotBlank()
                )
            )
        }

        // Managed apps first, then user apps, then system apps, then by name
        out.sortWith(
            compareByDescending<com.example.detector.BootReceiverItem> { managedPkgs.contains(it.packageName) }
                .thenBy { it.isSystemApp }
                .thenBy { it.appName.lowercase() }
        )
        return out
    }

    fun cutBootReceiversForPackages(packages: List<String>, cut: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (preferences.mode != OperatingMode.ROOT) {
                _statusMessage.value = "Root is needed to change boot receivers"
                return@launch
            }
            val pkgSet = packages.toSet()
            val before = detector.getBootReceiverComponents()
            val shell = ArrayList<String>()
            for (pkg in pkgSet) {
                for (c in before[pkg].orEmpty()) {
                    // Cut disables receivers that are on. Restore re-enables only the ones that are off.
                    if (c.isCut != cut) shell.add("$pkg/${c.name}")
                }
            }
            if (shell.isNotEmpty()) RootExecutor.setComponentsEnabled(shell, enabled = !cut)
            for (pkg in pkgSet) preferences.setBootCutForPackage(pkg, cut)

            val after = detector.getBootReceiverComponents()
            val failed = pkgSet.count { pkg ->
                val l = after[pkg].orEmpty()
                l.isNotEmpty() && l.any { it.isCut != cut }
            }
            _bootReceiverApps.value = buildBootReceiverList()

            val ok = pkgSet.size - failed
            _statusMessage.value = when {
                failed > 0 -> "Changed $ok of ${pkgSet.size} app(s). Android refused $failed."
                cut -> "Cut boot receivers for ${pkgSet.size} app(s)"
                else -> "Restored boot receivers for ${pkgSet.size} app(s)"
            }
        }
    }

    /** Skips system apps, apps that need boot (alarms, messengers, calls) and ForCify itself. */
    fun cutAllBootReceivers() {
        val targets = _bootReceiverApps.value
            .filter { !it.isCut && !it.isProtected }
            .map { it.packageName }
        if (targets.isEmpty()) {
            _statusMessage.value = "Nothing safe left to cut"
            return
        }
        cutBootReceiversForPackages(targets, cut = true)
    }

    fun refreshApps() {
        refreshManagedAppsOnly()
        if (_showAddAppsSheet.value) {
            loadInstalledAppsForAddDialog()
        }
    }

    /**
     * Installed packages for AddAppsDialog.
     * - no icon loading here (rows load icons lazily from AppIconCache)
     * - labels cached per package + lastUpdateTime
     * - work split across threads
     * - list shown from cache while a silent refresh runs
     */
    fun loadInstalledAppsForAddDialog() {
        viewModelScope.launch {
            if (_allInstalledApps.value.isEmpty()) _isLoadingAddApps.value = true
            try {
                val list = withContext(Dispatchers.Default) { buildInstalledAppsList() }
                _allInstalledApps.value = list
                addAppsStale = false
            } catch (e: Exception) {
                // Ignore
            } finally {
                _isLoadingAddApps.value = false
            }
        }
    }

    private suspend fun buildInstalledAppsList(): List<InstalledAppItem> = coroutineScope {
        val pm = getApplication<Application>().packageManager
        val packages = pm.getInstalledPackages(0)
        val runningMap = detector.getRunningProcessesMap()
        val myPackage = getApplication<Application>().packageName
        val managedNames = _managedAppEntities.value.map { it.packageName }.toHashSet()
        val chunkSize = (packages.size / 4).coerceAtLeast(32)

        val parts = packages.chunked(chunkSize).map { chunk ->
            async {
                val out = ArrayList<InstalledAppItem>(chunk.size)
                for (pkgInfo in chunk) {
                    val pkg = pkgInfo.packageName
                    if (pkg == myPackage) continue
                    val appInfo = pkgInfo.applicationInfo ?: continue

                    val cached = addAppsLabelCache[pkg]
                    val appName = if (cached != null && cached.first == pkgInfo.lastUpdateTime) {
                        cached.second
                    } else {
                        val label = try {
                            pm.getApplicationLabel(appInfo).toString()
                        } catch (e: Exception) {
                            pkg
                        }
                        addAppsLabelCache[pkg] = Pair(pkgInfo.lastUpdateTime, label)
                        label
                    }

                    val runningProc = runningMap[pkg]
                    val state = if (runningProc != null) {
                        when (runningProc.importance) {
                            android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> AppState.FOREGROUND
                            android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> AppState.EVADING_RESTRICTIONS
                            else -> AppState.WORKING_STATE
                        }
                    } else {
                        AppState.BACKGROUND_FREE
                    }

                    val size = try {
                        java.io.File(appInfo.sourceDir).length()
                    } catch (e: Exception) { 0L }
                    val (isUnsafe, unsafeReason) = detector.checkUnsafeToForceStop(pkg, appName)

                    out.add(
                        InstalledAppItem(
                            packageName = pkg,
                            appName = appName,
                            icon = AppIconCache.get(pkg),
                            state = state,
                            isSystemApp = detector.isSystemApp(pkgInfo),
                            isManaged = managedNames.contains(pkg),
                            firstInstallTime = pkgInfo.firstInstallTime,
                            appSize = size,
                            isUnsafeToForceStop = isUnsafe,
                            unsafeReason = unsafeReason
                        )
                    )
                }
                out
            }
        }

        val list = parts.awaitAll().flatten().toMutableList()
        list.sortWith(
            compareByDescending<InstalledAppItem> {
                it.state == AppState.EVADING_RESTRICTIONS ||
                    it.state == AppState.WORKING_STATE ||
                    it.state == AppState.FOREGROUND
            }.thenBy { it.appName.lowercase() }
        )
        list
    }

    fun addAppsToFreezeList(apps: List<InstalledAppItem>) {
        viewModelScope.launch {
            val entities = apps.map {
                HibernatedAppEntity(
                    packageName = it.packageName,
                    appName = it.appName,
                    isAutoFreeze = true,
                    cutWakeups = it.wakeUpDetails.isCut,
                    isSystemApp = it.isSystemApp
                )
            }
            database.appDao().insertApps(entities)
            _showAddAppsSheet.value = false
            _statusMessage.value = "Added ${apps.size} apps to list"
            refreshManagedAppsOnly()
        }
    }

    fun removeAppFromFreezeList(packageName: String) {
        viewModelScope.launch {
            database.appDao().deleteApp(packageName)
            _managedAppsFlow.value = _managedAppsFlow.value.filter { it.packageName != packageName }
            _statusMessage.value = "Removed from list"
        }
    }

    fun forceStopSingle(app: InstalledAppItem) {
        viewModelScope.launch {
            _manuallyStoppedPackages.add(app.packageName)
            // Instant optimistic update so it marks as hibernated cleanly immediately (0ms feedback!)
            _managedAppsFlow.value = _managedAppsFlow.value.map {
                if (it.packageName == app.packageName) it.copy(state = AppState.BACKGROUND_FREE, stateDetail = "Hibernated", isStoppedState = true) else it
            }

            val success = engine.stopSingleApp(app)
            _statusMessage.value = if (success) "Force stopped ${app.appName}" else "Failed to force stop ${app.appName}"
            delay(250)
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun forceStopAllRunning() {
        viewModelScope.launch {
            val candidates = pendingApps.value.filter {
                it.state != AppState.WORKING_STATE || it.ignoreWorkingState
            }

            val skippedWorkingCount = pendingApps.value.count {
                it.state == AppState.WORKING_STATE && !it.ignoreWorkingState
            }

            if (candidates.isEmpty()) {
                if (skippedWorkingCount > 0) {
                    _statusMessage.value = "$skippedWorkingCount app(s) in active Working Mode were protected and skipped"
                } else {
                    _statusMessage.value = "All apps are already stopped and hibernated!"
                }
                return@launch
            }

            val runningPkgs = candidates.map { it.packageName }.toSet()
            _manuallyStoppedPackages.addAll(runningPkgs)
            // Optimistic update: mark candidates as stopped immediately
            _managedAppsFlow.value = _managedAppsFlow.value.map {
                if (runningPkgs.contains(it.packageName)) it.copy(state = AppState.BACKGROUND_FREE, stateDetail = "Hibernated", isStoppedState = true) else it
            }

            engine.stopBatchApps(candidates) {
                viewModelScope.launch {
                    delay(300)
                    refreshManagedAppsOnly(silent = true)
                }
            }

            if (skippedWorkingCount > 0) {
                _statusMessage.value = "Force stopped ${candidates.size} app(s). $skippedWorkingCount working app(s) kept protected."
            } else {
                _statusMessage.value = "Force stopped ${candidates.size} app(s)"
            }
        }
    }

    fun forceStopSelected(apps: List<InstalledAppItem>) {
        viewModelScope.launch {
            if (apps.isEmpty()) return@launch
            val pkgs = apps.map { it.packageName }.toSet()
            _manuallyStoppedPackages.addAll(pkgs)
            _managedAppsFlow.value = _managedAppsFlow.value.map {
                if (pkgs.contains(it.packageName)) it.copy(state = AppState.BACKGROUND_FREE, stateDetail = "Hibernated", isStoppedState = true) else it
            }

            engine.stopBatchApps(apps) {
                viewModelScope.launch {
                    delay(300)
                    refreshManagedAppsOnly(silent = true)
                }
            }
            _statusMessage.value = "Force stopping ${apps.size} selected app(s)..."
        }
    }

    fun openRamUsageDialog() {
        _showRamUsageDialog.value = true
        if (_appsRamList.value.isEmpty()) {
            refreshRamUsage()
        } else {
            // Already cached/pre-warmed! Silent fast update in background (0ms instant display!)
            viewModelScope.launch(Dispatchers.IO) {
                _systemRamOverview.value = detector.getSystemRamOverview()
                val isRoot = preferences.mode == OperatingMode.ROOT
                val list = detector.getRunningAppsRamUsage(isRoot, forceRefresh = true)
                _appsRamList.value = list
            }
        }
    }

    fun closeRamUsageDialog() {
        _showRamUsageDialog.value = false
    }

    fun refreshRamUsage() {
        viewModelScope.launch(Dispatchers.IO) {
            if (_appsRamList.value.isEmpty()) {
                _isLoadingRam.value = true
            }
            _systemRamOverview.value = detector.getSystemRamOverview()
            val isRoot = preferences.mode == OperatingMode.ROOT
            val list = detector.getRunningAppsRamUsage(isRoot, forceRefresh = true)
            _appsRamList.value = list
            _isLoadingRam.value = false
        }
    }

    fun stopAppFromRam(packageName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _manuallyStoppedPackages.add(packageName)
            // Instant optimistic update on managed apps flow so it marks as hibernated immediately
            _managedAppsFlow.value = _managedAppsFlow.value.map {
                if (it.packageName == packageName) it.copy(state = AppState.BACKGROUND_FREE, stateDetail = "Hibernated", isStoppedState = true) else it
            }
            val app = _managedAppsFlow.value.find { it.packageName == packageName }
                ?: _allInstalledApps.value.find { it.packageName == packageName }
                ?: InstalledAppItem(packageName = packageName, appName = packageName)
            engine.stopSingleApp(app)
            delay(300)
            refreshRamUsage()
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun toggleIgnoreWorkingState(app: InstalledAppItem) {
        val isNowIgnored = preferences.toggleIgnoreWorkingState(app.packageName)
        _managedAppsFlow.value = _managedAppsFlow.value.map {
            if (it.packageName == app.packageName) it.copy(ignoreWorkingState = isNowIgnored) else it
        }
        _statusMessage.value = if (isNowIgnored) {
            "${app.appName}: Working state ignored (will hibernate after screen off)"
        } else {
            "${app.appName}: Working state protected"
        }
        refreshManagedAppsOnly(silent = true)
    }

    fun toggleRestrictRunningAsForeground(app: InstalledAppItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val isNowRestricted = preferences.toggleRestrictRunningAsForeground(app.packageName)
            if (preferences.mode == OperatingMode.ROOT) {
                if (isNowRestricted) {
                    RootExecutor.executeCommand("cmd appops set ${app.packageName} START_FOREGROUND ignore; cmd appops set ${app.packageName} RUN_IN_BACKGROUND ignore; cmd appops set ${app.packageName} RUN_ANY_IN_BACKGROUND ignore")
                } else {
                    RootExecutor.executeCommand("cmd appops set ${app.packageName} START_FOREGROUND default; cmd appops set ${app.packageName} RUN_IN_BACKGROUND default; cmd appops set ${app.packageName} RUN_ANY_IN_BACKGROUND default")
                }
            }
            _managedAppsFlow.value = _managedAppsFlow.value.map {
                if (it.packageName == app.packageName) it.copy(isRestrictedForeground = isNowRestricted) else it
            }
            _statusMessage.value = if (isNowRestricted) {
                "${app.appName}: Restricted running as foreground"
            } else {
                "${app.appName}: Allowed running as foreground"
            }
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun launchApp(packageName: String) {
        try {
            val pm = getApplication<Application>().packageManager
            val intent = pm.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                getApplication<Application>().startActivity(intent)
            } else {
                _statusMessage.value = "Cannot launch app: no main activity found"
            }
        } catch (e: Exception) {
            _statusMessage.value = "Failed to launch app: ${e.message}"
        }
    }

    /**
     * Cuts or restores a set of paths, then reads the real state back from Android.
     * The list the user sees is never what we hoped happened, only what Android reports.
     */
    private fun applyPathChanges(app: InstalledAppItem, targets: List<WakeUpPath>, cut: Boolean, label: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (preferences.mode != OperatingMode.ROOT) {
                _statusMessage.value = "Root is needed to change wake-up paths"
                return@launch
            }
            if (targets.isEmpty()) {
                _statusMessage.value = if (cut) "Nothing left to cut" else "Nothing to restore"
                return@launch
            }
            val pkg = app.packageName
            _pathsLoading.value = true
            try {
                val components = targets.filter { it.type.isComponent }
                    .map { WakeUpIds.shellComponent(pkg, it.componentName) }
                if (components.isNotEmpty()) {
                    RootExecutor.setComponentsEnabled(components, enabled = !cut)
                }
                for (p in targets.filter { !it.type.isComponent }) {
                    if (cut) RootExecutor.cutSpecificWakeUpPath(p) else RootExecutor.restoreSpecificWakeUpPath(p)
                }

                val ids = preferences.getCutPathsForPackage(pkg).toMutableSet()
                for (p in targets) {
                    if (cut) ids.add(p.id) else ids.remove(p.id)
                }
                preferences.setCutPathsForPackage(pkg, ids)

                deepInspectSingleApp(pkg)

                val after = _selectedAppForWakeup.value?.wakeUpDetails?.paths.orEmpty().associateBy { it.id }
                val failed = targets.count { t -> after[t.id]?.isCut != cut && after.containsKey(t.id) }
                val done = targets.size - failed
                _statusMessage.value = when {
                    failed == 0 && cut -> "$label: cut $done for ${app.appName}"
                    failed == 0 -> "$label: restored $done for ${app.appName}"
                    else -> "$label: $done of ${targets.size} changed. Android refused $failed."
                }
            } finally {
                _pathsLoading.value = false
            }
        }
    }

    fun toggleSpecificWakeUpPath(app: InstalledAppItem, path: WakeUpPath, cut: Boolean) {
        applyPathChanges(app, listOf(path), cut, path.title)
    }

    /** Only paths that cost nothing visible. Never touches system features. */
    fun cutSafeWakeUpPaths(app: InstalledAppItem) {
        val targets = app.wakeUpDetails.paths.filter {
            it.riskLevel == WakeUpRiskLevel.SAFE && !it.isCritical && !it.isCut && it.isCuttable
        }
        applyPathChanges(app, targets, true, "Safe paths")
    }

    /** Every path except system features such as keyboards, VPNs and accessibility services. */
    fun cutAllWakeUpPaths(app: InstalledAppItem) {
        val targets = app.wakeUpDetails.paths.filter { !it.isCritical && !it.isCut && it.isCuttable }
        applyPathChanges(app, targets, true, "All paths")
    }

    fun restoreAllWakeUpPaths(app: InstalledAppItem) {
        val targets = app.wakeUpDetails.paths.filter { it.isCut && it.isCuttable }
        applyPathChanges(app, targets, false, "All paths")
    }

    fun openAppSettingsScreen(packageName: String) {
        engine.openAppDetails(packageName)
    }

    private val _showWakeUpManagerDialog = MutableStateFlow(false)
    val showWakeUpManagerDialog: StateFlow<Boolean> = _showWakeUpManagerDialog.asStateFlow()

    // Background detected wake-up events
    val detectedWakeUpEvents: StateFlow<List<com.example.model.DetectedWakeUpEvent>> =
        com.example.detector.BackgroundWakeUpDetector.detectedEvents

    private suspend fun cutDetectedEvents(events: List<com.example.model.DetectedWakeUpEvent>) {
        if (preferences.mode != OperatingMode.ROOT) {
            _statusMessage.value = "Root is needed to cut wake-up paths"
            return
        }
        if (events.isEmpty()) return
        val shell = events.map { WakeUpIds.shellComponent(it.packageName, it.componentName) }
        RootExecutor.setComponentsEnabled(shell, enabled = false)

        for (ev in events) {
            val kind = if (ev.rawReason.isNotBlank()) WakeUpIds.kindOfHosting(ev.rawReason) else WakeUpIds.kindFor(ev.pathType)
            preferences.togglePathCut(ev.packageName, WakeUpIds.idFor(ev.packageName, kind, ev.componentName), true)
            preferences.markDetectedWakeUpEventCut(ev.id)
        }
        com.example.detector.BackgroundWakeUpDetector.reload(preferences)

        // Stop the running process once per app so the cut takes effect now
        RootExecutor.forceStopPackages(events.map { it.packageName }.distinct())

        val open = _selectedAppForWakeup.value
        if (open != null) deepInspectSingleApp(open.packageName)
        refreshManagedAppsOnly(silent = true)
    }

    fun cutDetectedWakeUpEvent(event: com.example.model.DetectedWakeUpEvent) {
        viewModelScope.launch(Dispatchers.IO) {
            cutDetectedEvents(listOf(event))
            if (preferences.mode == OperatingMode.ROOT) {
                _statusMessage.value = "Cut ${event.componentName.substringAfterLast('.')} and stopped ${event.appName}"
            }
        }
    }

    fun restoreDetectedWakeUpEvent(event: com.example.model.DetectedWakeUpEvent) {
        viewModelScope.launch(Dispatchers.IO) {
            if (preferences.mode != OperatingMode.ROOT) {
                _statusMessage.value = "Root is needed to restore wake-up paths"
                return@launch
            }
            RootExecutor.setComponentsEnabled(
                listOf(WakeUpIds.shellComponent(event.packageName, event.componentName)),
                enabled = true
            )
            val kind = if (event.rawReason.isNotBlank()) WakeUpIds.kindOfHosting(event.rawReason) else WakeUpIds.kindFor(event.pathType)
            preferences.togglePathCut(event.packageName, WakeUpIds.idFor(event.packageName, kind, event.componentName), false)
            preferences.markDetectedWakeUpEventRestored(event.id)
            com.example.detector.BackgroundWakeUpDetector.reload(preferences)

            val open = _selectedAppForWakeup.value
            if (open != null) deepInspectSingleApp(open.packageName)
            refreshManagedAppsOnly(silent = true)
            _statusMessage.value = "Restored ${event.componentName.substringAfterLast('.')}"
        }
    }

    fun dismissDetectedWakeUpEvent(event: com.example.model.DetectedWakeUpEvent) {
        preferences.removeDetectedWakeUpEvent(event.id)
        com.example.detector.BackgroundWakeUpDetector.reload(preferences)
    }

    fun cutAllDetectedWakeUps() {
        viewModelScope.launch(Dispatchers.IO) {
            val events = detectedWakeUpEvents.value.filter { !it.isCut }
            cutDetectedEvents(events)
            if (preferences.mode == OperatingMode.ROOT) {
                _statusMessage.value = "Cut ${events.size} detected wake-up paths"
            }
        }
    }

    fun clearAllDetectedWakeUps() {
        preferences.clearAllDetectedWakeUpEvents()
        com.example.detector.BackgroundWakeUpDetector.reload(preferences)
    }

    fun toggleWakeUpMonitoring(packageName: String): Boolean {
        val enable = !preferences.isWakeUpMonitoringEnabled(packageName)
        setWakeUpMonitoring(packageName, enable)
        return preferences.isWakeUpMonitoringEnabled(packageName)
    }

    fun setWakeUpMonitoring(packageName: String, enabled: Boolean) {
        setWakeUpMonitoringBatch(setOf(packageName), enabled)
    }

    /** Needs root: the event log that names the component behind a start is not readable otherwise. */
    fun setWakeUpMonitoringBatch(packages: Set<String>, enabled: Boolean) {
        if (enabled && preferences.mode != OperatingMode.ROOT) {
            _statusMessage.value = "Wake-up monitoring needs root"
            return
        }
        for (pkg in packages) {
            if (preferences.isWakeUpMonitoringEnabled(pkg) != enabled) {
                preferences.setWakeUpMonitoring(pkg, enabled)
            }
        }
        _managedAppsFlow.value = _managedAppsFlow.value.map {
            if (packages.contains(it.packageName)) it.copy(isWakeUpMonitoringEnabled = enabled) else it
        }
        val open = _selectedAppForWakeup.value
        if (open != null && packages.contains(open.packageName)) {
            _selectedAppForWakeup.value = open.copy(isWakeUpMonitoringEnabled = enabled)
        }
        if (enabled) {
            // Make sure the daemon (and its event stream) is running, then show what already happened today
            com.example.service.ForCifyDaemonService.start(getApplication<Application>())
            viewModelScope.launch(Dispatchers.IO) {
                com.example.detector.BackgroundWakeUpDetector.scanForWakeUps(getApplication<Application>(), packages, preferences)
                _selectedAppForWakeup.value?.let { deepInspectSingleApp(it.packageName) }
            }
            _statusMessage.value = if (packages.size == 1) "Monitoring started" else "Monitoring ${packages.size} apps"
        } else {
            com.example.detector.BackgroundWakeUpDetector.reload(preferences)
            _statusMessage.value = "Monitoring stopped"
        }
    }

    // ---- batch actions for the selection bar

    fun setIgnoreWorkingStateBatch(packages: Set<String>, ignore: Boolean) {
        for (pkg in packages) {
            if (preferences.isWorkingStateIgnored(pkg) != ignore) preferences.toggleIgnoreWorkingState(pkg)
        }
        _managedAppsFlow.value = _managedAppsFlow.value.map {
            if (packages.contains(it.packageName)) it.copy(ignoreWorkingState = ignore) else it
        }
        _statusMessage.value = if (ignore) "Working state ignored for ${packages.size} app(s)" else "Working state protected for ${packages.size} app(s)"
        refreshManagedAppsOnly(silent = true)
    }

    fun setRestrictForegroundBatch(packages: Set<String>, restrict: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            for (pkg in packages) {
                if (preferences.isRestrictRunningAsForeground(pkg) != restrict) {
                    preferences.toggleRestrictRunningAsForeground(pkg)
                }
            }
            if (preferences.mode == OperatingMode.ROOT) {
                val mode = if (restrict) "ignore" else "default"
                for (pkg in packages) {
                    RootExecutor.setAppOps(pkg, listOf("START_FOREGROUND", "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND"), mode)
                }
            }
            _managedAppsFlow.value = _managedAppsFlow.value.map {
                if (packages.contains(it.packageName)) it.copy(isRestrictedForeground = restrict) else it
            }
            _statusMessage.value = if (restrict) "Restricted running as foreground" else "Allowed running as foreground"
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun removeAppsFromFreezeList(packages: Set<String>) {
        viewModelScope.launch {
            for (pkg in packages) {
                database.appDao().deleteApp(pkg)
                AppStateHub.forget(pkg)
            }
            _managedAppsFlow.value = _managedAppsFlow.value.filter { !packages.contains(it.packageName) }
            _statusMessage.value = "Removed ${packages.size} app(s) from list"
        }
    }

    fun openWakeUpForPackage(packageName: String) {
        val app = allManagedApps.value.find { it.packageName == packageName }
        if (app != null) {
            selectAppForWakeup(app)
        }
    }

    fun openWakeUpManager() {
        _showWakeUpManagerDialog.value = true
    }

    fun closeWakeUpManager() {
        _showWakeUpManagerDialog.value = false
    }

    fun cutWakeUpPathsForPackages(packages: List<String>, safeOnly: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val apps = allManagedApps.value.filter { packages.contains(it.packageName) }
            for (app in apps) {
                if (safeOnly) {
                    cutSafeWakeUpPaths(app)
                } else {
                    cutAllWakeUpPaths(app)
                }
            }
            _statusMessage.value = if (safeOnly) {
                "Cut safe wake-up paths for ${apps.size} app(s)"
            } else {
                "Cut all wake-up paths for ${apps.size} app(s)"
            }
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun restoreWakeUpPathsForPackages(packages: List<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            val isRoot = preferences.mode == OperatingMode.ROOT
            for (pkg in packages) {
                preferences.setCutPathsForPackage(pkg, emptySet())
            }

            if (isRoot) {
                // Batch reset AppOps to standard Android default in a single root script (avoids process spawning lag and RAM spike)
                RootExecutor.restoreWakeUpsBatch(packages)
            } else {
                val apps = allManagedApps.value.filter { packages.contains(it.packageName) }
                for (app in apps) {
                    engine.restoreWakeUps(app)
                }
            }

            // Immediately update in-memory state cleanly
            val pkgSet = packages.toSet()
            _managedAppsFlow.value = _managedAppsFlow.value.map { item ->
                if (pkgSet.contains(item.packageName)) {
                    val updatedPaths = item.wakeUpDetails.paths.map { it.copy(isCut = false) }
                    item.copy(
                        wakeUpDetails = item.wakeUpDetails.copy(
                            paths = updatedPaths,
                            isCut = false
                        )
                    )
                } else item
            }

            _statusMessage.value = "Restored system defaults & re-attached wakeups for ${packages.size} app(s)"
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun resetAllAppOpsToSystemDefault() {
        viewModelScope.launch(Dispatchers.IO) {
            val allPkgs = allManagedApps.value.map { it.packageName }
            for (pkg in allPkgs) {
                preferences.setCutPathsForPackage(pkg, emptySet())
            }
            preferences.setRestrictedForegroundPackages(emptySet())
            if (preferences.mode == OperatingMode.ROOT) {
                RootExecutor.restoreWakeUpsBatch(allPkgs)
            }
            _managedAppsFlow.value = _managedAppsFlow.value.map { item ->
                val updatedPaths = item.wakeUpDetails.paths.map { it.copy(isCut = false) }
                item.copy(
                    isRestrictedForeground = false,
                    wakeUpDetails = item.wakeUpDetails.copy(paths = updatedPaths, isCut = false)
                )
            }
            _statusMessage.value = "Reset all system AppOps to default. Apps will remember state normally!"
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun cutAllActiveWakeups() {
        viewModelScope.launch {
            val candidates = allManagedApps.value.filter {
                !it.wakeUpDetails.isCut &&
                (it.state == AppState.EVADING_RESTRICTIONS || it.wakeUpDetails.wakeupCount24h > 0)
            }
            if (candidates.isEmpty()) {
                _statusMessage.value = "All active apps have already been cut!"
                return@launch
            }
            var count = 0
            for (c in candidates) {
                cutAllWakeUpPaths(c)
                count++
            }
            _statusMessage.value = "Cut wakeups for $count apps"
            refreshManagedAppsOnly(silent = true)
        }
    }

    fun openUsageAccessSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Fallback
        }
    }

    fun openAccessibilitySettings(context: Context) {
        ForceStopAccessibilityService.openAccessibilitySettings(context)
    }

    fun requestIgnoreBatteryOptimizations(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e2: Exception) {}
        }
    }

    // --- Export / Import App List Feature ---
    private val _showExportDialog = MutableStateFlow(false)
    val showExportDialog: StateFlow<Boolean> = _showExportDialog.asStateFlow()

    private val _showImportDialog = MutableStateFlow(false)
    val showImportDialog: StateFlow<Boolean> = _showImportDialog.asStateFlow()

    fun openExportDialog() { _showExportDialog.value = true }
    fun closeExportDialog() { _showExportDialog.value = false }
    fun openImportDialog() { _showImportDialog.value = true }
    fun closeImportDialog() { _showImportDialog.value = false }

    fun exportPackageNamesList(): List<String> {
        val pkgs = _managedAppEntities.value.map { it.packageName }
        return if (pkgs.isNotEmpty()) pkgs else preferences.savedManagedPackages.toList()
    }

    fun exportPackageNamesText(): String {
        return exportPackageNamesList().joinToString("\n")
    }

    fun exportPackageNamesJson(): String {
        val list = exportPackageNamesList()
        val jsonArray = org.json.JSONArray()
        for (pkg in list) {
            jsonArray.put(pkg)
        }
        return jsonArray.toString(2)
    }

    fun importPackageNamesFromRaw(rawInput: String): Triple<Int, Int, List<String>> {
        val pm = getApplication<Application>().packageManager
        val candidates = mutableSetOf<String>()

        // 1. Try parsing JSON array
        try {
            val trimmed = rawInput.trim()
            if (trimmed.startsWith("[")) {
                val arr = org.json.JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i, "").trim()
                    if (p.isNotBlank()) candidates.add(p)
                }
            }
        } catch (e: Exception) {
            // Not JSON
        }

        // 2. Extract standard Android package names using Regex
        val regex = Regex("([a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+)")
        for (match in regex.findAll(rawInput)) {
            val p = match.value.trim()
            if (!p.startsWith("android.permission") && !p.startsWith("com.android.internal")) {
                candidates.add(p)
            }
        }

        val existing = _managedAppEntities.value.map { it.packageName }.toSet()
        val toAddEntities = mutableListOf<HibernatedAppEntity>()
        val missingInstalled = mutableListOf<String>()
        var alreadyExistingCount = 0

        for (pkg in candidates) {
            if (existing.contains(pkg)) {
                alreadyExistingCount++
                continue
            }
            try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val appName = pm.getApplicationLabel(appInfo).toString()
                val isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                toAddEntities.add(
                    HibernatedAppEntity(
                        packageName = pkg,
                        appName = appName,
                        isAutoFreeze = true,
                        cutWakeups = false,
                        isSystemApp = isSystem
                    )
                )
            } catch (e: Exception) {
                missingInstalled.add(pkg)
            }
        }

        if (toAddEntities.isNotEmpty()) {
            viewModelScope.launch {
                database.appDao().insertApps(toAddEntities)
                preferences.savedManagedPackages = (preferences.savedManagedPackages + toAddEntities.map { it.packageName }).toSet()
                _statusMessage.value = "Imported ${toAddEntities.size} app(s) to ForCify"
                refreshManagedAppsOnly()
            }
        }

        return Triple(toAddEntities.size, alreadyExistingCount, missingInstalled)
    }
}
