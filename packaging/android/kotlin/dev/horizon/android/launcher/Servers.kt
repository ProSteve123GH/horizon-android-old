package dev.horizon.android.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.horizon.android.NativeBridge
import dev.horizon.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One saved server as the Rust Server Manager sees it. */
data class SavedServer(
    val index: Int,
    val name: String,
    val address: String,
    val displayAddress: String?,
    val icon: String?,
    val favorite: Boolean,
    val group: String,
)

data class ServerListState(
    val instance: String,
    val servers: List<SavedServer>,
    val groups: List<String>,
    val maxName: Int = 64,
    val maxGroup: Int = 32,
    val error: String? = null,
) {
    companion object {
        fun load(context: Context): ServerListState {
            val reply = act("servers_state")
            val root = reply.ok as? JSONObject
                ?: return ServerListState(
                    "",
                    emptyList(),
                    emptyList(),
                    error = reply.error ?: context.getString(R.string.servers_load_failed),
                )
            val servers = root.optJSONArray("servers")?.let { array ->
                (0 until array.length()).mapNotNull { i ->
                    array.optJSONObject(i)?.let { item ->
                        SavedServer(
                            index = item.optInt("index"),
                            name = item.optString("name").ifBlank { context.getString(R.string.servers_default_name) },
                            address = item.optString("address"),
                            displayAddress = item.stringOrNull("display_address"),
                            icon = item.stringOrNull("icon"),
                            favorite = item.optBoolean("favorite"),
                            group = item.optString("group"),
                        )
                    }
                }
            }.orEmpty()
            val groups = root.optJSONArray("groups")?.let { array ->
                (0 until array.length()).mapNotNull { i -> array.optString(i).takeIf { it.isNotBlank() } }
            }.orEmpty()
            return ServerListState(
                instance = root.optString("instance"),
                servers = servers,
                groups = groups,
                maxName = root.optInt("max_name", 64),
                maxGroup = root.optInt("max_group", 32),
                error = reply.error,
            )
        }
    }
}

private fun JSONObject.stringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

private sealed interface ServerFilter {
    data object All : ServerFilter
    data object Favorites : ServerFilter
    data class Group(val name: String) : ServerFilter
}

private const val FILTER_ALL = "all"
private const val FILTER_FAVORITES = "favorites"
private const val FILTER_GROUP = "group:"

private fun filterOf(key: String): ServerFilter = when {
    key == FILTER_FAVORITES -> ServerFilter.Favorites
    key.startsWith(FILTER_GROUP) -> ServerFilter.Group(key.removePrefix(FILTER_GROUP))
    else -> ServerFilter.All
}

private sealed interface ServerStatus {
    data object Checking : ServerStatus
    data class Online(val players: Pair<Int, Int>?, val latencyMs: Long) : ServerStatus
    data class Offline(val error: String) : ServerStatus
}

private fun parseStatuses(reply: Reply, noReply: String): Map<String, ServerStatus> {
    val root = reply.ok as? JSONObject ?: return emptyMap()
    val statuses = root.optJSONObject("statuses") ?: return emptyMap()
    val parsed = mutableMapOf<String, ServerStatus>()
    val keys = statuses.keys()
    while (keys.hasNext()) {
        val address = keys.next()
        val item = statuses.optJSONObject(address) ?: continue
        parsed[address] = when (item.optString("state")) {
            "pending" -> ServerStatus.Checking
            "online" -> {
                val players = item.optJSONObject("players")?.let {
                    it.optInt("online") to it.optInt("max")
                }
                ServerStatus.Online(players, item.optLong("latency_ms"))
            }
            else -> ServerStatus.Offline(item.stringOrNull("error") ?: noReply)
        }
    }
    return parsed
}

private fun serverAddress(server: SavedServer): String =
    server.displayAddress?.takeIf { it.isNotBlank() } ?: server.address

/**
 * The launcher's own status line after a launch that did not start one, such as an install that
 * just began. Empty when the native side has nothing to say.
 */
internal fun launchPendingStatus(): String =
    runCatching {
        NativeBridge.snapshot()?.let { Snapshot.parse(it)?.status }
    }.getOrNull().orEmpty()

