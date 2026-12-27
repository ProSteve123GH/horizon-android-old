package dev.horizon.android.launcher

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.horizon.android.NativeBridge
import dev.horizon.android.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

enum class Destination(val id: String, val labelRes: Int, val icon: ImageVector, val inNavigation: Boolean = true) {
    Play("play", R.string.shell_page_play, Icons.Rounded.PlayArrow),
    Skins("skins", R.string.shell_page_skins, Icons.Rounded.Face),
    // One navigation page for the three catalogs; the tabs pick which one the bridge shows.
    Content("content", R.string.shell_page_content, Icons.Rounded.Extension),
    Installed("installed", R.string.shell_page_installed, Icons.Rounded.Inventory2),
    // The Content destination's tabs, in tab order. Not destinations of their own.
    Mods("mods", R.string.shell_tab_mods, Icons.Rounded.Extension, inNavigation = false),
    Packs("packs", R.string.shell_tab_packs, Icons.Rounded.Palette, inNavigation = false),
    Shaders("shaders", R.string.shell_tab_shaders, Icons.Rounded.AutoAwesome, inNavigation = false),
    // Opened from Play, Settings or the gallery itself, not from the navigation.
    Screenshots("screenshots", R.string.shell_page_screenshots, Icons.Rounded.PhotoLibrary, inNavigation = false),
    // Opened from the gear beside the account chip on every page, not from the navigation.
    Settings("settings", R.string.shell_page_settings, Icons.Rounded.Settings, inNavigation = false),
}

/** The three catalogs behind [Destination.Content], in tab order. */
private val CONTENT_TABS = listOf(Destination.Mods, Destination.Packs, Destination.Shaders)

/**
 * Set by the launcher shell while it is composed, so every [act] can ask it for a fresh snapshot.
 * The launcher is a single activity with a single shell, so one slot is enough; keeping it here
 * lets every screen that calls [act] refresh the shell without changing its own API.
 */
private var onActionCompleted: (() -> Unit)? = null

/** Runs a launcher action; failures also reach the status line through the bridge. */
fun act(method: String, arg: String = ""): Reply {
    val reply = Reply.parse(NativeBridge.call(method, arg))
    onActionCompleted?.invoke()
    return reply
}

/** The open dialog or sheet. */
sealed interface Overlay {
    /** Nothing open: keeps the saveable overlay state non-null. */
    data object None : Overlay
    data object Account : Overlay
    data object Profiles : Overlay
    data object Worlds : Overlay
    data object Performance : Overlay
    data object Servers : Overlay
    data object TouchLayouts : Overlay
    data class TouchEditor(val profileId: String) : Overlay
    data object GameFiles : Overlay
    data object Backup : Overlay
    data object Appearance : Overlay
    data class Choose(val id: String, val options: Options) : Overlay
    data class Edit(val id: String, val title: String, val value: String, val hint: String) : Overlay
    data class Remove(val item: LocalItem) : Overlay
    data class RemoveNative(val id: String) : Overlay
    data object RemoveInstallation : Overlay
}

/** Builds one saved overlay record: a kind tag followed by its payload fields. */
private fun overlayRecord(kind: String, vararg fields: String): String =
    JSONArray().apply {
        put(kind)
        fields.forEach { put(it) }
    }.toString()

/**
 * Keeps the open sheet across process death. Only overlays whose payload is a handful of
 * primitives are saved: the choice dialog's options come from the bridge, so restoring it
 * empty would be worse than closing it, and the remove dialog indexes the live add-on list.
 */
