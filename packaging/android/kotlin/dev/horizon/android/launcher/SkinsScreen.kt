package dev.horizon.android.launcher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SkinsScreen(
    state: Snapshot,
    wide: Boolean,
    short: Boolean,
    actions: LauncherActions,
) {
    val wardrobe = state.wardrobe
    if (wardrobe == null) {
        // No wardrobe in the snapshot: say so instead of showing a spinner forever.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            HorizonEmptyState(
                icon = Icons.Rounded.Face,
                title = stringResource(R.string.skins_unavailable_title),
                body = stringResource(R.string.skins_unavailable_body),
            )
        }
        return
    }
    var tab by rememberSaveable { mutableStateOf(if (wardrobe.capes) "cape" else "skin") }
    LaunchedEffect(tab) { act("wardrobe_kind", tab) }
    // The cape tab only exists while the account has capes; saved state may outlive that.
    LaunchedEffect(wardrobe.capes) {
        if (!wardrobe.capes && tab == "cape") tab = "skin"
    }
    if (wide) {
        // Medium and expanded windows pin the preview beside the scrolling library.
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.lg)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            ) {
                PreviewCard(wardrobe, short, Modifier.fillMaxWidth())
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
                contentPadding = PaddingValues(bottom = HorizonSpacing.xl),
            ) {
                item { LocalGallery(wardrobe, tab, actions) { tab = it } }
                item { CloudSection(wardrobe, tab) }
                item { NoteCard(wardrobe) }
            }
        }
    } else {
        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            contentPadding = PaddingValues(bottom = HorizonSpacing.xl),
        ) {
            item { PreviewCard(wardrobe, short, Modifier.fillMaxWidth()) }
            item { LocalGallery(wardrobe, tab, actions) { tab = it } }
            item { CloudSection(wardrobe, tab) }
            item { NoteCard(wardrobe) }
        }
    }
}

