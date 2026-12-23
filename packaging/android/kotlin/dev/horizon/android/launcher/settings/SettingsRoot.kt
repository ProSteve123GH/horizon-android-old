package dev.horizon.android.launcher.settings

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import dev.horizon.android.launcher.HorizonEmptyState
import dev.horizon.android.launcher.HorizonMotion
import dev.horizon.android.launcher.HorizonSectionHeader
import dev.horizon.android.launcher.HorizonShapeTokens
import dev.horizon.android.launcher.HorizonSizes
import dev.horizon.android.launcher.HorizonSpacing
import dev.horizon.android.launcher.HorizonTopBar
import dev.horizon.android.launcher.LauncherActions
import dev.horizon.android.launcher.LocalReducedMotion
import dev.horizon.android.launcher.SettingRow
import dev.horizon.android.launcher.Snapshot
import dev.horizon.android.launcher.act
import dev.horizon.android.launcher.settings.sections.CategorySection
import dev.horizon.android.launcher.settings.sections.SectionScope
import dev.horizon.android.launcher.settings.sections.SettingsRowList

/**
 * CloudStream-style settings: a search box, category rows or cards, detail pages with a back
 * arrow, and an About block at the end of the landing page. All data still comes from
 * [Snapshot.settings] and every action uses the existing bridge.
 */
@Composable
fun SettingsRoot(
    state: Snapshot,
    wide: Boolean,
    extraWide: Boolean,
    actions: LauncherActions,
    onGameFiles: () -> Unit,
    onStorage: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedKey by rememberSaveable { mutableStateOf("") }

    val allRows = remember(state.settings) { state.settings.flatMap { it.rows } }
    val scope = SectionScope(
        state = state,
        actions = actions,
        extraWide = extraWide,
        onStorage = onStorage,
        onGameFiles = onGameFiles,
    )
    val reducedMotion = LocalReducedMotion.current

    Column(Modifier.fillMaxSize()) {
        SearchField(query, onQuery = { query = it; selectedKey = "" })
        Spacer(Modifier.height(HorizonSpacing.md))
        AnimatedContent(
            targetState = selectedKey,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(100)) togetherWith fadeOut(tween(90))
                } else if (targetState.isNotEmpty()) {
                    // Into a category: the detail page slides in from the right, the landing page leaves left.
                    (slideInHorizontally(tween(HorizonMotion.MediumIn, easing = FastOutSlowInEasing)) { it / 16 } +
                        fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(HorizonMotion.MediumOut, easing = FastOutSlowInEasing)) { -it / 16 } +
                            fadeOut(tween(HorizonMotion.ShortOut)))
                } else {
                    // Back from a category: the same motion, reversed.
                    (slideInHorizontally(tween(HorizonMotion.MediumIn, easing = FastOutSlowInEasing)) { -it / 16 } +
                        fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(HorizonMotion.MediumOut, easing = FastOutSlowInEasing)) { it / 16 } +
                            fadeOut(tween(HorizonMotion.ShortOut)))
                }
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            label = "settings-page",
        ) { key ->
            val category = SettingsCategory.fromKey(key)
            // Both branches fill the animated frame, so only the slide/fade plays, never a resize.
            Box(Modifier.fillMaxSize()) {
                if (category == null) {
                    LandingPage(allRows, wide, extraWide, query, scope) { selectedKey = it }
                } else {
                    DetailPage(category, allRows, query, scope) { selectedKey = "" }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(stringResource(R.string.settings_search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.settings_search_clear))
                }
            }
        },
        singleLine = true,
        shape = HorizonShapeTokens.chip,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
    )
}

@Composable
private fun LandingPage(
    allRows: List<SettingRow>,
    wide: Boolean,
    extraWide: Boolean,
    query: String,
    scope: SectionScope,
    onOpen: (String) -> Unit,
) {
    val q = query.trim()
    val titleOf = SettingsCategory.entries.associateWith { stringResource(it.titleRes) }
    val subtitleOf = SettingsCategory.entries.associateWith { stringResource(it.subtitleRes) }
    val gallery = stringResource(R.string.settings_screenshots_title)
    val reducedMotion = LocalReducedMotion.current

    // The search box swaps the category list for the results in place: a short crossfade when
    // crossing between the two, and no animation while the query keeps refining the results.
    AnimatedContent(
        targetState = q,
        transitionSpec = {
            when {
                reducedMotion -> fadeIn(tween(100)) togetherWith fadeOut(tween(90))
                initialState.isEmpty() || targetState.isEmpty() ->
                    fadeIn(tween(HorizonMotion.ShortIn)) togetherWith fadeOut(tween(HorizonMotion.ShortOut))
                else -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            }
        },
        modifier = Modifier.fillMaxSize(),
        label = "settings-search",
    ) { search ->
        if (search.isEmpty()) {
            // Compact windows get one short row per category; wide ones pair the cards in two columns.
            if (wide) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
                ) {
                    items(SettingsCategory.entries, key = { it.key }) { category ->
                        CategoryCard(
                            category = category,
                            title = titleOf.getValue(category),
                            subtitle = subtitleOf.getValue(category),
                            extraWide = extraWide,
                            onClick = { onOpen(category.key) },
                        )
                    }
                    item(key = "about", span = { GridItemSpan(maxLineSpan) }) {
                        SettingsFooter(scope.state)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                ) {
                    SettingsCategory.entries.forEach { category ->
                        item(key = category.key) {
                            CategoryRow(
                                category = category,
                                title = titleOf.getValue(category),
                                subtitle = subtitleOf.getValue(category),
                                onClick = { onOpen(category.key) },
                            )
                        }
                    }
                    item(key = "about") { SettingsFooter(scope.state) }
                }
            }
        } else {
            val matchedCategories = SettingsCategory.entries.filter { category ->
                titleOf.getValue(category).contains(search, ignoreCase = true) ||
                    subtitleOf.getValue(category).contains(search, ignoreCase = true)
            }
            val matchedRows = SettingsCategory.ordered(allRows).filter { (_, row) ->
                val title = if (row.id == "screenshots") gallery else row.title
                title.contains(search, ignoreCase = true) || row.value.contains(search, ignoreCase = true)
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            ) {
                matchedCategories.forEach { category ->
                    item(key = "result-${category.key}") {
                        CategoryCard(
                            category = category,
                            title = titleOf.getValue(category),
                            subtitle = subtitleOf.getValue(category),
                            extraWide = extraWide,
                            onClick = { onOpen(category.key) },
                        )
                    }
                }
                item(key = "results-title") {
                    Text(
                        stringResource(R.string.settings_results, search),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = HorizonSpacing.xs),
                    )
                }
                if (matchedRows.isEmpty()) {
                    item(key = "no-results") {
                        Text(stringResource(R.string.settings_no_results), style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    // Group the matches under their category so a row never appears without context.
                    matchedRows.groupBy({ it.first }, { it.second }).forEach { (category, rows) ->
                        item(key = "rows-${category.key}") {
                            Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xs)) {
                                Text(
                                    titleOf.getValue(category),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = HorizonSpacing.xs),
                                )
                                SettingsRowList(
                                    rows = rows,
                                    state = scope.state,
                                    actions = scope.actions,
                                    extraWide = scope.extraWide,
                                    onStorage = scope.onStorage,
                                    onGameFiles = scope.onGameFiles,
                                )
                            }
                        }
                    }
                }
                item(key = "search-spacer") { Spacer(Modifier.height(HorizonSpacing.sm)) }
            }
        }
    }
}