private val OverlaySaver: Saver<Overlay, String> = Saver(
    save = { overlay ->
        when (overlay) {
            Overlay.None -> null
            Overlay.Account -> overlayRecord("account")
            Overlay.Profiles -> overlayRecord("profiles")
            Overlay.Worlds -> overlayRecord("worlds")
            Overlay.Performance -> overlayRecord("performance")
            Overlay.Servers -> overlayRecord("servers")
            Overlay.TouchLayouts -> overlayRecord("touch_layouts")
            Overlay.GameFiles -> overlayRecord("game_files")
            Overlay.Backup -> overlayRecord("backup")
            Overlay.Appearance -> overlayRecord("appearance")
            Overlay.RemoveInstallation -> overlayRecord("remove_installation")
            is Overlay.TouchEditor -> overlayRecord("touch_editor", overlay.profileId)
            is Overlay.RemoveNative -> overlayRecord("remove_native", overlay.id)
            is Overlay.Edit -> overlayRecord("edit", overlay.id, overlay.title, overlay.value, overlay.hint)
            is Overlay.Choose, is Overlay.Remove -> null
        }
    },
    restore = { text ->
        val record = runCatching { JSONArray(text) }.getOrNull()
        if (record == null) {
            Overlay.None
        } else {
            val fields = List((record.length() - 1).coerceAtLeast(0)) { record.optString(it + 1) }
            when (record.optString(0)) {
                "account" -> Overlay.Account
                "profiles" -> Overlay.Profiles
                "worlds" -> Overlay.Worlds
                "performance" -> Overlay.Performance
                "servers" -> Overlay.Servers
                "touch_layouts" -> Overlay.TouchLayouts
                "game_files" -> Overlay.GameFiles
                "backup" -> Overlay.Backup
                "appearance" -> Overlay.Appearance
                "remove_installation" -> Overlay.RemoveInstallation
                "touch_editor" -> fields.getOrNull(0)?.let { Overlay.TouchEditor(it) }
                "remove_native" -> fields.getOrNull(0)?.let { Overlay.RemoveNative(it) }
                "edit" -> if (fields.size >= 4) Overlay.Edit(fields[0], fields[1], fields[2], fields[3]) else null
                else -> Overlay.None
            } ?: Overlay.None
        }
    },
)

@Composable
fun LauncherApp(
    onPlay: () -> Unit,
    onImport: (String, String?) -> Unit,
    onImportNative: (String?) -> Unit,
    crashNotice: String? = null,
) {
    var appearance by remember { mutableStateOf(LauncherAppearance.load()) }
    // LauncherActivity provides this around the whole launcher; read it once per composition.
    val reducedMotion = LocalReducedMotion.current

    // ---- Snapshot loading state machine --------------------------------
    // One fetch when the shell starts (and on every resume, action or picker result); poll only
    // while the first snapshot is missing or the bridge still has a task in flight. Both the
    // bridge call and the parser are guarded: a missing key used to kill the coroutine and
    // leave a permanent spinner. After a short run of failures, or three seconds without a
    // snapshot, we surface a retryable failure, but keep polling (slower) so a slow first
    // snapshot still recovers without a tap; only a Ready state with no bridge work ends the poll.
    var loadState by remember { mutableStateOf<SnapshotState>(SnapshotState.Loading) }
    var retryTick by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val loadFailed = stringResource(R.string.shell_load_failed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, retryTick, refreshTick) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var ready = loadState is SnapshotState.Ready
            var failures = 0
            val deadline = SystemClock.elapsedRealtime() + 3000L
            while (true) {
                val parsed = runCatching {
                    NativeBridge.snapshot()?.let { Snapshot.parse(it) }
                }.getOrNull()
                if (parsed != null) {
                    ready = true
                    failures = 0
                    loadState = SnapshotState.Ready(parsed)
                    // Nothing left to poll for once the shell is up, unless the bridge is busy.
                    if (!parsed.hasRunningWork()) break
                } else {
                    failures++
                    if (!ready && (failures >= 10 || SystemClock.elapsedRealtime() >= deadline)) {
                        // Keep the panel up for a retry, but do not stop looking: the next poll
                        // may still deliver the first snapshot.
                        loadState = SnapshotState.Failed(loadFailed)
                    }
                    if (ready && failures >= 10) break
                }
                // Retry once a second while the failure panel is up instead of hammering the bridge.
                delay(if (!ready && loadState is SnapshotState.Failed) 1000 else 250)
            }
        }
    }
    // A retry keeps the failure panel up (the splash is only for the first attempt).
    val retry: () -> Unit = { retryTick++ }

    // Fade in over the splash window so opening the app is a transition, not a cut.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        appear.animateTo(1f, tween(durationMillis = if (reducedMotion) 0 else HorizonMotion.ShortIn))
    }
    HorizonTheme(appearance) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = appear.value }
                    // The splash covers this content: keep it out of the semantics tree.
                    .coveredByLayer(loadState is SnapshotState.Loading),
            ) {
                // One layout classification for the shell and every overlay it opens.
                CompositionLocalProvider(LocalLayoutConfig provides rememberLayoutConfig()) {
                    LauncherContent(
                        loadState = loadState,
                        onRetry = retry,
                        crashNotice = crashNotice,
                        appearance = appearance,
                        onAppearance = { appearance = it },
                        onPlay = onPlay,
                        onImport = onImport,
                        onImportNative = onImportNative,
                        onRefresh = { refreshTick++ },
                    )
                }
            }
            LaunchSplash(visible = loadState is SnapshotState.Loading)
        }
    }
}

