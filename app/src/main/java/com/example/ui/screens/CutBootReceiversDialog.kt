package com.example.ui.screens

import com.example.ui.components.PillStyle
import com.example.ui.components.ExpressivePill
import com.example.ui.components.ExpressiveFilterTabs
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Check
import com.example.ui.components.ExpressiveSheet
import androidx.compose.material3.SheetValue
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OperatingMode
import com.example.detector.BootReceiverItem
import com.example.ui.components.AppIconImage
import com.example.ui.components.ExpressiveIconButton
import com.example.ui.components.ExpressiveLoader
import com.example.ui.components.ExpressiveSearchField
import com.example.ui.components.ExpressiveSwitch
import com.example.ui.components.TonalPill
import com.example.ui.components.rememberGroupedShape
import com.example.ui.theme.RiskCaution
import com.example.ui.theme.RiskCautionBg
import com.example.ui.theme.RiskSafe
import com.example.ui.theme.RiskSafeBg
import com.example.ui.viewmodel.PureStopViewModel

private enum class BootFilter(val label: String) {
    ALL("All"),
    ACTIVE("Starts at boot"),
    CUT("Cut")
}

/**
 * Apps that Android starts right after the phone boots.
 * The list shows what Android reports now. A cut that an app switched back on shows as active again.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CutBootReceiversDialog(
    viewModel: PureStopViewModel,
    onDismiss: () -> Unit
) {
    val bootApps by viewModel.bootReceiverApps.collectAsState()
    val isLoading by viewModel.isLoadingBootReceivers.collectAsState()
    val showSystem by viewModel.showSystemAppsInBootList.collectAsState()
    val mode by viewModel.operatingMode.collectAsState()
    val isRoot = mode == OperatingMode.ROOT

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(BootFilter.ALL) }
    var confirmCut by remember { mutableStateOf<BootReceiverItem?>(null) }
    var showCutAllConfirm by remember { mutableStateOf(false) }
    var expandedPkg by remember { mutableStateOf<String?>(null) }

    val visible = remember(bootApps, query, filter, showSystem) {
        bootApps.filter { item ->
            if (!showSystem && item.isSystemApp) return@filter false
            val matchesQuery = query.isBlank() ||
                item.appName.contains(query, ignoreCase = true) ||
                item.packageName.contains(query, ignoreCase = true)
            val matchesFilter = when (filter) {
                BootFilter.ALL -> true
                BootFilter.ACTIVE -> !item.isCut
                BootFilter.CUT -> item.isCut || item.isPartiallyCut
            }
            matchesQuery && matchesFilter
        }
    }

    val safeToCut = bootApps.count { !it.isCut && !it.isProtected }
    val cutApps = bootApps.filter { it.isCut || it.isPartiallyCut }
    val activeCount = bootApps.count { !it.isCut }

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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Boot receivers",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "$activeCount apps start by themselves after a restart",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ExpressiveIconButton(icon = Icons.Rounded.Close, contentDescription = "Close", onClick = onDismiss)
            }

            if (!isRoot) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "Root is needed to cut boot receivers. You can still see which apps start at boot.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            ExpressiveSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search apps",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpressiveFilterTabs(
                    labels = BootFilter.values().map { it.label },
                    selectedIndex = filter.ordinal,
                    onSelect = { filter = BootFilter.values()[it] }
                )
                ExpressivePill(
                    text = "System apps",
                    onClick = { viewModel.setShowSystemAppsInBootList(!showSystem) },
                    icon = if (showSystem) Icons.Default.Check else null,
                    style = if (showSystem) PillStyle.TONAL else PillStyle.NEUTRAL
                )
            }

            if (isRoot) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpressivePill(
                        text = "Cut all safe ($safeToCut)",
                        onClick = { showCutAllConfirm = true },
                        icon = Icons.Default.ContentCut,
                        style = PillStyle.PRIMARY,
                        enabled = safeToCut > 0
                    )
                    if (cutApps.isNotEmpty()) {
                        ExpressivePill(
                            text = "Restore all (${cutApps.size})",
                            onClick = { viewModel.cutBootReceiversForPackages(cutApps.map { it.packageName }, cut = false) },
                            icon = Icons.Default.Restore,
                            style = PillStyle.NEUTRAL
                        )
                    }
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ExpressiveLoader(size = 56.dp)
                }
            } else if (visible.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (query.isNotBlank()) "No apps match \"$query\"" else "No boot receivers found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    items(visible.size, key = { visible[it].packageName }) { index ->
                        val item = visible[index]
                        BootAppRow(
                            modifier = Modifier.animateItem(),
                            item = item,
                            index = index,
                            count = visible.size,
                            isRoot = isRoot,
                            expanded = expandedPkg == item.packageName,
                            onExpand = { expandedPkg = if (expandedPkg == item.packageName) null else item.packageName },
                            onRestore = {
                                viewModel.cutBootReceiversForPackages(listOf(item.packageName), cut = false)
                            },
                            onToggleCut = {
                                if (item.isCut) {
                                    viewModel.cutBootReceiversForPackages(listOf(item.packageName), cut = false)
                                } else if (item.isProtected) {
                                    confirmCut = item
                                } else {
                                    viewModel.cutBootReceiversForPackages(listOf(item.packageName), cut = true)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    confirmCut?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmCut = null },
            shape = RoundedCornerShape(32.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Cut ${item.appName}?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = (if (item.riskNote.isNotBlank()) item.riskNote + ". " else "") +
                        "The app will not start by itself after a restart. You can restore it at any time.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmCut = null
                    viewModel.cutBootReceiversForPackages(listOf(item.packageName), cut = true)
                }) { Text("Cut anyway") }
            },
            dismissButton = {
                TextButton(onClick = { confirmCut = null }) { Text("Cancel") }
            }
        )
    }

    if (showCutAllConfirm) {
        AlertDialog(
            onDismissRequest = { showCutAllConfirm = false },
            shape = RoundedCornerShape(32.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Cut $safeToCut apps?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "These apps will no longer start by themselves after a restart. System apps, apps with alarms or reminders, and other apps that need to start early are skipped. You can restore them at any time.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showCutAllConfirm = false
                    viewModel.cutAllBootReceivers()
                }) { Text("Cut") }
            },
            dismissButton = {
                TextButton(onClick = { showCutAllConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun BootAppRow(
    modifier: Modifier,
    item: BootReceiverItem,
    index: Int,
    count: Int,
    isRoot: Boolean,
    expanded: Boolean,
    onExpand: () -> Unit,
    onRestore: () -> Unit,
    onToggleCut: () -> Unit
) {
    val shape = rememberGroupedShape(index = index, count = count, expanded = expanded)
    val container by animateColorAsState(
        if (item.isCut) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
        label = "bootRowContainer"
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onExpand),
        shape = shape,
        color = container
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconImage(
                    drawable = item.icon,
                    appName = item.appName,
                    size = 44.dp,
                    packageName = item.packageName
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.appName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            item.isCut -> "Cut. Will not start at boot"
                            item.isPartiallyCut -> "Partly cut. ${item.bootReceiverCount} receivers"
                            item.bootReceiverCount == 1 -> "1 receiver starts it at boot"
                            else -> "${item.bootReceiverCount} receivers start it at boot"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.isCut) RiskSafe else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (item.isPartiallyCut && !item.isCut && isRoot) {
                        Spacer(modifier = Modifier.height(6.dp))
                        ExpressivePill(
                            text = "Restore",
                            onClick = onRestore,
                            icon = Icons.Default.Restore,
                            style = PillStyle.NEUTRAL
                        )
                    }
                    if (item.riskNote.isNotBlank() && !item.isCut) {
                        Spacer(modifier = Modifier.height(4.dp))
                        TonalPill(
                            text = if (item.isSystemApp) "System app" else "Needs boot",
                            container = RiskCautionBg,
                            content = RiskCaution
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                ExpressiveSwitch(
                    checked = item.isCut,
                    onCheckedChange = { onToggleCut() },
                    enabled = isRoot
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    if (item.riskNote.isNotBlank()) {
                        Text(
                            text = item.riskNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = RiskCaution
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Text(
                        text = item.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    for (name in item.bootReceiverComponents) {
                        Box(
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = name,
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
    }
}