@Composable
private fun PreviewCard(wardrobe: WardrobeState, short: Boolean, modifier: Modifier = Modifier) {
    val bitmap = rememberFileBitmap(wardrobe.preview, wardrobe.previewStamp)
    Surface(
        shape = HorizonShapeTokens.hero,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            Modifier.padding(HorizonSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.skins_preview_description),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (short) 180.dp else 260.dp)
                        .clip(HorizonShapeTokens.media),
                )
            } else {
                Box(
                    Modifier.fillMaxWidth().height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Face,
                        contentDescription = null,
                        modifier = Modifier.size(HorizonSizes.heroAction),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallIconButton(Icons.AutoMirrored.Rounded.RotateLeft, stringResource(R.string.skins_rotate_left)) {
                    act("wardrobe_rotate", "-1")
                }
                SmallIconButton(Icons.AutoMirrored.Rounded.RotateRight, stringResource(R.string.skins_rotate_right)) {
                    act("wardrobe_rotate", "1")
                }
                SmallIconButton(Icons.Rounded.ZoomOut, stringResource(R.string.skins_zoom_out)) {
                    act("wardrobe_zoom", "out")
                }
                SmallIconButton(Icons.Rounded.ZoomIn, stringResource(R.string.skins_zoom_in)) {
                    act("wardrobe_zoom", "in")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                FilledTonalButton(
                    onClick = { act("wardrobe_model") },
                    modifier = Modifier.heightIn(min = HorizonSizes.touch),
                ) {
                    Text(
                        stringResource(
                            if (wardrobe.model == "slim") R.string.skins_model_slim
                            else R.string.skins_model_classic,
                        ),
                    )
                }
                OutlinedButton(
                    onClick = { act("wardrobe_hide_cape") },
                    modifier = Modifier.heightIn(min = HorizonSizes.touch),
                ) {
                    Icon(
                        if (wardrobe.hideCape) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(
                            if (wardrobe.hideCape) R.string.skins_show_cape else R.string.skins_hide_cape,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.size(HorizonSizes.touch),
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun LocalGallery(
    wardrobe: WardrobeState,
    tab: String,
    actions: LauncherActions,
    onTab: (String) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    Surface(
        shape = HorizonShapeTokens.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(HorizonSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            HorizonSegmented(
                options = listOf(
                    stringResource(R.string.skins_tab_skins),
                    stringResource(R.string.skins_tab_capes),
                ),
                selected = if (tab == "cape") 1 else 0,
                onSelect = { onTab(if (it == 1) "cape" else "skin") },
            )
            // The segmented control switches on its own; only the entry block below crossfades.
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    fadeIn(tween(if (reduced) 100 else HorizonMotion.ShortIn)) togetherWith
                        fadeOut(tween(if (reduced) 90 else HorizonMotion.ShortOut))
                },
                label = "wardrobe-tab",
            ) { activeTab ->
                val entries = wardrobe.entries.filter { it.kind == activeTab }
                Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                    Text(
                        if (entries.isEmpty()) {
                            stringResource(
                                if (activeTab == "cape") R.string.skins_no_local_capes else R.string.skins_no_local_skins,
                            )
                        } else {
                            stringResource(R.string.skins_local_hint)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    entries.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm), modifier = Modifier.fillMaxWidth()) {
                            row.forEach { entry ->
                                EntryCard(entry, Modifier.weight(1f))
                            }
                            repeat(2 - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = { actions.importWardrobe(activeTab) },
                        enabled = !wardrobe.damaged,
                        modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(HorizonSpacing.sm))
                        Text(
                            stringResource(
                                if (activeTab == "cape") R.string.skins_import_cape else R.string.skins_import_skin,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryCard(entry: WardrobeEntry, modifier: Modifier = Modifier) {
    val bitmap = rememberFileBitmap(entry.image)
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = HorizonShapeTokens.nested,
        color = if (entry.selected) colors.primaryContainer else colors.surfaceContainerHigh,
        modifier = modifier
            // The container colour alone is not announced: expose the selection to accessibility services.
            .selectable(
                selected = entry.selected,
                role = Role.RadioButton,
                onClick = { act("wardrobe_select", entry.index.toString()) },
            ),
    ) {
        Column(
            Modifier.padding(HorizonSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xs),
        ) {
            if (bitmap != null) {
                // The title below names the entry; the image is decorative.
                Image(
                    bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(64.dp).clip(HorizonShapeTokens.media),
                )
            } else {
                Icon(
                    Icons.Rounded.Face,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = if (entry.selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (entry.selected) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(14.dp))
                }
                Text(
                    entry.title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (entry.selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CloudSection(wardrobe: WardrobeState, tab: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = HorizonShapeTokens.card,
        color = colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(HorizonSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            Text(
                stringResource(R.string.skins_cloud_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                when (wardrobe.provider) {
                    "microsoft" -> stringResource(R.string.skins_cloud_microsoft)
                    "ely" -> stringResource(R.string.skins_cloud_ely)
                    else -> stringResource(R.string.skins_cloud_offline)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (wardrobe.busy) {
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
            // The buttons act on the cloud account, so they sit together in their own nested card.
            Surface(
                shape = HorizonShapeTokens.nested,
                color = colors.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.padding(HorizonSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                ) {
                    if (wardrobe.provider == null) {
                        OutlinedButton(
                            onClick = { act("wardrobe_use_cloud") },
                            enabled = !wardrobe.damaged,
                            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                        ) { Text(stringResource(R.string.skins_reset_default)) }
                    }
                    if (wardrobe.provider != null) {
                        FilledTonalButton(
                            onClick = { act("wardrobe_use_cloud") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                        ) {
                            Icon(Icons.Rounded.CloudDownload, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(HorizonSpacing.sm))
                            Text(stringResource(R.string.skins_use_cloud))
                        }
                        OutlinedButton(
                            onClick = { act("wardrobe_cloud") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                        ) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(HorizonSpacing.sm))
                            Text(stringResource(R.string.skins_refresh_cloud))
                        }
                        if (tab == "skin") {
                            OutlinedButton(
                                onClick = { act("wardrobe_upload") },
                                modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                            ) {
                                Icon(Icons.Rounded.CloudUpload, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(HorizonSpacing.sm))
                                Text(
                                    stringResource(
                                        if (wardrobe.provider == "microsoft") R.string.skins_upload_microsoft
                                        else R.string.skins_manage_ely,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            if (tab == "cape" && wardrobe.cloudCapes.isNotEmpty()) {
                Text(
                    stringResource(R.string.skins_cloud_capes),
                    style = MaterialTheme.typography.labelLarge,
                )
                wardrobe.cloudCapes.forEach { cape ->
                    CloudRow(
                        title = cape.title,
                        active = cape.active,
                        onClick = { act("wardrobe_cape", cape.index.toString()) },
                    )
                }
            }
            if (tab == "skin" && wardrobe.cloudSkins.isNotEmpty()) {
                Text(
                    stringResource(R.string.skins_cloud_skins),
                    style = MaterialTheme.typography.labelLarge,
                )
                wardrobe.cloudSkins.forEach { skin ->
                    // The bridge has no call to pick a cloud skin, so the row only reports state.
                    CloudRow(title = skin.title, active = skin.active)
                }
            }
        }
    }
}

/** One cloud item: a tappable row when the bridge can apply it, a status row otherwise. */
@Composable
private fun CloudRow(title: String, active: Boolean, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = HorizonShapeTokens.nested
    val color = if (active) colors.primaryContainer else colors.surfaceContainerHigh
    val contentColor = if (active) colors.onPrimaryContainer else colors.onSurface
    val content: @Composable () -> Unit = {
        Row(
            Modifier
                .heightIn(min = HorizonSizes.row)
                .padding(horizontal = HorizonSpacing.lg, vertical = HorizonSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            Text(
                title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (active) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.skins_active),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = color,
            contentColor = contentColor,
            modifier = Modifier.fillMaxWidth(),
            content = content,
        )
    } else {
        Surface(
            shape = shape,
            color = color,
            contentColor = contentColor,
            modifier = Modifier.fillMaxWidth(),
            content = content,
        )
    }
}

@Composable
private fun NoteCard(wardrobe: WardrobeState) {
    val note = when {
        wardrobe.damaged -> stringResource(R.string.skins_note_damaged)
        wardrobe.note.isNotBlank() -> wardrobe.note
        else -> stringResource(R.string.skins_note_default)
    }
    Text(
        note,
        style = MaterialTheme.typography.bodySmall,
        color = if (wardrobe.damaged) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = HorizonSpacing.sm),
    )
}

/** Small skin and cape icons, decoded off the main thread and shared through an LRU cache. */
private object SkinBitmaps {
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

/**
 * Decodes [path] on [Dispatchers.IO]; [stamp] makes a rewritten preview file decode again.
 * Mirrors the pattern in AppearanceSheet.kt.
 */
@Composable
private fun rememberFileBitmap(path: String?, stamp: Long = 0): Bitmap? {
    val key = remember(path, stamp) { path?.let { "$it#$stamp" } }
    val bitmap by produceState<Bitmap?>(null, key) {
        val file = path
        if (key == null || file == null) {
            value = null
            return@produceState
        }
        SkinBitmaps.get(key)?.let {
            value = it
            return@produceState
        }
        val decoded = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file) }.getOrNull()
        }
        if (decoded != null) SkinBitmaps.put(key, decoded)
        value = decoded
    }
    return bitmap
}
