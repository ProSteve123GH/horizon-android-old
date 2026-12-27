package dev.horizon.android.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import java.util.Locale

/**
 * The Play page reads as one dashboard: a status hero, the pinned Play action, then labelled groups
 * of shortcuts and game-file controls. On wide windows the groups flow into two columns with the
 * Play action pinned; on phones they stack in reading order.
 */
@Composable
fun PlayScreen(state: Snapshot, wide: Boolean, short: Boolean, actions: LauncherActions) {
    if (wide) {
        Row(
            Modifier.fillMaxSize().padding(bottom = HorizonSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.lg),
        ) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
            ) {
                HorizonSectionHeader(stringResource(R.string.play_section_game_status))
                StatusHero(state, actions, short, Modifier.fillMaxWidth())
                if (!state.install.installing) {
                    HorizonSectionHeader(stringResource(R.string.play_section_next_steps))
                    StepsCard(state.install.installed, Modifier.fillMaxWidth())
                }
                HorizonSectionHeader(stringResource(R.string.play_section_instance))
                VersionCard(state, onClick = { actions.choose("profile") }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(HorizonSpacing.huge))
            }
            Column(
                Modifier.widthIn(min = 280.dp, max = 380.dp).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            ) {
                // These cards scroll on short landscape screens; Play stays pinned at the bottom.
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                ) {
                    HorizonSectionHeader(stringResource(R.string.play_section_quick_actions))
                    QuickActionsCard(actions, short)
                    if (!state.install.installing) {
                        HorizonSectionHeader(stringResource(R.string.play_section_game_files))
                        InstallCard(state.install, actions, Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(HorizonSpacing.huge))
                }
                PlayActionCard(state, actions.play, short, Modifier.fillMaxWidth())
            }
        }
    } else {
        // The Play action is the page's purpose: keep it pinned while the dashboard scrolls.
        Column(Modifier.fillMaxSize().padding(bottom = HorizonSpacing.md)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
            ) {
                HorizonSectionHeader(stringResource(R.string.play_section_game_status))
                StatusHero(state, actions, short, Modifier.fillMaxWidth())
                if (!state.install.installing) {
                    HorizonSectionHeader(stringResource(R.string.play_section_next_steps))
                    StepsCard(state.install.installed, Modifier.fillMaxWidth())
                }
                HorizonSectionHeader(stringResource(R.string.play_section_quick_actions))
                QuickActionsCard(actions, short)
                HorizonSectionHeader(stringResource(R.string.play_section_instance))
                VersionCard(state, onClick = { actions.choose("profile") }, Modifier.fillMaxWidth())
                if (!state.install.installing) {
                    HorizonSectionHeader(stringResource(R.string.play_section_game_files))
                    InstallCard(state.install, actions, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(HorizonSpacing.huge))
            }
            PlayActionCard(state, actions.play, short, Modifier.fillMaxWidth())
        }
    }
}