/**
 * [text] while it is set, else the last text it had, so a notice's exit fade still draws something.
 */
@Composable
internal fun rememberFadingText(text: String?): String? {
    var last by remember { mutableStateOf(text) }
    LaunchedEffect(text) { if (text != null) last = text }
    return text ?: last
}

/** Fade for an inline notice; a plain 100 ms fade when the system asks for less motion. */
internal fun noticeEnter(reduced: Boolean): EnterTransition =
    fadeIn(tween(durationMillis = if (reduced) 100 else HorizonMotion.ShortIn))

/** The notice's exit, a little shorter than its entrance. */
internal fun noticeExit(reduced: Boolean): ExitTransition =
    fadeOut(tween(durationMillis = if (reduced) 90 else HorizonMotion.ShortOut))

/** Decoded icons shared across the library sheets, so reopening one does not decode again. */
internal object LibraryIconCache {
    private val cache = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 16) / 1024).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }
}

/** Decodes [key]'s image off the main thread and reuses [LibraryIconCache] across sheets. */
@Composable
internal fun rememberLibraryBitmap(key: String?, decode: () -> Bitmap?): Bitmap? {
    val bitmap by produceState<Bitmap?>(null, key) {
        val cacheKey = key
        if (cacheKey == null) {
            value = null
            return@produceState
        }
        LibraryIconCache.get(cacheKey)?.let {
            value = it
            return@produceState
        }
        val decoded = withContext(Dispatchers.IO) { runCatching(decode).getOrNull() }
        if (decoded != null) LibraryIconCache.put(cacheKey, decoded)
        value = decoded
    }
    return bitmap
}

