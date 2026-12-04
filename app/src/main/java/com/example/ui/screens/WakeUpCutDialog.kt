package com.example.ui.screens

import com.example.ui.components.PillStyle
import com.example.ui.components.ExpressivePill
import com.example.ui.components.ExpressiveFilterTabs
import androidx.compose.material.icons.filled.Restore
import com.example.ui.components.ExpressiveSheet
import androidx.compose.material3.SheetValue
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OperatingMode
import com.example.model.DetectedWakeUpEvent
import com.example.model.InstalledAppItem
import com.example.model.WakeUpPath
import com.example.model.WakeUpPathType
import com.example.model.WakeUpRiskLevel
import com.example.ui.components.AppIconImage
import com.example.ui.components.AppStatusBadge
import com.example.ui.components.BadgeShape
import com.example.ui.components.ExpressiveIconButton
import com.example.ui.components.ExpressiveLoader
import com.example.ui.components.ExpressiveProgress
import com.example.ui.components.ExpressiveSwitch
import com.example.ui.components.SectionHeader
import com.example.ui.components.ShapeBadge
import com.example.ui.components.TonalPill
import com.example.ui.theme.RiskCaution
import com.example.ui.theme.RiskCautionBg
import com.example.ui.theme.RiskHigh
import com.example.ui.theme.RiskHighBg
import com.example.ui.theme.RiskSafe
import com.example.ui.theme.RiskSafeBg
import com.example.ui.theme.StateWorking
import com.example.ui.theme.StateWorkingBg

private enum class PathFilter(val label: String) {
    ALL("All"),
    SAFE("Safe"),
    CAUTION("Caution"),
    HIGH("High risk")
}

private fun riskColors(level: WakeUpRiskLevel): Pair<Color, Color> = when (level) {
    WakeUpRiskLevel.SAFE -> RiskSafeBg to RiskSafe
    WakeUpRiskLevel.MODERATE -> RiskCautionBg to RiskCaution
    WakeUpRiskLevel.RISKY -> RiskHighBg to RiskHigh
}

