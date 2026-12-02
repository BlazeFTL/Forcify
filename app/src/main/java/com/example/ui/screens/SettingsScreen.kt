package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.example.data.OperatingMode
import com.example.ui.components.BadgeShape
import com.example.ui.components.ExpressiveSwitch
import com.example.ui.components.ShapeBadge
import com.example.ui.components.TonalPill
import com.example.ui.components.groupedShape
import com.example.ui.viewmodel.PureStopViewModel

private class SettingRow(
    val icon: ImageVector,
    val title: String,
    val subtitle: String? = null,
    val enabled: Boolean = true,
    val badge: BadgeShape = BadgeShape.COOKIE,
    val trailing: (@Composable () -> Unit)? = null,
    val onClick: (() -> Unit)? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: PureStopViewModel,
    onBack: () -> Unit
) {
    val autoEnabled by viewModel.autoHibernateEnabled.collectAsState()
    val delayMinutes by viewModel.hibernateDelayMinutes.collectAsState()
    val ignoreBackgroundFree by viewModel.ignoreBackgroundFree.collectAsState()
    val mode by viewModel.operatingMode.collectAsState()

    var showDelayDialog by remember { mutableStateOf(false) }
    var showModeDialog by remember { mutableStateOf(false) }

    val isRoot = mode == OperatingMode.ROOT
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                LargeTopAppBar(
                    title = { Text("Settings") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                SettingsGroup(
                    title = "Hibernation",
                    rows = listOf(
                        SettingRow(
                            icon = Icons.Default.Bedtime,
                            title = "Automatic hibernation",
                            subtitle = if (isRoot) "Hibernate apps after the screen has been off" else "Needs root mode",
                            enabled = isRoot,
                            badge = BadgeShape.COOKIE,
                            trailing = {
                                ExpressiveSwitch(
                                    checked = autoEnabled && isRoot,
                                    onCheckedChange = { viewModel.setAutoHibernateEnabled(it) },
                                    enabled = isRoot
                                )
                            },
                            onClick = { if (isRoot) viewModel.setAutoHibernateEnabled(!autoEnabled) }
                        ),
                        SettingRow(
                            icon = Icons.Default.Schedule,
                            title = "Hibernate after",
                            subtitle = if (delayMinutes == 1) "1 minute after screen off" else "$delayMinutes minutes after screen off",
                            enabled = isRoot && autoEnabled,
                            badge = BadgeShape.SUNNY,
                            trailing = {
                                TonalPill(
                                    text = "$delayMinutes min",
                                    container = MaterialTheme.colorScheme.primaryContainer,
                                    content = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            },
                            onClick = { showDelayDialog = true }
                        ),
                        SettingRow(
                            icon = Icons.Default.VisibilityOff,
                            title = "Always ignore Background Free",
                            subtitle = "Hide apps that are already hibernated from the list",
                            badge = BadgeShape.CLOVER,
                            trailing = {
                                ExpressiveSwitch(
                                    checked = ignoreBackgroundFree,
                                    onCheckedChange = { viewModel.setIgnoreBackgroundFree(it) }
                                )
                            },
                            onClick = { viewModel.setIgnoreBackgroundFree(!ignoreBackgroundFree) }
                        )
                    )
                )

                SettingsGroup(
                    title = "Tools",
                    rows = listOf(
                        SettingRow(
                            icon = Icons.Default.Memory,
                            title = "RAM usage",
                            subtitle = "See which apps use memory and stop them",
                            badge = BadgeShape.BURST,
                            trailing = { ChevronIcon() },
                            onClick = { viewModel.openRamUsageDialog() }
                        ),
                        SettingRow(
                            icon = Icons.Default.FileUpload,
                            title = "Export app list",
                            subtitle = "Copy or share your hibernation list",
                            badge = BadgeShape.COOKIE,
                            trailing = { ChevronIcon() },
                            onClick = { viewModel.openExportDialog() }
                        ),
                        SettingRow(
                            icon = Icons.Default.Download,
                            title = "Import app list",
                            subtitle = "Add apps from a saved list",
                            badge = BadgeShape.SUNNY,
                            trailing = { ChevronIcon() },
                            onClick = { viewModel.openImportDialog() }
                        )
                    )
                )

                SettingsGroup(
                    title = "Mode",
                    rows = listOf(
                        SettingRow(
                            icon = Icons.Default.Bolt,
                            title = "Operating mode",
                            subtitle = if (isRoot) "Root" else "Non-root (accessibility)",
                            badge = BadgeShape.CLOVER,
                            trailing = { ChevronIcon() },
                            onClick = { showModeDialog = true }
                        ),
                        SettingRow(
                            icon = Icons.Default.Tune,
                            title = "Re-run setup wizard",
                            subtitle = "Check permissions and pick the mode again",
                            badge = BadgeShape.BURST,
                            trailing = { ChevronIcon() },
                            onClick = { viewModel.resetSetup() }
                        )
                    )
                )

                Spacer(modifier = Modifier.size(24.dp))
            }
        }
    }

    if (showDelayDialog) {
        DelayPickerDialog(
            current = delayMinutes,
            onSelect = {
                viewModel.setHibernateDelayMinutes(it)
                showDelayDialog = false
            },
            onDismiss = { showDelayDialog = false }
        )
    }

    if (showModeDialog) {
        ModeSwitchDialog(
            currentMode = mode,
            onSelectMode = {
                viewModel.selectOperatingMode(it)
                showModeDialog = false
            },
            onDismiss = { showModeDialog = false }
        )
    }
}

@Composable
private fun ChevronIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SettingsGroup(title: String, rows: List<SettingRow>) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, bottom = 8.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            rows.forEachIndexed { index, row ->
                val shape = groupedShape(index, rows.size)
                val click = row.onClick
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .then(if (click != null && row.enabled) Modifier.clickable { click() } else Modifier),
                    shape = shape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    val alpha = if (row.enabled) 1f else 0.5f
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShapeBadge(
                            icon = row.icon,
                            container = MaterialTheme.colorScheme.primaryContainer.copy(alpha = alpha),
                            content = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = alpha),
                            size = 44.dp,
                            kind = row.badge
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
                            )
                            if (row.subtitle != null) {
                                Text(
                                    text = row.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
                                )
                            }
                        }
                        if (row.trailing != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            row.trailing.invoke()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DelayPickerDialog(
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Hibernate after", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "How long the screen stays off before apps are hibernated.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                for (minutes in 1..10) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelect(minutes) }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = minutes == current, onClick = { onSelect(minutes) })
                        Text(
                            text = if (minutes == 1) "1 minute" else "$minutes minutes",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun ModeSwitchDialog(
    currentMode: OperatingMode,
    onSelectMode: (OperatingMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Operating mode", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ModeChoice(
                    title = "Root",
                    description = "Instant hibernation with force-stop, automatic hibernation after screen off, wake-up monitoring and cutting of wake-up paths. Needs root access (Magisk, KernelSU).",
                    isSelected = currentMode == OperatingMode.ROOT,
                    onClick = { onSelectMode(OperatingMode.ROOT) }
                )
                ModeChoice(
                    title = "Non-root",
                    description = "Force-stop through the Accessibility service. Works on normal phones. Wake-up paths can be viewed but not cut.",
                    isSelected = currentMode == OperatingMode.NON_ROOT,
                    onClick = { onSelectMode(OperatingMode.NON_ROOT) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun ModeChoice(
    title: String,
    description: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            RadioButton(selected = isSelected, onClick = onClick)
        }
    }
}
