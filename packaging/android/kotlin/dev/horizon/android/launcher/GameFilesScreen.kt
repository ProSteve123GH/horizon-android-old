package dev.horizon.android.launcher

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.horizon.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val TEXT_EXTENSIONS = setOf("txt", "json", "toml", "properties", "cfg", "yml", "yaml", "md", "xml", "ini", "log")
private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
private val AUDIO_EXTENSIONS = setOf("mp3", "ogg", "wav", "m4a", "flac")
private val MEDIA_EXTENSIONS = setOf("mp4", "mkv", "webm")

private fun extension(file: File): String = file.name.substringAfterLast('.', "").lowercase()

/** A typed name must stay one path segment inside the folder it is created in. */
private fun invalidName(name: String): Boolean =
    name == "." || name == ".." || name.contains('/') || name.contains('\\')

/** A folder listing; [files] stays null when the folder cannot be read. */
private data class Listing(val files: List<File>?)

private fun copyOrMove(context: Context, source: File, target: File, move: Boolean): String? {
    if (target.startsWith(source)) return context.getString(R.string.files_paste_into_self)
    if (target.exists()) return context.getString(R.string.files_name_exists)
    return try {
        if (source.isDirectory) {
            target.mkdirs()
            source.listFiles()?.forEach { child ->
                val error = copyOrMove(context, child, File(target, child.name), move)
                if (error != null) return error
            }
            if (move) source.deleteRecursively()
        } else {
            source.copyTo(target, overwrite = false)
            if (move) source.delete()
        }
        null
    } catch (error: Exception) {
        error.message ?: context.getString(R.string.files_paste_failed)
    }
}

private fun openFile(context: Context, file: File): String? {
    val mime = when (extension(file)) {
        in IMAGE_EXTENSIONS -> "image/*"
        in AUDIO_EXTENSIONS -> "audio/*"
        in MEDIA_EXTENSIONS -> "video/*"
        else -> return context.getString(R.string.files_cannot_open)
    }
    return try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        null
    } catch (error: Exception) {
        error.message ?: context.getString(R.string.files_no_app)
    }
}

/**
 * A file manager over both the shared game root and the app-private home. The open folder is
 * saved as a path, so recreation reopens the same folder instead of showing the shared root
 * under a header that still says "Private storage".
 */