/** True while the bridge still has a task in flight, so the shell keeps refreshing its progress. */
private fun Snapshot.hasRunningWork(): Boolean =
    install.installing || install.importing || documents.working ||
        storage.state == "moving" || catalog.busy || catalog.searching || account.pending || wardrobe?.busy == true

/**
 * Hides content that a full-screen layer covers from accessibility.
 * [clearAndSetSemantics] clears the subtree's semantics without touching layout or drawing;
 * it does not block D-pad focus, which can still reach the covered content.
 */
private fun Modifier.coveredByLayer(covered: Boolean): Modifier =
    if (covered) clearAndSetSemantics {} else this

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LauncherContent(
    loadState: SnapshotState,
    onRetry: () -> Unit,
    crashNotice: String?,
    appearance: LauncherAppearance,
    onAppearance: (LauncherAppearance) -> Unit,
    onPlay: () -> Unit,
    onImport: (String, String?) -> Unit,
    onImportNative: (String?) -> Unit,
    onRefresh: () -> Unit,
) {
    val state = (loadState as? SnapshotState.Ready)?.snapshot
    val failure = (loadState as? SnapshotState.Failed)?.message
    LaunchedEffect(state?.appearance) {
        state?.appearance?.let { if (it != appearance) onAppearance(it) }
    }
    var destination by rememberSaveable { mutableStateOf(Destination.Play) }
    // Settings is a layer over the current page, not a destination: closing it reveals that page as it was.
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var storagePromptDismissed by rememberSaveable { mutableStateOf(false) }
    // The Content destination's tab survives process death and picks the bridge's catalog page.
    var contentTab by rememberSaveable { mutableStateOf(Destination.Mods) }
    // State saved by an older build: a former tab or the Settings page as a destination.
    LaunchedEffect(Unit) {
        when (destination) {
            Destination.Settings -> {
                destination = Destination.Play
                settingsOpen = true
            }
            in CONTENT_TABS -> {
                contentTab = destination
                destination = Destination.Content
            }
            else -> {}
        }
    }
    // Every action, picker result or retry asks the shell for one fresh snapshot.
    DisposableEffect(Unit) {
        onActionCompleted = onRefresh
        onDispose { onActionCompleted = null }
    }
    LaunchedEffect(destination, settingsOpen, contentTab) {
        // The gallery is a launcher view, not one of the catalog pages.
        if (!settingsOpen && destination == Destination.Screenshots) return@LaunchedEffect
        val page = when {
            settingsOpen -> Destination.Settings
            destination == Destination.Content -> contentTab
            else -> destination
        }
        act("page", page.id)
    }
    var overlay by rememberSaveable(stateSaver = OverlaySaver) { mutableStateOf<Overlay>(Overlay.None) }
    var importKind by rememberSaveable { mutableStateOf("mods") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Picker and coroutine callbacks run outside composition, so resolve their text here.
    val backgroundImportFailed = stringResource(R.string.launcher_background_import_failed)
    val noReplyError = stringResource(R.string.launcher_no_reply)
    val importedSkinTitle = stringResource(R.string.launcher_imported_skin)
    val importedCapeTitle = stringResource(R.string.launcher_imported_cape)
    var backgroundError by remember { mutableStateOf<String?>(null) }
    var importingBackground by remember { mutableStateOf(false) }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importingBackground = true
            scope.launch {
                backgroundError = null
                try {
                    if (importLauncherBackground(context, uri).isFailure) {
                        backgroundError = backgroundImportFailed
                    } else {
                        val reply = act("appearance_background")
                        val value = reply.ok as? JSONObject
                        if (reply.error != null || value == null) {
                            backgroundError = reply.error ?: noReplyError
                        } else {
                            onAppearance(LauncherAppearance.parse(value))
                        }
                    }
                } finally {
                    importingBackground = false
                }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onImport(importKind, uri?.toString())
        onRefresh()
    }
    val nativePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onImportNative(uri?.toString())
        onRefresh()
    }
    var wardrobeKind by rememberSaveable { mutableStateOf("skin") }
    val wardrobePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null) {
                val title = runCatching {
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }.getOrNull() ?: (if (wardrobeKind == "cape") importedCapeTitle else importedSkinTitle)
                NativeBridge.importWardrobe(wardrobeKind, title, bytes)
                onRefresh()
            }
        }
    }
    val persist = { uri: Uri ->
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        Unit
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persist(uri)
            NativeBridge.importMinecraftFolder(uri.toString())
            onRefresh()
        }
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            persist(uri)
            NativeBridge.importMinecraftZip(uri.toString())
            onRefresh()
        }
    }
    val snackbars = remember { SnackbarHostState() }
    LaunchedEffect(state?.status) {
        val status = state?.status.orEmpty()
        if (status.isNotBlank()) {
            // Clear the bridge's status first, then show the message outside this effect so the
            // snapshot refresh cannot cancel the snackbar.
            act("dismiss_status")
            scope.launch {
                // A newer status replaces the one still on screen, as the old effect did.
                snackbars.currentSnackbarData?.dismiss()
                snackbars.showSnackbar(status, withDismissAction = true)
            }
        }
    }
    // Show a crash notice from the previous run once, through the existing snackbar host,
    // then consume the marker. [remember] keeps it to one show per composition lifetime.
    val crashShown = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(crashNotice) {
        if (!crashNotice.isNullOrBlank() && !crashShown.value) {
            crashShown.value = true
            snackbars.showSnackbar(crashNotice, withDismissAction = true)
            CrashHandler.clear(context)
        }
    }
    BackHandler(enabled = overlay != Overlay.None || settingsOpen || destination != Destination.Play) {
        when {
            overlay != Overlay.None -> overlay = Overlay.None
            settingsOpen -> settingsOpen = false
            else -> destination = Destination.Play
        }
    }

    // The lambdas only read state holders and remembered launchers, so one instance serves the
    // whole composition instead of a new LauncherActions on every recomposition.
    val actions = remember {
        LauncherActions(
            play = {
                val reply = act("play")
                if ((reply.ok as? JSONObject)?.optBoolean("launch") == true) onPlay()
            },
            openAccount = { overlay = Overlay.Account },
            openWorlds = { overlay = Overlay.Worlds },
            openPerformance = { overlay = Overlay.Performance },
            openTouchLayouts = { overlay = Overlay.TouchLayouts },
            openServers = { overlay = Overlay.Servers },
            openScreenshots = {
                settingsOpen = false
                destination = Destination.Screenshots
            },
            openGameFiles = { overlay = Overlay.GameFiles },
            openBackup = { overlay = Overlay.Backup },
            openAppearance = {
                backgroundError = null
                overlay = Overlay.Appearance
            },
            choose = { id ->
                if (id == "profile") {
                    overlay = Overlay.Profiles
                } else {
                    act("options", id).options()?.let { overlay = Overlay.Choose(id, it) }
                }
            },
            edit = { id, title, value, hint -> overlay = Overlay.Edit(id, title, value, hint) },
            import = { kind ->
                importKind = kind
                picker.launch(arrayOf("*/*"))
            },
            importNative = { nativePicker.launch(arrayOf("application/octet-stream", "application/zip", "application/x-zip-compressed", "*/*")) },
            removeNative = { id -> overlay = Overlay.RemoveNative(id) },
            importWardrobe = { kind ->
                wardrobeKind = kind
                wardrobePicker.launch(arrayOf("image/png"))
            },
            remove = { overlay = Overlay.Remove(it) },
            importFolder = { folderPicker.launch(null) },
            importZip = {
                zipPicker.launch(
                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"),
                )
            },
            cancelImport = { act("cancel_import") },
            repairInstallation = { act("repair_installation") },
            removeInstallation = { overlay = Overlay.RemoveInstallation },
            toggleSettings = { settingsOpen = !settingsOpen },
        )
    }

    LauncherScaffold(
        state = state,
        destination = destination,
        onDestination = { destination = it },
        contentTab = contentTab,
        onContentTab = { contentTab = it },
        appearance = appearance,
        actions = actions,
        snackbars = snackbars,
        settingsOpen = settingsOpen,
        failure = failure,
        onRetry = onRetry,
    )

    if (state != null) {
        when (val o = overlay) {
            Overlay.Account -> AccountSheet(state, actions, onDismiss = { overlay = Overlay.None })
            is Overlay.Choose -> ChooseDialog(o, state.config.renderScale, onDismiss = { overlay = Overlay.None })
            Overlay.Profiles -> InstancesSheet(onDismiss = { overlay = Overlay.None }, onPlay = onPlay)
            Overlay.Worlds -> WorldsSheet(onDismiss = { overlay = Overlay.None }, onPlay = onPlay)
            Overlay.Performance -> PerformanceSheet(onDismiss = { overlay = Overlay.None })
            Overlay.TouchLayouts -> TouchLayoutsSheet(
                onDismiss = { overlay = Overlay.None },
                onImportTouch = { uri -> onImport("touch", uri) },
                onEdit = { id -> overlay = Overlay.TouchEditor(id) },
            )
            Overlay.GameFiles -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    // Before the one-way migration the recorded dir is null and the shared
                    // folder does not exist yet: browse the app-private files instead so the
                    // browser works immediately rather than opening a missing path.
                    val root = if (state.storage.state == "private") {
                        context.filesDir
                    } else {
                        state.storage.dir?.let { java.io.File(it) } ?: sharedStorageDir()
                    }
                    GameFilesScreen(root = root, onBack = { overlay = Overlay.None })
                }
            }
            is Overlay.TouchEditor -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                TouchLayoutEditor(
                    profileId = o.profileId,
                    onDismiss = { overlay = Overlay.None },
                )
            }
            Overlay.Backup -> BackupSheet(onDismiss = { overlay = Overlay.None })
            Overlay.Servers -> ServersSheet(onDismiss = { overlay = Overlay.None }, onPlay = onPlay)
            Overlay.Appearance -> AppearanceSheet(
                appearance = appearance,
                pickerError = backgroundError,
                importing = importingBackground,
                onDismiss = {
                    overlay = Overlay.None
                    backgroundError = null
                },
                onChooseBackground = {
                    backgroundError = null
                    backgroundPicker.launch(arrayOf("image/*"))
                },
                onChanged = {
                    backgroundError = null
                    onAppearance(it)
                },
            )
            is Overlay.Edit -> EditDialog(o, onDismiss = { overlay = Overlay.None })
            is Overlay.Remove -> RemoveDialog(o.item, onDismiss = { overlay = Overlay.None })
            is Overlay.RemoveNative -> RemoveNativeDialog(o.id, onDismiss = { overlay = Overlay.None })
            Overlay.RemoveInstallation -> RemoveInstallationDialog(state.install, onDismiss = { overlay = Overlay.None })
            Overlay.None -> {}
        }
        ImportDialogs(state.documents)
        // First run, or still on SAF: offer internal storage once. "Not now"
        // keeps the SAF mode fully working and never shows again. Never over an open sheet
        // or a running import/conflict dialog.
        if (state.storage.state == "private" && !state.storage.prompted && !storagePromptDismissed &&
            !settingsOpen && overlay == Overlay.None &&
            !state.documents.working && state.documents.conflict == null
        ) {
            StoragePromptDialog(onDismiss = { storagePromptDismissed = true })
        }
    }
}

