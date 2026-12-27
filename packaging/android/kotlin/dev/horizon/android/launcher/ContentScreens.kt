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
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.delay

// catalog.rs posts this note while a search runs; any other status is an answer to it.
private const val SEARCHING_NOTE = "Searching"

/** How long the empty card waits for a search answer before showing itself anyway. */
private const val SEARCH_ANSWER_WAIT_MS = 10_000L

/** True when [status] is a message other than the bridge's in-flight search note. */
private fun searchAnswered(status: String): Boolean =
    status.isNotBlank() && !status.startsWith(SEARCHING_NOTE)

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
    FilledTonalButton(
        onClick = onOpen,
        modifier = modifier.heightIn(min = HorizonSizes.touch),
    ) {
        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
        Spacer(Modifier.width(HorizonSpacing.sm))
        Text(stringResource(R.string.content_action_folder), maxLines = 1)
    }
}

@Composable
private fun ImportButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = HorizonSizes.touch),
    ) {
        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(HorizonSpacing.sm))
        Text(stringResource(R.string.mods_import), maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SourcePicker(page: Destination, state: Snapshot, modifier: Modifier) {
    val selected = if (page == Destination.Mods) state.config.modSource else state.config.shaderSource
    val options = listOf(
        "horizon" to R.string.content_source_horizon,
        "modrinth" to R.string.content_source_modrinth,
    )
    SingleChoiceSegmentedButtonRow(modifier) {
        options.forEachIndexed { i, (id, labelRes) ->
            SegmentedButton(
                selected = selected == id,
                onClick = { act("source", id) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                modifier = Modifier.heightIn(min = HorizonSizes.touch),
                label = {
                    Text(stringResource(labelRes), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                },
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
    // The bridge separates the two waits: `catalog.busy` covers installs and imports, and
    // `catalog.searching` the catalog search worker. The local latch still covers the gap before
    // the first snapshot after a tab switch or search starts, so the empty card never claims the
    // list is empty mid-search.
    var searchPending by remember(page) { mutableStateOf(false) }
    // Statuses are shared across catalog actions and refresh asynchronously: one already there
    // when the search starts is not its answer.
    var statusAtSearchStart by remember(page) { mutableStateOf("") }
    // A hung search worker keeps `catalog.searching` true, so the wait also needs an end.
    var gaveUp by remember(page) { mutableStateOf(false) }
    val runSearch: (String) -> Unit = { text ->
        searchPending = true
        statusAtSearchStart = state.status
        gaveUp = false
        act("search", text)
    }
    val search = {
        keyboard?.hide()
        runSearch(query)
    }
    val kind = kindOf(page)
    val hasSources = page == Destination.Mods || page == Destination.Shaders
    val spacing = if (short) HorizonSpacing.sm else HorizonSpacing.md
    val reduced = LocalReducedMotion.current
    // A tab switch browses its page: until the catalog follows it, that search has not started.
    LaunchedEffect(page, catalog.page) {
        if (catalog.page != page.id) {
            searchPending = true
            gaveUp = false
        }
    }
    // Results, an install, or a new status other than the in-flight note are an answer.
    LaunchedEffect(searchPending, catalog.results, catalog.busy, state.status, statusAtSearchStart) {
        if (!searchPending) return@LaunchedEffect
        if (catalog.results.isNotEmpty() || catalog.busy ||
            (searchAnswered(state.status) && state.status != statusAtSearchStart)
        ) {
            searchPending = false
        }
    }
    // The sourced catalogs wait on the search; the Packs tab keeps its immediate empty card.
    // Another tab's running search must not hide an empty answer this tab already has.
    val waiting = hasSources && !gaveUp &&
        (searchPending || (catalog.searching && !searchAnswered(state.status)))
    // A search the launcher never sees finish must not hide the empty card forever.
    LaunchedEffect(waiting) {
        if (waiting) {
            delay(SEARCH_ANSWER_WAIT_MS)
            gaveUp = true
        }
    }
    val stateKey = when {
        catalog.busy && catalog.results.isEmpty() -> "loading"
        waiting && catalog.results.isEmpty() -> "loading"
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
            stringResource(R.string.content_hint_mods_modrinth)
        page == Destination.Mods -> stringResource(R.string.content_hint_mods_horizon)
        page == Destination.Shaders && state.config.shaderSource == "modrinth" ->
            stringResource(R.string.content_hint_shaders_modrinth)
        page == Destination.Shaders -> stringResource(R.string.content_hint_shaders_horizon)
        else -> stringResource(R.string.content_hint_packs)
    }
    // One list for controls and results: on a phone held sideways the search field and buttons scroll
    // away instead of squeezing the results to nothing.
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(spacing),
        contentPadding = PaddingValues(bottom = HorizonSpacing.lg),
    ) {
        item(key = "controls") {
            HorizonCard(Modifier.fillMaxWidth(), tonal = false) {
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
                            IconButton(onClick = { query = ""; runSearch("") }) {
                                Icon(Icons.Rounded.Clear, stringResource(R.string.content_clear_search))
                            }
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
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                            FolderButton(actions.openGameFiles, Modifier.weight(1f))
                            ImportButton(Modifier.weight(1f)) { actions.import(kind) }
                        }
                        SourcePicker(page, state, Modifier.weight(2f))
                    }
                } else {
                    if (hasSources) {
                        // The source picker leads so the search field and its scope read together.
                        SourcePicker(page, state, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(spacing))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                        FolderButton(actions.openGameFiles, Modifier.weight(1f))
                        ImportButton(Modifier.weight(1f)) { actions.import(kind) }
                    }
                }
                Spacer(Modifier.height(spacing))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                    "empty" -> HorizonCard(Modifier.fillMaxWidth(), tonal = false) {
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
                                        FilledTonalButton(onClick = { query = ""; runSearch("") }) {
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
                HorizonCard(Modifier.fillMaxWidth(), tonal = false) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { act("previous") },
                            enabled = catalog.offset > 0,
                            modifier = Modifier.weight(1f).heightIn(min = HorizonSizes.touch),
                            contentPadding = PaddingValues(horizontal = HorizonSpacing.sm),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(HorizonSpacing.xxs))
                            Text(stringResource(R.string.content_previous), maxLines = 1)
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
                        OutlinedButton(
                            onClick = { act("next") },
                            enabled = catalog.results.isNotEmpty(),
                            modifier = Modifier.weight(1f).heightIn(min = HorizonSizes.touch),
                            contentPadding = PaddingValues(horizontal = HorizonSpacing.sm),
                        ) {
                            Text(stringResource(R.string.content_next), maxLines = 1)
                            Spacer(Modifier.width(HorizonSpacing.xxs))
                            Icon(Icons.AutoMirrored.Rounded.NavigateNext, null, Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(page: Destination, project: Project, wide: Boolean, modifier: Modifier = Modifier) {
    HorizonCard(modifier.fillMaxWidth(), tonal = false) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = HorizonShapeTokens.iconTile,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(if (wide) HorizonSizes.iconTileWide else HorizonSizes.iconTile),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        page.icon,
                        null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xxs),
            ) {
                Text(
                    project.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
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
                        stringResource(R.string.content_by_author, project.author),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            ProjectAction(project)
        }
    }
}

/** The card's trailing control: a status chip, a note, or the install action. */
@Composable
private fun ProjectAction(project: Project) {
    val state = project.state
    val note = project.note
    when {
        state != null -> Surface(
            shape = HorizonShapeTokens.badge,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Text(
                state,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = HorizonSpacing.sm, vertical = HorizonSpacing.xs),
            )
        }
        note != null -> Text(
            note,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        else -> FilledTonalButton(
            onClick = { act("install", project.index.toString()) },
            modifier = Modifier.heightIn(min = HorizonSizes.touch),
            contentPadding = PaddingValues(horizontal = HorizonSpacing.md),
        ) {
            Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
            Spacer(Modifier.width(HorizonSpacing.xs))
            Text(project.button, maxLines = 1)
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
    val spacing = if (short) HorizonSpacing.sm else HorizonSpacing.md
    val iconSize = if (wide) HorizonSizes.iconTileWide else HorizonSizes.iconTile
    val reduced = LocalReducedMotion.current
    // Spacing sits inside each item's content, so a collapsed section's rows fade out to zero
    // height without leaving the list's arrangement gaps behind.
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = HorizonSpacing.lg),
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
                            if (items.isNotEmpty()) {
                                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(items.size.toString(), color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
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
                        HorizonCard(Modifier.fillMaxWidth().padding(bottom = spacing), tonal = false) {
                            Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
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
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = HorizonShapeTokens.nested,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = HorizonSpacing.lg, vertical = HorizonSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Surface(
                    shape = HorizonShapeTokens.iconTile,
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
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xxs),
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
                        stringResource(R.string.content_requires_64bit),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.xs),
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

@Composable
private fun localModTypeLabel(item: LocalItem): String = stringResource(
    when (item.modType) {
        "native" -> R.string.content_mod_type_native
        "wasm" -> R.string.content_mod_type_wasm
        else -> R.string.content_mod_type_content
    },
)

/** The singular noun for a content kind, used in "Import a …" hints. */
@Composable
private fun singularOf(kind: String): String = stringResource(
    when (kind) {
        "mods" -> R.string.content_import_mod
        "packs" -> R.string.content_import_pack
        else -> R.string.content_import_shader
    },
)