@Composable
private fun ServerIcon(server: SavedServer, size: Int) {
    val bitmap = rememberLibraryBitmap(server.icon) {
        server.icon?.let { encoded ->
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            if (bytes.size > 64 * 1024) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }
    Surface(
        modifier = Modifier.size(size.dp),
        shape = RoundedCornerShape(14.dp),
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
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val letter = server.name.trim().firstOrNull()?.uppercaseChar()
                if (letter != null) {
                    Text(
                        letter.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                } else {
                    Icon(Icons.Rounded.Dns, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
        }
    }
}

@Composable
private fun statusLine(status: ServerStatus?): Pair<String, Color>? = when (status) {
    null -> null
    ServerStatus.Checking ->
        stringResource(R.string.servers_checking) to MaterialTheme.colorScheme.onSurfaceVariant
    is ServerStatus.Offline ->
        stringResource(R.string.servers_unreachable, status.error.removePrefix("No status reply: ")) to
            MaterialTheme.colorScheme.error
    is ServerStatus.Online -> {
        val players = status.players?.let { (online, max) ->
            stringResource(R.string.servers_players, online, max)
        }
        listOfNotNull(players, if (status.latencyMs > 0) stringResource(R.string.servers_latency, status.latencyMs) else null)
            .joinToString("  ·  ")
            .ifBlank { stringResource(R.string.servers_online) } to MaterialTheme.colorScheme.primary
    }
}

@Composable
fun ServersSheet(onDismiss: () -> Unit, onPlay: () -> Unit) {
    val context = LocalContext.current
    // L5: the bridge call and its JSON parse run after composition, not inside remember.
    var state by remember { mutableStateOf<ServerListState?>(null) }
    var filterKey by rememberSaveable { mutableStateOf(FILTER_ALL) }
    var statuses by remember { mutableStateOf<Map<String, ServerStatus>>(emptyMap()) }
    var checking by remember { mutableStateOf(false) }
    var pingRound by remember { mutableStateOf(0) }
    var editor by remember { mutableStateOf<ServerEditor?>(null) }
    var deleting by remember { mutableStateOf<SavedServer?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val filter = filterOf(filterKey)
    val reduced = LocalReducedMotion.current

    fun reload() {
        val next = ServerListState.load(context)
        state = next
        if (filter is ServerFilter.Group && (filter as ServerFilter.Group).name !in next.groups) {
            filterKey = FILTER_ALL
        }
    }

    fun apply(reply: Reply, success: String? = null) {
        if (reply.error != null) {
            error = reply.error
            notice = null
        } else {
            error = null
            notice = success
        }
        reload()
    }

    fun startPings(index: Int? = null) {
        val reply = act("server_ping", index?.toString() ?: "all")
        if (reply.error != null) {
            error = reply.error
            return
        }
        error = null
        notice = null
        checking = true
        pingRound += 1
    }

    fun launch(server: SavedServer) {
        if (server.displayAddress.isNullOrBlank()) {
            error = context.getString(R.string.servers_invalid_address)
            notice = null
            return
        }
        val reply = act("server_launch", server.index.toString())
        if (reply.error != null) {
            error = reply.error
            notice = null
            return
        }
        val started = (reply.ok as? JSONObject)?.optBoolean("launch") == true
        if (started) {
            onDismiss()
            onPlay()
            return
        }
        // L17: an install that just started also answers launch=false. Use the native status
        // when it has one; otherwise say something neutral and reveal Play.
        val status = launchPendingStatus()
        notice = status.ifBlank { context.getString(R.string.servers_preparing) }
        if (status.isBlank()) onDismiss()
    }

    LaunchedEffect(Unit) {
        reload()
        val reply = act("server_status")
        if (reply.error == null) {
            statuses = parseStatuses(reply, context.getString(R.string.servers_no_reply))
            // A check started before this sheet was closed may still be waiting for its reply.
            if (statuses.values.any { it is ServerStatus.Checking }) {
                checking = true
                pingRound += 1
            }
        }
    }

    LaunchedEffect(pingRound) {
        if (pingRound == 0) return@LaunchedEffect
        checking = true
        repeat(60) {
            val reply = act("server_status")
            if (reply.error != null) {
                error = reply.error
                checking = false
                return@LaunchedEffect
            }
            statuses = parseStatuses(reply, context.getString(R.string.servers_no_reply))
            if (statuses.values.none { it is ServerStatus.Checking }) {
                checking = false
                return@LaunchedEffect
            }
            delay(400)
        }
        checking = false
    }

    HorizonSheet(
        title = stringResource(R.string.servers_title),
        subtitle = if (state?.instance.isNullOrBlank()) {
            stringResource(R.string.servers_subtitle_shared)
        } else {
            stringResource(R.string.servers_subtitle_instance, state?.instance.orEmpty())
        },
        headerAction = {
            IconButton(onClick = { error = null; notice = null; reload() }) {
                Icon(Icons.Rounded.Refresh, stringResource(R.string.servers_refresh))
            }
            FilledTonalButton(
                onClick = { editor = ServerEditor(null, "", "", "", false) },
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                Icon(Icons.Rounded.Add, stringResource(R.string.servers_add), Modifier.size(18.dp))
            }
        },
        onDismiss = onDismiss,
    ) {
        val current = state
        if (current == null) {
            item(key = "loading") {
                HorizonLoading(label = stringResource(R.string.servers_loading))
            }
        } else {
            item(key = "count") {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.servers_count, current.servers.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { startPings() },
                        enabled = current.servers.isNotEmpty() && !checking,
                    ) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (checking) {
                                stringResource(R.string.servers_checking)
                            } else {
                                stringResource(R.string.servers_check_status)
                            },
                        )
                    }
                }
            }
            item(key = "filters") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = filter == ServerFilter.All,
                        onClick = { filterKey = FILTER_ALL },
                        label = { Text(stringResource(R.string.servers_filter_all)) },
                    )
                    FilterChip(
                        selected = filter == ServerFilter.Favorites,
                        onClick = { filterKey = FILTER_FAVORITES },
                        label = { Text(stringResource(R.string.servers_filter_favorites)) },
                        leadingIcon = {
                            Icon(
                                if (filter == ServerFilter.Favorites) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                null,
                                Modifier.size(16.dp),
                            )
                        },
                    )
                    current.groups.forEach { group ->
                        FilterChip(
                            selected = filter == ServerFilter.Group(group),
                            onClick = { filterKey = FILTER_GROUP + group },
                            label = { Text(group) },
                        )
                    }
                }
            }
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
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
            val visible = current.servers.filter { server ->
                when (filter) {
                    ServerFilter.All -> true
                    ServerFilter.Favorites -> server.favorite
                    is ServerFilter.Group -> server.group == filter.name
                }
            }
            if (visible.isEmpty()) {
                item(key = "empty") {
                    HorizonEmptyState(
                        icon = Icons.Rounded.Dns,
                        title = if (current.servers.isEmpty()) {
                            stringResource(R.string.servers_empty_title)
                        } else {
                            stringResource(R.string.servers_empty_view_title)
                        },
                        body = if (current.servers.isEmpty()) {
                            stringResource(R.string.servers_empty_body)
                        } else {
                            stringResource(R.string.servers_empty_view_body)
                        },
                    )
                }
            }
            itemsIndexed(
                visible,
                key = { _, server ->
                    // The bridge has no server id yet: the address survives a move, and a
                    // duplicated server (same address) is told apart by its rank among equals.
                    val rank = current.servers.takeWhile { it !== server }
                        .count { it.address == server.address }
                    "server:" + (if (rank == 0) server.address else "${server.address}#$rank")
                },
            ) { position, server ->
                ServerRow(
                    server = server,
                    status = statuses[server.address],
                    shape = if (visible.size == 1) {
                        RoundedCornerShape(24.dp)
                    } else {
                        connectedShape(position, visible.size)
                    },
                    modifier = if (reduced) Modifier else Modifier.animateItem(),
                    canMoveUp = filter == ServerFilter.All && server.index > 0,
                    canMoveDown = filter == ServerFilter.All && server.index < current.servers.lastIndex,
                    onLaunch = { launch(server) },
                    onFavorite = { apply(act("server_favorite", server.index.toString())) },
                    onCheck = { startPings(server.index) },
                    onEdit = { editor = serverEditor(server) },
                    onDuplicate = {
                        val reply = act("server_duplicate", server.index.toString())
                        apply(reply, context.getString(R.string.servers_duplicated))
                    },
                    onMoveUp = {
                        val arg = JSONObject().put("index", server.index).put("delta", -1).toString()
                        apply(act("server_move", arg))
                    },
                    onMoveDown = {
                        val arg = JSONObject().put("index", server.index).put("delta", 1).toString()
                        apply(act("server_move", arg))
                    },
                    onDelete = { deleting = server },
                )
            }
        }
    }

    editor?.let { target ->
        ServerEditDialog(
            target = target,
            maxName = state?.maxName ?: 64,
            maxGroup = state?.maxGroup ?: 32,
            onDismiss = { editor = null },
            onSaved = { name ->
                editor = null
                notice = if (target.index == null) {
                    context.getString(R.string.servers_added, name)
                } else {
                    context.getString(R.string.servers_saved, name)
                }
                error = null
                reload()
            },
        )
    }

    deleting?.let { server ->
        HorizonConfirmDialog(
            title = stringResource(R.string.servers_remove_title, server.name),
            body = stringResource(R.string.servers_remove_body),
            confirmLabel = stringResource(R.string.servers_remove),
            dismissLabel = stringResource(R.string.servers_cancel),
            destructive = true,
            onConfirm = {
                val reply = act("server_remove", server.index.toString())
                deleting = null
                if (reply.error != null) {
                    error = reply.error
                    notice = null
                } else {
                    error = null
                    notice = context.getString(R.string.servers_removed, server.name)
                }
                reload()
            },
            onDismiss = { deleting = null },
        )
    }
}