/** Navigation labels wrap to a second line; a long translation ellipsizes instead of clipping. */
@Composable
private fun NavLabel(text: String, short: Boolean, selected: Boolean = false) {
    Text(
        text,
        style = if (short) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
    )
}

/** What the content area shows before the first snapshot: a transient spinner or a retryable failure. */
@Composable
private fun LoadPlaceholder(failure: String?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val reducedMotion = LocalReducedMotion.current
    Box(modifier.fillMaxSize()) {
        // Animate between the spinner and the retry panel, never the indicator itself.
        AnimatedContent(
            targetState = failure,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(100)) togetherWith fadeOut(tween(90))
                } else {
                    fadeIn(tween(HorizonMotion.ShortIn)) togetherWith fadeOut(tween(HorizonMotion.ShortOut))
                }
            },
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            label = "load-placeholder",
        ) { message ->
            if (message == null) {
                LoadingIndicator()
            } else {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.shell_load_failed_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.launcher_retry)) }
                }
            }
        }
    }
}

/** Navigation and the current page; [LauncherApp] adds the bridge, dialogs and pickers. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LauncherScaffold(
    state: Snapshot?,
    destination: Destination,
    onDestination: (Destination) -> Unit,
    contentTab: Destination,
    onContentTab: (Destination) -> Unit,
    appearance: LauncherAppearance,
    actions: LauncherActions,
    snackbars: SnackbarHostState,
    settingsOpen: Boolean = false,
    failure: String? = null,
    onRetry: () -> Unit = {},
) {
    val reducedMotion = LocalReducedMotion.current
    // Status snackbars sit over the page, never over the navigation bar or rail; on Play they
    // float above the pinned action card instead of covering it, but the Settings layer keeps
    // them at the bottom since it covers that card.
    val snackbarHost = @Composable {
        SnackbarHost(
            snackbars,
            Modifier.padding(
                bottom = if (!settingsOpen && destination == Destination.Play) {
                    HorizonSizes.heroAction + HorizonSpacing.md
                } else {
                    4.dp
                },
            ),
        )
    }
    // A tonal pill plus a strong icon/label makes the current destination unmistakable,
    // while the unselected roles stay quiet so the rail reads as one calm surface.
    val scheme = MaterialTheme.colorScheme
    // The indicator is the only primaryContainer on the bar, so the selected icon reads
    // against it with onPrimaryContainer while the label below stays on the surface.
    val barColors = NavigationBarItemDefaults.colors(
        selectedIconColor = scheme.onPrimaryContainer,
        selectedTextColor = scheme.onSurface,
        indicatorColor = scheme.primaryContainer,
        unselectedIconColor = scheme.onSurfaceVariant,
        unselectedTextColor = scheme.onSurfaceVariant,
    )
    val railColors = NavigationRailItemDefaults.colors(
        selectedIconColor = scheme.onPrimaryContainer,
        selectedTextColor = scheme.onSurface,
        indicatorColor = scheme.primaryContainer,
        unselectedIconColor = scheme.onSurfaceVariant,
        unselectedTextColor = scheme.onSurfaceVariant,
    )
    Box(Modifier.fillMaxSize()) {
        LauncherBackground(appearance)
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0),
        ) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                // One window-size classification for the whole shell (Design.kt's breakpoints).
                val layout = layoutConfigFor(maxWidth.value, maxHeight.value)
                val wide = layout.wide
                val short = layout.short
                // Expanded windows (tablets, DeX, TV) get more settings columns and bigger targets.
                val extraWide = layout.width == WindowWidth.Expanded
                val page: @Composable () -> Unit = {
                    if (state != null) {
                        Page(destination, contentTab, onContentTab, state, wide, short, actions, Modifier.fillMaxSize())
                    } else {
                        LoadPlaceholder(failure, onRetry, Modifier.fillMaxSize())
                    }
                }
                if (wide) {
                    Row(Modifier.fillMaxSize().coveredByLayer(settingsOpen)) {
                        NavigationRail(
                            // The rail owns the left edge (and the status bar); the content keeps
                            // the right one, so neither side is padded twice. The modifier applies
                            // the insets, so the rail must not apply its own on top.
                            modifier = Modifier.windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Left + WindowInsetsSides.Top + WindowInsetsSides.Bottom,
                                ),
                            ),
                            windowInsets = WindowInsets(0),
                        ) {
                            Spacer(Modifier.weight(1f))
                            Destination.entries.filter { it.inNavigation }.forEach { d ->
                                NavigationRailItem(
                                    selected = destination == d,
                                    onClick = { onDestination(d) },
                                    icon = { Icon(d.icon, contentDescription = null) },
                                    label = { NavLabel(stringResource(d.labelRes), short, destination == d) },
                                    colors = railColors,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                        }
                        Box(
                            Modifier.weight(1f).windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Right + WindowInsetsSides.Top + WindowInsetsSides.Bottom,
                                ),
                            ),
                        ) {
                            page()
                            if (!settingsOpen) Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().coveredByLayer(settingsOpen)) {
                        Box(
                            Modifier.weight(1f).windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                            ),
                        ) {
                            page()
                            if (!settingsOpen) Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
                        }
                        NavigationBar(
                            containerColor = scheme.surfaceContainer,
                            tonalElevation = HorizonElevation.flat,
                        ) {
                            Destination.entries.filter { it.inNavigation }.forEach { d ->
                                NavigationBarItem(
                                    selected = destination == d,
                                    onClick = { onDestination(d) },
                                    icon = { Icon(d.icon, contentDescription = null) },
                                    label = { NavLabel(stringResource(d.labelRes), short, destination == d) },
                                    colors = barColors,
                                )
                            }
                        }
                    }
                }
                // Settings covers everything, navigation included, and simply fades in and out.
                // It needs a snapshot, so it stays out of the loading/failed states.
                if (state != null) {
                    AnimatedVisibility(
                        settingsOpen,
                        enter = fadeIn(tween(durationMillis = if (reducedMotion) 0 else HorizonMotion.ShortIn)),
                        exit = fadeOut(tween(durationMillis = if (reducedMotion) 0 else HorizonMotion.ShortOut)),
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                            Box(
                                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Column(
                                    Modifier
                                        .widthIn(max = HorizonSizes.pageMaxWidth)
                                        .fillMaxSize()
                                        .padding(horizontal = if (wide) HorizonSpacing.xl else HorizonSpacing.lg),
                                ) {
                                    SettingsHeader(onBack = actions.toggleSettings)
                                    Box(Modifier.weight(1f).fillMaxWidth()) {
                                        SettingsScreen(
                                            state = state,
                                            wide = wide,
                                            extraWide = extraWide,
                                            actions = actions,
                                            onGameFiles = actions.openGameFiles,
                                        )
                                    }
                                }
                                Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** What the pages ask the launcher shell to do. */
