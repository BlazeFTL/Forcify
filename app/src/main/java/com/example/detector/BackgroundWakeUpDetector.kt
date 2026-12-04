package com.example.detector

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.OperatingMode
import com.example.data.PureStopPreferences
import com.example.engine.ProcStartEvent
import com.example.engine.RootEventStream
import com.example.model.DetectedWakeUpEvent
import com.example.service.WakeUpCutReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds out what really starts monitored apps in the background.
 *
 * Android writes an "am_proc_start" record every time it starts a process and names the
 * component responsible (broadcast receiver, service, content provider). ForCify reads that
 * stream through root, compares each start with what just happened on the phone
 * (Wi-Fi or mobile data connecting, charger plugged in, battery low, unlock) and stores
 * the result. The result is shown in the app's wake-up sheet.
 *
 * Needs root, because the event log cannot be read otherwise.
 */
object BackgroundWakeUpDetector {

    private const val CHANNEL_ID = "forcify_wakeup_alerts"
    private const val NOTIFICATION_ID_BASE = 5000
    private const val TRIGGER_WINDOW_MS = 20_000L

    private val _detectedEvents = MutableStateFlow<List<DetectedWakeUpEvent>>(emptyList())
    val detectedEvents: StateFlow<List<DetectedWakeUpEvent>> = _detectedEvents.asStateFlow()

    private var collectJob: Job? = null
    private val lastSeen = ConcurrentHashMap<String, Long>()
    private val lastNotified = ConcurrentHashMap<String, Long>()

    fun init(context: Context, preferences: PureStopPreferences) {
        _detectedEvents.value = preferences.getDetectedWakeUpEvents()
        createNotificationChannel(context)
    }

