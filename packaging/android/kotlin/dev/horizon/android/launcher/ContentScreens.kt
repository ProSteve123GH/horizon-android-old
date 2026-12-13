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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.horizon.android.R

private fun kindOf(page: Destination) = when (page) {
    Destination.Mods -> "mods"
    Destination.Shaders -> "shaders"
    else -> "packs"
}

/** Reuse the navigation icons so a row reads at a glance without another icon dependency. */
private fun iconOf(kind: String) = when (kind) {
    "mods" -> Destination.Mods.icon
    "shaders" -> Destination.Shaders.icon
    else -> Destination.Packs.icon
}

@Composable
private fun FolderButton(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    // The Documents provider was removed, so the old "open_folder" bridge call
    // silently failed. Take the player to the in-app browser instead.
    FilledTonalButton(onClick = onOpen, modifier = modifier) {
        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Folder", maxLines = 1)
    }
}

@Composable
private fun ImportButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier) {
        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Import", maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SourcePicker(page: Destination, state: Snapshot, modifier: Modifier, short: Boolean) {
    val selected = if (page == Destination.Mods) state.config.modSource else state.config.shaderSource
    SingleChoiceSegmentedButtonRow(modifier) {
        listOf("horizon" to "Horizon", "modrinth" to "Modrinth").forEachIndexed { i, (id, label) ->
            SegmentedButton(
                selected = selected == id,
                onClick = { act("source", id) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                modifier = Modifier.heightIn(min = if (short) 40.dp else 48.dp),
                label = { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatalogScreen(page: Destination, state: Snapshot, wide: Boolean, short: Boolean, actions: LauncherActions) {
    val catalog = state.catalog
    var query by rememberSaveable(page) { mutableStateOf(catalog.query) }
    val keyboard = LocalSoftwareKeyboardController.current
    val search = {
        keyboard?.hide()
        act("search", query)
    }
    val kind = kindOf(page)
    val hasSources = page == Destination.Mods || page == Destination.Shaders
    val spacing = if (short) 8.dp else 12.dp
    val reduced = LocalReducedMotion.current
    val stateKey = when {
        catalog.busy && catalog.results.isEmpty() -> "loading"
        catalog.results.isEmpty() -> "empty"
        else -> "results"
    }
    // Project carries no id or slug, so title and author identify a result; the counter only
    // splits a duplicate so the lazy keys stay unique.
    val resultKeys = remember(catalog.results) {
        val counts = mutableMapOf<String, Int>()
        catalog.results.map { project ->
            val base = "${project.title}|${project.author}"
            val seen = counts[base] ?: 0
            counts[base] = seen + 1
            project to if (seen == 0) base else "$base|$seen"
        }
    }
    val hint = when {
        page == Destination.Mods && state.config.modSource == "modrinth" ->
            "Modrinth Java mods are browse-only: Fabric, Forge and NeoForge cannot run here."
        page == Destination.Mods -> "Horizon .hmod (content, or content + native) and legacy .hnmod mods. Paste an HTTPS link to import."
        page == Destination.Shaders && state.config.shaderSource == "modrinth" ->
            "Modrinth shader ZIPs are experimental; some packs may not work."
        page == Destination.Shaders -> "Horizon native .hshader packs."
        else -> "Verified downloads. Enable them in Installed."
    }
    // One list for controls and results: on a phone held sideways the search field and buttons scroll
    // away instead of squeezing the results to nothing.
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(spacing),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        item(key = "controls") {
            HorizonCard(Modifier.fillMaxWidth()) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            if (page == Destination.Mods) stringResource(R.string.content_search_mods)
                            else stringResource(R.string.content_search),
                        )
                    },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = ""; act("search", "") }) { Icon(Icons.Rounded.Clear, "Clear") }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
                Spacer(Modifier.height(spacing))
                if (wide && hasSources) {
                    // Landscape has room for the source picker beside the file actions.
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FolderButton(actions.openGameFiles, Modifier.weight(1f))
                            ImportButton(Modifier.weight(1f)) { actions.import(kind) }
                        }
                        SourcePicker(page, state, Modifier.weight(2f), short)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FolderButton(actions.openGameFiles, Modifier.weight(1f))
                        ImportButton(Modifier.weight(1f)) { actions.import(kind) }
                    }
                    if (hasSources) {
                        Spacer(Modifier.height(spacing))
                        // The source picker gets its own full-width row so both labels always fit.
                        SourcePicker(page, state, Modifier.fillMaxWidth(), short)
                    }
                }
                Spacer(Modifier.height(spacing))
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (page == Destination.Mods) {
            item(key = "native-mods") {
                NativeModsSection(state.nativeMods, actions)
            }
        }
        item(key = "state") {
            // The state region (loading, empty, results heading) crossfades; the search text,
            // result rows and page numbers are never part of the animation.
            AnimatedContent(
                targetState = stateKey,
                transitionSpec = {
                    fadeIn(tween(if (reduced) 100 else HorizonMotion.ShortIn)) togetherWith
                        fadeOut(tween(if (reduced) 90 else HorizonMotion.ShortOut))
                },
                label = "catalog-state",
            ) { phase ->
                when (phase) {
                    "loading" -> HorizonLoading(label = stringResource(R.string.content_searching))
                    "empty" -> HorizonCard(Modifier.fillMaxWidth()) {
                        if (catalog.offset > 0) {
                            // Past the end: the list is exhausted, so offer the way back instead of
                            // pretending a new search will find something.
                            HorizonEmptyState(
                                icon = Icons.Rounded.Search,
                                title = stringResource(R.string.content_no_more_results),
                                body = stringResource(R.string.content_no_more_results_body),
                                action = {
                                    OutlinedButton(onClick = { act("previous") }) {
                                        Icon(Icons.AutoMirrored.Rounded.NavigateBefore, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.content_previous), maxLines = 1)
                                    }
                                },
                            )
                        } else {
                            HorizonEmptyState(
                                icon = Icons.Rounded.Search,
                                title = stringResource(R.string.content_empty_title),
                                body = if (hasSources) {
                                    stringResource(R.string.content_empty_search_source)
                                } else {
                                    stringResource(R.string.content_empty_search_import)
                                },
                                action = {
                                    if (query.isNotBlank()) {
                                        FilledTonalButton(onClick = { query = ""; act("search", "") }) {
                                            Icon(Icons.Rounded.Clear, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.content_clear_search))
                                        }
                                    } else {
                                        ImportButton { actions.import(kind) }
                                    }
                                },
                            )
                        }
                    }
                    else -> HorizonSectionHeader(
                        title = stringResource(R.string.content_results),
                        action = {
                            Text(
                                catalog.results.size.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                }
            }
        }
        if (catalog.results.isNotEmpty()) {
            items(resultKeys, key = { it.second }) { (project, _) ->
                ProjectCard(page, project, wide, if (reduced) Modifier else Modifier.animateItem())
            }
            item(key = "pager") {
                HorizonCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { act("previous") },
                            enabled = catalog.offset > 0,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.content_previous), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { act("next") },
                            enabled = catalog.results.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.content_next), maxLines = 1)
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Rounded.NavigateNext, null, Modifier.size(18.dp))
                        }
                        Text(
                            stringResource(
                                R.string.content_page_range,
                                catalog.offset + 1,
                                catalog.offset + catalog.results.size,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(page: Destination, project: Project, wide: Boolean, modifier: Modifier = Modifier) {
    HorizonCard(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(if (wide) 52.dp else 44.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        page.icon,
                        null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    project.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (project.summary.isNotBlank()) {
                    Text(
                        project.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (project.author.isNotBlank()) {
                    Text(
                        "by ${project.author}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
            when {
                project.state != null -> Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        project.state,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                project.note != null -> Text(
                    project.note,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                else -> FilledTonalButton(onClick = { act("install", project.index.toString()) }) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(project.button, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Kept for callers that do not pass the layout params (the older shell signature). The
 * four-argument version below is used when the page supplies `wide` and `short`.
 */
@Composable
fun InstalledScreen(state: Snapshot, actions: LauncherActions) {
    InstalledScreen(state, actions, isLandscape(), false)
}

@Composable
fun InstalledScreen(state: Snapshot, actions: LauncherActions, wide: Boolean, short: Boolean) {
    // Expanded sections survive rotation and process death.
    var modsOpen by rememberSaveable { mutableStateOf(true) }
    var packsOpen by rememberSaveable { mutableStateOf(true) }
    var shadersOpen by rememberSaveable { mutableStateOf(true) }
    fun isOpen(kind: String): Boolean = when (kind) {
        "mods" -> modsOpen
        "packs" -> packsOpen
        else -> shadersOpen
    }
    fun setOpen(kind: String, value: Boolean) {
        when (kind) {
            "mods" -> modsOpen = value
            "packs" -> packsOpen = value
            else -> shadersOpen = value
        }
    }
    val sections = listOf(
        "mods" to stringResource(R.string.shell_tab_mods),
        "packs" to stringResource(R.string.shell_tab_packs),
        "shaders" to stringResource(R.string.content_section_shaders),
    )
    val spacing = if (short) 8.dp else 12.dp
    val iconSize = if (wide) 52.dp else 44.dp
    val reduced = LocalReducedMotion.current
    // Spacing sits inside each item's content, so a collapsed section's rows fade out to zero
    // height without leaving the list's arrangement gaps behind.
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        sections.forEach { (kind, label) ->
            val items = state.local.filter { it.kind == kind }
            val expanded = isOpen(kind)
            item(key = "header-$kind") {
                Box(Modifier.padding(bottom = spacing)) {
                    val expandLabel = stringResource(
                        if (expanded) R.string.content_collapse_section else R.string.content_expand_section,
                        label,
                    )
                    val expandState = stringResource(
                        if (expanded) R.string.content_state_expanded else R.string.content_state_collapsed,
                    )
                    HorizonSectionHeader(
                        title = label,
                        action = {
                            Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                                Text(items.size.toString(), color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            ImportButton { actions.import(kind) }
                            IconButton(
                                onClick = { setOpen(kind, !expanded) },
                                modifier = Modifier.semantics { stateDescription = expandState },
                            ) {
                                Icon(
                                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    expandLabel,
                                )
                            }
                        },
                    )
                }
            }
            if (items.isEmpty()) {
                item(key = "empty-$kind") {
                    AnimatedVisibility(
                        visible = expanded,
                        enter = fadeIn(tween(if (reduced) 100 else HorizonMotion.MicroIn)),
                        exit = fadeOut(tween(if (reduced) 0 else HorizonMotion.MicroOut)),
                    ) {
                        HorizonCard(Modifier.fillMaxWidth().padding(bottom = spacing)) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    stringResource(R.string.content_nothing_installed),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                val singular = singularOf(kind)
                                Text(
                                    stringResource(R.string.content_import_hint, singular),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                ImportButton { actions.import(kind) }
                            }
                        }
                    }
                }
            }
            // Rows stay in the list while collapsed so the exit fade can run; once it ends the
            // animated content is empty, so nothing is measured.
            items(items, key = { "item-$kind-${it.file}" }) { local ->
                AnimatedVisibility(
                    visible = expanded,
                    modifier = if (reduced) Modifier else Modifier.animateItem(),
                    enter = fadeIn(tween(if (reduced) 100 else HorizonMotion.MicroIn)),
                    exit = fadeOut(tween(if (reduced) 0 else HorizonMotion.MicroOut)),
                ) {
                    InstalledRow(local, kind, iconSize, actions, Modifier.padding(bottom = spacing))
                }
            }
        }
    }
}

/** One installed mod, pack or shader: icon, title, file, type and its toggle and remove controls. */
@Composable
private fun InstalledRow(
    local: LocalItem,
    kind: String,
    iconSize: Dp,
    actions: LauncherActions,
    modifier: Modifier = Modifier,
) {
    // The delete icon is the only label for this row's remove action: name the entry it removes.
    val removeLabel = stringResource(R.string.mods_remove) + " " + local.title
    HorizonCard(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(iconSize),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            iconOf(kind),
                            null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                if (local.toggle && local.enabled) {
                    Badge(
                        Modifier.align(Alignment.TopEnd),
                        containerColor = MaterialTheme.colorScheme.primary,
                    ) { }
                }
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    local.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    local.file,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (kind == "mods") {
                    Text(
                        localModTypeLabel(local),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (!local.toggle) {
                    Text(
                        "64-bit required",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (local.toggle) {
                    // HorizonSwitch has no modifier slot, so merge the row title into its node;
                    // otherwise the switch is announced as a bare "Switch".
                    Box(
                        Modifier.semantics(mergeDescendants = true) { contentDescription = local.title },
                    ) {
                        HorizonSwitch(
                            checked = local.enabled,
                            onCheckedChange = { act("toggle_local", local.index.toString()) },
                        )
                    }
                }
                IconButton(onClick = { actions.remove(local) }) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        removeLabel,
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

private fun localModTypeLabel(item: LocalItem): String = when (item.modType) {
    "native" -> "Native mod"
    "wasm" -> "Content mod · WASM"
    else -> "Content mod"
}

/** The singular noun for a content kind, used in "Import a …" hints. */
@Composable
private fun singularOf(kind: String): String = stringResource(
    when (kind) {
        "mods" -> R.string.content_import_mod
        "packs" -> R.string.content_import_pack
        else -> R.string.content_import_shader
    },
)
