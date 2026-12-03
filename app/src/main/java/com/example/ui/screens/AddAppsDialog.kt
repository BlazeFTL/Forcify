package com.example.ui.screens

import androidx.compose.material3.SheetValue
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppSortOption
import com.example.model.AppState
import com.example.model.InstalledAppItem
import com.example.ui.components.AppIconImage
import com.example.ui.components.AppStatusBadge
import com.example.ui.components.ExpressiveIconButton
import com.example.ui.components.ExpressiveLoader
import com.example.ui.components.ExpressiveMenu
import com.example.ui.components.ExpressiveMenuGroup
import com.example.ui.components.ExpressiveMenuItem
import com.example.ui.components.ExpressiveMenuLabel
import com.example.ui.components.ExpressiveMenuSwitchItem
import com.example.ui.components.ExpressiveSearchField
import com.example.ui.components.ExpressiveSwitch
import com.example.ui.components.SectionHeader
import com.example.ui.components.SelectionDot
import com.example.ui.components.TonalPill
import com.example.ui.components.rememberGroupedShape
import com.example.ui.theme.RiskCaution
import com.example.ui.theme.RiskCautionBg

private enum class AddAppFilter(val label: String) {
    ALL("All"),
    RUNNING("Running now"),
    EVADING("Evading")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAppsDialog(
    allApps: List<InstalledAppItem>,
    managedPackageNames: Set<String>,
    hideSystemApps: Boolean,
    onToggleHideSystemApps: (Boolean) -> Unit,
    sortOption: AppSortOption,
    onSelectSortOption: (AppSortOption) -> Unit,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirmAdd: (List<InstalledAppItem>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden }
    )
    var searchQuery by remember { mutableStateOf("") }
    var currentFilter by remember { mutableStateOf(AddAppFilter.ALL) }
    var showOptionsMenu by remember { mutableStateOf(false) }
    var selectedPackages by remember { mutableStateOf(setOf<String>()) }
    var rangeAnchor by remember { mutableStateOf<String?>(null) }
    val haptics = LocalHapticFeedback.current

    // Candidate apps: not managed yet, system filter, search, state filter, sorting
    val candidateApps = remember(allApps, managedPackageNames, searchQuery, currentFilter, hideSystemApps, sortOption) {
        val filtered = allApps.filter { !managedPackageNames.contains(it.packageName) }.filter { item ->
            if (hideSystemApps && item.isSystemApp) return@filter false

            val matchesQuery = searchQuery.isBlank() ||
                item.appName.contains(searchQuery, ignoreCase = true) ||
                item.packageName.contains(searchQuery, ignoreCase = true)

            val matchesFilter = when (currentFilter) {
                AddAppFilter.ALL -> true
                AddAppFilter.RUNNING -> item.state == AppState.FOREGROUND ||
                    item.state == AppState.WORKING_STATE ||
                    item.state == AppState.EVADING_RESTRICTIONS
                AddAppFilter.EVADING -> item.state == AppState.EVADING_RESTRICTIONS
            }
            matchesQuery && matchesFilter
        }

        when (sortOption) {
            AppSortOption.NAME_ASC -> filtered.sortedBy { it.appName.lowercase() }
            AppSortOption.NAME_DESC -> filtered.sortedByDescending { it.appName.lowercase() }
            AppSortOption.INSTALL_TIME_DESC -> filtered.sortedByDescending { it.firstInstallTime }
            AppSortOption.INSTALL_TIME_ASC -> filtered.sortedBy { it.firstInstallTime }
            AppSortOption.SIZE_DESC -> filtered.sortedByDescending { it.appSize }
            AppSortOption.SIZE_ASC -> filtered.sortedBy { it.appSize }
        }
    }
    val (unsafeCandidateApps, safeCandidateApps) = remember(candidateApps) {
        candidateApps.partition { it.isUnsafeToForceStop }
    }

    fun toggle(pkg: String) {
        selectedPackages = if (selectedPackages.contains(pkg)) selectedPackages - pkg else selectedPackages + pkg
    }

    // Order the list is drawn in: safe apps first, then the "not safe" group.
    val displayedApps = remember(safeCandidateApps, unsafeCandidateApps) {
        safeCandidateApps + unsafeCandidateApps
    }