class LauncherActions(
    val play: () -> Unit,
    val openAccount: () -> Unit,
    val importNative: () -> Unit,
    val removeNative: (String) -> Unit,
    val openWorlds: () -> Unit,
    val openPerformance: () -> Unit,
    val openTouchLayouts: () -> Unit,
    val openServers: () -> Unit,
    val openScreenshots: () -> Unit,
    val openGameFiles: () -> Unit,
    val openBackup: () -> Unit,
    val openAppearance: () -> Unit,
    val choose: (String) -> Unit,
    val edit: (id: String, title: String, value: String, hint: String) -> Unit,
    val import: (String) -> Unit,
    val importWardrobe: (String) -> Unit,
    val remove: (LocalItem) -> Unit,
    val importFolder: () -> Unit,
    val importZip: () -> Unit,
    val cancelImport: () -> Unit,
    val repairInstallation: () -> Unit,
    val removeInstallation: () -> Unit,
    val toggleSettings: () -> Unit,
)

/**
 * Horizon's mark (docs/media/brand/mark.svg): an H whose crossbar is the horizon, on a 16-unit grid.
 * Stems take the content colour, their reflection a third of it, the horizon the primary colour.
 */
@Composable
fun HorizonMark(modifier: Modifier = Modifier) {
    val stem = MaterialTheme.colorScheme.onSurface
    val line = MaterialTheme.colorScheme.primary
    // Decorative: the titles beside it carry the meaning.
    Canvas(modifier) {
        val u = size.minDimension / 16f
        fun rect(x: Int, y: Int, w: Int, h: Int, color: Color) =
            drawRect(color, Offset(x * u, y * u), Size(w * u, h * u))
        for (x in intArrayOf(4, 10)) {
            rect(x, 3, 2, 4, stem)
            rect(x, 8, 2, 4, stem.copy(alpha = 0.36f))
        }
        rect(1, 7, 14, 1, line)
    }
}