/** Status, version and account at a glance, plus the live install progress when one is running. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatusHero(
    state: Snapshot,
    actions: LauncherActions,
    short: Boolean,
    modifier: Modifier,
) {
    val install = state.install
    val reduced = LocalReducedMotion.current
    // Keep the last message so the exit fade has content to draw.
    val shownError = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.error) {
        state.error?.let { shownError.value = it }
    }
    HorizonCard(modifier = modifier, tonal = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xxs),
            ) {
                Text(
                    when {
                        install.installing -> stringResource(R.string.play_status_preparing)
                        install.installed -> stringResource(R.string.play_status_ready)
                        else -> stringResource(R.string.play_status_not_installed)
                    },
                    style = if (short) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.headlineSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${state.version}  ·  Minecraft 26.4.1  ·  ${state.config.renderer}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconTile(
                when {
                    install.installing -> Icons.Rounded.Download
                    install.installed -> Icons.Rounded.SportsEsports
                    else -> Icons.Rounded.Download
                },
                modifier = Modifier.padding(start = HorizonSpacing.md),
                size = if (short) HorizonSizes.iconTileWide else HorizonSizes.heroIcon,
                iconSize = if (short) 24.dp else 28.dp,
                shape = MaterialShapes.Cookie12Sided.toShape(),
            )
        }
        AnimatedVisibility(
            visible = state.error != null,
            enter = fadeIn(tween(if (reduced) 100 else HorizonMotion.ShortIn)),
            exit = fadeOut(tween(if (reduced) 90 else HorizonMotion.ShortOut)),
        ) {
            shownError.value?.let { ErrorCard(it) }
        }
        AccountRow(state, actions.openAccount)
        if (install.installing) {
            Spacer(Modifier.height(HorizonSpacing.md))
            Text(
                stringResource(R.string.play_installation_progress),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(HorizonSpacing.xs))
            install.stages.forEachIndexed { i, stage ->
                StageRow(stage, done = i < install.stageIndex, current = i == install.stageIndex)
            }
            Spacer(Modifier.height(HorizonSpacing.sm))
            // The lambda keeps the bar reading the latest snapshot: progress updates in place.
            LinearWavyProgressIndicator(
                progress = { install.overall.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                install.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (install.cancelable) {
                TextButton(onClick = actions.cancelImport) { Text(stringResource(R.string.play_cancel_import)) }
            }
        }
    }
}

/** A tonal icon square: the accent lives here, so the rest of a card stays neutral. */
@Composable
private fun IconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = HorizonSizes.iconTile,
    iconSize: Dp = 20.dp,
    shape: Shape = HorizonShapeTokens.iconTile,
) {
    Surface(
        modifier = modifier.size(size),
        shape = shape,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** The account strip lives in the status hero so identity and install state read together. */
@Composable
private fun AccountRow(state: Snapshot, onClick: () -> Unit) {
    val account = state.account
    val profile = account.profile
    val label = when {
        profile != null && profile.isNotBlank() -> profile
        account.offlineName.isNotBlank() -> stringResource(R.string.play_account_offline, account.offlineName)
        account.signedIn && account.status.isNotBlank() -> account.status
        account.signedIn -> stringResource(R.string.play_account_signed_in)
        else -> stringResource(R.string.play_account_signed_out)
    }
    Surface(
        onClick = onClick,
        shape = HorizonShapeTokens.nested,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().padding(top = HorizonSpacing.md),
    ) {
        Row(
            Modifier.heightIn(min = HorizonSizes.row)
                .padding(horizontal = HorizonSpacing.md, vertical = HorizonSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
        ) {
            Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.launcher_account),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The three orientation steps, kept verbatim for installed and first-run states. */
@Composable
private fun StepsCard(installed: Boolean, modifier: Modifier) {
    HorizonCard(modifier = modifier, tonal = false) {
        val steps = if (installed) {
            listOf(
                stringResource(R.string.play_step_open_world),
                stringResource(R.string.play_step_touch),
                stringResource(R.string.play_step_content),
            )
        } else {
            listOf(
                stringResource(R.string.play_step_download),
                stringResource(R.string.play_step_install),
                stringResource(R.string.play_step_offline),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
            steps.forEachIndexed { i, step -> NumberedStep(i + 1, step) }
        }
    }
}

/** Shortcuts as a 2×2 grid of tiles that turns into two rows of short tiles on a phone. */
@Composable
private fun QuickActionsCard(actions: LauncherActions, short: Boolean) {
    HorizonCard(Modifier.fillMaxWidth(), tonal = false) {
        Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                QuickTile(
                    Icons.Rounded.Public,
                    stringResource(R.string.worlds_title),
                    actions.openWorlds,
                    short,
                    Modifier.weight(1f),
                )
                QuickTile(
                    Icons.Rounded.Dns,
                    stringResource(R.string.servers_title),
                    actions.openServers,
                    short,
                    Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                QuickTile(
                    Icons.Rounded.PhotoLibrary,
                    stringResource(R.string.shell_page_screenshots),
                    actions.openScreenshots,
                    short,
                    Modifier.weight(1f),
                )
                QuickTile(
                    Icons.Rounded.TouchApp,
                    stringResource(R.string.play_action_touch_layouts),
                    actions.openTouchLayouts,
                    short,
                    Modifier.weight(1f),
                )
            }
        }
    }
}

/** One shortcut: an icon above a label, or icon beside it when the window is short. */
@Composable
private fun QuickTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    short: Boolean,
    modifier: Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = if (short) HorizonSizes.touch else HorizonSizes.rowWide),
        shape = HorizonShapeTokens.nested,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        if (short) {
            Row(
                Modifier.padding(horizontal = HorizonSpacing.md, vertical = HorizonSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Column(
                Modifier.padding(HorizonSpacing.md),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
            ) {
                IconTile(icon)
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Import, repair and removal controls, shown when no install is running. */
@Composable
private fun InstallCard(install: Install, actions: LauncherActions, modifier: Modifier) {
    HorizonCard(modifier = modifier, tonal = false) {
        if (!install.installed) {
            ImportOptions(install, actions)
        } else {
            InstalledDetails(install, actions)
        }
    }
}

@Composable
private fun ImportOptions(install: Install, actions: LauncherActions) {
    Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
        Text(
            stringResource(R.string.play_import_explainer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
            OutlinedButton(
                onClick = actions.importFolder,
                modifier = Modifier.weight(1f).heightIn(min = HorizonSizes.touch),
                contentPadding = PaddingValues(horizontal = HorizonSpacing.sm),
            ) {
                Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.play_import_folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = actions.importZip,
                modifier = Modifier.weight(1f).heightIn(min = HorizonSizes.touch),
                contentPadding = PaddingValues(horizontal = HorizonSpacing.sm),
            ) {
                Icon(Icons.Rounded.Archive, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.play_import_zip), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (install.freeBytes > 0) {
            Text(
                stringResource(R.string.play_free_space, formatBytes(install.freeBytes)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun InstalledDetails(install: Install, actions: LauncherActions) {
    val source = if (install.source == "downloaded" || install.source.isBlank()) {
        stringResource(R.string.play_source_downloaded)
    } else {
        stringResource(R.string.play_source_imported, install.source)
    }
    Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
        Text(
            "$source · ${formatBytes(install.sizeBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (install.filesMissing > 0) {
            Text(
                pluralStringResource(
                    R.plurals.play_files_missing,
                    install.filesMissing.toInt(),
                    install.filesMissing,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xs)) {
            TextButton(onClick = actions.repairInstallation) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.play_repair_files), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = actions.removeInstallation) {
                Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.play_remove_resources), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GiB", bytes.toDouble() / (1L shl 30))
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MiB", bytes.toDouble() / (1L shl 20))
    else -> "$bytes B"
}

@Composable
fun RemoveInstallationDialog(install: Install, onDismiss: () -> Unit) {
    val error = remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DeleteOutline, null) },
        title = { Text(stringResource(R.string.play_remove_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                Text(stringResource(R.string.play_remove_body, formatBytes(install.sizeBytes)))
                error.value?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val reply = act("remove_installation")
                    if (reply.error == null) onDismiss() else error.value = reply.error
                },
            ) { Text(stringResource(R.string.play_remove_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.launcher_cancel)) } },
    )
}

@Composable
private fun ErrorCard(message: String) {
    Surface(
        shape = HorizonShapeTokens.media,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth().padding(top = HorizonSpacing.md),
    ) {
        Row(
            Modifier.padding(start = HorizonSpacing.lg, top = HorizonSpacing.sm, bottom = HorizonSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(
                message,
                modifier = Modifier.weight(1f).padding(horizontal = HorizonSpacing.md),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { act("dismiss_error") }) {
                Icon(
                    Icons.Rounded.Close,
                    stringResource(R.string.launcher_dismiss),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun StageRow(label: String, done: Boolean, current: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
        Icon(
            if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done || current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(18.dp),
        )
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NumberedStep(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(26.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    number.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun VersionCard(state: Snapshot, onClick: () -> Unit, modifier: Modifier) {
    HorizonCard(modifier = modifier, onClick = onClick, tonal = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                Icons.Rounded.Layers,
                shape = MaterialShapes.Pill.toShape(),
            )
            Column(Modifier.padding(start = HorizonSpacing.md).weight(1f)) {
                Text("Minecraft 26.4.1", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${state.config.profileName}  ·  ${state.config.renderScale}%  ·  ${state.config.input}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Which action the pinned card offers; progress updates never change it. */
private enum class PlayAction { Installing, Play, Retry, Download }

/** Primary action: a large filled button, or the live progress state while installing. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayActionCard(
    state: Snapshot,
    onPlay: () -> Unit,
    short: Boolean,
    modifier: Modifier,
) {
    val install = state.install
    val reduced = LocalReducedMotion.current
    val action = when {
        install.installing -> PlayAction.Installing
        install.installed -> PlayAction.Play
        state.error != null -> PlayAction.Retry
        else -> PlayAction.Download
    }
    // Only the variant fades; the progress text inside the installing row updates in place.
    AnimatedContent(
        targetState = action,
        transitionSpec = {
            fadeIn(tween(if (reduced) 100 else HorizonMotion.ShortIn)) togetherWith
                fadeOut(tween(if (reduced) 90 else HorizonMotion.ShortOut))
        },
        modifier = modifier,
        label = "play-action",
    ) { variant ->
        if (variant == PlayAction.Installing) {
            // The hero carries the detailed progress; this pinned card stays one line.
            Surface(
                shape = HorizonShapeTokens.panel,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(HorizonSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
                ) {
                    LoadingIndicator(Modifier.size(if (short) 28.dp else 32.dp))
                    Text(
                        stringResource(
                            R.string.play_installing_line,
                            install.stage,
                            (install.overall * 100).toInt(),
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Button(
                onClick = onPlay,
                modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.heroAction),
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = HorizonSpacing.xl),
            ) {
                Icon(
                    when (variant) {
                        PlayAction.Play -> Icons.Rounded.PlayArrow
                        PlayAction.Retry -> Icons.Rounded.Refresh
                        else -> Icons.Rounded.Download
                    },
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(HorizonSpacing.sm))
                Text(
                    when (variant) {
                        PlayAction.Play -> stringResource(R.string.play_action_play)
                        PlayAction.Retry -> stringResource(R.string.play_action_retry)
                        else -> stringResource(R.string.play_action_download)
                    },
                    style = if (variant == PlayAction.Play) {
                        MaterialTheme.typography.headlineSmall
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