@Composable
fun GameFilesScreen(root: File, onBack: () -> Unit) {
    val context = LocalContext.current
    val reduced = LocalReducedMotion.current
    val privateRoot = context.filesDir
    var usePrivate by rememberSaveable { mutableStateOf(false) }
    var currentPath by rememberSaveable { mutableStateOf(root.absolutePath) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    // Bumped after every mutation so the cached listing is re-read.
    var revision by remember { mutableIntStateOf(0) }
    var clipboard by remember { mutableStateOf<Pair<File, Boolean>?>(null) } // (file, cut)
    var menuFor by remember { mutableStateOf<File?>(null) }
    var renameFor by remember { mutableStateOf<File?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<File?>(null) }
    var editFor by remember { mutableStateOf<File?>(null) }
    var editText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    val activeRoot = if (usePrivate) privateRoot else root
    // A stale saved path (the storage root moved) falls back to the active root.
    val current = File(currentPath).takeIf {
        it.absolutePath == activeRoot.absolutePath ||
            it.absolutePath.startsWith(activeRoot.absolutePath + File.separator)
    } ?: activeRoot

    fun navigateUp() {
        val parent = current.parentFile
        if (current.absolutePath != activeRoot.absolutePath && parent != null) {
            currentPath = parent.absolutePath
        } else {
            onBack()
        }
    }
    BackHandler { navigateUp() }

    fun switchRoot(toPrivate: Boolean) {
        if (toPrivate == usePrivate) return
        usePrivate = toPrivate
        currentPath = (if (toPrivate) privateRoot else root).absolutePath
        clipboard = null
        menuFor = null
    }
    fun paste() {
        val (source, cut) = clipboard ?: return
        val failure = copyOrMove(context, source, File(current, source.name), cut)
        message = failure
        // Keep the clipboard on failure so the user can retry into another folder.
        if (failure == null) clipboard = null
        revision++
    }
    fun report(error: String?) {
        message = error
    }

    val scope = rememberCoroutineScope()
    /** Reads text off the main thread; a vanished or unreadable file lands in the banner. */
    fun editTextFile(file: File) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { file.readText(Charsets.UTF_8) }
            }
            text.onSuccess {
                editFor = file
                editText = it
            }.onFailure {
                report(it.message ?: context.getString(R.string.files_read_failed))
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        HorizonTopBar(
            title = stringResource(R.string.game_files_title),
            // The masthead carries the open folder; the breadcrumb below keeps the full path.
            subtitle = current.name,
            leading = {
                IconButton(onClick = { navigateUp() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.game_files_up))
                }
            },
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = HorizonSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xs),
        ) {
            HorizonSegmented(
                options = listOf(
                    stringResource(R.string.files_root_shared),
                    stringResource(R.string.files_root_private),
                ),
                selected = if (usePrivate) 1 else 0,
                onSelect = { switchRoot(it == 1) },
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { currentPath = activeRoot.absolutePath }) {
                    Text(
                        stringResource(
                            if (usePrivate) R.string.files_root_private else R.string.files_root_shared,
                        ),
                        maxLines = 1,
                    )
                }
                val relative = current.relativeToOrNull(activeRoot)
                if (relative == null) {
                    Text(
                        current.absolutePath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    val parts = relative.path.split(File.separatorChar).filter { it.isNotEmpty() }
                    parts.forEachIndexed { index, part ->
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                currentPath = File(
                                    activeRoot,
                                    parts.take(index + 1).joinToString(File.separator),
                                ).absolutePath
                            },
                        ) {
                            Text(part, maxLines = 1)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { newFolder = true }) {
                    Text(stringResource(R.string.files_new_folder))
                }
                TextButton(onClick = { paste() }, enabled = clipboard != null) {
                    Text(stringResource(R.string.files_paste))
                }
            }
            HorizonSwitchRow(
                title = stringResource(R.string.files_show_hidden),
                checked = advanced,
                onCheckedChange = { advanced = it },
            )
            // Space, not a divider, separates the controls from the listing.
            Spacer(Modifier.height(HorizonSpacing.sm))
            AnimatedContent(
                targetState = usePrivate,
                transitionSpec = {
                    if (reduced) {
                        fadeIn(tween(100)) togetherWith fadeOut(tween(90))
                    } else {
                        // The private root sits to the right of the shared one, so switching
                        // forward slides the listing left and switching back slides it right.
                        val direction = if (targetState) 1 else -1
                        (slideInHorizontally(
                            tween(HorizonMotion.MediumIn, easing = FastOutSlowInEasing),
                        ) { direction * it / 16 } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(
                                tween(HorizonMotion.MediumOut, easing = FastOutSlowInEasing),
                            ) { -direction * it / 16 } + fadeOut(tween(180)))
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
                label = "storageRoot",
            ) { appStorage ->
                // Each branch keeps its own root, so the outgoing listing stays visible while
                // it slides away even though currentPath already points at the new root.
                val branchRoot = if (appStorage) privateRoot else root
                val branchCurrent = File(currentPath).takeIf {
                    it.absolutePath == branchRoot.absolutePath ||
                        it.absolutePath.startsWith(branchRoot.absolutePath + File.separator)
                } ?: branchRoot
                val listing by produceState<Listing?>(null, branchCurrent, advanced, revision) {
                    value = Listing(
                        withContext(Dispatchers.IO) {
                            branchCurrent.listFiles()
                                ?.filter { advanced || !it.name.startsWith('.') }
                                ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                        },
                    )
                }
                // Both branches fill the region, so the transition only crossfades and slides.
                Box(Modifier.fillMaxSize()) {
                    val shown = listing
                    val files = shown?.files
                    when {
                        shown == null -> HorizonLoading(
                            label = stringResource(R.string.game_files_loading),
                        )
                        files == null -> HorizonEmptyState(
                            icon = Icons.Rounded.Warning,
                            title = stringResource(R.string.game_files_unreadable),
                        )
                        files.isEmpty() -> HorizonEmptyState(
                            icon = Icons.Rounded.Folder,
                            title = stringResource(R.string.game_files_empty),
                        )
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xxs),
                        ) {
                            items(files, key = { it.absolutePath }) { entry ->
                                // The path is the stable key, so pasted or deleted rows slide
                                // instead of rebuilding the list.
                                FileRow(
                                    file = entry,
                                    modifier = if (reduced) Modifier else Modifier.animateItem(),
                                    onOpen = {
                                        when {
                                            entry.isDirectory -> {
                                                currentPath = entry.absolutePath
                                                menuFor = null
                                            }
                                            extension(entry) in TEXT_EXTENSIONS -> editTextFile(entry)
                                            else -> report(openFile(context, entry))
                                        }
                                    },
                                    menuExpanded = menuFor == entry,
                                    onMenu = { menuFor = entry },
                                    onDismissMenu = { menuFor = null },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.files_copy)) },
                                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                        onClick = {
                                            clipboard = entry to false
                                            menuFor = null
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.files_cut)) },
                                        leadingIcon = { Icon(Icons.Rounded.ContentCut, null) },
                                        onClick = {
                                            clipboard = entry to true
                                            menuFor = null
                                        },
                                    )
                                    if (entry.isFile) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.files_rename)) },
                                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                            onClick = {
                                                renameFor = entry
                                                menuFor = null
                                            },
                                        )
                                        if (extension(entry) in TEXT_EXTENSIONS) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.files_edit_text)) },
                                                onClick = {
                                                    editTextFile(entry)
                                                    menuFor = null
                                                },
                                            )
                                        }
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.files_delete)) },
                                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                                        onClick = {
                                            deleteFor = entry
                                            menuFor = null
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            message?.let {
                HorizonErrorBanner(it, dismiss = { message = null })
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    renameFor?.let { file ->
        NamePrompt(stringResource(R.string.files_rename_title), file.name) { name ->
            if (!name.isNullOrBlank()) {
                if (invalidName(name)) {
                    report(context.getString(R.string.files_invalid_name))
                } else {
                    report(
                        runCatching {
                            val target = File(file.parentFile, name)
                            when {
                                target.exists() -> context.getString(R.string.files_name_in_use)
                                !file.renameTo(target) -> context.getString(R.string.files_rename_failed)
                                else -> null
                            }
                        }.getOrElse { it.message },
                    )
                    revision++
                }
            }
            renameFor = null
        }
    }
    if (newFolder) {
        NamePrompt(stringResource(R.string.files_new_folder_title), "") { name ->
            if (!name.isNullOrBlank()) {
                if (invalidName(name)) {
                    report(context.getString(R.string.files_invalid_name))
                } else {
                    report(
                        runCatching {
                            val folder = File(current, name)
                            if (!folder.mkdirs()) context.getString(R.string.files_create_failed) else null
                        }.getOrElse { it.message },
                    )
                    revision++
                }
            }
            newFolder = false
        }
    }
    deleteFor?.let { file ->
        HorizonConfirmDialog(
            title = stringResource(R.string.files_delete_title, file.name),
            body = stringResource(R.string.files_delete_body),
            confirmLabel = stringResource(R.string.files_delete),
            dismissLabel = stringResource(R.string.files_cancel),
            destructive = true,
            onConfirm = {
                report(
                    if (file.deleteRecursively()) {
                        null
                    } else {
                        context.getString(R.string.files_delete_failed, file.name)
                    },
                )
                deleteFor = null
                revision++
            },
            onDismiss = { deleteFor = null },
        )
    }
    editFor?.let { file ->
        AlertDialog(
            onDismissRequest = { editFor = null },
            title = { Text(stringResource(R.string.files_edit_title, file.name)) },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp),
                )
            },
            confirmButton = {
                Button(onClick = {
                    report(runCatching { file.writeText(editText); null }.getOrElse { it.message })
                    editFor = null
                    revision++
                }) { Text(stringResource(R.string.files_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editFor = null }) {
                    Text(stringResource(R.string.files_cancel))
                }
            },
        )
    }
}

