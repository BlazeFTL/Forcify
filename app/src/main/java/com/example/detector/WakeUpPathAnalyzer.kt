package com.example.detector

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.model.DetectedWakeUpEvent
import com.example.model.WakeUpPath
import com.example.model.WakeUpPathType
import com.example.model.WakeUpRiskLevel

/**
 * Works out what can start an app in the background, and how risky it is to cut each path.
 *
 * It does not guess from class names. It asks Android which components listen to which system
 * events (queryBroadcastReceivers / queryIntentServices), reads the permission that guards each
 * service, and reads the real enabled state of every component. A component the user (or ForCify)
 * disabled stays in the list so it can be restored.
 */
class WakeUpPathAnalyzer(private val context: Context) {

    private val pm: PackageManager = context.packageManager

    // ------------------------------------------------------------------ public

    class Input(
        val pkgInfo: PackageInfo,
        val appName: String,
        val isRoot: Boolean,
        val isIgnoredBattery: Boolean,
        /** Real app-op modes read through root, or null when unknown (non-root). */
        val opModes: Map<String, String>?,
        /** Path ids ForCify cut, used only for paths that have no component state to read. */
        val cutIds: Set<String>,
        val caughtEvents: List<DetectedWakeUpEvent>,
        val unsafeReason: String
    )

    fun analyze(input: Input): List<WakeUpPath> {
        val pkgInfo = input.pkgInfo
        val pkg = pkgInfo.packageName
        val appInfo = pkgInfo.applicationInfo
        if (appInfo != null && !appInfo.enabled) return emptyList()

        val targetSdk = appInfo?.targetSdkVersion ?: 34
        val perms = pkgInfo.requestedPermissions?.toSet() ?: emptySet()
        val ctx = AppCtx(
            pkg = pkg,
            targetSdk = targetSdk,
            hasBootPermission = perms.contains("android.permission.RECEIVE_BOOT_COMPLETED"),
            alarmLike = perms.contains("android.permission.SCHEDULE_EXACT_ALARM") ||
                perms.contains("android.permission.USE_EXACT_ALARM") ||
                input.unsafeReason.startsWith("Alerts"),
            unsafeReason = input.unsafeReason,
            isRoot = input.isRoot
        )

        val out = ArrayList<WakeUpPath>()

        // 1. Receivers
        val receiverSpecs = queryReceiverActions(pkg)
        for (r in pkgInfo.receivers.orEmpty()) {
            val state = stateOf(pkg, r)
            if (state == CompState.INERT) continue
            if (isIgnoredComponent(r.name)) continue
            classifyReceiver(ctx, r, receiverSpecs[r.name].orEmpty())?.let { out.add(it.toPath(ctx, "receiver", r.name, state)) }
        }

        // 2. Services
        val serviceActions = queryServiceActions(pkg)
        for (s in pkgInfo.services.orEmpty()) {
            val state = stateOf(pkg, s)
            if (state == CompState.INERT) continue
            if (isIgnoredComponent(s.name)) continue
            classifyService(ctx, s, serviceActions[s.name].orEmpty())?.let { out.add(it.toPath(ctx, "service", s.name, state)) }
        }

        // 3. Providers
        val docProviders = queryDocumentProviders(pkg)
        for (p in pkgInfo.providers.orEmpty()) {
            val state = stateOf(pkg, p)
            if (state == CompState.INERT) continue
            if (isIgnoredComponent(p.name)) continue
            classifyProvider(ctx, p, docProviders.contains(p.name))?.let { out.add(it.toPath(ctx, "provider", p.name, state)) }
        }

        // 4. Permissions, app ops and the battery exemption
        out.addAll(operationPaths(ctx, input, perms))

        // 5. Evidence from the wake-up monitor
        val withEvidence = applyCaughtEvents(ctx, out, input.caughtEvents)

        return withEvidence.sortedWith(
            compareByDescending<WakeUpPath> { it.isActiveVector }
                .thenByDescending { it.type.isComponent }
                .thenByDescending { it.isPrimaryCulprit }
                .thenBy { it.riskLevel.ordinal }
                .thenBy { it.title }
        )
    }

    /** Path type and a readable title for a process start seen by the monitor. */
    fun describeStart(
        pkgInfo: PackageInfo?,
        pkg: String,
        hostingType: String,
        component: String
    ): Triple<WakeUpPathType, String, String> {
        val kind = kindOfHosting(hostingType)
        val full = fullComponentName(pkg, component)
        if (pkgInfo != null) {
            val appInfo = pkgInfo.applicationInfo
            val ctx = AppCtx(pkg, appInfo?.targetSdkVersion ?: 34, true, false, "", true)
            val match: Classified? = when (kind) {
                "receiver" -> pkgInfo.receivers?.firstOrNull { it.name == full }
                    ?.let { classifyReceiver(ctx, it, queryReceiverActions(pkg)[it.name].orEmpty()) }
                "service" -> pkgInfo.services?.firstOrNull { it.name == full }
                    ?.let { classifyService(ctx, it, queryServiceActions(pkg)[it.name].orEmpty()) }
                "provider" -> pkgInfo.providers?.firstOrNull { it.name == full }
                    ?.let { classifyProvider(ctx, it, queryDocumentProviders(pkg).contains(it.name)) }
                else -> null
            }
            if (match != null) return Triple(match.type, match.title, kind)
        }
        return when (kind) {
            "receiver" -> Triple(WakeUpPathType.RECEIVER_CUSTOM, "Broadcast receiver", kind)
            "provider" -> Triple(WakeUpPathType.PROVIDER_CONTENT, "Content provider", kind)
            else -> Triple(WakeUpPathType.SERVICE_BACKGROUND, "Background service", kind)
        }
    }

