package com.example.detector

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import com.example.engine.RootExecutor
import com.example.engine.RootProcessState
import com.example.model.AppState
import com.example.model.InstalledAppItem
import com.example.model.WakeUpDetails
import com.example.model.WakeUpPath
import com.example.model.WakeUpPathType
import com.example.model.WakeUpRiskLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class NonRootProcessActivity(
    val lastEventType: Int = 0,
    val lastEventTimestamp: Long = 0L,
    val hasActiveForegroundService: Boolean = false,
    val isInRecents: Boolean = false
)

class AppStatusDetector(private val context: Context) {
    private val packageManager: PackageManager = context.packageManager
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    @Volatile
    private var cachedUsagePermission: Boolean? = null
    @Volatile
    private var lastUsagePermissionCheck: Long = 0L

    fun hasUsageStatsPermission(): Boolean {
        val now = System.currentTimeMillis()
        val cached = cachedUsagePermission
        if (cached != null && (now - lastUsagePermissionCheck < 15_000L)) {
            return cached
        }
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        val allowed = mode == AppOpsManager.MODE_ALLOWED
        cachedUsagePermission = allowed
        lastUsagePermissionCheck = now
        return allowed
    }

    fun isSystemApp(pkgInfo: PackageInfo): Boolean {
        val appInfo = pkgInfo.applicationInfo ?: return false
        val pkg = pkgInfo.packageName

        // Check system flags
        val isSystemFlag = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val isUpdatedSystemFlag = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

        // Check system directories
        val sourceDir = appInfo.sourceDir ?: ""
        val isSystemDir = sourceDir.startsWith("/system") ||
            sourceDir.startsWith("/product") ||
            sourceDir.startsWith("/apex") ||
            sourceDir.startsWith("/vendor") ||
            sourceDir.startsWith("/system_ext")

        // Check package prefixes
        val isSystemPrefix = pkg.startsWith("android") ||
            pkg.startsWith("com.android.") ||
            pkg.startsWith("com.google.android.webview") ||
            pkg.startsWith("com.google.android.ext.") ||
            pkg.startsWith("com.google.android.overlay.") ||
            pkg.startsWith("com.google.android.packageinstaller") ||
            pkg == "com.android.settings"

        return isSystemFlag || isUpdatedSystemFlag || isSystemDir || isSystemPrefix
    }

    @Volatile
    private var cachedAccessibilityPackages: Set<String> = emptySet()
    @Volatile
    private var lastAccessibilityCheck: Long = 0L

