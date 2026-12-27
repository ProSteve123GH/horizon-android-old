package dev.horizon.android.launcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** An instance action waiting for its dialog: create, rename or delete. */
private sealed interface InstanceEdit {
    data object Create : InstanceEdit
    data class Rename(val instance: Profile) : InstanceEdit
    data class Delete(val instance: Profile) : InstanceEdit
}

/** One counted part of an instance's contents, e.g. "2 worlds", or null for none. */
@Composable
private fun contentsPart(n: Int, one: Int, many: Int): String? = when (n) {
    0 -> null
    1 -> stringResource(one, n)
    else -> stringResource(many, n)
}

/** What an instance holds, for telling instances apart at a glance. */
@Composable
private fun Profile.contents(): String {
    return listOfNotNull(
        contentsPart(worlds, R.string.profiles_world_one, R.string.profiles_world_many),
        contentsPart(mods, R.string.profiles_mod_one, R.string.profiles_mod_many),
        contentsPart(packs, R.string.profiles_pack_one, R.string.profiles_pack_many),
        contentsPart(shaders, R.string.profiles_shader_one, R.string.profiles_shader_many),
    ).joinToString("  ·  ").ifEmpty { stringResource(R.string.profiles_contents_empty) }
}

private fun sizeLabel(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value >= 100) {
        "${value.toInt()} ${units[unit]}"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unit])
    }
}

@Composable
internal fun playedLabel(seconds: Long?): String {
    if (seconds == null) return stringResource(R.string.profiles_played_never)
    val age = ((System.currentTimeMillis() / 1000) - seconds).coerceAtLeast(0)
    return when {
        age < 60 -> stringResource(R.string.profiles_played_just_now)
        age < 3600 -> stringResource(R.string.profiles_played_minutes, age / 60)
        age < 86_400 -> stringResource(R.string.profiles_played_hours, age / 3600)
        age < 86_400 * 30 -> stringResource(R.string.profiles_played_days, age / 86_400)
        else -> stringResource(
            R.string.profiles_played_date,
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(seconds * 1000)),
        )
    }
}

/**
 * The instance list plus the bridge's error. Model.kt's `Profile.load()` drops the reply's error,
 * so the sheet parses the same payload here and can show a failed load.
 */
private data class ProfileListState(val profiles: List<Profile>, val error: String?) {
    companion object {
        fun load(): ProfileListState {
            val reply = act("profiles")
            val root = reply.ok as? JSONArray
            return ProfileListState(
                profiles = root?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        array.optJSONObject(index)?.let { item ->
                            Profile(
                                id = item.optInt("id"),
                                name = item.optString("name"),
                                active = item.optBoolean("active"),
                                deletable = item.optBoolean("deletable"),
                                missing = item.optBoolean("missing"),
                                minecraft = item.optString("minecraft"),
                                lastPlayed = if (item.isNull("last_played")) null else item.optLong("last_played"),
                                sizeBytes = item.optLong("size_bytes"),
                                worlds = item.optInt("worlds"),
                                mods = item.optInt("mods"),
                                packs = item.optInt("packs"),
                                shaders = item.optInt("shaders"),
                            )
                        }
                    }
                }.orEmpty(),
                error = reply.error,
            )
        }
    }
}