@Composable
private fun NamePrompt(title: String, initial: String, onDone: (String?) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
            )
        },
        confirmButton = {
            Button(onClick = { onDone(value.trim()) }) {
                Text(stringResource(R.string.files_save))
            }
        },
        dismissButton = {
            TextButton(onClick = { onDone(null) }) {
                Text(stringResource(R.string.files_cancel))
            }
        },
    )
}

@Composable
private fun FileRow(
    file: File,
    onOpen: () -> Unit,
    menuExpanded: Boolean,
    onMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    modifier: Modifier = Modifier,
    menuItems: @Composable ColumnScope.() -> Unit,
) {
    // A kit row: flat tonal surface, rounded corners, an icon tile and a 56dp minimum height,
    // so the listing reads as the same material as the rest of the launcher.
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = HorizonShapeTokens.nested,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .heightIn(min = HorizonSizes.row)
                .padding(horizontal = HorizonSpacing.md, vertical = HorizonSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = HorizonShapeTokens.iconTile,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(HorizonSizes.iconTile),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        if (file.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                        null,
                        Modifier.size(22.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(Modifier.width(HorizonSpacing.md))
            Text(file.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box {
                IconButton(onClick = onMenu) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.files_actions, file.name))
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = onDismissMenu,
                    content = menuItems,
                )
            }
        }
    }
}