    fun getEnabledAccessibilityPackages(): Set<String> {
        val now = System.currentTimeMillis()
        if (now - lastAccessibilityCheck < 10_000L && cachedAccessibilityPackages.isNotEmpty()) {
            return cachedAccessibilityPackages
        }
        val result = mutableSetOf<String>()
        try {
            val enabledServices = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
            if (!enabledServices.isNullOrBlank()) {
                val colonSplitter = android.text.TextUtils.SimpleStringSplitter(':')
                colonSplitter.setString(enabledServices)
                while (colonSplitter.hasNext()) {
                    val componentNameString = colonSplitter.next()
                    val componentName = android.content.ComponentName.unflattenFromString(componentNameString)
                    if (componentName != null) {
                        result.add(componentName.packageName)
                    }
                }
            }
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
            am?.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)?.forEach {
                result.add(it.resolveInfo.serviceInfo.packageName)
            }
        } catch (e: Exception) {
            // Ignore
        }
        cachedAccessibilityPackages = result
        lastAccessibilityCheck = now
        return result
    }

    suspend fun getRunningProcessesMap(): Map<String, ActivityManager.RunningAppProcessInfo> =
        withContext(Dispatchers.Default) {
            val map = mutableMapOf<String, ActivityManager.RunningAppProcessInfo>()
            try {
                val runningList = activityManager.runningAppProcesses ?: emptyList()
                for (proc in runningList) {
                    for (pkg in proc.pkgList ?: emptyArray()) {
                        val existing = map[pkg]
                        if (existing == null || proc.importance < existing.importance) {
                            map[pkg] = proc
                        }
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
            map
        }

    suspend fun getNonRootActivityMap(): Map<String, NonRootProcessActivity> = withContext(Dispatchers.Default) {
        val map = mutableMapOf<String, NonRootProcessActivity>()
        if (usageStatsManager == null || !hasUsageStatsPermission()) return@withContext map

        try {
            val endTime = System.currentTimeMillis()
            val startTime = endTime - (20 * 60 * 1000L)
            val events = usageStatsManager.queryEvents(startTime, endTime)
            val event = UsageEvents.Event()

            val fgServiceStarts = mutableMapOf<String, Long>()
            val fgServiceStops = mutableMapOf<String, Long>()
            val lastEvents = mutableMapOf<String, Pair<Int, Long>>()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                val type = event.eventType
                val time = event.timeStamp

                if (type == UsageEvents.Event.ACTIVITY_RESUMED ||
                    type == UsageEvents.Event.ACTIVITY_PAUSED ||
                    type == UsageEvents.Event.ACTIVITY_STOPPED
                ) {
                    lastEvents[pkg] = Pair(type, time)
                } else if (type == UsageEvents.Event.FOREGROUND_SERVICE_START) {
                    fgServiceStarts[pkg] = time
                } else if (type == UsageEvents.Event.FOREGROUND_SERVICE_STOP) {
                    fgServiceStops[pkg] = time
                }
            }

            val now = System.currentTimeMillis()
            val pkgs = HashSet<String>().apply {
                addAll(lastEvents.keys)
                addAll(fgServiceStarts.keys)
            }
            for (pkg in pkgs) {
                val eventPair = lastEvents[pkg]
                val start = fgServiceStarts[pkg] ?: 0L
                val stop = fgServiceStops[pkg] ?: 0L
                val hasFgService = start > stop
                val lastTime = eventPair?.second ?: maxOf(start, stop)
                val isRecent = eventPair != null && (now - eventPair.second < 15 * 60 * 1000L)

                map[pkg] = NonRootProcessActivity(
                    lastEventType = eventPair?.first ?: 0,
                    lastEventTimestamp = lastTime,
                    hasActiveForegroundService = hasFgService,
                    isInRecents = isRecent
                )
            }
        } catch (e: Exception) {
            // Ignore
        }
        map
    }

    suspend fun detectAppItem(
        pkgInfo: PackageInfo,
        runningMap: Map<String, ActivityManager.RunningAppProcessInfo>,
        rootProcessMap: Map<String, RootProcessState>,
        nonRootActivityMap: Map<String, NonRootProcessActivity>,
        isRootMode: Boolean,
        managedPackages: Set<String>,
        cutPackages: Set<String>,
        cutPathsMap: Map<String, Set<String>>,
        twentyFourHourWakeups: Map<String, Int>
    ): InstalledAppItem = withContext(Dispatchers.Default) {
        val pkg = pkgInfo.packageName
        val appInfo = pkgInfo.applicationInfo ?: return@withContext fallbackAppItem(pkg)
        val appName = try {
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (e: Exception) {
            pkg
        }
        val isSystem = isSystemApp(pkgInfo)

        val isIgnoredBattery = try {
            powerManager.isIgnoringBatteryOptimizations(pkg)
        } catch (e: Exception) {
            false
        }

        val hasWakeLockPerm = pkgInfo.requestedPermissions?.contains("android.permission.WAKE_LOCK") == true
        val wakeupCount = twentyFourHourWakeups[pkg] ?: 0
        val isAppCut = cutPackages.contains(pkg)
        val cutPathIds = cutPathsMap[pkg] ?: emptySet()

        val rootState = rootProcessMap[pkg]
        val activeComponents = rootState?.activeComponents ?: emptySet()

        // Paths are analysed on demand for the open sheet only (analyzeWakeUpPaths).
        // Doing it here made every list refresh slow.
        val paths = emptyList<WakeUpPath>()

        val wakeUpDetails = WakeUpDetails(
            wakeupCount24h = wakeupCount,
            paths = paths,
            isCut = isAppCut
        )

        val nonRootActivity = nonRootActivityMap[pkg]
        val runningProc = runningMap[pkg]
        val isFlagStopped = (appInfo.flags and ApplicationInfo.FLAG_STOPPED) != 0
        val isRunning = (rootState?.isRunning == true) || (runningProc != null)
        val isStoppedState = isFlagStopped && !isRunning
        val (isUnsafe, unsafeReason) = checkUnsafeToForceStop(pkgInfo, appName)

        val (state, stateDetail, secondaryDetail) = if (isRootMode && rootProcessMap.isNotEmpty()) {
            determineRootState(rootState, isIgnoredBattery, hasWakeLockPerm, wakeUpDetails, isFlagStopped, pkg)
        } else {
            determineNonRootState(runningProc, nonRootActivity, isIgnoredBattery, hasWakeLockPerm, wakeUpDetails, isFlagStopped, pkg)
        }

        val icon = try {
            packageManager.getApplicationIcon(appInfo)
        } catch (e: Exception) {
            null
        }

        InstalledAppItem(
            packageName = pkg,
            appName = appName,
            icon = icon,
            state = state,
            stateDetail = stateDetail,
            secondaryDetail = secondaryDetail,
            processImportance = runningProc?.importance ?: 1000,
            pid = rootState?.pid ?: runningProc?.pid,
            wakeUpDetails = wakeUpDetails,
            isSystemApp = isSystem,
            isManaged = managedPackages.contains(pkg),
            isStoppedState = isStoppedState,
            isUnsafeToForceStop = isUnsafe,
            unsafeReason = unsafeReason
        )
    }

    fun checkUnsafeToForceStop(pkgInfo: PackageInfo, appName: String): Pair<Boolean, String> {
        return checkUnsafeToForceStop(pkgInfo.packageName, appName)
    }

    fun checkUnsafeToForceStop(packageName: String, appName: String): Pair<Boolean, String> {
        val pkg = packageName.lowercase()
        val name = appName.lowercase()
        // Short words must match a whole word. "ime" inside "Timer" or "Prime Video" is not a keyboard.
        val pkgTokens = pkg.split('.', '_', '-')
        val nameTokens = name.split(' ', '.', '_', '-')

        // 1. Keyboards / Input Methods
        val isInputMethod = pkg.contains("inputmethod") ||
            pkg.contains("keyboard") ||
            pkg.contains("gboard") ||
            pkgTokens.contains("ime") ||
            name.contains("keyboard") ||
            name.contains("gboard") ||
            nameTokens.contains("ime") ||
            pkg == "com.google.android.inputmethod.latin" ||
            pkg == "com.touchtype.swiftkey" ||
            pkg == "com.syntellia.fleksy.keyboard"

        if (isInputMethod) {
            return Pair(true, "Keyboard / Input Method (typing will stop working)")
        }

        // 2. Volume Boosters / Sound Enhancers / Equalizers
        val isVolumeOrSound = pkg.contains("volume") ||
            pkg.contains("booster") ||
            pkg.contains("equalizer") ||
            pkgTokens.contains("sound") ||
            name.contains("volume") ||
            name.contains("booster") ||
            name.contains("equalizer") ||
            name.contains("sound booster") ||
            pkg == "com.goodev.volume.booster" ||
            pkg == "com.pmml.callvolumebooster" ||
            name.contains("volume-screenshot-qs")

        if (isVolumeOrSound) {
            return Pair(true, "Volume / Audio Enhancer (media/sound issues)")
        }

        // 3. Instant Messaging & Calling (Notifications / calls not appearing)
        val isMessengerOrCalling = pkg == "com.whatsapp" ||
            pkg.startsWith("com.whatsapp.") ||
            pkg == "com.google.android.apps.messaging" ||
            pkg == "com.samsung.android.messaging" ||
            pkg == "com.imo.android.imoim" ||
            pkg == "com.snapchat.android" ||
            pkgTokens.contains("messaging") ||
            pkgTokens.contains("messenger") ||
            pkgTokens.contains("sms") ||
            pkg == "com.facebook.orca" ||
            pkg == "com.facebook.lite" ||
            pkg == "com.instagram.android" ||
            pkg == "org.telegram.messenger" ||
            pkg == "org.thoughtcrime.securesms" ||
            pkg == "com.discord" ||
            pkg == "com.skype.raider" ||
            pkg == "com.viber.voip" ||
            pkg == "com.tencent.mm" ||
            pkg == "jp.naver.line.android" ||
            name.contains("whatsapp") ||
            name.contains("messenger") ||
            name.contains("messaging") ||
            nameTokens.contains("messages") ||
            nameTokens.contains("sms") ||
            name.contains("telegram") ||
            name.contains("signal") ||
            name.contains("discord") ||
            name.contains("viber") ||
            name.contains("wechat")

        if (isMessengerOrCalling) {
            return Pair(true, "Instant Messaging & Calls (notifications/calls will be missed)")
        }

        // 4. Emergency Alerts & Alarms
        val isEmergencyOrAlarm = pkg.contains("earthquake") ||
            pkg.contains("emergency") ||
            pkg.contains("alert") ||
            pkg.contains("alarm") ||
            pkg.contains("clock") ||
            pkgTokens.contains("sos") ||
            name.contains("earthquake") ||
            name.contains("alert") ||
            name.contains("emergency") ||
            name.contains("alarm") ||
            pkg == "com.jrustonapps.myearthquakealerts"

        if (isEmergencyOrAlarm) {
            return Pair(true, "Alerts & Alarms (emergency or timed notifications won't sound)")
        }

        // 5. System Utilities, Root Tools, Find Device, Accessibility
        val isSystemUtil = pkg == "com.coderstory.toolkit" ||
            pkg == "org.frknkrc44.hma_oss" ||
            pkg == "com.oasis.greenify" ||
            pkg == "com.oasisfeng.greenify" ||
            pkg == "com.google.android.apps.adm" ||
            pkg == "com.topjohnwu.magisk" ||
            pkg == "io.github.vvb2060.magisk" ||
            pkg == "me.weishu.kernelsu" ||
            name.contains("core patch") ||
            name.contains("hma-oss") ||
            name.contains("find hub") ||
            name.contains("greenify")

        if (isSystemUtil) {
            return Pair(true, "System / Security Utility (may disrupt background system features)")
        }

        // 6. Home Launchers (Screenshots showed Spark Launcher, Nova, etc.)
        val isLauncher = pkg.contains("launcher") ||
            name.contains("launcher") ||
            pkgTokens.contains("spark") ||
            nameTokens.contains("spark") ||
            name.contains("lawnchair") ||
            nameTokens.contains("nova") ||
            pkg == "com.teslacoilsw.launcher"

        if (isLauncher) {
            return Pair(true, "Home Launcher (closing will reset home screen and recents)")
        }

        // 7. Job apps (job alerts and circulars arrive as notifications)
        val isJobApp = pkg.contains("job") ||
            name.contains("job") ||
            pkg.contains("career") ||
            name.contains("career") ||
            pkg.contains("recruit") ||
            name.contains("recruit") ||
            pkg.contains("circular") ||
            name.contains("circular")

        if (isJobApp) {
            return Pair(true, "Job Alerts (new job notifications will be missed)")
        }

        // 8. Phone / Dialer apps (incoming calls and caller ID)
        val isPhoneApp = pkg.contains("dialer") ||
            pkg.contains("incallui") ||
            pkg.contains("truecaller") ||
            pkgTokens.contains("phone") ||
            pkgTokens.contains("telecom") ||
            name.contains("dialer") ||
            name.contains("truecaller") ||
            name == "phone"

        if (isPhoneApp) {
            return Pair(true, "Phone / Dialer (incoming calls may not ring)")
        }

        return Pair(false, "")
    }

    fun isDownloaderOrMediaApp(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return pkg.contains("idm") ||
            pkg.contains("download") ||
            pkg.contains("adm") ||
            pkg.contains("torrent") ||
            pkg.contains("videoplayer") ||
            pkg.contains("mxtech") ||
            pkg.contains("vlc") ||
            pkg.contains("spotify") ||
            pkg.contains("music") ||
            pkg.contains("podcast")
    }

    private fun determineRootState(
        rootState: RootProcessState?,
        isIgnoredBattery: Boolean,
        hasWakeLockPerm: Boolean,
        wakeUpDetails: WakeUpDetails,
        isFlagStopped: Boolean,
        packageName: String
    ): Triple<AppState, String, String> {
        if (rootState == null || !rootState.isRunning) {
            return if (isFlagStopped) {
                Triple(AppState.BACKGROUND_FREE, "Hibernated", "")
            } else {
                Triple(AppState.CACHED, "Pending Hibernation", "Will hibernate after screen off")
            }
        }

        if (rootState.isTop) {
            return Triple(AppState.FOREGROUND, "Foreground", "Active on screen")
        }

        // 1. RUNNING AS FOREGROUND SERVICE (EVADING RESTRICTIONS)
        if (rootState.isForegroundService) {
            return Triple(AppState.EVADING_RESTRICTIONS, "Running as foreground (evading restrictions)", "")
        }

        // 2. IN USER'S RECENTS -> Working State (Protected from screen-off auto-hibernation)
        if (rootState.isInRecents) {
            val secondary = if (isIgnoredBattery) "Restricted running as foreground" else "In recent tasks (protected)"
            return Triple(AppState.WORKING_STATE, "Working State", secondary)
        }

        // 3. REGULAR BACKGROUND RUNNING PROCESS (e.g. MovieBox, AyuGram, Claude, MT Manager)
        val secondary = if (isIgnoredBattery) "Restricted running as foreground" else ""
        return Triple(AppState.BACKGROUND_RUNNING, "Running in background", secondary)
    }

    private fun determineNonRootState(
        proc: ActivityManager.RunningAppProcessInfo?,
        nonRootActivity: NonRootProcessActivity?,
        isIgnoredBattery: Boolean,
        hasWakeLockPerm: Boolean,
        wakeUpDetails: WakeUpDetails,
        isFlagStopped: Boolean,
        packageName: String
    ): Triple<AppState, String, String> {
        val now = System.currentTimeMillis()
        val isRunning = proc != null || (nonRootActivity != null && now - nonRootActivity.lastEventTimestamp < 180_000)

        if (!isRunning) {
            return if (isFlagStopped) {
                Triple(AppState.BACKGROUND_FREE, "Hibernated", "")
            } else {
                Triple(AppState.CACHED, "Pending Hibernation", "Will hibernate after screen off")
            }
        }

        if (nonRootActivity != null) {
            val elapsed = now - nonRootActivity.lastEventTimestamp
            if (nonRootActivity.lastEventType == UsageEvents.Event.ACTIVITY_RESUMED && elapsed < 60_000) {
                return Triple(AppState.FOREGROUND, "Foreground", "Active on screen")
            }
        }

        if (proc != null) {
            val importance = proc.importance
            if (importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                return Triple(AppState.FOREGROUND, "Foreground", "Active on screen")
            }

            if (nonRootActivity?.hasActiveForegroundService == true ||
                importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE) {
                return Triple(AppState.EVADING_RESTRICTIONS, "Running as foreground (evading restrictions)", "")
            }

            if (nonRootActivity?.isInRecents == true && (now - nonRootActivity.lastEventTimestamp < 15 * 60 * 1000L)) {
                val secondary = if (isIgnoredBattery) "Restricted running as foreground" else "In recent tasks (protected)"
                return Triple(AppState.WORKING_STATE, "Working State", secondary)
            }

            if (importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) {
                return Triple(AppState.CACHED, "Cached in RAM", "Will hibernate after screen off")
            }

            val recentHint = if (isIgnoredBattery) "Restricted running as foreground" else ""
            return Triple(AppState.BACKGROUND_RUNNING, "Running in background", recentHint)
        }

        return Triple(AppState.BACKGROUND_RUNNING, "Running in background", "")
    }

    /**
     * Full wake-up path analysis of one app. Reads real component states, so it is
     * only called for the app whose sheet is open.
     */
    suspend fun analyzeWakeUpPaths(
        pkgInfo: PackageInfo,
        isRoot: Boolean,
        opModes: Map<String, String>?,
        cutPathIds: Set<String>,
        caughtEvents: List<com.example.model.DetectedWakeUpEvent>
    ): List<WakeUpPath> = withContext(Dispatchers.Default) {
        val appName = try {
            pkgInfo.applicationInfo?.let { packageManager.getApplicationLabel(it).toString() } ?: pkgInfo.packageName
        } catch (e: Exception) {
            pkgInfo.packageName
        }
        val isIgnoredBattery = try {
            powerManager.isIgnoringBatteryOptimizations(pkgInfo.packageName)
        } catch (e: Exception) {
            false
        }
        val unsafeReason = checkUnsafeToForceStop(pkgInfo, appName).second
        WakeUpPathAnalyzer(context).analyze(
            WakeUpPathAnalyzer.Input(
                pkgInfo = pkgInfo,
                appName = appName,
                isRoot = isRoot,
                isIgnoredBattery = isIgnoredBattery,
                opModes = opModes,
                cutIds = cutPathIds,
                caughtEvents = caughtEvents,
                unsafeReason = unsafeReason
            )
        )
    }

    suspend fun calculateWakeups24h(): Map<String, Int> = withContext(Dispatchers.Default) {
        val map = mutableMapOf<String, Int>()
        if (usageStatsManager == null || !hasUsageStatsPermission()) {
            return@withContext map
        }

        try {
            val endTime = System.currentTimeMillis()
            val startTime = endTime - (24 * 60 * 60 * 1000L)
            val events = usageStatsManager.queryEvents(startTime, endTime)
            val event = UsageEvents.Event()

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                    event.eventType == UsageEvents.Event.USER_INTERACTION ||
                    event.eventType == UsageEvents.Event.FOREGROUND_SERVICE_START
                ) {
                    map[pkg] = (map[pkg] ?: 0) + 1
                }
            }
        } catch (e: Exception) {
            // Ignore
        }
        map
    }

    fun getActualBootReceiversForPackage(packageName: String): List<String> {
        val bootActions = listOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.LOCKED_BOOT_COMPLETED",
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_ALL or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE or PackageManager.MATCH_DISABLED_COMPONENTS
        } else {
            PackageManager.MATCH_ALL or PackageManager.MATCH_DISABLED_COMPONENTS
        }

        val results = mutableSetOf<String>()
        for (action in bootActions) {
            try {
                val intent = Intent(action).setPackage(packageName)
                val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.queryBroadcastReceivers(intent, flags)
                }
                for (resolve in resolves) {
                    val compName = resolve.activityInfo?.name ?: continue
                    val fullComp = if (compName.startsWith(".")) "$packageName$compName" else compName
                    results.add(fullComp)
                }
            } catch (e: Exception) {
                // Ignore
            }
        }
        return results.toList()
    }

    fun getAllBootReceiversMap(): Map<String, List<String>> {
        val map = mutableMapOf<String, MutableSet<String>>()
        val bootActions = listOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.LOCKED_BOOT_COMPLETED",
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            PackageManager.MATCH_ALL or PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE or PackageManager.MATCH_DISABLED_COMPONENTS
        } else {
            PackageManager.MATCH_ALL or PackageManager.MATCH_DISABLED_COMPONENTS
        }

        for (action in bootActions) {
            try {
                val intent = Intent(action)
                val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.queryBroadcastReceivers(intent, flags)
                }
                for (resolve in resolves) {
                    val pkg = resolve.activityInfo?.packageName ?: continue
                    val compName = resolve.activityInfo?.name ?: continue
                    val fullComp = if (compName.startsWith(".")) "$pkg$compName" else compName
                    map.getOrPut(pkg) { mutableSetOf() }.add(fullComp)
                }
            } catch (e: Exception) {
                // Ignore
            }
        }
        return map.mapValues { it.value.toList() }
    }

    /**
     * Every boot receiver on the phone with its real enabled state.
     * Skips receivers that Android would never deliver to (no boot permission) or that are
     * disabled in the manifest, because they cannot start anything.
     */
    fun getBootReceiverComponents(): Map<String, List<BootComponent>> {
        val bootActions = listOf(
            "android.intent.action.BOOT_COMPLETED",
            "android.intent.action.LOCKED_BOOT_COMPLETED"
        )
        val flags = PackageManager.MATCH_ALL or PackageManager.MATCH_DIRECT_BOOT_AWARE or
            PackageManager.MATCH_DIRECT_BOOT_UNAWARE or PackageManager.MATCH_DISABLED_COMPONENTS

        val permCache = HashMap<String, Boolean>()
        val map = LinkedHashMap<String, MutableMap<String, BootComponent>>()

        for (action in bootActions) {
            val resolves = try {
                val intent = Intent(action)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.queryBroadcastReceivers(intent, flags)
                }
            } catch (e: Exception) {
                emptyList()
            }
            for (resolve in resolves) {
                val ai = resolve.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                val hasPermission = permCache.getOrPut(pkg) {
                    packageManager.checkPermission("android.permission.RECEIVE_BOOT_COMPLETED", pkg) ==
                        PackageManager.PERMISSION_GRANTED
                }
                if (!hasPermission) continue
                if (ai.applicationInfo?.enabled == false) continue

                val setting = try {
                    packageManager.getComponentEnabledSetting(ComponentName(pkg, ai.name))
                } catch (e: Exception) {
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                }
                val isCut = when (setting) {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> true
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> false
                    else -> {
                        // Disabled in the manifest and never enabled: it cannot start anything.
                        if (!ai.enabled) continue
                        false
                    }
                }
                map.getOrPut(pkg) { LinkedHashMap() }[ai.name] = BootComponent(ai.name, isCut)
            }
        }
        return map.mapValues { it.value.values.toList() }
    }

    fun getBootReceiversForPackage(pkgInfo: PackageInfo): List<String> {
        return getActualBootReceiversForPackage(pkgInfo.packageName)
    }

    private fun fallbackAppItem(pkg: String) = InstalledAppItem(
        packageName = pkg,
        appName = pkg,
        state = AppState.BACKGROUND_FREE,
        stateDetail = "Hibernated"
    )

    fun getSystemRamOverview(): com.example.model.SystemRamOverview {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val total = memInfo.totalMem
            val avail = memInfo.availMem
            val used = (total - avail).coerceAtLeast(0L)
            com.example.model.SystemRamOverview(
                totalBytes = total,
                availableBytes = avail,
                usedBytes = used
            )
        } catch (e: Exception) {
            com.example.model.SystemRamOverview()
        }
    }

    private var cachedRamList: List<com.example.model.AppRamUsageItem> = emptyList()
    private var lastRamFetchTime: Long = 0L

    suspend fun getRunningAppsRamUsage(isRoot: Boolean, forceRefresh: Boolean = false): List<com.example.model.AppRamUsageItem> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedRamList.isNotEmpty() && (now - lastRamFetchTime < 30_000L)) {
            return@withContext cachedRamList
        }

        val result = mutableMapOf<String, com.example.model.AppRamUsageItem>()
        val pm = context.packageManager
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val myPackage = context.packageName

        // 1. In Root mode: run ps -A and dumpsys meminfo --oom to reliably detect all running processes & RAM
        if (isRoot) {
            // Fast ps -A to get all processes running across the system (15ms)
            try {
                val psRes = com.example.engine.RootExecutor.executeCommand("ps -A")
                val psOut = psRes.getOrNull() ?: ""
                var pidCol = 1
                var rssCol = 4

                for (line in psOut.lines()) {
                    val parts = line.trim().split(Regex("""\s+"""))
                    if (parts.size < 4) continue
                    val pidIdx = parts.indexOfFirst { it.equals("PID", ignoreCase = true) }
                    val rssIdx = parts.indexOfFirst { it.equals("RSS", ignoreCase = true) }
                    val vszIdx = parts.indexOfFirst { it.equals("VSZ", ignoreCase = true) || it.equals("VSIZE", ignoreCase = true) }

                    if (pidIdx != -1 && (rssIdx != -1 || vszIdx != -1)) {
                        pidCol = pidIdx
                        rssCol = if (rssIdx != -1) rssIdx else vszIdx
                        continue
                    }
                    val procName = parts.last()
                    val pkg = procName.substringBefore(':')
                    if (!pkg.contains('.') || pkg.startsWith("/") || pkg == myPackage) continue
                    if (pkg in setOf("system", "zygote", "zygote64", "surfaceflinger", "audioserver", "cameraserver", "mediaserver", "adbd", "init", "logd", "vold", "netd")) continue

                    val pid = parts.getOrNull(pidCol)?.toIntOrNull() ?: 0
                    val rssKb = parts.getOrNull(rssCol)?.toLongOrNull() ?: 0L
                    if (rssKb <= 0L) continue

                    try {
                        val appInfo = pm.getApplicationInfo(pkg, 0)
                        val appName = pm.getApplicationLabel(appInfo).toString()
                        val icon = com.example.util.AppIconCache.getOrLoad(context, appInfo)
                        val isSys = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 ||
                            pkg.startsWith("com.android.") ||
                            pkg.startsWith("com.google.android.gms") ||
                            pkg.startsWith("com.google.android.gsf") ||
                            pkg == "android"

                        val existing = result[pkg]
                        val combined = (existing?.pssKb ?: 0L) + rssKb
                        result[pkg] = com.example.model.AppRamUsageItem(
                            packageName = pkg,
                            appName = appName,
                            icon = icon,
                            pssKb = combined,
                            pid = if (pid != 0) pid else existing?.pid ?: 0,
                            isSystemApp = isSys
                        )
                    } catch (e: Exception) {
                        // Non-installed process
                    }
                }
            } catch (e: Exception) {
                // Ignore ps error
            }

            // Accurate PSS memory from dumpsys meminfo --oom (with fallback to dumpsys meminfo)
            try {
                var res = com.example.engine.RootExecutor.executeCommand("dumpsys meminfo --oom")
                var output = res.getOrNull() ?: ""
                if (output.isEmpty() || output.contains("Unknown") || !output.contains("K:")) {
                    res = com.example.engine.RootExecutor.executeCommand("dumpsys meminfo")
                    output = res.getOrNull() ?: ""
                }
                val regex = Regex("""^\s*([0-9,]+)K:\s+([a-zA-Z0-9._]+)(?::[a-zA-Z0-9._]+)?(?:\s*\(pid\s+(\d+))?""")

                for (line in output.lines()) {
                    val match = regex.find(line)
                    if (match != null) {
                        val kbStr = match.groupValues[1].replace(",", "")
                        val pssKb = kbStr.toLongOrNull() ?: 0L
                        val pkg = match.groupValues[2]
                        val pid = match.groupValues.getOrNull(3)?.toIntOrNull() ?: 0

                        if (pkg == myPackage) continue
                        if (pkg in setOf("system", "zygote", "zygote64", "surfaceflinger", "audioserver", "cameraserver", "mediaserver", "adbd", "init", "logd", "vold", "netd")) {
                            continue
                        }

                        try {
                            val appInfo = pm.getApplicationInfo(pkg, 0)
                            val appName = pm.getApplicationLabel(appInfo).toString()
                            val icon = com.example.util.AppIconCache.getOrLoad(context, appInfo)
                            val isSys = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 ||
                                pkg.startsWith("com.android.") ||
                                pkg.startsWith("com.google.android.gms") ||
                                pkg.startsWith("com.google.android.gsf") ||
                                pkg == "android"

                            val existing = result[pkg]
                            result[pkg] = com.example.model.AppRamUsageItem(
                                packageName = pkg,
                                appName = appName,
                                icon = icon,
                                pssKb = pssKb,
                                pid = if (pid != 0) pid else existing?.pid ?: 0,
                                isSystemApp = isSys
                            )
                        } catch (e: Exception) {
                            // Non-app process
                        }
                    }
                }
            } catch (e: Exception) {
                // Root command fallback
            }
        }

        // 2. ActivityManager RunningAppProcessInfo for non-root or if root yielded no results
        if (result.isEmpty()) {
            try {
                val procs = am.runningAppProcesses ?: emptyList()
                val targetProcs = procs.filter { proc ->
                    proc.pkgList?.any { pkg ->
                        pkg != "system" && pkg != "android" && pkg != myPackage && !result.containsKey(pkg)
                    } == true
                }.take(60)

                if (targetProcs.isNotEmpty()) {
                    val pidsArray = targetProcs.map { it.pid }.toIntArray()
                    val memInfos = am.getProcessMemoryInfo(pidsArray)
                    for (i in targetProcs.indices) {
                        val proc = targetProcs[i]
                        val pssKb = memInfos.getOrNull(i)?.totalPss?.toLong() ?: 0L
                        val pkgs = proc.pkgList ?: continue
                        for (pkg in pkgs) {
                            if (pkg in setOf("system", "android") || pkg == myPackage) continue
                            if (!result.containsKey(pkg)) {
                                try {
                                    val appInfo = pm.getApplicationInfo(pkg, 0)
                                    val appName = pm.getApplicationLabel(appInfo).toString()
                                    val icon = com.example.util.AppIconCache.getOrLoad(context, appInfo)
                                    val isSys = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 ||
                                        pkg.startsWith("com.android.") ||
                                        pkg.startsWith("com.google.android.gms") ||
                                        pkg.startsWith("com.google.android.gsf") ||
                                        pkg == "android"
                                    result[pkg] = com.example.model.AppRamUsageItem(
                                        packageName = pkg,
                                        appName = appName,
                                        icon = icon,
                                        pssKb = pssKb,
                                        pid = proc.pid,
                                        isSystemApp = isSys
                                    )
                                } catch (e: Exception) {
                                    // Package not found
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // Ignore
            }
        }

        val finalSorted = result.values.toList().sortedByDescending { it.pssKb }
        cachedRamList = finalSorted
        lastRamFetchTime = now
        finalSorted
    }
}

data class BootComponent(
    val name: String,
    val isCut: Boolean
)

data class BootReceiverItem(
    val packageName: String,
    val appName: String,
    val icon: android.graphics.drawable.Drawable?,
    val hasBootPermission: Boolean,
    val bootReceiverCount: Int,
    val bootReceiverComponents: List<String>,
    /** Every boot receiver of the app is disabled. */
    val isCut: Boolean,
    val isSystemApp: Boolean,
    /** Some, but not all, boot receivers are disabled. */
    val isPartiallyCut: Boolean = false,
    /** Why cutting this app can hurt, empty when it is safe. */
    val riskNote: String = "",
    /** Left out of "Cut all". System apps, ForCify itself and apps that need boot to work. */
    val isProtected: Boolean = false
)
