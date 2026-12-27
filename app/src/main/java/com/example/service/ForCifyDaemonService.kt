package com.example.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.OperatingMode
import com.example.data.PureStopPreferences
import com.example.detector.AppStateClassifier
import com.example.detector.AppStatusDetector
import com.example.engine.RootEventStream
import com.example.engine.RootExecutor
import com.example.model.AppState
import com.example.util.AppIconCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight always-on service (Greenify style).
 *
 * - Runs as a low priority foreground service, so it survives removal from recents
 *   and the process stays warm: reopening the app shows fresh states instantly.
 * - Keeps AppStateHub current. Package broadcasts (force stop, install, remove) and, in root mode,
 *   Android's process start log update single apps within a second, so the list is already
 *   correct when the screen opens.
 * - After the screen has been off for the delay chosen in Settings (1 to 10 minutes), hibernates
 *   managed apps, but never touches apps that were on screen, in recents, running a foreground
 *   service or used by accessibility. The wait uses AlarmManager so it is exact even when the
 *   CPU sleeps.
 * - Re-applies component cuts that an app switched back on.
 */
class ForCifyDaemonService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var preferences: PureStopPreferences
    private val detector by lazy { AppStatusDetector(applicationContext) }

    private var screenReceiver: BroadcastReceiver? = null
    private var packageReceiver: BroadcastReceiver? = null
    private var hibernateReceiver: BroadcastReceiver? = null
    private var hibernateJob: Job? = null
    private var stateSyncJob: Job? = null
    private var eventJob: Job? = null
    private var debounceJob: Job? = null

    private val syncRequests = HashSet<String>()

    /** Apps that were on screen right before the lock. Protected like recents. */
    @Volatile
    private var topBeforeScreenOff: Set<String> = emptySet()

    override fun onCreate() {
        super.onCreate()
        preferences = PureStopPreferences(applicationContext)
        promoteToForeground()

        val savedPkgs = preferences.savedManagedPackages
        if (savedPkgs.isNotEmpty()) {
            AppIconCache.preloadFromDisk(applicationContext, savedPkgs)
        }

        registerScreenReceiver()
        registerPackageReceiver()
        registerHibernateReceiver()
        hardenSelf()

        com.example.detector.BackgroundWakeUpDetector.startMonitoring(
            context = applicationContext,
            scope = serviceScope,
            preferences = preferences
        )

        startEventDrivenSync()
        startBackgroundStateSync()

        serviceScope.launch {
            delay(8_000L)
            reapplyCuts(null)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground()
        val savedPkgs = preferences.savedManagedPackages
        if (savedPkgs.isNotEmpty()) {
            AppIconCache.preloadFromDisk(applicationContext, savedPkgs)
        }
        // The mode may have changed since the service started. Both calls are safe to repeat.
        com.example.detector.BackgroundWakeUpDetector.startMonitoring(
            context = applicationContext,
            scope = serviceScope,
            preferences = preferences
        )
        startEventDrivenSync()
        startBackgroundStateSync()
        return START_STICKY
    }

    private fun promoteToForeground() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Background monitor",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    setShowBadge(false)
                    description = "Keeps app state detection live"
                }
                nm?.createNotificationChannel(channel)
            }
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val pi = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_forcify)
                .setContentTitle("ForCify")
                .setContentText("Monitoring app states")
                .setContentIntent(pi)
                .setOngoing(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // Not allowed to promote right now; service keeps running as a plain service
        }
    }

    /** Root mode only: keep our own process out of battery restrictions so the daemon is not killed. */
    private fun hardenSelf() {
        if (preferences.mode != OperatingMode.ROOT) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isIgnoringBatteryOptimizations(packageName) == true) return
        serviceScope.launch {
            RootExecutor.executeCommand(
                "dumpsys deviceidle whitelist +$packageName >/dev/null 2>&1; " +
                    "cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1"
            )
        }
    }

    // ---------------------------------------------------------------- state sync

    private fun startBackgroundStateSync() {
        if (stateSyncJob?.isActive == true) return
        stateSyncJob = serviceScope.launch {
            while (isActive) {
                try {
                    if (!AppStateHub.screenOn.value) {
                        // Nothing changes for the user while screen is off. Sleep until it wakes.
                        AppStateHub.screenOn.first { it }
                        continue
                    }
                    // While UI is visible it refreshes states itself and persists them.
                    if (!AppStateHub.uiVisible) {
                        syncStatesOnce(maxDeepAgeMs = 20_000L)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Ignore transient errors
                }
                // With the event stream running, polling is only a safety net.
                delay(
                    when {
                        AppStateHub.uiVisible -> 3_000L
                        RootEventStream.isRunning -> 30_000L
                        else -> 10_000L
                    }
                )
            }
        }
    }

    /** Root mode: a process start of a managed app updates that app within a second. */
    private fun startEventDrivenSync() {
        if (eventJob?.isActive == true) return
        eventJob = serviceScope.launch {
            RootEventStream.events.collect { ev ->
                val pkgs = (try { packageManager.getPackagesForUid(ev.uid) } catch (e: Exception) { null }) ?: return@collect
                for (pkg in pkgs) requestSync(pkg)
            }
        }
    }

    private fun requestSync(pkg: String) {
        if (!preferences.savedManagedPackages.contains(pkg)) return
        synchronized(syncRequests) { syncRequests.add(pkg) }
        if (debounceJob?.isActive == true) return
        debounceJob = serviceScope.launch {
            delay(600L)
            val batch = synchronized(syncRequests) {
                val copy = HashSet(syncRequests)
                syncRequests.clear()
                copy
            }
            if (batch.isEmpty()) return@launch
            try {
                syncPackages(batch, maxDeepAgeMs = 5_000L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Ignore
            }
        }
    }

    private suspend fun computeStates(
        packages: Set<String>,
        maxDeepAgeMs: Long
    ): Map<String, AppStateClassifier.Result> {
        val pm = applicationContext.packageManager
        val installed = try {
            pm.getInstalledApplications(0).associateBy { it.packageName }
        } catch (e: Exception) {
            emptyMap()
        }
        val isRoot = preferences.mode == OperatingMode.ROOT
        val rootMap = if (isRoot) RootExecutor.queryRootProcessStates(packages, maxDeepAgeMs) else emptyMap()
        val authoritative = isRoot && RootExecutor.lastQueryOk
        val nonRootMap = if (!authoritative) detector.getNonRootActivityMap() else emptyMap()
        val runningMap = detector.getRunningProcessesMap()
        val accessibilityPkgs = detector.getEnabledAccessibilityPackages()

        val out = HashMap<String, AppStateClassifier.Result>()
        for (pkg in packages) {
            val info = installed[pkg]
            out[pkg] = AppStateClassifier.classify(
                AppStateClassifier.Input(
                    rootAuthoritative = authoritative,
                    rootState = rootMap[pkg],
                    runningProc = runningMap[pkg],
                    nonRoot = nonRootMap[pkg],
                    isOsFlagStopped = info != null && (info.flags and android.content.pm.ApplicationInfo.FLAG_STOPPED) != 0,
                    isAccessibilityActive = accessibilityPkgs.contains(pkg),
                    isWorkingIgnored = preferences.isWorkingStateIgnored(pkg),
                    isRestrictedForeground = preferences.isRestrictRunningAsForeground(pkg),
                    manuallyStoppedRecently = false
                )
            )
        }
        return out
    }

    private fun publish(states: Map<String, AppStateClassifier.Result>) {
        AppStateHub.publish(
            states.mapValues { AppStateHub.LiveState(it.value.state, it.value.detail, it.value.secondary) }
        )
    }

    private suspend fun syncStatesOnce(maxDeepAgeMs: Long) {
        val managed = preferences.savedManagedPackages
        if (managed.isEmpty()) return
        val states = computeStates(managed, maxDeepAgeMs)
        preferences.batchSaveAppStates(states.mapValues { Triple(it.value.state, it.value.detail, it.value.secondary) })
        preferences.savedPendingPackages = states.filterValues { !it.isStopped }.keys
        publish(states)
    }

    /** Update only some apps. Everything else in storage stays untouched. */
    private suspend fun syncPackages(packages: Set<String>, maxDeepAgeMs: Long) {
        val managed = preferences.savedManagedPackages
        val targets = packages.filter { managed.contains(it) }.toSet()
        if (targets.isEmpty()) return
        val states = computeStates(targets, maxDeepAgeMs)
        preferences.batchSaveAppStates(states.mapValues { Triple(it.value.state, it.value.detail, it.value.secondary) })
        val pending = preferences.savedPendingPackages.toMutableSet()
        pending.removeAll(targets)
        pending.addAll(states.filterValues { !it.isStopped }.keys)
        preferences.savedPendingPackages = pending
        publish(states)
    }

    // ---------------------------------------------------------------- receivers

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> onScreenOff()
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> onScreenOn()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = receiver
    }

    private fun registerPackageReceiver() {
        if (packageReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val pkg = intent.data?.schemeSpecificPart ?: return
                // ACTION_PACKAGE_RESTARTED is sent whenever a package is force stopped (here, Settings or anywhere else)
                RootExecutor.invalidateCache()
                when (action) {
                    Intent.ACTION_PACKAGE_RESTARTED -> markHibernatedNow(pkg)
                    Intent.ACTION_PACKAGE_REMOVED -> {
                        if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) AppStateHub.forget(pkg)
                    }
                    Intent.ACTION_PACKAGE_REPLACED -> {
                        serviceScope.launch {
                            delay(2_000L)
                            reapplyCuts(pkg)
                        }
                    }
                }
                AppStateHub.emitPackage(pkg)
                requestSync(pkg)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_RESTARTED)
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        packageReceiver = receiver
    }

    /** A force stop just happened. Show it at once, the follow-up sync corrects it if the app restarted. */
    private fun markHibernatedNow(pkg: String) {
        if (!preferences.savedManagedPackages.contains(pkg)) return
        preferences.batchSaveAppStates(mapOf(pkg to Triple(AppState.BACKGROUND_FREE, "Hibernated", "")))
        preferences.savedPendingPackages = preferences.savedPendingPackages - pkg
        AppStateHub.publish(mapOf(pkg to AppStateHub.LiveState(AppState.BACKGROUND_FREE, "Hibernated", "")))
    }

    private fun registerHibernateReceiver() {
        if (hibernateReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == ACTION_AUTO_HIBERNATE) onHibernateAlarm()
            }
        }
        ContextCompat.registerReceiver(
            this, receiver, IntentFilter(ACTION_AUTO_HIBERNATE), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        hibernateReceiver = receiver
    }

    // ---------------------------------------------------------------- auto hibernation

    private fun alarmPendingIntent(): PendingIntent {
        val intent = Intent(ACTION_AUTO_HIBERNATE).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this, 4242, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun scheduleHibernateAlarm(delayMs: Long) {
        val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        try {
            if (am == null) throw IllegalStateException("No alarm service")
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, alarmPendingIntent())
        } catch (e: Exception) {
            // Fall back to a plain timer
            hibernateJob?.cancel()
            hibernateJob = serviceScope.launch {
                delay(delayMs)
                onHibernateAlarm()
            }
        }
    }

    private fun cancelHibernateAlarm() {
        try {
            (getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.cancel(alarmPendingIntent())
        } catch (e: Exception) {
            // Ignore
        }
        hibernateJob?.cancel()
    }

    private fun onScreenOff() {
        AppStateHub.setScreenOn(false)
        if (!preferences.autoHibernateAfterScreenOff) return
        // Hibernation needs root. Without it nothing can stop apps while the screen is off.
        if (preferences.mode != OperatingMode.ROOT) return

        topBeforeScreenOff =
            if (SystemClock.elapsedRealtime() - RootExecutor.lastKnownTopAt < 60_000L) RootExecutor.lastKnownTop else emptySet()

        scheduleHibernateAlarm(preferences.hibernateDelayMinutes * 60_000L)
    }

    private fun onScreenOn() {
        AppStateHub.setScreenOn(true)
        cancelHibernateAlarm()
    }

    private fun onHibernateAlarm() {
        // The user woke the phone in the meantime.
        if (AppStateHub.screenOn.value) return
        if (!preferences.autoHibernateAfterScreenOff) return

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val lock = try {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "forcify:auto-hibernate")?.also { it.acquire(90_000L) }
        } catch (e: Exception) {
            null
        }

        hibernateJob = serviceScope.launch {
            try {
                runAutoHibernation()
            } finally {
                try { if (lock?.isHeld == true) lock.release() } catch (e: Exception) { }
            }
        }
    }

    private suspend fun runAutoHibernation() {
        if (preferences.mode != OperatingMode.ROOT) return
        val managed = preferences.savedManagedPackages
        if (managed.isEmpty()) return

        RootExecutor.invalidateCache()
        val states = computeStates(managed, maxDeepAgeMs = 0L)
        // Never act blindly: if the root snapshot failed we cannot know what is protected.
        if (!RootExecutor.lastQueryOk || !RootExecutor.lastDeepOk) return

        val topBefore = topBeforeScreenOff
        val targets = managed.filter { pkg ->
            val st = states[pkg] ?: return@filter false
            if (st.isStopped) return@filter false
            val ignoreWorking = preferences.isWorkingStateIgnored(pkg)
            val wasOnScreen = !ignoreWorking && topBefore.contains(pkg)
            !st.isProtected(ignoreWorking) && !wasOnScreen
        }
        if (targets.isEmpty()) return
        if (AppStateHub.screenOn.value) return

        RootExecutor.forceStopPackages(targets)
        try {
            syncStatesOnce(maxDeepAgeMs = 0L)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Ignore
        }
    }

    // ---------------------------------------------------------------- cuts

    private fun isComponentDisabled(pkg: String, cls: String): Boolean {
        return try {
            when (packageManager.getComponentEnabledSetting(ComponentName(pkg, cls))) {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> true
                else -> false
            }
        } catch (e: Exception) {
            // Component no longer exists, nothing to re-apply
            true
        }
    }

    /**
     * Apps can switch their own components back on, and some do it on every launch.
     * Disable again whatever ForCify cut, so a cut stays a cut.
     */
    private suspend fun reapplyCuts(onlyPackage: String?) {
        if (preferences.mode != OperatingMode.ROOT) return
        val pkgs: Set<String> = if (onlyPackage != null) {
            setOf(onlyPackage)
        } else {
            preferences.getCutPathPackages() + preferences.getBootCutPackages()
        }
        if (pkgs.isEmpty()) return

        val toDisable = LinkedHashSet<String>()
        for (pkg in pkgs) {
            for (id in preferences.getCutPathsForPackage(pkg)) {
                val cls = when {
                    id.contains(":receiver:") -> id.substringAfter(":receiver:")
                    id.contains(":service:") -> id.substringAfter(":service:")
                    id.contains(":provider:") -> id.substringAfter(":provider:")
                    else -> continue
                }
                if (!isComponentDisabled(pkg, cls)) toDisable.add("$pkg/$cls")
            }
            if (preferences.isBootCutForPackage(pkg)) {
                val comps = detector.getBootReceiverComponents()[pkg].orEmpty()
                for (c in comps) {
                    if (!c.isCut) toDisable.add("$pkg/${c.name}")
                }
            }
        }
        if (toDisable.isNotEmpty()) {
            RootExecutor.setComponentsEnabled(toDisable, enabled = false)
        }
    }

    override fun onDestroy() {
        screenReceiver?.let { try { unregisterReceiver(it) } catch (e: Exception) { } }
        packageReceiver?.let { try { unregisterReceiver(it) } catch (e: Exception) { } }
        hibernateReceiver?.let { try { unregisterReceiver(it) } catch (e: Exception) { } }
        screenReceiver = null
        packageReceiver = null
        hibernateReceiver = null
        cancelHibernateAlarm()
        com.example.detector.BackgroundWakeUpDetector.stopMonitoring(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "forcify_monitor"
        private const val NOTIFICATION_ID = 7001
        private const val ACTION_AUTO_HIBERNATE = "com.example.action.AUTO_HIBERNATE"

        fun start(context: Context) {
            val intent = Intent(context, ForCifyDaemonService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                try {
                    context.startService(intent)
                } catch (e2: Exception) {
                    // Restricted: will start when UI is in foreground
                }
            }
        }
    }
}