private data class ServerEditor(
    val index: Int?,
    val name: String,
    val address: String,
    val group: String,
    val favorite: Boolean,
)

private fun serverEditor(server: SavedServer) = ServerEditor(
    index = server.index,
    name = server.name,
    address = server.address,
    group = server.group,
    favorite = server.favorite,
)

@Composable
private fun ServerRow(
    server: SavedServer,
    status: ServerStatus?,
    shape: RoundedCornerShape,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    modifier: Modifier = Modifier,
    onLaunch: () -> Unit,
    onFavorite: () -> Unit,
    onCheck: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    // D27: the whole row connects; the only nested target is the trailing actions menu.
    Surface(
        onClick = onLaunch,
        shape = shape,
        color = colors.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerIcon(server, 48)
            Column(
                Modifier.weight(1f).padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        server.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (server.favorite) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Rounded.Star,
                            stringResource(R.string.servers_favorite),
                            Modifier.size(14.dp),
                            tint = colors.primary,
                        )
                    }
                }
                Text(
                    serverAddress(server),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (server.group.isNotBlank()) {
                    Text(
                        server.group,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                        maxLines = 1,
                    )
                }
                if (server.displayAddress.isNullOrBlank()) {
                    Text(
                        stringResource(R.string.servers_invalid_row),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    statusLine(status)?.let { (text, color) ->
                        Text(
                            text,
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, stringResource(R.string.servers_actions))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.servers_connect)) },
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                        onClick = { menu = false; onLaunch() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.servers_check_status)) },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                        onClick = { menu = false; onCheck() },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (server.favorite) {
                                    stringResource(R.string.servers_remove_favorite)
                                } else {
                                    stringResource(R.string.servers_add_favorite)
                                },
                            )
                        },
                        leadingIcon = {
                            Icon(if (server.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, null)
                        },
                        onClick = { menu = false; onFavorite() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.servers_edit)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                        onClick = { menu = false; onEdit() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.servers_duplicate)) },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                        onClick = { menu = false; onDuplicate() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.servers_move_up)) },
                        leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) },
                        enabled = canMoveUp,
                        onClick = { menu = false; onMoveUp() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.servers_move_down)) },
                        leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) },
                        enabled = canMoveDown,
                        onClick = { menu = false; onMoveDown() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.servers_remove), color = colors.error) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = colors.error) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerEditDialog(
    target: ServerEditor,
    maxName: Int,
    maxGroup: Int,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    // C18: editor text survives configuration changes; it is user-entered state.
    var name by rememberSaveable(target) { mutableStateOf(target.name) }
    var address by rememberSaveable(target) { mutableStateOf(target.address) }
    var group by rememberSaveable(target) { mutableStateOf(target.group) }
    var favorite by rememberSaveable(target) { mutableStateOf(target.favorite) }
    var failure by remember(target) { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    fun save() {
        val request = JSONObject()
            .put("name", name.trim())
            .put("address", address.trim())
            .put("group", group.trim())
            .put("favorite", favorite)
        if (target.index != null) request.put("index", target.index)
        val reply = act(if (target.index == null) "server_add" else "server_update", request.toString())
        if (reply.error != null) {
            // L33: keep the dialog open with the error instead of dismissing on failure.
            failure = reply.error
        } else {
            onSaved(name.trim().ifBlank { context.getString(R.string.servers_default_name) })
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Dns, null) },
        title = {
            Text(
                if (target.index == null) {
                    stringResource(R.string.servers_add_title)
                } else {
                    stringResource(R.string.servers_edit_title)
                },
            )
        },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.servers_edit_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        if (it.length <= maxName) {
                            name = it
                            failure = null
                        }
                    },
                    label = { Text(stringResource(R.string.servers_name)) },
                    placeholder = { Text(stringResource(R.string.servers_name_placeholder)) },
                    supportingText = { Text(stringResource(R.string.servers_name_count, name.length, maxName)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = {
                        if (it.length <= 255) {
                            address = it
                            failure = null
                        }
                    },
                    label = { Text(stringResource(R.string.servers_address)) },
                    placeholder = { Text(stringResource(R.string.servers_address_placeholder)) },
                    supportingText = { Text(stringResource(R.string.servers_address_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = group,
                    onValueChange = {
                        if (it.length <= maxGroup) {
                            group = it
                            failure = null
                        }
                    },
                    label = { Text(stringResource(R.string.servers_group)) },
                    placeholder = { Text(stringResource(R.string.servers_group_placeholder)) },
                    supportingText = { Text(stringResource(R.string.servers_group_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizonSwitchRow(
                    title = stringResource(R.string.servers_favorite_title),
                    supporting = stringResource(R.string.servers_favorite_support),
                    checked = favorite,
                    onCheckedChange = {
                        favorite = it
                        failure = null
                    },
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
        confirmButton = {
            SaveButton(enabled = address.isNotBlank()) { save() }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.servers_cancel)) }
        },
    )
}