@Composable
private fun CategoryCard(
    category: SettingsCategory,
    title: String,
    subtitle: String,
    extraWide: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = HorizonShapeTokens.panel,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = if (extraWide) 156.dp else 128.dp),
    ) {
        Column(
            Modifier.padding(HorizonSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            Surface(
                shape = HorizonShapeTokens.media,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(if (extraWide) HorizonSizes.iconTileWide else HorizonSizes.iconTile),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        category.icon,
                        null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(if (extraWide) 28.dp else 24.dp),
                    )
                }
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** One category on a compact window: icon tile, title, subtitle and a chevron. */
@Composable
private fun CategoryRow(
    category: SettingsCategory,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = HorizonShapeTokens.nested,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = HorizonSizes.row).padding(
                horizontal = HorizonSpacing.md,
                vertical = HorizonSpacing.sm,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
        ) {
            Surface(
                shape = HorizonShapeTokens.media,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(HorizonSizes.iconTile),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        category.icon,
                        null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DetailPage(
    category: SettingsCategory,
    allRows: List<SettingRow>,
    query: String,
    scope: SectionScope,
    onBack: () -> Unit,
) {
    val title = stringResource(category.titleRes)
    val q = query.trim()
    val gallery = stringResource(R.string.settings_screenshots_title)
    val rows = category.rows(allRows).filter { row ->
        if (q.isEmpty()) true else {
            val rowTitle = if (row.id == "screenshots") gallery else row.title
            rowTitle.contains(q, ignoreCase = true) || row.value.contains(q, ignoreCase = true)
        }
    }
    // Storage, Mods and Accounts always show their access row, hint or shortcut.
    val hasSectionContent = when (category) {
        SettingsCategory.Storage, SettingsCategory.Mods, SettingsCategory.Accounts -> true
        else -> rows.isNotEmpty()
    }
    Column(Modifier.fillMaxSize()) {
        HorizonTopBar(
            title = title,
            subtitle = stringResource(category.subtitleRes),
            leading = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.settings_back))
                }
            },
        )
        Spacer(Modifier.height(HorizonSpacing.md))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            if (hasSectionContent) {
                item(key = "section") { CategorySection(category, rows, scope) }
            } else {
                item(key = "empty") {
                    HorizonEmptyState(
                        icon = category.icon,
                        title = stringResource(
                            if (q.isEmpty()) R.string.settings_no_rows else R.string.settings_no_results,
                        ),
                    )
                }
            }
        }
    }
}

/** Build information at the end of the landing page, not pinned over the content. */
@Composable
private fun SettingsFooter(state: Snapshot) {
    val unknown = stringResource(R.string.settings_unknown)
    val abi = state.buildAbi.ifBlank { Build.SUPPORTED_ABIS.firstOrNull() ?: unknown }
    Column(
        Modifier.fillMaxWidth().padding(top = HorizonSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
    ) {
        HorizonSectionHeader(stringResource(R.string.settings_about))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                FooterLine(stringResource(R.string.settings_footer_version), state.version.ifBlank { unknown })
                FooterLine(
                    stringResource(R.string.settings_footer_engine),
                    state.engineCommit.ifBlank { unknown },
                )
                FooterLine(stringResource(R.string.settings_footer_abi), abi)
                FooterLine(
                    stringResource(R.string.settings_footer_build),
                    state.buildDate.ifBlank { unknown },
                )
            }
            FilledTonalButton(onClick = { act("repository") }) {
                Icon(Icons.Rounded.OpenInBrowser, null, Modifier.size(18.dp))
                Spacer(Modifier.width(HorizonSpacing.sm))
                Text(stringResource(R.string.settings_footer_source))
            }
        }
    }
}

@Composable
private fun FooterLine(label: String, value: String) {
    Text(
        "$label: $value",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