/** Navigation pages in the order the bottom bar and rail show them; the slide follows it. */
private fun Destination.pageIndex(): Int =
    (listOf(Destination.Play, Destination.Skins, Destination.Content, Destination.Installed, Destination.Screenshots)
        .indexOf(this)).let { if (it >= 0) it else Int.MAX_VALUE }

@Composable
private fun Page(
    destination: Destination,
    contentTab: Destination,
    onContentTab: (Destination) -> Unit,
    state: Snapshot,
    wide: Boolean,
    short: Boolean,
    actions: LauncherActions,
    modifier: Modifier,
) {
    val reducedMotion = LocalReducedMotion.current
    AnimatedContent(
        targetState = destination,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(100)) togetherWith fadeOut(tween(90))
            } else {
                // A short directional slide with a crossfade reads as navigation, not a cut; it
                // goes right when the destination is later in the navigation and left otherwise.
                val direction = if (targetState.pageIndex() >= initialState.pageIndex()) 1 else -1
                (slideInHorizontally(
                    animationSpec = tween(HorizonMotion.MediumIn, easing = FastOutSlowInEasing),
                    initialOffsetX = { direction * it / 16 },
                ) + fadeIn(tween(HorizonMotion.ShortIn))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = tween(HorizonMotion.MediumOut, easing = FastOutSlowInEasing),
                        targetOffsetX = { -direction * it / 16 },
                    ) + fadeOut(tween(HorizonMotion.ShortOut)))
            }
        },
        modifier = modifier,
        label = "page",
    ) { page ->
        // Pages keep a readable measure on tablets and DeX windows; the rail still owns the edge.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = HorizonSizes.pageMaxWidth)
                    .fillMaxSize()
                    .padding(horizontal = if (wide) HorizonSpacing.xl else HorizonSpacing.lg),
            ) {
                PageHeader(page, state, actions, short)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (page) {
                        Destination.Play -> PlayScreen(state, wide, short, actions)
                        Destination.Skins -> SkinsScreen(state, wide, short, actions)
                        Destination.Content -> ContentScreen(contentTab, onContentTab, state, wide, short, actions)
                        Destination.Installed -> InstalledScreen(state, actions, wide, short)
                        Destination.Screenshots -> ScreenshotGallery(state.config.profileName)
                        // The Content tabs render inside ContentScreen; Settings is a layer.
                        Destination.Mods, Destination.Packs, Destination.Shaders, Destination.Settings -> {}
                    }
                }
            }
        }
    }
}