    /** Reload the list from storage, for example after the user cut or dismissed something. */
    fun reload(preferences: PureStopPreferences) {
        _detectedEvents.value = preferences.getDetectedWakeUpEvents()
    }

    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Background wake-up alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Tells you when a monitored app was started in the background, with a one tap option to cut that path"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    fun startMonitoring(
        context: Context,
        scope: CoroutineScope,
        preferences: PureStopPreferences
    ) {
        init(context, preferences)
        SystemTriggerTracker.register(context)

        if (preferences.mode != OperatingMode.ROOT) return
        RootEventStream.start(scope)

        if (collectJob?.isActive == true) return
        collectJob = scope.launch(Dispatchers.IO) {
            RootEventStream.events.collect { event ->
                try {
                    handleStart(context, event, preferences)
                } catch (e: Exception) {
                    // One bad record must never stop the monitor
                }
            }
        }
    }

    fun stopMonitoring(context: Context) {
        collectJob?.cancel()
        collectJob = null
        RootEventStream.stop()
        SystemTriggerTracker.unregister(context)
    }

    // ------------------------------------------------------------------ live events

    private fun isWakeUpHosting(hostingType: String): Boolean {
        val t = hostingType.lowercase()
        if (t.contains("webview")) return false
        return t.contains("service") || t.contains("broadcast") || t.contains("provider") || t == "job"
    }

    private suspend fun handleStart(context: Context, event: ProcStartEvent, preferences: PureStopPreferences) {
        if (event.isUserVisible || !isWakeUpHosting(event.hostingType)) return
        val monitored = preferences.getMonitoredWakeUpPackages()
        if (monitored.isEmpty()) return

        val pm = context.packageManager
        val pkgs = (try { pm.getPackagesForUid(event.uid) } catch (e: Exception) { null }) ?: return
        val pkg = pkgs.firstOrNull { monitored.contains(it) } ?: return
        if (pkg == context.packageName) return

        val component = event.component.ifBlank { event.processName }
        val key = "$pkg:${WakeUpIds.fullName(pkg, component)}"
        val now = System.currentTimeMillis()
        val previous = lastSeen[key] ?: 0L
        lastSeen[key] = now
        // Several records for one wake-up arrive within a moment. Count them once.
        if (now - previous < 3_000L) return

        val trigger = SystemTriggerTracker.lastBefore(event.epochMs, TRIGGER_WINDOW_MS)
        val saved = buildAndSave(context, preferences, pkg, event.hostingType, component, event.epochMs, 1, trigger, earlier = false)
            ?: return

        val lastAlert = lastNotified[key] ?: 0L
        if (now - lastAlert > 10 * 60 * 1000L) {
            lastNotified[key] = now
            notifyWakeUpDetected(context, saved)
        }
    }

    private suspend fun buildAndSave(
        context: Context,
        preferences: PureStopPreferences,
        pkg: String,
        hostingType: String,
        component: String,
        epochMs: Long,
        count: Int,
        trigger: SystemTrigger?,
        earlier: Boolean
    ): DetectedWakeUpEvent? = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val full = WakeUpIds.fullName(pkg, component)
        val kind = WakeUpIds.kindOfHosting(hostingType)
        val pathId = WakeUpIds.idFor(pkg, kind, component)

        // Already cut by the user: Android cannot start it any more, ignore stale log lines.
        if (preferences.isPathCut(pkg, pathId)) return@withContext null

        val pkgInfo = try {
            val flags = PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or
                PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS
            pm.getPackageInfo(pkg, flags)
        } catch (e: Exception) {
            null
        }
        val described = WakeUpPathAnalyzer(context).describeStart(pkgInfo, pkg, hostingType, component)
        val type = described.first
        val title = described.second

        val appName = try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }

        val simple = full.substringAfterLast('.')
        val contextText = when {
            earlier -> "Started earlier, before monitoring was on. No system event was recorded."
            trigger != null -> {
                val secs = ((epochMs - trigger.timestamp).coerceAtLeast(0L) / 1000L).toInt()
                if (secs <= 1) "Started right after: ${trigger.label}" else "Started $secs s after: ${trigger.label}"
            }
            else -> "Started on its own. No system event just before it, so it was likely an alarm, a push message or the app's own job."
        }

        val event = DetectedWakeUpEvent(
            id = "$pkg:$full:$epochMs",
            packageName = pkg,
            appName = appName,
            componentName = full,
            pathType = type,
            pathTitle = "$title ($simple)",
            triggerContext = contextText,
            rawReason = hostingType,
            timestamp = epochMs,
            isCut = false,
            count = count,
            triggerLabel = if (earlier) "" else trigger?.label.orEmpty()
        )
        preferences.saveDetectedWakeUpEvent(event)
        _detectedEvents.value = preferences.getDetectedWakeUpEvents()
        event
    }

    // ------------------------------------------------------------------ backfill

    /**
     * Called when monitoring is switched on for an app. Reads the event log that Android already
     * keeps and records what woke the app during the last day, so the list is not empty at first.
     */
    suspend fun scanForWakeUps(
        context: Context,
        managedPkgs: Set<String>,
        preferences: PureStopPreferences
    ): List<DetectedWakeUpEvent> = withContext(Dispatchers.IO) {
        if (preferences.mode != OperatingMode.ROOT) return@withContext emptyList<DetectedWakeUpEvent>()
        val monitored = preferences.getMonitoredWakeUpPackages().filter { managedPkgs.contains(it) }.toSet()
        if (monitored.isEmpty()) return@withContext emptyList<DetectedWakeUpEvent>()

        val pm = context.packageManager
        val dayAgo = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        val grouped = HashMap<String, MutableList<ProcStartEvent>>()
        val pkgOf = HashMap<String, String>()

        for (ev in RootEventStream.readRecent()) {
            if (ev.epochMs < dayAgo || ev.isUserVisible || !isWakeUpHosting(ev.hostingType)) continue
            val pkgs = (try { pm.getPackagesForUid(ev.uid) } catch (e: Exception) { null }) ?: continue
            val pkg = pkgs.firstOrNull { monitored.contains(it) } ?: continue
            if (pkg == context.packageName) continue
            val component = ev.component.ifBlank { ev.processName }
            val key = "$pkg:${WakeUpIds.fullName(pkg, component)}"
            grouped.getOrPut(key) { ArrayList() }.add(ev)
            pkgOf[key] = pkg
        }

        val saved = ArrayList<DetectedWakeUpEvent>()
        for ((key, list) in grouped) {
            val newest = list.maxByOrNull { it.epochMs } ?: continue
            val pkg = pkgOf[key] ?: continue
            val component = newest.component.ifBlank { newest.processName }
            val result = buildAndSave(
                context, preferences, pkg, newest.hostingType, component,
                newest.epochMs, list.size, null, true
            )
            if (result != null) saved.add(result)
        }
        saved
    }

    // ------------------------------------------------------------------ notification

    private fun notifyWakeUpDetected(context: Context, event: DetectedWakeUpEvent) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val contentIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("EXTRA_OPEN_WAKEUP_PKG", event.packageName)
                putExtra("EXTRA_DETECTED_COMPONENT", event.componentName)
            }
            val contentPendingIntent = PendingIntent.getActivity(
                context,
                event.packageName.hashCode(),
                contentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val cutIntent = Intent(context, WakeUpCutReceiver::class.java).apply {
                action = WakeUpCutReceiver.ACTION_CUT_WAKEUP_PATH
                putExtra(WakeUpCutReceiver.EXTRA_PACKAGE, event.packageName)
                putExtra(WakeUpCutReceiver.EXTRA_COMPONENT, event.componentName)
                putExtra(WakeUpCutReceiver.EXTRA_EVENT_ID, event.id)
                putExtra(WakeUpCutReceiver.EXTRA_APP_NAME, event.appName)
                putExtra(WakeUpCutReceiver.EXTRA_PATH_TYPE, event.pathType.name)
                putExtra(WakeUpCutReceiver.EXTRA_HOSTING_TYPE, event.rawReason)
            }
            val cutPendingIntent = PendingIntent.getBroadcast(
                context,
                (event.packageName + event.componentName).hashCode(),
                cutIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notificationId = NOTIFICATION_ID_BASE + (event.packageName.hashCode() and 0x7FFF)

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_forcify)
                .setContentTitle("${event.appName} was started in the background")
                .setContentText(event.triggerContext)
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "${event.triggerContext}\n\n" +
                            "Path: ${event.pathTitle}\n" +
                            "Cut this path to stop it from starting the app again."
                    )
                )
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(contentPendingIntent)
                .setAutoCancel(true)
                .addAction(0, "Cut this path", cutPendingIntent)

            nm.notify(notificationId, builder.build())
        } catch (e: Exception) {
            // Notifications may be restricted
        }
    }
}
