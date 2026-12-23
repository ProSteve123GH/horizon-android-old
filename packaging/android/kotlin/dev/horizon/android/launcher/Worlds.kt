package dev.horizon.android.launcher

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import org.json.JSONObject

/** A world action waiting for its dialog. */
private sealed interface WorldEdit {
    data class Rename(val world: World) : WorldEdit
    data class Delete(val world: World) : WorldEdit
}

/** The metadata line under a world's name; never invents what the folder lacks. */
@Composable
private fun worldDetail(world: World): String {
    if (!world.metadata) return stringResource(R.string.worlds_no_metadata)
    val parts = mutableListOf(world.mode)
    world.version?.takeIf { it.isNotBlank() }?.let(parts::add)
    parts += playedLabel(world.lastPlayed)
    if (world.inUse) parts += stringResource(R.string.worlds_in_use)
    return parts.joinToString("  ·  ")
}

@Composable
fun WorldsSheet(onDismiss: () -> Unit, onPlay: () -> Unit) {
    val context = LocalContext.current
    // L5: the bridge call and its JSON parse run after composition, not inside remember.
    var state by remember { mutableStateOf<Worlds?>(null) }
    var edit by remember { mutableStateOf<WorldEdit?>(null) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val landscape = isLandscape()
    val reduced = LocalReducedMotion.current

    fun reload() {
        state = Worlds.load()
    }

    LaunchedEffect(Unit) { reload() }

    /** Runs an action, keeps the backend's error, and reloads the list. */
    fun applyReply(reply: Reply, success: String? = null) {
        error = reply.error
        notice = if (reply.error == null) success else null
        reload()
    }

    fun launch(world: World) {
        val reply = act("world_launch", world.folder)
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
        notice = status.ifBlank { context.getString(R.string.worlds_preparing) }
        if (status.isBlank()) onDismiss()
    }

    HorizonSheet(
        title = stringResource(R.string.worlds_title),
        subtitle = if (state?.instance.isNullOrBlank()) {
            stringResource(R.string.worlds_subtitle)
        } else {
            stringResource(R.string.worlds_subtitle_instance, state?.instance.orEmpty())
        },
        headerAction = {
            IconButton(onClick = { error = null; notice = null; reload() }) {
                Icon(Icons.Rounded.Refresh, stringResource(R.string.worlds_refresh))
            }
        },
        onDismiss = onDismiss,
    ) {
        val current = state
        if (current == null) {
            item(key = "loading") { HorizonLoading(label = stringResource(R.string.worlds_loading)) }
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
                            state = current.copy(error = null)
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
            if (current.worlds.isEmpty()) {
                item(key = "empty") {
                    HorizonEmptyState(
                        icon = Icons.Rounded.Public,
                        title = stringResource(R.string.worlds_empty_title),
                        body = stringResource(R.string.worlds_empty_body),
                    )
                }
            } else {
                // Sideways, worlds pair up in two columns, as the old grid did.
                val columns = if (landscape) 2 else 1
                itemsIndexed(
                    current.worlds.chunked(columns),
                    key = { _, row -> "world:" + row.first().folder },
                ) { rowIndex, row ->
                    Row(
                        Modifier.fillMaxWidth()
                            .then(if (reduced) Modifier else Modifier.animateItem())
                            .padding(bottom = if (columns == 2) HorizonSpacing.sm else 0.dp),
                        horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                    ) {
                        row.forEachIndexed { column, world ->
                            val index = rowIndex * columns + column
                            Box(Modifier.weight(1f)) {
                                WorldRow(
                                    world = world,
                                    shape = if (columns == 2) {
                                        HorizonShapeTokens.panel
                                    } else {
                                        connectedShape(index, current.worlds.size, outer = 20)
                                    },
                                    onLaunch = { launch(world) },
                                    onRename = {
                                        error = null
                                        notice = null
                                        dialogError = null
                                        edit = WorldEdit.Rename(world)
                                    },
                                    onDuplicate = {
                                        val reply = act("world_duplicate", world.folder)
                                        val copy = (reply.ok as? JSONObject)?.optString("name")
                                        applyReply(
                                            reply,
                                            success = copy?.takeIf { it.isNotBlank() }
                                                ?.let { context.getString(R.string.worlds_duplicated, it) },
                                        )
                                    },
                                    onDelete = {
                                        error = null
                                        notice = null
                                        edit = WorldEdit.Delete(world)
                                    },
                                )
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    when (val e = edit) {
        is WorldEdit.Rename -> NameDialog(
            title = stringResource(R.string.worlds_rename_title),
            initial = e.world.name,
            confirm = stringResource(R.string.worlds_save),
            maxLength = 64,
            errorProvider = { dialogError },
            onDismiss = {
                edit = null
                dialogError = null
            },
        ) { name ->
            val arg = JSONObject().put("folder", e.world.folder).put("name", name).toString()
            val reply = act("world_rename", arg)
            dialogError = reply.error
            if (reply.error == null) {
                error = null
                notice = context.getString(R.string.worlds_renamed, name)
                reload()
            }
        }
        is WorldEdit.Delete -> HorizonConfirmDialog(
            title = stringResource(R.string.worlds_delete_title, e.world.name),
            body = buildString {
                append(stringResource(R.string.worlds_delete_body, e.world.folder))
                if (!e.world.metadata) append(" ").append(stringResource(R.string.worlds_delete_no_metadata))
                append(" ").append(stringResource(R.string.worlds_delete_undo))
            },
            confirmLabel = stringResource(R.string.worlds_delete),
            dismissLabel = stringResource(R.string.worlds_cancel),
            destructive = true,
            onConfirm = {
                val reply = act("world_delete", e.world.folder)
                edit = null
                if (reply.error != null) {
                    error = reply.error
                    notice = null
                } else {
                    error = null
                    notice = context.getString(R.string.worlds_deleted, e.world.name)
                }
                reload()
            },
            onDismiss = { edit = null },
        )
        null -> {}
    }
}

@Composable
private fun WorldRow(
    world: World,
    shape: Shape,
    onLaunch: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val canChange = world.metadata && !world.inUse
    var menu by remember { mutableStateOf(false) }
    HorizonListRow(
        leading = { WorldIcon(world) },
        title = world.name,
        supporting = worldDetail(world) + "\n" + stringResource(R.string.worlds_folder, world.folder),
        trailing = {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.worlds_more, world.name))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.worlds_play)) },
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                        // L20: launching only needs the folder, so an unreadable level.dat
                        // does not block it; an in-use world does.
                        enabled = !world.inUse,
                        onClick = { menu = false; onLaunch() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.worlds_rename)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                        enabled = canChange,
                        onClick = { menu = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.worlds_duplicate)) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                        enabled = canChange,
                        onClick = { menu = false; onDuplicate() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.worlds_delete)) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        enabled = !world.inUse,
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        },
        shape = shape,
        onClick = if (world.inUse) null else onLaunch,
    )
}

@Composable
private fun WorldIcon(world: World) {
    // L4: decoding a world icon is I/O, so it runs off the main thread and through the cache.
    val bitmap = rememberLibraryBitmap(world.icon) {
        world.icon?.let { path -> BitmapFactory.decodeFile(path) }
    }
    Surface(
        modifier = Modifier.size(HorizonSizes.iconTileWide),
        shape = HorizonShapeTokens.media,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        if (bitmap != null) {
            Image(
                bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.Public,
                    null,
                    Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}
