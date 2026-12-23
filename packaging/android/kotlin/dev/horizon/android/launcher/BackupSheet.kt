package dev.horizon.android.launcher

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.horizon.android.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Copies a locally created archive into a folder the user picked through SAF. */
private fun copyArchiveToTree(context: Context, tree: Uri, source: File): String? {
    return try {
        val document = DocumentsContract.createDocument(
            context.contentResolver,
            tree,
            "application/gzip",
            source.name,
        ) ?: return context.getString(R.string.backup_archive_create_failed)
        context.contentResolver.openOutputStream(document)?.use { output ->
            source.inputStream().use { input -> input.copyTo(output) }
        } ?: return context.getString(R.string.backup_archive_write_failed)
        null
    } catch (error: Exception) {
        error.message ?: context.getString(R.string.backup_archive_save_failed)
    }
}

/** Selective backup and restore of player files, driven by the Rust backup store. */
@Composable
fun BackupSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // C18: the chosen categories are user-entered state and survive configuration changes.
    var selected by rememberSaveable {
        mutableStateOf(setOf("instances", "controls", "launcher", "screenshots", "reports"))
    }
    var labels by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var archives by remember { mutableStateOf<List<String>>(emptyList()) }
    var pending by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var replace by rememberSaveable { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<String?>(null) }
    // D29: archive creation and restore are blocking bridge calls; one flag disables the actions
    // and shows the loading row while one runs.
    var busy by remember { mutableStateOf(false) }
    val reduced = LocalReducedMotion.current

    fun reload() {
        val reply = act("backup_list")
        archives = (reply.ok as? JSONArray)?.let { array ->
            List(array.length()) { index -> array.getString(index) }
        }.orEmpty()
    }

    LaunchedEffect(Unit) {
        val reply = act("backup_categories")
        labels = (reply.ok as? JSONArray)?.let { array ->
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                item.optString("id") to item.optString("label")
            }
        }.orEmpty()
        reload()
    }

    /**
     * Runs a blocking bridge action on the main thread, after letting the busy state draw once.
     * The bridge's controller is thread-local, so the action must not move to another dispatcher.
     */
    fun runBusy(block: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            yield()
            try {
                block()
            } finally {
                busy = false
            }
        }
    }

    val saveDirectory = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val archive = pending
        pending = null
        if (archive == null) {
            reload()
            return@rememberLauncherForActivityResult
        }
        if (uri == null) {
            // L15: the archive exists even though the picker was cancelled; say where it is.
            status = context.getString(R.string.backup_kept_at, archive.absolutePath)
            error = null
            reload()
            return@rememberLauncherForActivityResult
        }
        runBusy {
            error = copyArchiveToTree(context, uri, archive)
            status = if (error == null) context.getString(R.string.backup_copied) else null
            reload()
        }
    }
    val restoreFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runBusy {
            val staged = File(context.cacheDir, "restore-${System.currentTimeMillis()}.tar.gz")
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    staged.outputStream().use { input.copyTo(it) }
                } ?: throw IllegalStateException(context.getString(R.string.backup_read_failed))
                val request = JSONObject()
                    .put("path", staged.absolutePath)
                    .put("replace", replace)
                val reply = act("backup_restore_file", request.toString())
                // L14: a failed restore must not also claim it finished.
                if (reply.error != null) {
                    error = reply.error
                    status = null
                } else {
                    error = null
                    status = (reply.ok as? String) ?: context.getString(R.string.backup_restore_finished)
                }
                reload()
            } catch (caught: Exception) {
                error = caught.message ?: context.getString(R.string.backup_restore_failed)
                status = null
            } finally {
                staged.delete()
            }
        }
    }

    HorizonSheet(
        title = stringResource(R.string.backup_title),
        subtitle = stringResource(R.string.backup_subtitle),
        onDismiss = onDismiss,
    ) {
        itemsIndexed(labels, key = { _, item -> item.first }) { index, (id, label) ->
            val checked = id in selected
            // L16: the row owns the toggle with checkbox semantics; the box only draws the state.
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(if (reduced) Modifier else Modifier.animateItem())
                    .toggleable(
                        value = checked,
                        role = Role.Checkbox,
                        onValueChange = {
                            selected = if (id in selected) selected - id else selected + id
                        },
                    ),
            ) {
                HorizonListRow(
                    leading = { Checkbox(checked = checked, onCheckedChange = null) },
                    title = label,
                    shape = connectedShape(index, labels.size, outer = 20),
                )
            }
        }
        if (busy) {
            item(key = "busy") {
                HorizonLoading(label = stringResource(R.string.backup_busy))
            }
        }
        item(key = "create") {
            Button(
                onClick = {
                    error = null
                    status = null
                    runBusy {
                        val reply = act(
                            "backup_create",
                            JSONObject(selected.associateWith { true }).toString(),
                        )
                        error = reply.error
                        val path = reply.ok as? String
                        if (reply.error == null && path != null) {
                            pending = File(path)
                            saveDirectory.launch(null)
                        }
                    }
                },
                enabled = !busy && selected.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(top = HorizonSpacing.sm).heightIn(min = HorizonSizes.touch),
            ) {
                Text(stringResource(R.string.backup_create))
            }
        }
        item(key = "restore-controls") {
            Surface(
                shape = HorizonShapeTokens.nested,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(vertical = HorizonSpacing.xs)) {
                    HorizonSwitchRow(
                        title = stringResource(R.string.backup_overwrite),
                        checked = replace,
                        onCheckedChange = { replace = it },
                    )
                    OutlinedButton(
                        onClick = { restoreFile.launch(arrayOf("*/*")) },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = HorizonSpacing.lg)
                            .heightIn(min = HorizonSizes.touch),
                    ) {
                        Text(stringResource(R.string.backup_restore_file))
                    }
                }
            }
        }
        itemsIndexed(archives, key = { _, name -> name }) { index, name ->
            Box(if (reduced) Modifier else Modifier.animateItem()) {
                HorizonListRow(
                    title = name,
                    trailing = {
                        TextButton(enabled = !busy, onClick = { confirming = name }) {
                            Text(stringResource(R.string.backup_restore))
                        }
                    },
                    shape = connectedShape(index, archives.size, outer = 20),
                )
            }
        }
        item(key = "notices") {
            Column(
                Modifier.padding(top = HorizonSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xs),
            ) {
                val shownStatus = rememberFadingText(status)
                AnimatedVisibility(
                    visible = status != null,
                    enter = noticeEnter(reduced),
                    exit = noticeExit(reduced),
                ) {
                    Text(
                        shownStatus.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val shownError = rememberFadingText(error)
                AnimatedVisibility(
                    visible = error != null,
                    enter = noticeEnter(reduced),
                    exit = noticeExit(reduced),
                ) {
                    HorizonErrorBanner(message = shownError.orEmpty())
                }
            }
        }
    }

    confirming?.let { name ->
        HorizonConfirmDialog(
            title = stringResource(R.string.backup_restore_title, name),
            body = if (replace) {
                stringResource(R.string.backup_restore_overwrite_body)
            } else {
                stringResource(R.string.backup_restore_keep_body)
            },
            confirmLabel = stringResource(R.string.backup_restore),
            dismissLabel = stringResource(R.string.backup_cancel),
            destructive = replace,
            onConfirm = {
                confirming = null
                runBusy {
                    val reply = act(
                        "backup_restore",
                        JSONObject().put("name", name).put("replace", replace).toString(),
                    )
                    if (reply.error != null) {
                        error = reply.error
                        status = null
                    } else {
                        error = null
                        status = (reply.ok as? String) ?: context.getString(R.string.backup_restore_finished)
                    }
                    reload()
                }
            },
            onDismiss = { confirming = null },
        )
    }
}