/** One catalog page with the Mods / Resource packs / Shader packs tabs above it. */
@Composable
private fun ContentScreen(
    tab: Destination,
    onTab: (Destination) -> Unit,
    state: Snapshot,
    wide: Boolean,
    short: Boolean,
    actions: LauncherActions,
) {
    val reducedMotion = LocalReducedMotion.current
    Column(Modifier.fillMaxSize()) {
        HorizonSegmented(
            options = CONTENT_TABS.map { stringResource(it.labelRes) },
            selected = CONTENT_TABS.indexOf(tab).coerceAtLeast(0),
            onSelect = { onTab(CONTENT_TABS[it]) },
        )
        Spacer(Modifier.height(if (short) 8.dp else 12.dp))
        Box(Modifier.weight(1f)) {
            // The tabs switch with a plain crossfade; the segmented control animates on its own.
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(100)) togetherWith fadeOut(tween(90))
                    } else {
                        fadeIn(tween(HorizonMotion.ShortIn)) togetherWith fadeOut(tween(HorizonMotion.ShortOut))
                    }
                },
                modifier = Modifier.fillMaxSize(),
                label = "content-tab",
            ) { pageTab ->
                CatalogScreen(pageTab, state, wide, short, actions)
            }
        }
    }
}

/**
 * The page's masthead: the page title over the active instance's name, the account chip and the
 * gear that opens Settings as a layer. Both trailing controls keep a 48dp touch size.
 */