@Composable
fun InstancesSheet(onDismiss: () -> Unit, onPlay: () -> Unit) {
    val context = LocalContext.current
    // L5: the bridge call and its JSON parse run after composition, not inside remember.
    var list by remember { mutableStateOf<ProfileListState?>(null) }
    var edit by remember { mutableStateOf<InstanceEdit?>(null) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val landscape = isLandscape()
    val reduced = LocalReducedMotion.current

    fun reload() {
        list = ProfileListState.load()
    }

    LaunchedEffect(Unit) { reload() }

    /** Runs an action, keeps the backend's error, and reloads the list. */
    fun applyReply(reply: Reply, success: String? = null) {
        error = reply.error
        notice = if (reply.error == null) success else null
        reload()
    }

    fun launch(instance: Profile) {
        val reply = act("profile_launch", instance.id.toString())
        if (reply.error != null) {
            applyReply(reply)
            return
        }
        val started = (reply.ok as? JSONObject)?.optBoolean("launch") == true
        reload()
        if (started) {
            onDismiss()
            onPlay()
            return
        }
        // L17: an install that just started also answers launch=false. Use the native status
        // when it has one; otherwise say something neutral and reveal Play.
        val status = launchPendingStatus()
        notice = status.ifBlank { context.getString(R.string.profiles_preparing) }
        if (status.isBlank()) onDismiss()
    }

    HorizonSheet(
        title = stringResource(R.string.profiles_title),
        subtitle = stringResource(R.string.profiles_subtitle),
        headerAction = {
            PrimaryAction(
                label = stringResource(R.string.profiles_new),
                icon = Icons.Rounded.Add,
                onClick = {
                    error = null
                    notice = null
                    dialogError = null
                    edit = InstanceEdit.Create
                },
            )
        },
        onDismiss = onDismiss,
    ) {
        val current = list
        if (current == null) {
            item(key = "loading") { HorizonLoading(label = stringResource(R.string.profiles_loading)) }
        } else {
            val message = error ?: current.error
            item(key = "error") {
                val shown = rememberFadingText(message)
                AnimatedVisibility(
                    visible = message != null,
                    enter = noticeEnter(reduced),
                    exit = noticeExit(reduced),
                ) {
                    HorizonErrorBanner(
                        message = shown.orEmpty(),
                        retry = { error = null; reload() },
                        dismiss = {
                            error = null
                            list = current.copy(error = null)
                        },
                    )
                }
            }
            item(key = "notice") {
                val shown = rememberFadingText(notice)
                AnimatedVisibility(
                    visible = notice != null,
                    enter = noticeEnter(reduced),
                    exit = noticeExit(reduced),
                ) {
                    Text(
                        shown.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = HorizonSpacing.xs),
                    )
                }
            }
            val columns = if (landscape) 2 else 1
            itemsIndexed(current.profiles.chunked(columns), key = { _, row -> row.first().id }) { rowIndex, row ->
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (reduced) Modifier else Modifier.animateItem())
                        .padding(bottom = if (columns == 2) HorizonSpacing.sm else 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                ) {
                    row.forEachIndexed { column, instance ->
                        val index = rowIndex * columns + column
                        Box(Modifier.weight(1f)) {
                            InstanceRow(
                                instance = instance,
                                shape = if (columns == 2) {
                                    HorizonShapeTokens.panel
                                } else {
                                    connectedShape(index, current.profiles.size, outer = 20)
                                },
                                onSelect = {
                                    if (!instance.active) {
                                        applyReply(act("choose", "profile=${instance.id}"))
                                    }
                                },
                                onPlay = { launch(instance) },
                                onRename = {
                                    error = null
                                    notice = null
                                    dialogError = null
                                    edit = InstanceEdit.Rename(instance)
                                },
                                onDuplicate = {
                                    applyReply(
                                        act("profile_duplicate", instance.id.toString()),
                                        success = context.getString(R.string.profiles_duplicated, instance.name),
                                    )
                                },
                                onDelete = {
                                    error = null
                                    notice = null
                                    edit = InstanceEdit.Delete(instance)
                                },
                            )
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }

    when (val e = edit) {
        InstanceEdit.Create -> NameDialog(
            title = stringResource(R.string.profiles_create_title),
            initial = "",
            confirm = stringResource(R.string.profiles_create),
            errorProvider = { dialogError },
            onDismiss = {
                edit = null
                dialogError = null
            },
        ) { name ->
            val reply = act("profile_create", name)
            dialogError = reply.error
            if (reply.error == null) {
                error = null
                notice = context.getString(R.string.profiles_created, name)
                reload()
            }
        }
        is InstanceEdit.Rename -> NameDialog(
            title = stringResource(R.string.profiles_rename_title),
            initial = e.instance.name,
            confirm = stringResource(R.string.profiles_save),
            errorProvider = { dialogError },
            onDismiss = {
                edit = null
                dialogError = null
            },
        ) { name ->
            val reply = act("profile_rename", "${e.instance.id}=$name")
            dialogError = reply.error
            if (reply.error == null) {
                error = null
                notice = context.getString(R.string.profiles_renamed, name)
                reload()
            }
        }
        is InstanceEdit.Delete -> HorizonConfirmDialog(
            title = stringResource(R.string.profiles_delete_title, e.instance.name),
            body = stringResource(
                R.string.profiles_delete_body,
                e.instance.contents().lowercase(),
                sizeLabel(e.instance.sizeBytes),
            ),
            confirmLabel = stringResource(R.string.profiles_delete),
            dismissLabel = stringResource(R.string.profiles_cancel),
            destructive = true,
            onConfirm = {
                val reply = act("profile_delete", e.instance.id.toString())
                edit = null
                if (reply.error != null) {
                    error = reply.error
                    notice = null
                } else {
                    error = null
                    notice = context.getString(R.string.profiles_deleted, e.instance.name)
                }
                reload()
            },
            onDismiss = { edit = null },
        )
        null -> {}
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InstanceRow(
    instance: Profile,
    shape: Shape,
    onSelect: () -> Unit,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val detail = buildList {
        if (instance.active) add(stringResource(R.string.profiles_in_use))
        instance.minecraft.takeIf { it.isNotBlank() }?.let {
            add(stringResource(R.string.profiles_minecraft, it))
        }
        add(sizeLabel(instance.sizeBytes))
    }.joinToString("  ·  ")
    val holding = if (instance.missing) {
        stringResource(R.string.profiles_folder_missing) + "  ·  " + instance.contents()
    } else {
        instance.contents() + "  ·  " + playedLabel(instance.lastPlayed)
    }
    HorizonListRow(
        leading = {
            Surface(
                modifier = Modifier.size(HorizonSizes.iconTile),
                shape = if (instance.active) MaterialShapes.Cookie9Sided.toShape() else MaterialShapes.Circle.toShape(),
                color = if (instance.active) colors.primaryContainer else colors.secondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (instance.active) {
                        Icon(Icons.Rounded.Check, null, tint = colors.onPrimaryContainer)
                    } else {
                        Text(
                            instance.name.firstOrNull()?.uppercase() ?: "?",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onSecondaryContainer,
                        )
                    }
                }
            }
        },
        title = instance.name,
        supporting = "$detail\n$holding",
        trailing = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.profiles_more, instance.name))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.profiles_play)) },
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                        enabled = !instance.missing,
                        onClick = { menu = false; onPlay() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.profiles_rename)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                        onClick = { menu = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.profiles_duplicate)) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                        enabled = !instance.missing,
                        onClick = { menu = false; onDuplicate() },
                    )
                    // The default instance is the app's home folder; the active one is in use.
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(stringResource(R.string.profiles_delete))
                                if (!instance.deletable) {
                                    Text(
                                        if (instance.id == 0) {
                                            stringResource(R.string.profiles_default_instance)
                                        } else {
                                            stringResource(R.string.profiles_switch_first)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        enabled = instance.deletable,
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        },
        shape = shape,
        onClick = onSelect,
    )
}

/**
 * Name entry for instances, worlds, layout profiles and performance presets.
 * [errorProvider] is read after [onSave] so a failed save keeps the dialog open with its error.
 */
@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    maxLength: Int = 32,
    errorProvider: () -> String? = { null },
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    // C18: the typed name is user-entered state and survives configuration changes.
    var name by rememberSaveable { mutableStateOf(initial) }
    var failure by remember { mutableStateOf<String?>(null) }
    val save = {
        onSave(name.trim())
        val error = errorProvider()
        failure = error
        if (error == null) onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        if (it.length <= maxLength) {
                            name = it
                            failure = null
                        }
                    },
                    label = { Text(stringResource(R.string.profiles_name)) },
                    placeholder = { Text(stringResource(R.string.profiles_name_placeholder)) },
                    supportingText = { Text(stringResource(R.string.profiles_name_count, name.length, maxLength)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                failure?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { Button(onClick = save, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.profiles_cancel)) }
        },
    )
}