    // ------------------------------------------------------------------ internals

    private class AppCtx(
        val pkg: String,
        val targetSdk: Int,
        val hasBootPermission: Boolean,
        val alarmLike: Boolean,
        val unsafeReason: String,
        val isRoot: Boolean
    )

    private enum class CompState { ACTIVE, CUT, INERT }

    private enum class ActionKind { PUSH, BOOT, TELEPHONY, ADMIN, MEDIA, WIDGET, TRACKER, NETWORK, POWER, UNLOCK, PACKAGE, TIME, BLUETOOTH }

    private class ActionSpec(
        val action: String,
        val kind: ActionKind,
        val label: String,
        val data: String? = null,
        /** Android 8+ does not deliver this broadcast to manifest receivers of apps targeting 26+. */
        val blockedFromO: Boolean = false
    )

    private class Classified(
        val type: WakeUpPathType,
        val title: String,
        val reason: String,
        val risk: WakeUpRiskLevel,
        val impact: String,
        val triggers: List<String> = emptyList(),
        val critical: Boolean = false,
        val culprit: Boolean = false
    ) {
        fun toPath(ctx: AppCtx, kind: String, name: String, state: CompState): WakeUpPath = WakeUpPath(
            id = "${ctx.pkg}:$kind:$name",
            packageName = ctx.pkg,
            type = type,
            title = title,
            componentName = name,
            reason = reason,
            riskLevel = risk,
            riskExplanation = impact,
            isPrimaryCulprit = culprit,
            isActiveVector = false,
            isCut = state == CompState.CUT,
            triggers = triggers,
            isCritical = critical,
            isCuttable = ctx.isRoot
        )
    }

    private val queryFlags: Int by lazy {
        PackageManager.MATCH_ALL or
            PackageManager.MATCH_DISABLED_COMPONENTS or
            PackageManager.MATCH_DIRECT_BOOT_AWARE or
            PackageManager.MATCH_DIRECT_BOOT_UNAWARE
    }

