package dev.horizon.android.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.horizon.android.R

/**
 * The native-mods section of the Mods page. A `.hmod` may carry content only,
 * or content plus native source-only Rust (legacy `.hnmod` carried native only).
 * Native mod building is not supported on Android: there is no upstream Android
 * SDK slice to rebuild the game. Native mods use the `mod_api` SDK and `.hmod`
 * packages on supported hosts. Bundles imported here are source-only on Android:
 * nothing is compiled or executed on this device.
 */
@Composable
fun NativeModsSection(native: NativeMods, actions: LauncherActions) {
    var rejectedDismissed by remember { mutableStateOf(false) }
    var detailsMod by remember { mutableStateOf<NativeMod?>(null) }
    var removeMod by remember { mutableStateOf<NativeMod?>(null) }

    val current = native.current
    val reduced = LocalReducedMotion.current
    // Keep the last rejected mod so the banner's exit fade has content to draw.
    val shownRejected = remember { mutableStateOf<NativeCurrent?>(null) }
    LaunchedEffect(current, rejectedDismissed) {
        current?.takeIf { it.rejected && !rejectedDismissed }?.let { shownRejected.value = it }
    }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.mods_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(onClick = actions.importNative) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.mods_import))
                }
            }
            AnimatedVisibility(
                visible = current?.rejected == true && !rejectedDismissed,
                enter = fadeIn(tween(if (reduced) 100 else HorizonMotion.ShortIn)),
                exit = fadeOut(tween(if (reduced) 90 else HorizonMotion.ShortOut)),
            ) {
                shownRejected.value?.let {
                    val reason = it.rejectReason?.takeIf { text -> text.isNotBlank() }
                    HorizonErrorBanner(
                        message = reason ?: stringResource(R.string.mods_rejected_default),
                        dismiss = { rejectedDismissed = true },
                    )
                }
            }
            if (native.mods.isEmpty()) {
                Text(
                    stringResource(R.string.mods_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    native.mods.forEach { mod ->
                        val state = stateText(mod)
                        val supporting = "${mod.version} · ${formatSize(mod.size)} · $state"
                        HorizonListRow(
                            title = mod.name,
                            supporting = supporting,
                            trailing = {
                                IconButton(onClick = { removeMod = mod }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        stringResource(R.string.mods_remove),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            },
                            onClick = { detailsMod = mod },
                        )
                    }
                }
            }
        }
    }
    detailsMod?.let { mod ->
        AlertDialog(
            onDismissRequest = { detailsMod = null },
            title = { Text(stringResource(R.string.mods_details_title)) },
            text = {
                Text(
                    stringResource(R.string.mods_details_body, mod.id, mod.version),
                )
            },
            confirmButton = {
                TextButton(onClick = { detailsMod = null }) { Text(stringResource(R.string.mods_close)) }
            },
            dismissButton = {
                TextButton(onClick = { removeMod = mod; detailsMod = null }) {
                    Text(stringResource(R.string.mods_remove), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
    removeMod?.let { mod ->
        var removeError by remember(mod) { mutableStateOf<String?>(null) }
        HorizonConfirmDialog(
            title = stringResource(R.string.mods_remove_title),
            body = stringResource(R.string.mods_remove_body, mod.name) +
                (removeError?.let { "\n\n$it" } ?: ""),
            confirmLabel = stringResource(R.string.mods_remove),
            dismissLabel = stringResource(R.string.mods_cancel),
            destructive = true,
            onConfirm = {
                val reply = act("native_remove", mod.id)
                if (reply.error == null) removeMod = null else removeError = reply.error
            },
            onDismiss = { removeMod = null },
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MiB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f KiB".format(bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun stateText(mod: NativeMod): String = stringResource(
    when {
        mod.state == "rejected" -> R.string.mods_state_rejected
        mod.state == "invalid" -> R.string.mods_state_invalid
        mod.state == "selected" -> R.string.mods_state_selected
        else -> R.string.mods_state_imported
    },
)