    // Long press two apps: everything between them (inclusive) gets selected.
    fun onRowLongPress(pkg: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val anchor = rangeAnchor
        val anchorIndex = if (anchor == null) -1 else displayedApps.indexOfFirst { it.packageName == anchor }
        if (anchor == null || anchorIndex < 0) {
            rangeAnchor = pkg
            selectedPackages = selectedPackages + pkg
        } else if (anchor == pkg) {
            rangeAnchor = null
        } else {
            val targetIndex = displayedApps.indexOfFirst { it.packageName == pkg }
            if (targetIndex >= 0) {
                val from = minOf(anchorIndex, targetIndex)
                val to = maxOf(anchorIndex, targetIndex)
                selectedPackages = selectedPackages + displayedApps.subList(from, to + 1).map { it.packageName }
            }
            rangeAnchor = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        BackHandler(onBack = onDismiss)
        Column(
            modifier = Modifier
                .padding(top = 12.dp)
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = "Add apps",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${candidateApps.size} apps available · ${sortOption.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Tune,
                            contentDescription = "Sort and filter",
                            onClick = { showOptionsMenu = true }
                        )
                        SortFilterMenu(
                            expanded = showOptionsMenu,
                            onDismiss = { showOptionsMenu = false },
                            sortOption = sortOption,
                            onSelectSortOption = {
                                showOptionsMenu = false
                                onSelectSortOption(it)
                            },
                            hideSystemApps = hideSystemApps,
                            onToggleHideSystemApps = onToggleHideSystemApps
                        )
                    }
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close",
                        onClick = onDismiss
                    )
                }
            }

            ExpressiveSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Search installed apps",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )

            // Filters and quick select
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (filter in AddAppFilter.values()) {
                    FilterChip(
                        selected = currentFilter == filter,
                        onClick = { currentFilter = filter },
                        label = { Text(filter.label) },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                val allSelected = candidateApps.isNotEmpty() && candidateApps.all { selectedPackages.contains(it.packageName) }
                TextButton(
                    onClick = {
                        selectedPackages = if (allSelected) emptySet() else candidateApps.map { it.packageName }.toSet()
                    }
                ) {
                    Text(if (allSelected) "Deselect" else "Select all")
                }
            }

            if (isLoading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ExpressiveLoader(size = 56.dp)
                }
            } else if (candidateApps.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "No apps match \"$searchQuery\"" else "All eligible apps are already added",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (safeCandidateApps.isNotEmpty()) {
                        item(key = "header_safe") {
                            SectionHeader(
                                title = "Apps to freeze (${safeCandidateApps.size})",
                                modifier = Modifier.padding(horizontal = 0.dp)
                            )
                        }
                        items(safeCandidateApps.size, key = { safeCandidateApps[it].packageName }) { index ->
                            val app = safeCandidateApps[index]
                            val isSelected = selectedPackages.contains(app.packageName)
                            AddAppRow(
                                modifier = Modifier.animateItem(),
                                app = app,
                                index = index,
                                count = safeCandidateApps.size,
                                selected = isSelected,
                                caution = false,
                                isRangeStart = rangeAnchor == app.packageName,
                                onToggle = { toggle(app.packageName) },
                                onLongPress = { onRowLongPress(app.packageName) }
                            )
                        }
                    }

                    if (unsafeCandidateApps.isNotEmpty()) {
                        item(key = "header_unsafe") {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp, bottom = 8.dp),
                                shape = RoundedCornerShape(26.dp),
                                color = RiskCautionBg
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = RiskCaution,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "Not safe to force stop (${unsafeCandidateApps.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = RiskCaution
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "Notifications, keyboard or media and volume controls may stop working. You can still add them.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                        items(unsafeCandidateApps.size, key = { unsafeCandidateApps[it].packageName }) { index ->
                            val app = unsafeCandidateApps[index]
                            val isSelected = selectedPackages.contains(app.packageName)
                            AddAppRow(
                                modifier = Modifier.animateItem(),
                                app = app,
                                index = index,
                                count = unsafeCandidateApps.size,
                                selected = isSelected,
                                caution = true,
                                isRangeStart = rangeAnchor == app.packageName,
                                onToggle = { toggle(app.packageName) },
                                onLongPress = { onRowLongPress(app.packageName) }
                            )
                        }
                    }
                }
            }

            // Bottom action bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            rangeAnchor != null -> "Long press another app to select the range"
                            selectedPackages.isEmpty() -> "No apps selected"
                            else -> "${selectedPackages.size} selected"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    )
                    Button(
                        onClick = {
                            val picked = allApps.filter { selectedPackages.contains(it.packageName) }
                            onConfirmAdd(picked)
                        },
                        enabled = selectedPackages.isNotEmpty()
                    ) {
                        Text(
                            text = if (selectedPackages.isEmpty()) "Add to freeze list" else "Add ${selectedPackages.size} to freeze list"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AddAppRow(
    modifier: Modifier,
    app: InstalledAppItem,
    index: Int,
    count: Int,
    selected: Boolean,
    caution: Boolean,
    isRangeStart: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit
) {
    val shape = rememberGroupedShape(index = index, count = count, expanded = selected)
    val container by animateColorAsState(
        when {
            selected && caution -> RiskCautionBg
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLowest
        },
        label = "addRowContainer"
    )
    val isRunning = app.state == AppState.FOREGROUND ||
        app.state == AppState.WORKING_STATE ||
        app.state == AppState.EVADING_RESTRICTIONS

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(onClick = onToggle, onLongClick = onLongPress),
        shape = shape,
        color = container
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconImage(
                drawable = app.icon,
                appName = app.appName,
                size = 44.dp,
                packageName = app.packageName
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isRangeStart) {
                        Spacer(modifier = Modifier.width(6.dp))
                        TonalPill(
                            text = "Range start",
                            container = MaterialTheme.colorScheme.primary,
                            content = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    if (app.isSystemApp) {
                        Spacer(modifier = Modifier.width(6.dp))
                        TonalPill(
                            text = "System",
                            container = MaterialTheme.colorScheme.surfaceContainerHigh,
                            content = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isRunning || app.wakeUpDetails.wakeupCount24h > 0) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Only running apps get a state chip. A "Background Free" chip on every row was noise.
                        if (isRunning) AppStatusBadge(state = app.state)
                        if (app.wakeUpDetails.wakeupCount24h > 0) {
                            if (isRunning) Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${app.wakeUpDetails.wakeupCount24h} launches today",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (caution && app.unsafeReason.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = app.unsafeReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = RiskCaution,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            SelectionDot(selected = selected)
        }
    }
}

private fun sortIcon(option: AppSortOption): ImageVector = when (option) {
    AppSortOption.NAME_ASC -> Icons.Default.SortByAlpha
    AppSortOption.NAME_DESC -> Icons.AutoMirrored.Filled.Sort
    AppSortOption.INSTALL_TIME_DESC -> Icons.Default.Schedule
    AppSortOption.INSTALL_TIME_ASC -> Icons.Default.History
    AppSortOption.SIZE_DESC -> Icons.Default.Storage
    AppSortOption.SIZE_ASC -> Icons.Default.SdStorage
}

/** Sort and filter menu. The chosen sort is the one with the filled badge and check mark. */
@Composable
private fun SortFilterMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    sortOption: AppSortOption,
    onSelectSortOption: (AppSortOption) -> Unit,
    hideSystemApps: Boolean,
    onToggleHideSystemApps: (Boolean) -> Unit
) {
    ExpressiveMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        minWidth = 280.dp
    ) {
        ExpressiveMenuLabel("Sort by")
        ExpressiveMenuGroup {
            for (option in AppSortOption.values()) {
                ExpressiveMenuItem(
                    icon = sortIcon(option),
                    title = option.label,
                    checked = option == sortOption,
                    onClick = { onSelectSortOption(option) }
                )
            }
        }
        ExpressiveMenuLabel("Filter")
        ExpressiveMenuGroup {
            ExpressiveMenuSwitchItem(
                title = "Hide system apps",
                checked = hideSystemApps,
                onCheckedChange = onToggleHideSystemApps,
                icon = Icons.Default.VisibilityOff
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}
