package dev.horizon.android.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.horizon.android.R
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

/** The request lambda and whether the last attempt failed to open settings. */
private class StorageGrant(val request: () -> Unit, val error: Boolean)

/** Backups are named Horizon-Android-backup-<epochMillis>; the suffix is their creation time. */
private const val BACKUP_NAME_PREFIX = "Horizon-Android-backup-"

/**
 * The shared all-files-access flow used by the storage dialog and the first-run
 * prompt: on Android 11+ it sends the user to the system page for this app;
 * coming back with the access granted starts [onGranted]. Android 9 and 10 ask
 * for the legacy storage permission instead.
 */
@Composable
private fun rememberStorageGrant(onGranted: () -> Unit): StorageGrant {
    val context = LocalContext.current
    var awaitingGrant by rememberSaveable { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onGranted()
        awaitingGrant = false
    }
    // Coming back from the system's all-files-access page: if it was granted,
    // start the move without making the user hunt for the button again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (awaitingGrant && hasAllFilesAccess(context)) {
            awaitingGrant = false
            onGranted()
        }
    }
    var grantError by remember { mutableStateOf(false) }
    val request = {
        awaitingGrant = true
        grantError = false
        if (Build.VERSION.SDK_INT >= 30) {
            // openAllFilesSettings falls back to the app list on OEM skins without the page.
            if (!openAllFilesSettings(context)) {
                grantError = true
                awaitingGrant = false
            }
        } else {
            requestPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
    return StorageGrant(request, grantError)
}

/**
 * Game files location: shared storage is the only mode. The dialog reports the
 * one folder, offers the one-way private-to-shared move (still needed for old
 * installs) and can re-create a missing folder. There is no SAF chooser.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StorageDialog(storage: StorageState, onDismiss: () -> Unit) {
    val sharedDir = remember { sharedStorageDir() }
    val context = LocalContext.current
    val appDir = remember(context) { context.filesDir.absolutePath }
    var conflict by remember { mutableStateOf(false) }
    // A failed restore or adopt stays in the dialog instead of closing it.
    var actionError by remember { mutableStateOf<String?>(null) }
    val grant = rememberStorageGrant(onGranted = {
        // The normal move reports the "folder already exists" case immediately;
        // only then do we offer the explicit back-up-and-use flow.
        conflict = act("storage_migrate", sharedDir.absolutePath).error?.contains("already exists") == true
    })
    var backups by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        val reply = act("storage_backups", sharedDir.absolutePath)
        backups = (reply.ok as? JSONArray)?.let { array ->
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { name -> name.isNotBlank() } }
        } ?: emptyList()
    }
    val state = storage.state
    val reducedMotion = LocalReducedMotion.current
    val backupDateFormat = remember {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.storage_dialog_title), fontWeight = FontWeight.Bold) },
        text = {
            // The body can hold many backups plus the action buttons; scroll it.
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            ) {
                if (state == "moving") {
                    Text(stringResource(R.string.storage_dialog_moving))
                    val fraction = if (storage.total > 0) (storage.done.toFloat() / storage.total) else null
                    if (fraction != null) {
                        // The bridge reads DONE and TOTAL separately, so a race can overshoot.
                        val shown = fraction.coerceIn(0f, 1f)
                        LinearWavyProgressIndicator(
                            progress = { shown },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            stringResource(R.string.storage_dialog_moving_percent, (shown * 100).toInt()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    }
                } else {
                    // Private installs live in app storage; only a shared install is visible to file managers.
                    val recorded = storage.dir ?: if (state == "private") appDir else sharedDir.absolutePath
                    Text(
                        stringResource(
                            if (state == "private") R.string.storage_app_storage else R.string.storage_shared_storage,
                        ),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(
                            if (state == "private") R.string.storage_app_storage_detail
                            else R.string.storage_dialog_shared_detail,
                            recorded,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state == "missing") {
                        Text(
                            stringResource(R.string.storage_dialog_missing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    AnimatedVisibility(
                        visible = conflict,
                        enter = fadeIn(tween(if (reducedMotion) 100 else HorizonMotion.ShortIn)),
                        exit = fadeOut(tween(if (reducedMotion) 90 else HorizonMotion.ShortOut)),
                    ) {
                        Text(
                            stringResource(R.string.storage_conflict_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        stringResource(R.string.storage_dialog_private_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // Only when the flow will actually open the all-files page (Android 11+).
                    if (state == "private" && Build.VERSION.SDK_INT >= 30 && !hasAllFilesAccess(context)) {
                        Text(
                            stringResource(R.string.storage_dialog_access_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    AnimatedVisibility(
                        visible = grant.error,
                        enter = fadeIn(tween(if (reducedMotion) 100 else HorizonMotion.ShortIn)),
                        exit = fadeOut(tween(if (reducedMotion) 90 else HorizonMotion.ShortOut)),
                    ) {
                        Text(
                            stringResource(R.string.storage_dialog_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    actionError?.let { message ->
                        Text(
                            message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (backups.isNotEmpty()) {
                        Text(
                            stringResource(R.string.storage_backups),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.storage_restore_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Newest first; the bridge keeps its own order.
                        backups.asReversed().forEach { name ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                            ) {
                                val backupMillis = if (name.startsWith(BACKUP_NAME_PREFIX)) {
                                    name.removePrefix(BACKUP_NAME_PREFIX).toLongOrNull()
                                } else {
                                    null
                                }
                                Column(Modifier.weight(1f)) {
                                    if (backupMillis != null) {
                                        Text(
                                            backupDateFormat.format(Date(backupMillis)),
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    } else {
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        val reply = act("storage_restore_backup", name)
                                        if (reply.error == null) onDismiss() else actionError = reply.error
                                    },
                                    modifier = Modifier.heightIn(min = HorizonSizes.touch),
                                ) { Text(stringResource(R.string.storage_restore)) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                "private" -> Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xs)) {
                    if (conflict) {
                        Button(onClick = {
                            val reply = act("storage_adopt_with_backup", sharedDir.absolutePath)
                            if (reply.error == null) onDismiss() else actionError = reply.error
                        }) {
                            Text(stringResource(R.string.storage_backup_and_use))
                        }
                    }
                    FilledTonalButton(onClick = grant.request) {
                        Text(stringResource(R.string.storage_dialog_move))
                    }
                }
                "missing" -> OutlinedButton(onClick = { act("storage_recreate") }) {
                    Text(stringResource(R.string.storage_dialog_recreate))
                }
                else -> {}
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.storage_dialog_close)) } },
    )
}

/**
 * One-shot offer shown on launch while the game files are still in app
 * storage: move to the shared folder once the user grants the access Android
 * shows. "Not now" records the choice and keeps the SAF mode fully working;
 * it never shows again after either button.
 */
@Composable
fun StoragePromptDialog(onDismiss: () -> Unit) {
    val sharedDir = remember { sharedStorageDir() }
    // A failed move (for example an existing folder) stays visible instead of vanishing.
    var migrateError by remember { mutableStateOf<String?>(null) }
    val grant = rememberStorageGrant(onGranted = {
        act("storage_prompt_done")
        migrateError = act("storage_migrate", sharedDir.absolutePath).error
    })
    val reducedMotion = LocalReducedMotion.current
    AlertDialog(
        onDismissRequest = {
            act("storage_prompt_done")
            onDismiss()
        },
        icon = {
            Surface(
                shape = HorizonShapeTokens.media,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(HorizonSizes.iconTile),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
        },
        title = { Text(stringResource(R.string.storage_prompt_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                Text(stringResource(R.string.storage_prompt_body, sharedDir.absolutePath))
                Text(
                    stringResource(R.string.storage_prompt_move_back),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AnimatedVisibility(
                    visible = grant.error,
                    enter = fadeIn(tween(if (reducedMotion) 100 else HorizonMotion.ShortIn)),
                    exit = fadeOut(tween(if (reducedMotion) 90 else HorizonMotion.ShortOut)),
                ) {
                    Text(
                        stringResource(R.string.gate_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                migrateError?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = grant.request) { Text(stringResource(R.string.storage_prompt_grant)) }
        },
        dismissButton = {
            TextButton(onClick = {
                act("storage_prompt_done")
                onDismiss()
            }) { Text(stringResource(R.string.storage_prompt_not_now)) }
        },
    )
}