@Composable
private fun PageHeader(page: Destination, state: Snapshot, actions: LauncherActions, short: Boolean) {
    HorizonTopBar(
        title = stringResource(page.labelRes),
        subtitle = state.config.profileName.takeIf { it.isNotBlank() && !short },
        actions = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountChip(state.account, actions.openAccount)
                FilledTonalIconButton(
                    onClick = actions.toggleSettings,
                    modifier = Modifier.sizeIn(minWidth = HorizonSizes.touch, minHeight = HorizonSizes.touch),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.shell_page_settings))
                }
            }
        },
    )
}

/** The Settings layer's top bar: a back arrow returns to the page underneath. */
@Composable
private fun SettingsHeader(onBack: () -> Unit) {
    HorizonTopBar(
        title = stringResource(R.string.shell_page_settings),
        leading = {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.launcher_back),
                )
            }
        },
    )
}

/** [inChip]: drawn on the account chip, taking its tonal colour like the settings button beside it. */
@Composable
fun Avatar(
    account: Account,
    size: androidx.compose.ui.unit.Dp,
    inChip: Boolean = false,
    description: String? = null,
) {
    val letter = account.profile?.firstOrNull()?.uppercaseChar()
    Surface(
        // A description sits on the avatar itself, so the chip's clickable node merges it.
        modifier = Modifier
            .size(size)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        shape = CircleShape,
        color = if (inChip) Color.Transparent else MaterialTheme.colorScheme.primary,
        contentColor = if (inChip) LocalContentColor.current else MaterialTheme.colorScheme.onPrimary,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (letter != null) {
                Text(
                    letter.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = LocalContentColor.current,
                )
            } else {
                Icon(
                    Icons.Rounded.Person,
                    contentDescription = null,
                    modifier = Modifier.size(size * 0.6f),
                    tint = LocalContentColor.current,
                )
            }
        }
    }
}

@Composable
private fun AccountChip(account: Account, onClick: () -> Unit) {
    val named = account.profile != null || account.signedIn
    val label = account.profile ?: account.status.takeIf { account.signedIn }
    // With no name and no sign-in the chip is only an avatar, so name it for screen readers.
    val description = if (label == null) stringResource(R.string.launcher_account) else null
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier
                .sizeIn(minWidth = HorizonSizes.touch, minHeight = HorizonSizes.touch)
                .padding(
                    start = if (named) HorizonSpacing.xs else 0.dp,
                    end = if (named) HorizonSpacing.md else 0.dp,
                    top = if (named) HorizonSpacing.xs else 0.dp,
                    bottom = if (named) HorizonSpacing.xs else 0.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (label != null) Arrangement.spacedBy(HorizonSpacing.sm) else Arrangement.Center,
        ) {
            Avatar(account, if (named) 32.dp else HorizonSizes.touch, inChip = true, description = description)
            if (label != null) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.widthIn(max = 140.dp),
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}