private fun iconFor(type: WakeUpPathType): ImageVector = when (type) {
    WakeUpPathType.RECEIVER_BOOT -> Icons.Default.PowerSettingsNew
    WakeUpPathType.RECEIVER_CONNECTIVITY -> Icons.Default.Wifi
    WakeUpPathType.RECEIVER_POWER -> Icons.Default.BatteryChargingFull
    WakeUpPathType.RECEIVER_USER_PRESENT -> Icons.Default.LockOpen
    WakeUpPathType.RECEIVER_TRACKER -> Icons.Default.Analytics
    WakeUpPathType.RECEIVER_PUSH, WakeUpPathType.SERVICE_PUSH -> Icons.Default.Notifications
    WakeUpPathType.RECEIVER_PACKAGE -> Icons.Default.SystemUpdate
    WakeUpPathType.RECEIVER_TIME -> Icons.Default.Schedule
    WakeUpPathType.RECEIVER_FEATURE -> Icons.Default.Extension
    WakeUpPathType.RECEIVER_CUSTOM -> Icons.Default.Campaign
    WakeUpPathType.SERVICE_BACKGROUND, WakeUpPathType.SERVICE_FOREGROUND -> Icons.Default.Memory
    WakeUpPathType.SERVICE_SYSTEM_FEATURE -> Icons.Default.AdminPanelSettings
    WakeUpPathType.SERVICE_JOB -> Icons.Default.Work
    WakeUpPathType.SERVICE_SYNC_ADAPTER -> Icons.Default.Sync
    WakeUpPathType.PROVIDER_DOCUMENTS -> Icons.Default.Folder
    WakeUpPathType.PROVIDER_CONTENT -> Icons.Default.Storage
    WakeUpPathType.OP_WAKE_LOCK -> Icons.Default.Lock
    WakeUpPathType.OP_SCHEDULED_ALARM -> Icons.Default.Alarm
    WakeUpPathType.OP_RUN_IN_BACKGROUND -> Icons.Default.Block
    WakeUpPathType.BATTERY_OPTIMIZATION -> Icons.Default.BatterySaver
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WakeUpCutDialog(
    app: InstalledAppItem,
    operatingMode: OperatingMode,
    isLoading: Boolean,
    events: List<DetectedWakeUpEvent>,
    onDismiss: () -> Unit,
    onTogglePath: (InstalledAppItem, WakeUpPath, Boolean) -> Unit,
    onCutSafePaths: (InstalledAppItem) -> Unit,
    onCutAllPaths: (InstalledAppItem) -> Unit,
    onRestoreAllPaths: (InstalledAppItem) -> Unit,
    onForceStop: (InstalledAppItem) -> Unit,
    onToggleMonitor: (Boolean) -> Unit,
    onCutDetectedEvent: (DetectedWakeUpEvent) -> Unit,
    onRestoreDetectedEvent: (DetectedWakeUpEvent) -> Unit,
    onDismissDetectedEvent: (DetectedWakeUpEvent) -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val isRoot = operatingMode == OperatingMode.ROOT
    val paths = app.wakeUpDetails.paths
    var filter by remember { mutableStateOf(PathFilter.ALL) }
    var showCutAllConfirm by remember { mutableStateOf(false) }

    val safeCount = paths.count { it.riskLevel == WakeUpRiskLevel.SAFE }
    val cautionCount = paths.count { it.riskLevel == WakeUpRiskLevel.MODERATE }
    val highCount = paths.count { it.riskLevel == WakeUpRiskLevel.RISKY }
    val cutCount = paths.count { it.isCut }
    val canWakeCount = paths.count { it.isPrimaryCulprit && !it.isCut }

    val cuttableSafe = paths.count { it.riskLevel == WakeUpRiskLevel.SAFE && !it.isCritical && !it.isCut && it.isCuttable }
    val cuttableAll = paths.count { !it.isCritical && !it.isCut && it.isCuttable }
    val cuttableHigh = paths.count { it.riskLevel == WakeUpRiskLevel.RISKY && !it.isCritical && !it.isCut && it.isCuttable }

    val visiblePaths = paths.filter {
        when (filter) {
            PathFilter.ALL -> true
            PathFilter.SAFE -> it.riskLevel == WakeUpRiskLevel.SAFE
            PathFilter.CAUTION -> it.riskLevel == WakeUpRiskLevel.MODERATE
            PathFilter.HIGH -> it.riskLevel == WakeUpRiskLevel.RISKY
        }
    }
    val startPaths = visiblePaths.filter { it.type.isComponent }
    val limitPaths = visiblePaths.filter { !it.type.isComponent }

    ExpressiveSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
        fullScreen = true
    ) {
        Column(
            modifier = Modifier
                .padding(top = 12.dp)
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                item(key = "header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIconImage(
                            drawable = app.icon,
                            appName = app.appName,
                            size = 56.dp,
                            packageName = app.packageName
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.appName,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            AppStatusBadge(state = app.state)
                        }
                        ExpressiveIconButton(icon = Icons.Rounded.Close, contentDescription = "Close", onClick = onDismiss)
                    }
                }

                if (isLoading) {
                    item(key = "loading") {
                        if (paths.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                ExpressiveLoader(size = 56.dp)
                            }
                        } else {
                            ExpressiveProgress(progress = null, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                    }
                }

                // Summary tiles
                if (paths.isNotEmpty()) {
                    item(key = "stats") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatTile(
                                value = "$canWakeCount",
                                label = "Can start it",
                                container = MaterialTheme.colorScheme.primaryContainer,
                                content = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            StatTile(
                                value = "$cutCount / ${paths.size}",
                                label = "Paths cut",
                                container = MaterialTheme.colorScheme.secondaryContainer,
                                content = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            StatTile(
                                value = "${events.size}",
                                label = "Caught",
                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                content = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Monitor
                item(key = "monitor") {
                    MonitorCard(
                        enabled = app.isWakeUpMonitoringEnabled,
                        isRoot = isRoot,
                        caughtCount = events.size,
                        onToggle = onToggleMonitor
                    )
                }

                if (!isRoot) {
                    item(key = "nonroot") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Root is needed to cut paths",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "You can see what can start this app. To limit it without root, set the app to Restricted in Android's battery settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(onClick = onOpenAppSettings) {
                                    Text("Open app settings")
                                }
                            }
                        }
                    }
                }

                // Caught by the monitor
                if (events.isNotEmpty()) {
                    item(key = "caught_header") {
                        SectionHeader(
                            title = "Caught starting this app (${events.size})",
                            trailing = null
                        )
                    }
                    items(events.size, key = { "event_" + events[it].id }) { index ->
                        CaughtEventCard(
                            event = events[index],
                            isRoot = isRoot,
                            onCut = { onCutDetectedEvent(events[index]) },
                            onRestore = { onRestoreDetectedEvent(events[index]) },
                            onDismiss = { onDismissDetectedEvent(events[index]) }
                        )
                    }
                } else if (app.isWakeUpMonitoringEnabled && isRoot) {
                    item(key = "caught_empty") {
                        Text(
                            text = "Watching. Nothing has started this app yet. Switch Wi-Fi or mobile data, plug in the charger or lock the phone to test.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }

                // Bulk actions (root only)
                if (isRoot && paths.isNotEmpty()) {
                    item(key = "bulk") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ExpressivePill(
                                text = "Cut safe ($cuttableSafe)",
                                onClick = { onCutSafePaths(app) },
                                icon = Icons.Default.ContentCut,
                                style = PillStyle.PRIMARY,
                                enabled = cuttableSafe > 0
                            )
                            ExpressivePill(
                                text = "Cut all ($cuttableAll)",
                                onClick = { showCutAllConfirm = true },
                                style = PillStyle.TONAL,
                                enabled = cuttableAll > 0
                            )
                            if (cutCount > 0) {
                                ExpressivePill(
                                    text = "Restore all",
                                    onClick = { onRestoreAllPaths(app) },
                                    icon = Icons.Default.Restore,
                                    style = PillStyle.NEUTRAL
                                )
                            }
                        }
                    }
                }

                // Filters
                if (paths.isNotEmpty()) {
                    item(key = "filters") {
                        ExpressiveFilterTabs(
                            labels = PathFilter.values().map { f ->
                                val count = when (f) {
                                    PathFilter.ALL -> paths.size
                                    PathFilter.SAFE -> safeCount
                                    PathFilter.CAUTION -> cautionCount
                                    PathFilter.HIGH -> highCount
                                }
                                "${f.label} $count"
                            },
                            selectedIndex = filter.ordinal,
                            onSelect = { filter = PathFilter.values()[it] },
                            compact = true
                        )
                    }
                }

                if (startPaths.isNotEmpty()) {
                    item(key = "start_header") {
                        SectionHeader(title = "Ways this app can be started")
                    }
                    items(startPaths.size, key = { startPaths[it].id }) { index ->
                        PathCard(
                            path = startPaths[index],
                            onToggle = { cut -> onTogglePath(app, startPaths[index], cut) }
                        )
                    }
                }

                if (limitPaths.isNotEmpty()) {
                    item(key = "limit_header") {
                        SectionHeader(title = "Background limits")
                    }
                    items(limitPaths.size, key = { limitPaths[it].id }) { index ->
                        PathCard(
                            path = limitPaths[index],
                            onToggle = { cut -> onTogglePath(app, limitPaths[index], cut) }
                        )
                    }
                }

                if (!isLoading && paths.isEmpty()) {
                    item(key = "none") {
                        Text(
                            text = "Nothing found that can start this app in the background.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp)
                        )
                    }
                }
            }

            // Footer
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isRoot) "Changes apply instantly" else "Read only without root",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(onClick = { onForceStop(app) }) {
                        Text("Stop app")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = onDismiss) {
                        Text("Done")
                    }
                }
            }
        }
    }

    if (showCutAllConfirm) {
        AlertDialog(
            onDismissRequest = { showCutAllConfirm = false },
            shape = RoundedCornerShape(32.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Cut $cuttableAll paths?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = if (cuttableHigh > 0)
                        "This includes $cuttableHigh high-risk paths such as push notifications. Notifications from ${app.appName} can stop. System features like keyboards, VPN and accessibility are never cut. You can restore everything at any time."
                    else
                        "System features like keyboards, VPN and accessibility are never cut. You can restore everything at any time.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showCutAllConfirm = false
                    onCutAllPaths(app)
                }) { Text("Cut all") }
            },
            dismissButton = {
                TextButton(onClick = { showCutAllConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StatTile(
    value: String,
    label: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = container
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = content,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = content,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MonitorCard(
    enabled: Boolean,
    isRoot: Boolean,
    caughtCount: Int,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShapeBadge(
                icon = Icons.Default.Sensors,
                container = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                content = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                kind = BadgeShape.SUNNY
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Monitor wake-ups",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = when {
                        !isRoot -> "Needs root. Android hides the event log from normal apps."
                        enabled -> "Watching. Catches the exact receiver, service or provider that starts this app, and what happened just before."
                        else -> "Find out what starts this app when Wi-Fi, mobile data, the charger or the battery change."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            ExpressiveSwitch(
                checked = enabled,
                onCheckedChange = { onToggle(it) },
                enabled = isRoot || enabled
            )
        }
    }
}

@Composable
private fun CaughtEventCard(
    event: DetectedWakeUpEvent,
    isRoot: Boolean,
    onCut: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = StateWorkingBg
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    icon = iconFor(event.pathType),
                    container = StateWorking,
                    content = Color.White,
                    size = 40.dp,
                    kind = BadgeShape.CLOVER
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = event.pathTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${event.count} time${if (event.count > 1) "s" else ""} · ${event.formattedTime}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (event.triggerLabel.isNotBlank()) {
                TonalPill(
                    text = event.triggerLabel,
                    container = Color.White,
                    content = StateWorking,
                    icon = Icons.Default.Bolt
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
            Text(
                text = event.triggerContext,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (event.isCut) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TonalPill(
                        text = "Cut",
                        container = RiskSafeBg,
                        content = RiskSafe
                    )
                    if (isRoot) {
                        ExpressivePill(
                            text = "Restore",
                            onClick = onRestore,
                            icon = Icons.Default.Restore,
                            style = PillStyle.NEUTRAL
                        )
                    }
                }
            } else if (isRoot) {
                ExpressivePill(
                    text = "Cut this path",
                    onClick = onCut,
                    icon = Icons.Default.ContentCut,
                    style = PillStyle.PRIMARY
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PathCard(
    path: WakeUpPath,
    onToggle: (Boolean) -> Unit
) {
    val (riskBg, riskFg) = riskColors(path.riskLevel)
    val container by animateColorAsState(
        if (path.isCut) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
        label = "pathContainer"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = container
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                ShapeBadge(
                    icon = iconFor(path.type),
                    container = riskBg,
                    content = riskFg,
                    size = 44.dp,
                    kind = when (path.riskLevel) {
                        WakeUpRiskLevel.SAFE -> BadgeShape.COOKIE
                        WakeUpRiskLevel.MODERATE -> BadgeShape.SUNNY
                        WakeUpRiskLevel.RISKY -> BadgeShape.BURST
                    }
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TonalPill(text = path.riskLevel.label, container = riskBg, content = riskFg)
                        if (path.isActiveVector) {
                            TonalPill(
                                text = if (path.caughtCount > 1) "Caught ${path.caughtCount}x" else "Caught",
                                container = StateWorkingBg,
                                content = StateWorking,
                                icon = Icons.Default.Bolt
                            )
                        }
                        if (path.isCritical) {
                            TonalPill(
                                text = "System feature",
                                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                                content = MaterialTheme.colorScheme.onSurfaceVariant,
                                icon = Icons.Default.Lock
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = path.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ExpressiveSwitch(
                        checked = path.isCut,
                        onCheckedChange = { onToggle(it) },
                        enabled = path.isCuttable && (!path.isCritical || path.isCut)
                    )
                    Text(
                        text = if (path.isCut) "Cut" else "Active",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (path.isCut) RiskSafe else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (path.triggers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (t in path.triggers.take(4)) {
                        TonalPill(
                            text = t,
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = path.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (path.riskExplanation.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "If cut: ${path.riskExplanation}",
                    style = MaterialTheme.typography.bodySmall,
                    color = riskFg
                )
            }
            if (path.caughtDetail.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = path.caughtDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = StateWorking
                )
            }
            if (path.type.isComponent) {
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = path.componentName,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