    private fun stateOf(pkg: String, info: ComponentInfo): CompState {
        val setting = try {
            pm.getComponentEnabledSetting(ComponentName(pkg, info.name))
        } catch (e: Exception) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        return when (setting) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> CompState.ACTIVE
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> CompState.CUT
            else -> if (info.enabled) CompState.ACTIVE else CompState.INERT
        }
    }

    // ---- specs

    private val receiverSpecs: List<ActionSpec> = listOf(
        ActionSpec("android.intent.action.BOOT_COMPLETED", ActionKind.BOOT, "Phone restart"),
        ActionSpec("android.intent.action.LOCKED_BOOT_COMPLETED", ActionKind.BOOT, "Phone restart"),
        ActionSpec("android.intent.action.QUICKBOOT_POWERON", ActionKind.BOOT, "Phone restart"),
        ActionSpec("com.htc.intent.action.QUICKBOOT_POWERON", ActionKind.BOOT, "Phone restart"),
        ActionSpec("android.net.conn.CONNECTIVITY_CHANGE", ActionKind.NETWORK, "Wi-Fi or mobile data changes", blockedFromO = true),
        ActionSpec("android.net.wifi.STATE_CHANGE", ActionKind.NETWORK, "Wi-Fi connects or disconnects", blockedFromO = true),
        ActionSpec("android.net.wifi.WIFI_STATE_CHANGED", ActionKind.NETWORK, "Wi-Fi turned on or off", blockedFromO = true),
        ActionSpec("android.net.wifi.supplicant.CONNECTION_CHANGE", ActionKind.NETWORK, "Wi-Fi connects or disconnects", blockedFromO = true),
        ActionSpec("android.net.conn.BACKGROUND_DATA_SETTING_CHANGED", ActionKind.NETWORK, "Background data setting", blockedFromO = true),
        ActionSpec("android.intent.action.ACTION_POWER_CONNECTED", ActionKind.POWER, "Charger plugged in", blockedFromO = true),
        ActionSpec("android.intent.action.ACTION_POWER_DISCONNECTED", ActionKind.POWER, "Charger unplugged", blockedFromO = true),
        ActionSpec("android.intent.action.BATTERY_LOW", ActionKind.POWER, "Battery low", blockedFromO = true),
        ActionSpec("android.intent.action.BATTERY_OKAY", ActionKind.POWER, "Battery recovered", blockedFromO = true),
        ActionSpec("android.intent.action.DEVICE_STORAGE_LOW", ActionKind.POWER, "Storage low", blockedFromO = true),
        ActionSpec("android.os.action.POWER_SAVE_MODE_CHANGED", ActionKind.POWER, "Battery saver changes", blockedFromO = true),
        ActionSpec("android.intent.action.USER_PRESENT", ActionKind.UNLOCK, "Phone unlocked", blockedFromO = true),
        ActionSpec("android.intent.action.MY_PACKAGE_REPLACED", ActionKind.PACKAGE, "The app is updated"),
        ActionSpec("android.intent.action.PACKAGE_ADDED", ActionKind.PACKAGE, "Any app is installed", data = "package:%pkg%", blockedFromO = true),
        ActionSpec("android.intent.action.PACKAGE_REMOVED", ActionKind.PACKAGE, "Any app is removed", data = "package:%pkg%", blockedFromO = true),
        ActionSpec("android.intent.action.PACKAGE_REPLACED", ActionKind.PACKAGE, "Any app is updated", data = "package:%pkg%", blockedFromO = true),
        ActionSpec("android.intent.action.PACKAGE_CHANGED", ActionKind.PACKAGE, "Any app changes", data = "package:%pkg%", blockedFromO = true),
        ActionSpec("android.intent.action.TIME_SET", ActionKind.TIME, "Clock changes", blockedFromO = true),
        ActionSpec("android.intent.action.TIMEZONE_CHANGED", ActionKind.TIME, "Time zone changes"),
        ActionSpec("android.intent.action.LOCALE_CHANGED", ActionKind.TIME, "Language changes"),
        ActionSpec("com.google.android.c2dm.intent.RECEIVE", ActionKind.PUSH, "Push message arrives"),
        ActionSpec("com.google.android.c2dm.intent.REGISTRATION", ActionKind.PUSH, "Push registration"),
        ActionSpec("com.android.vending.INSTALL_REFERRER", ActionKind.TRACKER, "App install tracking"),
        ActionSpec("android.appwidget.action.APPWIDGET_UPDATE", ActionKind.WIDGET, "Widget refresh"),
        ActionSpec("android.intent.action.MEDIA_BUTTON", ActionKind.MEDIA, "Headset button pressed"),
        ActionSpec("android.provider.Telephony.SMS_RECEIVED", ActionKind.TELEPHONY, "SMS arrives"),
        ActionSpec("android.provider.Telephony.SMS_DELIVER", ActionKind.TELEPHONY, "SMS arrives"),
        ActionSpec("android.provider.Telephony.WAP_PUSH_DELIVER", ActionKind.TELEPHONY, "MMS arrives"),
        ActionSpec("android.intent.action.PHONE_STATE", ActionKind.TELEPHONY, "Call state changes"),
        ActionSpec("android.intent.action.NEW_OUTGOING_CALL", ActionKind.TELEPHONY, "Outgoing call"),
        ActionSpec("android.app.action.DEVICE_ADMIN_ENABLED", ActionKind.ADMIN, "Device admin changes"),
        ActionSpec("android.bluetooth.device.action.ACL_CONNECTED", ActionKind.BLUETOOTH, "Bluetooth device connects"),
        ActionSpec("android.bluetooth.adapter.action.STATE_CHANGED", ActionKind.BLUETOOTH, "Bluetooth turned on or off")
    )

    private val serviceSpecs: List<ActionSpec> = listOf(
        ActionSpec("android.content.SyncAdapter", ActionKind.NETWORK, "Account sync"),
        ActionSpec("com.google.firebase.MESSAGING_EVENT", ActionKind.PUSH, "Push message arrives"),
        ActionSpec("com.google.android.c2dm.intent.RECEIVE", ActionKind.PUSH, "Push message arrives"),
        ActionSpec("com.google.firebase.INSTANCE_ID_EVENT", ActionKind.PUSH, "Push registration"),
        ActionSpec("com.google.android.gms.iid.InstanceID", ActionKind.PUSH, "Push registration"),
        ActionSpec("com.google.android.gms.gcm.ACTION_TASK_READY", ActionKind.NETWORK, "Scheduled Google task"),
        ActionSpec("android.media.browse.MediaBrowserService", ActionKind.MEDIA, "Media controls"),
        ActionSpec("android.accounts.AccountAuthenticator", ActionKind.ADMIN, "Account sign-in")
    )

    private fun resolveFlagsQuery(block: (Int) -> List<android.content.pm.ResolveInfo>): List<android.content.pm.ResolveInfo> =
        try { block(queryFlags) } catch (e: Exception) { emptyList() }

    private fun queryReceiverActions(pkg: String): Map<String, List<ActionSpec>> {
        val map = HashMap<String, MutableList<ActionSpec>>()
        for (spec in receiverSpecs) {
            val intent = Intent(spec.action).setPackage(pkg)
            if (spec.data != null) intent.data = Uri.parse(spec.data.replace("%pkg%", pkg))
            val found = resolveFlagsQuery { flags ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryBroadcastReceivers(intent, flags)
                }
            }
            for (ri in found) {
                val name = ri.activityInfo?.name ?: continue
                map.getOrPut(name) { ArrayList() }.add(spec)
            }
        }
        return map
    }

    private fun queryServiceActions(pkg: String): Map<String, List<ActionSpec>> {
        val map = HashMap<String, MutableList<ActionSpec>>()
        for (spec in serviceSpecs) {
            val intent = Intent(spec.action).setPackage(pkg)
            val found = resolveFlagsQuery { flags ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentServices(intent, flags)
                }
            }
            for (ri in found) {
                val name = ri.serviceInfo?.name ?: continue
                map.getOrPut(name) { ArrayList() }.add(spec)
            }
        }
        return map
    }

    private fun queryDocumentProviders(pkg: String): Set<String> {
        val intent = Intent("android.content.action.DOCUMENTS_PROVIDER").setPackage(pkg)
        return try {
            val found = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentContentProviders(intent, PackageManager.ResolveInfoFlags.of(queryFlags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentContentProviders(intent, queryFlags)
            }
            found.mapNotNull { it.providerInfo?.name }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    // ---- known libraries

    private val ignoredPrefixes = listOf(
        "androidx.startup.",
        "androidx.profileinstaller.",
        "androidx.lifecycle.ProcessLifecycleOwnerInitializer",
        "androidx.core.content.FileProvider",
        "androidx.work.impl.foreground.",
        "com.google.firebase.provider.FirebaseInitProvider",
        "com.google.android.gms.ads.MobileAdsInitProvider",
        "com.facebook.internal.FacebookInitProvider",
        "leakcanary."
    )

    private val pushPrefixes = listOf(
        "com.google.firebase.messaging.", "com.google.firebase.iid.", "com.google.android.gms.gcm.",
        "com.onesignal.", "com.braze.", "com.appboy.", "com.clevertap.", "com.urbanairship.",
        "com.pushwoosh.", "com.huawei.hms.support.api.push", "com.huawei.hms.push.", "com.xiaomi.push.",
        "com.xiaomi.mipush.", "com.vivo.push.", "com.heytap.msp.push.", "com.meizu.cloud.pushsdk.",
        "cn.jpush.", "cn.jiguang.", "com.igexin.", "com.getui."
    )

    private val trackerPrefixes = listOf(
        "com.google.android.gms.measurement.", "com.google.android.gms.analytics.",
        "com.google.firebase.analytics.", "com.google.android.gms.tagmanager.",
        "com.google.firebase.crashlytics.", "com.crashlytics.", "com.appsflyer.", "com.adjust.sdk.",
        "io.branch.", "com.facebook.appevents.", "com.facebook.CurrentAccessTokenExpirationBroadcastReceiver",
        "com.flurry.", "com.mixpanel.", "com.amplitude.", "com.segment.", "com.applovin.",
        "com.google.android.datatransport.runtime.scheduling.", "com.unity3d.", "com.ironsource.",
        "com.vungle.", "com.inmobi.", "com.mbridge.", "com.bytedance.sdk.openadsdk."
    )

    private fun isIgnoredComponent(name: String): Boolean = ignoredPrefixes.any { name.startsWith(it) }
    private fun isPushLib(name: String): Boolean = pushPrefixes.any { name.startsWith(it) }
    private fun isTrackerLib(name: String): Boolean = trackerPrefixes.any { name.startsWith(it) }
    private fun isWorkManagerJob(name: String): Boolean = name.startsWith("androidx.work.impl.background.")

    // ---- receivers

    private fun classifyReceiver(ctx: AppCtx, info: ComponentInfo, specs: List<ActionSpec>): Classified? {
        val name = info.name
        val kinds = specs.map { it.kind }.toSet()
        val triggers = specs.map { it.label }.distinct()

        if (isPushLib(name) || ActionKind.PUSH in kinds) {
            return Classified(
                WakeUpPathType.RECEIVER_PUSH, "Push notifications",
                "Receives push messages from the cloud and shows notifications.",
                WakeUpRiskLevel.RISKY,
                "New message and alert notifications for this app can stop or arrive late.",
                triggers.ifEmpty { listOf("Push message arrives") }, culprit = true
            )
        }
        if (isTrackerLib(name) || (kinds == setOf(ActionKind.TRACKER))) {
            return Classified(
                WakeUpPathType.RECEIVER_TRACKER, "Analytics and tracking",
                "Analytics or advertising code that wakes the app to send usage data.",
                WakeUpRiskLevel.SAFE,
                "No visible impact. Only usage statistics stop being sent.",
                triggers
            )
        }
        if (ActionKind.BOOT in kinds) {
            if (!ctx.hasBootPermission && specs.all { it.kind == ActionKind.BOOT && it.action.endsWith("BOOT_COMPLETED") }) {
                return Classified(
                    WakeUpPathType.RECEIVER_BOOT, "Starts when the phone restarts",
                    "Declared, but the app does not hold the boot permission, so Android never delivers this.",
                    WakeUpRiskLevel.SAFE, "Nothing changes. This receiver is already inactive.", triggers
                )
            }
            val impact: String
            val risk: WakeUpRiskLevel
            when {
                ctx.alarmLike -> {
                    risk = WakeUpRiskLevel.MODERATE
                    impact = "Alarms and reminders may not be set again after a restart until you open the app."
                }
                ctx.unsafeReason.isNotBlank() -> {
                    risk = WakeUpRiskLevel.MODERATE
                    val needs = ctx.unsafeReason.substringBefore(" (").lowercase()
                    impact = "This app depends on starting early ($needs). It may not work after a restart until you open it."
                }
                else -> {
                    risk = WakeUpRiskLevel.SAFE
                    impact = "The app will not start by itself after a restart. Open it once and it works as usual."
                }
            }
            return Classified(
                WakeUpPathType.RECEIVER_BOOT, "Starts when the phone restarts",
                "Android starts the app right after the phone boots.",
                risk, impact, triggers, culprit = true
            )
        }
        if (ActionKind.TELEPHONY in kinds) {
            return Classified(
                WakeUpPathType.RECEIVER_FEATURE, "Calls and SMS",
                "Android wakes the app for incoming SMS or call events.",
                WakeUpRiskLevel.RISKY,
                "Incoming SMS, MMS or call handling by this app can stop working.",
                triggers, critical = true, culprit = true
            )
        }
        if (ActionKind.ADMIN in kinds) {
            return Classified(
                WakeUpPathType.RECEIVER_FEATURE, "Device admin",
                "Lets the app act as a device administrator.",
                WakeUpRiskLevel.RISKY,
                "Lock, wipe and policy features of this app can break.",
                triggers, critical = true
            )
        }
        if (ActionKind.MEDIA in kinds) {
            return Classified(
                WakeUpPathType.RECEIVER_FEATURE, "Headset and media buttons",
                "Wakes the app when a headset or Bluetooth media button is pressed.",
                WakeUpRiskLevel.MODERATE,
                "Headset buttons will not control this app until it is open.",
                triggers, culprit = false
            )
        }
        if (ActionKind.WIDGET in kinds) {
            return Classified(
                WakeUpPathType.RECEIVER_FEATURE, "Home screen widget",
                "Refreshes the widget this app puts on the home screen.",
                WakeUpRiskLevel.MODERATE,
                "The widget stops updating and may show an error.",
                triggers
            )
        }
        val blockedByAndroid = specs.isNotEmpty() && ctx.targetSdk >= 26 && specs.all { it.blockedFromO }
        if (ActionKind.NETWORK in kinds || ActionKind.POWER in kinds || ActionKind.UNLOCK in kinds) {
            val primary = when {
                ActionKind.NETWORK in kinds -> WakeUpPathType.RECEIVER_CONNECTIVITY to "Wakes on network changes"
                ActionKind.POWER in kinds -> WakeUpPathType.RECEIVER_POWER to "Wakes on charger and battery events"
                else -> WakeUpPathType.RECEIVER_USER_PRESENT to "Wakes when the phone is unlocked"
            }
            return if (blockedByAndroid) {
                Classified(
                    primary.first, primary.second,
                    "Android 8 and newer do not deliver these broadcasts to apps that list them in the manifest, so this normally never fires.",
                    WakeUpRiskLevel.SAFE, "Nothing changes. This receiver is already ignored by Android.", triggers
                )
            } else {
                Classified(
                    primary.first, primary.second,
                    "Android wakes the app whenever one of these events happens.",
                    WakeUpRiskLevel.SAFE,
                    "The app will not react to these events in the background. Syncing starts when you open it.",
                    triggers, culprit = true
                )
            }
        }
        if (ActionKind.PACKAGE in kinds) {
            return if (blockedByAndroid) {
                Classified(
                    WakeUpPathType.RECEIVER_PACKAGE, "Wakes on app installs and updates",
                    "Android 8 and newer do not deliver these broadcasts to manifest receivers, so this normally never fires.",
                    WakeUpRiskLevel.SAFE, "Nothing changes. This receiver is already ignored by Android.", triggers
                )
            } else {
                Classified(
                    WakeUpPathType.RECEIVER_PACKAGE, "Wakes on app installs and updates",
                    "Android wakes the app when it is updated or when other apps change.",
                    WakeUpRiskLevel.SAFE,
                    "The app will not re-initialize itself after an update until you open it.",
                    triggers, culprit = true
                )
            }
        }
        if (ActionKind.TIME in kinds) {
            return Classified(
                WakeUpPathType.RECEIVER_TIME, "Wakes on clock or language change",
                "Android wakes the app when the time zone, clock or language changes.",
                WakeUpRiskLevel.SAFE,
                if (ctx.alarmLike) "Alarms may be off by an hour after a time zone change until you open the app." else "No visible impact.",
                triggers
            )
        }
        if (ActionKind.BLUETOOTH in kinds) {
            return Classified(
                WakeUpPathType.RECEIVER_FEATURE, "Bluetooth events",
                "Wakes the app when a Bluetooth device connects or Bluetooth changes state.",
                WakeUpRiskLevel.MODERATE,
                "Features that react to Bluetooth devices (car mode, accessories) will wait until the app is open.",
                triggers
            )
        }
        if (isWorkManagerJob(name)) {
            return Classified(
                WakeUpPathType.SERVICE_JOB, "Scheduled background work",
                "Runs the app's scheduled work (sync, uploads, reminders).",
                WakeUpRiskLevel.MODERATE,
                "Background sync and scheduled tasks of this app stop running.",
                listOf("Scheduled by Android"), culprit = true
            )
        }
        // Receivers with no known trigger. Only list the ones other apps can reach.
        if (info is android.content.pm.ActivityInfo && info.exported && info.permission == null) {
            return Classified(
                WakeUpPathType.RECEIVER_CUSTOM, "Broadcast receiver",
                "Any app can send this component a broadcast and start the app.",
                WakeUpRiskLevel.MODERATE,
                "Whatever this receiver handles stops working in the background. The purpose is unknown.",
                emptyList()
            )
        }
        return null
    }

    // ---- services

    private val featureByPermission: Map<String, Triple<String, WakeUpRiskLevel, Boolean>> = mapOf(
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to Triple("Accessibility service", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to Triple("Notification access", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_INPUT_METHOD" to Triple("Keyboard", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_VPN_SERVICE" to Triple("VPN", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_AUTOFILL_SERVICE" to Triple("Autofill", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_AUTOFILL" to Triple("Autofill", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_TELECOM_CONNECTION_SERVICE" to Triple("Calling", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_INCALL_SERVICE" to Triple("In-call screen", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_SCREENING_SERVICE" to Triple("Call screening", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_VOICE_INTERACTION" to Triple("Voice assistant", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_TEXT_SERVICE" to Triple("Spell checker", WakeUpRiskLevel.RISKY, true),
        "android.permission.BIND_WALLPAPER" to Triple("Live wallpaper", WakeUpRiskLevel.MODERATE, false),
        "android.permission.BIND_QUICK_SETTINGS_TILE" to Triple("Quick settings tile", WakeUpRiskLevel.MODERATE, false),
        "android.permission.BIND_REMOTEVIEWS" to Triple("Widget content", WakeUpRiskLevel.MODERATE, false),
        "android.permission.BIND_DREAM_SERVICE" to Triple("Screensaver", WakeUpRiskLevel.MODERATE, false),
        "android.permission.BIND_CHOOSER_TARGET_SERVICE" to Triple("Share targets", WakeUpRiskLevel.MODERATE, false)
    )

    private fun classifyService(ctx: AppCtx, info: ComponentInfo, specs: List<ActionSpec>): Classified? {
        val name = info.name
        val perm = (info as? android.content.pm.ServiceInfo)?.permission
        val kinds = specs.map { it.kind }.toSet()
        val actions = specs.map { it.action }.toSet()
        val exported = (info as? android.content.pm.ServiceInfo)?.exported == true

        val feature = perm?.let { featureByPermission[it] }
        if (feature != null) {
            return Classified(
                WakeUpPathType.SERVICE_SYSTEM_FEATURE, feature.first,
                "Android binds to this service to provide a system feature (${feature.first.lowercase()}).",
                feature.second,
                "The ${feature.first.lowercase()} provided by this app stops working.",
                listOf("Used by Android"), critical = feature.third
            )
        }
        if (isPushLib(name) || ActionKind.PUSH in kinds) {
            return Classified(
                WakeUpPathType.SERVICE_PUSH, "Push notifications",
                "Processes push messages from the cloud.",
                WakeUpRiskLevel.RISKY,
                "New message and alert notifications for this app can stop or arrive late.",
                listOf("Push message arrives"), culprit = true
            )
        }
        if (isTrackerLib(name)) {
            return Classified(
                WakeUpPathType.RECEIVER_TRACKER, "Analytics and tracking",
                "Analytics or advertising code that runs in the background to send usage data.",
                WakeUpRiskLevel.SAFE,
                "No visible impact. Only usage statistics stop being sent.",
                emptyList()
            )
        }
        if ("android.content.SyncAdapter" in actions) {
            return Classified(
                WakeUpPathType.SERVICE_SYNC_ADAPTER, "Account sync",
                "Android's account sync wakes this service to sync data in the background.",
                WakeUpRiskLevel.MODERATE,
                "Automatic cloud sync stops. Refreshing inside the app still works.",
                listOf("Scheduled by Android"), culprit = true
            )
        }
        if ("android.accounts.AccountAuthenticator" in actions) {
            return Classified(
                WakeUpPathType.SERVICE_SYSTEM_FEATURE, "Account sign-in",
                "Android uses this service to sign in to the app's account.",
                WakeUpRiskLevel.RISKY,
                "Signing in or syncing the account can fail.",
                emptyList(), critical = true
            )
        }
        if (perm == "android.permission.BIND_JOB_SERVICE" || "com.google.android.gms.gcm.ACTION_TASK_READY" in actions) {
            return Classified(
                WakeUpPathType.SERVICE_JOB, if (isWorkManagerJob(name)) "Scheduled background work" else "Scheduled background jobs",
                "Android runs this job when its conditions are met, for example Wi-Fi connected, charging or idle.",
                WakeUpRiskLevel.MODERATE,
                "Background sync, uploads and scheduled tasks of this app stop running.",
                listOf("Wi-Fi, charging or idle", "Scheduled by Android"), culprit = true
            )
        }
        if (ActionKind.MEDIA in kinds) {
            return Classified(
                WakeUpPathType.SERVICE_BACKGROUND, "Media playback controls",
                "Lets notifications, Bluetooth and Android Auto control this app's player.",
                WakeUpRiskLevel.MODERATE,
                "Playback controls outside the app stop working.",
                emptyList()
            )
        }
        if (exported && perm == null) {
            return Classified(
                WakeUpPathType.SERVICE_BACKGROUND, "Background service",
                "Any app can start this service and wake this app.",
                WakeUpRiskLevel.MODERATE,
                "Features that other apps request from this app stop working. The purpose is unknown.",
                emptyList(), culprit = true
            )
        }
        return null
    }

    // ---- providers

    private fun classifyProvider(ctx: AppCtx, info: ComponentInfo, isDocumentsProvider: Boolean): Classified? {
        val p = info as? android.content.pm.ProviderInfo ?: return null
        val hasManageDocuments = p.readPermission == "android.permission.MANAGE_DOCUMENTS" ||
            p.writePermission == "android.permission.MANAGE_DOCUMENTS"
        if (isDocumentsProvider || (p.exported && hasManageDocuments)) {
            return Classified(
                WakeUpPathType.PROVIDER_DOCUMENTS, "Files provider",
                "Android starts the app whenever the file picker or Files app lists this app's storage.",
                WakeUpRiskLevel.MODERATE,
                "This app's files will not show up in the system file picker.",
                listOf("File picker opened"), culprit = true
            )
        }
        if (p.exported && p.readPermission == null && p.writePermission == null) {
            return Classified(
                WakeUpPathType.PROVIDER_CONTENT, "Content provider",
                "Any app that reads content://${p.authority ?: "this provider"} starts this app in the background.",
                WakeUpRiskLevel.MODERATE,
                "Other apps can no longer read or share data from this app.",
                listOf("Another app reads its data"), culprit = true
            )
        }
        return null
    }

    // ---- permissions and exemptions

    private fun opCut(input: Input, id: String, vararg ops: String): Boolean {
        val modes = input.opModes
        if (modes != null) {
            return ops.any { modes[it] == "ignore" || modes[it] == "deny" }
        }
        return input.cutIds.contains(id)
    }

    private fun operationPaths(ctx: AppCtx, input: Input, perms: Set<String>): List<WakeUpPath> {
        val pkg = ctx.pkg
        val list = ArrayList<WakeUpPath>()

        val bgId = "$pkg:op:background"
        list.add(
            WakeUpPath(
                id = bgId, packageName = pkg, type = WakeUpPathType.OP_RUN_IN_BACKGROUND,
                title = "Limit background activity",
                componentName = "RUN_ANY_IN_BACKGROUND",
                reason = "Stops the app from running services and jobs while you are not using it. Same as the Restricted battery mode.",
                riskLevel = WakeUpRiskLevel.MODERATE,
                riskExplanation = "Background sync and some notifications may be delayed until you open the app.",
                isCut = opCut(input, bgId, "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND"),
                triggers = listOf("Any background work"),
                isCuttable = ctx.isRoot
            )
        )

        if (perms.contains("android.permission.WAKE_LOCK")) {
            val id = "$pkg:perm:wakelock"
            list.add(
                WakeUpPath(
                    id = id, packageName = pkg, type = WakeUpPathType.OP_WAKE_LOCK,
                    title = "Keep CPU awake",
                    componentName = "WAKE_LOCK",
                    reason = "The app can stop the phone from sleeping while the screen is off.",
                    riskLevel = WakeUpRiskLevel.MODERATE,
                    riskExplanation = "Music, downloads and navigation can pause when the screen turns off.",
                    isCut = opCut(input, id, "WAKE_LOCK"),
                    isCuttable = ctx.isRoot
                )
            )
        }

        if (perms.contains("android.permission.SCHEDULE_EXACT_ALARM") || perms.contains("android.permission.USE_EXACT_ALARM")) {
            val id = "$pkg:perm:alarm"
            list.add(
                WakeUpPath(
                    id = id, packageName = pkg, type = WakeUpPathType.OP_SCHEDULED_ALARM,
                    title = "Exact alarms",
                    componentName = "SCHEDULE_EXACT_ALARM",
                    reason = "The app can wake the phone at an exact time.",
                    riskLevel = if (ctx.alarmLike) WakeUpRiskLevel.RISKY else WakeUpRiskLevel.MODERATE,
                    riskExplanation = "Timers, alarms and reminders from this app can fire late or not at all.",
                    isCut = opCut(input, id, "SCHEDULE_EXACT_ALARM"),
                    isCuttable = ctx.isRoot
                )
            )
        }

        val batteryId = "$pkg:opt:battery"
        val weCutBattery = input.cutIds.contains(batteryId) && !input.isIgnoredBattery
        if (input.isIgnoredBattery || weCutBattery) {
            list.add(
                WakeUpPath(
                    id = batteryId, packageName = pkg, type = WakeUpPathType.BATTERY_OPTIMIZATION,
                    title = "Battery optimization exemption",
                    componentName = "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
                    reason = "The app is allowed to ignore Doze and App Standby, so Android does not limit it in the background.",
                    riskLevel = WakeUpRiskLevel.MODERATE,
                    riskExplanation = "Android will limit this app in the background. Notifications can be delayed.",
                    isPrimaryCulprit = !weCutBattery,
                    isCut = weCutBattery,
                    isCuttable = ctx.isRoot
                )
            )
        }
        return list
    }

    // ---- monitor evidence

    private fun fullComponentName(pkg: String, component: String): String = WakeUpIds.fullName(pkg, component)

    private fun kindOfHosting(hostingType: String): String = WakeUpIds.kindOfHosting(hostingType)

    private fun applyCaughtEvents(ctx: AppCtx, paths: List<WakeUpPath>, events: List<DetectedWakeUpEvent>): List<WakeUpPath> {
        val mine = events.filter { it.packageName == ctx.pkg }
        if (mine.isEmpty()) return paths
        val result = paths.toMutableList()
        for (ev in mine) {
            val full = fullComponentName(ctx.pkg, ev.componentName)
            val idx = result.indexOfFirst { it.componentName == full || it.componentName == ev.componentName }
            val detail = if (ev.triggerLabel.isNotBlank()) ev.triggerLabel else ev.triggerContext
            if (idx >= 0) {
                val p = result[idx]
                result[idx] = p.copy(isActiveVector = true, caughtCount = ev.count, caughtDetail = detail)
            } else {
                val kind = if (ev.rawReason.isNotBlank()) WakeUpIds.kindOfHosting(ev.rawReason) else WakeUpIds.kindFor(ev.pathType)
                result.add(
                    WakeUpPath(
                        id = "${ctx.pkg}:$kind:$full",
                        packageName = ctx.pkg,
                        type = ev.pathType,
                        title = ev.pathTitle,
                        componentName = full,
                        reason = "Seen starting this app in the background. Android did not list it as an external trigger.",
                        riskLevel = ev.pathType.defaultRisk,
                        riskExplanation = "Cutting this stops the background start. Features that depend on it may stop.",
                        isPrimaryCulprit = true,
                        isActiveVector = true,
                        isCut = false,
                        caughtCount = ev.count,
                        caughtDetail = detail,
                        isCuttable = ctx.isRoot
                    )
                )
            }
        }
        return result
    }
}

/** One place that decides how a component is named inside path ids and shell commands. */
object WakeUpIds {

    /** "receiver", "service" or "provider". */
    fun kindOfHosting(hostingType: String): String {
        val t = hostingType.lowercase()
        return when {
            t.contains("broadcast") -> "receiver"
            t.contains("provider") -> "provider"
            else -> "service"
        }
    }

    fun kindFor(type: WakeUpPathType): String = when (type) {
        WakeUpPathType.PROVIDER_DOCUMENTS, WakeUpPathType.PROVIDER_CONTENT -> "provider"
        WakeUpPathType.RECEIVER_BOOT, WakeUpPathType.RECEIVER_CONNECTIVITY, WakeUpPathType.RECEIVER_POWER,
        WakeUpPathType.RECEIVER_USER_PRESENT, WakeUpPathType.RECEIVER_TRACKER, WakeUpPathType.RECEIVER_PUSH,
        WakeUpPathType.RECEIVER_PACKAGE, WakeUpPathType.RECEIVER_TIME, WakeUpPathType.RECEIVER_FEATURE,
        WakeUpPathType.RECEIVER_CUSTOM -> "receiver"
        else -> "service"
    }

    /** Fully qualified class name. Android sometimes reports ".Foo" or "pkg/.Foo". */
    fun fullName(pkg: String, component: String): String {
        val cls = if (component.contains("/")) component.substringAfter("/") else component
        return if (cls.startsWith(".")) pkg + cls else cls
    }

    fun idFor(pkg: String, kind: String, component: String): String = "$pkg:$kind:${fullName(pkg, component)}"

    /** "pkg/Class", ready for pm enable / pm disable. */
    fun shellComponent(pkg: String, component: String): String = "$pkg/${fullName(pkg, component)}"
}
