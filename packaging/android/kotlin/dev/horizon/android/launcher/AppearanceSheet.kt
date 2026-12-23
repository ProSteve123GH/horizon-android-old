package dev.horizon.android.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Draw the chosen launcher background behind every page, with a readable scrim. */
@Composable
fun LauncherBackground(appearance: LauncherAppearance) {
    val path = appearance.backgroundPath
    val background = MaterialTheme.colorScheme.background
    val bitmap by produceState<Bitmap?>(null, path, appearance.backgroundRevision) {
        value = if (path == null) {
            null
        } else {
            withContext(Dispatchers.IO) { decodeBackground(path, 1600) }
        }
    }
    Box(Modifier.fillMaxSize().background(background)) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            background.copy(alpha = 0.78f),
                            background.copy(alpha = 0.88f),
                            background.copy(alpha = 0.95f),
                        ),
                    ),
                ),
            )
        }
    }
}

@Composable
fun AppearanceSheet(
    appearance: LauncherAppearance,
    pickerError: String?,
    importing: Boolean,
    onDismiss: () -> Unit,
    onChooseBackground: () -> Unit,
    onChanged: (LauncherAppearance) -> Unit,
) {
    var current by remember { mutableStateOf(appearance) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    LaunchedEffect(appearance) { current = appearance }

    fun applyAction(method: String, arg: String = "") {
        val reply = act(method, arg)
        val value = reply.ok as? JSONObject
        if (reply.error != null || value == null) {
            actionError = reply.error ?: "The launcher did not reply."
            return
        }
        val next = LauncherAppearance.parse(value)
        current = next
        onChanged(next)
        actionError = null
    }

    val themes = current.themes.ifEmpty {
        listOf(
            ThemeChoice("system", "System default"),
            ThemeChoice("light", "Light"),
            ThemeChoice("dark", "Dark"),
        )
    }

    HorizonSheet(
        title = stringResource(R.string.appearance_title),
        subtitle = stringResource(R.string.appearance_changes_apply),
        onDismiss = onDismiss,
    ) {
        item(key = "theme") {
            Column(
                Modifier.fillMaxWidth().padding(bottom = HorizonSpacing.xl),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
            ) {
                HorizonSectionHeader(stringResource(R.string.appearance_theme))
                val themeIndex = themes.indexOfFirst { it.key == current.theme }.coerceAtLeast(0)
                HorizonSegmented(
                    options = themes.map { it.label },
                    selected = themeIndex,
                    onSelect = { index ->
                        themes.getOrNull(index)?.let { applyAction("appearance_theme", it.key) }
                    },
                )
            }
        }

        item(key = "accent") {
            Column(Modifier.fillMaxWidth().padding(bottom = HorizonSpacing.xl)) {
                HorizonSectionHeader(stringResource(R.string.appearance_accent))
                Text(
                    stringResource(R.string.appearance_accent_contrast),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = HorizonSpacing.md),
                )
                val colors = MaterialTheme.colorScheme
                val accentScroll = rememberScrollState()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            drawContent()
                            // Edge fade hinting at the chips past the right edge.
                            if (accentScroll.canScrollForward) {
                                val w = HorizonSpacing.xxl.toPx()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(Color.Transparent, colors.surfaceContainerLow),
                                    ),
                                    topLeft = Offset(size.width - w, 0f),
                                    size = Size(w, size.height),
                                )
                            }
                        },
                ) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(accentScroll),
                        horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                    ) {
                        current.accents.forEach { accent ->
                            val selected = current.accent == accent.key
                            FilterChip(
                                selected = selected,
                                onClick = { applyAction("appearance_accent", accent.key) },
                                label = { Text(accent.label, maxLines = 1) },
                                leadingIcon = { AccentDot(accent, selected = selected) },
                                shape = HorizonShapeTokens.chip,
                                modifier = Modifier.heightIn(min = HorizonSizes.touch),
                            )
                        }
                    }
                }
                if (current.accents.isEmpty()) {
                    Text(
                        stringResource(R.string.appearance_accents_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = HorizonSpacing.sm),
                    )
                }
            }
        }

        item(key = "background") {
            Column(Modifier.fillMaxWidth().padding(bottom = HorizonSpacing.xl)) {
                HorizonSectionHeader(stringResource(R.string.appearance_background))
                BackgroundPreview(current)
                Text(
                    when {
                        current.backgroundMissing ->
                            stringResource(R.string.appearance_background_missing)
                        current.hasCustomBackground ->
                            stringResource(R.string.appearance_background_private)
                        else ->
                            stringResource(R.string.appearance_background_follows_theme)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (current.backgroundMissing) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = HorizonSpacing.sm, bottom = HorizonSpacing.md),
                )
                FilledTonalButton(
                    onClick = onChooseBackground,
                    enabled = !importing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                ) {
                    Icon(Icons.Rounded.Wallpaper, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(HorizonSpacing.sm))
                    Text(
                        stringResource(
                            if (importing) R.string.appearance_importing else R.string.appearance_choose_image,
                        ),
                    )
                }
                Spacer(Modifier.height(HorizonSpacing.sm))
                OutlinedButton(
                    onClick = { applyAction("appearance_background_reset") },
                    enabled = !importing && (current.hasCustomBackground || current.backgroundMissing),
                    modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                ) {
                    Text(stringResource(R.string.appearance_use_default_background))
                }
                if (importing) {
                    Text(
                        stringResource(R.string.appearance_reading_image),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = HorizonSpacing.sm),
                    )
                }
            }
        }

        item(key = "reset") {
            OutlinedButton(
                onClick = { confirmReset = true },
                enabled = !importing,
                modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
            ) {
                Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp))
                Spacer(Modifier.width(HorizonSpacing.sm))
                Text(stringResource(R.string.appearance_reset))
            }
        }

        item(key = "error") {
            (pickerError ?: actionError)?.let { message ->
                Box(Modifier.padding(top = HorizonSpacing.md)) {
                    HorizonErrorBanner(message)
                }
            }
        }
    }

    if (confirmReset) {
        HorizonConfirmDialog(
            title = stringResource(R.string.appearance_reset_title),
            body = stringResource(R.string.appearance_reset_body),
            confirmLabel = stringResource(R.string.appearance_reset_confirm),
            onConfirm = {
                confirmReset = false
                applyAction("appearance_reset")
            },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun AccentDot(accent: AccentChoice, selected: Boolean) {
    val primary = accent.light?.primary?.toComposeColor() ?: MaterialTheme.colorScheme.primary
    val onPrimary = accent.light?.onPrimary?.toComposeColor() ?: Color.White
    if (accent.key == "system") {
        Box(
            Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(
                    Brush.sweepGradient(
                        listOf(
                            Color(0xFF65558F),
                            Color(0xFF00696A),
                            Color(0xFF8A5000),
                            Color(0xFF8E3F5A),
                            Color(0xFF65558F),
                        ),
                    ),
                ),
        )
    } else {
        Box(
            Modifier.size(18.dp).clip(CircleShape).background(primary),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    null,
                    Modifier.fillMaxSize().padding(2.dp),
                    tint = onPrimary,
                )
            }
        }
    }
}

@Composable
private fun BackgroundPreview(appearance: LauncherAppearance) {
    val reduced = LocalReducedMotion.current
    val path = appearance.backgroundPath
    val bitmap by produceState<Bitmap?>(null, path, appearance.backgroundRevision) {
        value = if (path == null) {
            null
        } else {
            withContext(Dispatchers.IO) { decodeBackground(path, 640) }
        }
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = HorizonShapeTokens.hero,
        color = colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.fillMaxWidth().height(if (path == null) 120.dp else 180.dp)) {
            AnimatedContent(
                targetState = bitmap,
                transitionSpec = {
                    if (reduced) {
                        fadeIn(tween(100)) togetherWith fadeOut(tween(90))
                    } else {
                        fadeIn(tween(HorizonMotion.ShortIn)) togetherWith
                            fadeOut(tween(HorizonMotion.ShortOut))
                    }
                },
                label = "backgroundPreview",
            ) { image ->
                if (image != null) {
                    Image(
                        bitmap = image.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, colors.surface.copy(alpha = 0.72f)),
                            ),
                        ),
                    )
                } else {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Surface(
                            shape = HorizonShapeTokens.iconTile,
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                            modifier = Modifier.size(HorizonSizes.iconTileWide),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (appearance.backgroundMissing) {
                                        Icons.Rounded.Wallpaper
                                    } else {
                                        Icons.Rounded.Photo
                                    },
                                    null,
                                    Modifier.size(24.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(HorizonSpacing.sm))
                        Text(
                            stringResource(
                                if (appearance.backgroundMissing) {
                                    R.string.appearance_saved_image_unavailable
                                } else {
                                    R.string.appearance_default_name
                                },
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            Surface(
                shape = HorizonShapeTokens.badge,
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
                modifier = Modifier.align(Alignment.TopEnd).padding(HorizonSpacing.md),
            ) {
                Text(
                    stringResource(
                        when {
                            appearance.backgroundMissing -> R.string.appearance_state_missing
                            appearance.hasCustomBackground -> R.string.appearance_state_custom
                            else -> R.string.appearance_state_default
                        },
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(
                        horizontal = HorizonSpacing.sm,
                        vertical = HorizonSpacing.xs,
                    ),
                )
            }
        }
    }
}

private fun decodeBackground(path: String, maxDimension: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
        sample *= 2
        if (sample > 1 shl 14) return null
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeFile(path, options)
}

/**
 * Copy and downscale a picked image while the picker is still fresh. The app
 * owns this bounded copy, so a later move/delete of the original cannot break
 * the launcher and decoding never allocates the original image at full size.
 */
/** * Copy and downscale a picked image while the picker is still fresh. The app * owns this bounded copy, so a later move/delete of the original cannot break * the launcher and decoding never allocates the original image at full size. * * The picked stream is opened once and copied to a partial file; bounds and * the sampled bitmap are then decoded from that file, so content providers * are only ever opened a single time. *//**
 * Copy and downscale a picked image while the picker is still fresh. The app
 * owns this bounded copy, so a later move/delete of the original cannot break
 * the launcher and decoding never allocates the original image at full size.
 *
 * The picked stream is opened once and copied to a partial file; bounds and
 * the sampled bitmap are then decoded from that file, so content providers
 * are only ever opened a single time.
 */
suspend fun importLauncherBackground(context: Context, uri: Uri): Result<Unit> =
    withContext(Dispatchers.IO) {
        val partial = File(context.filesDir, "launcher-background.partial")
        val jpg = File(context.filesDir, "launcher-background.jpg")
        runCatching {
            val resolver = context.contentResolver
            // Open the picked URI once and copy to the partial file (max 64 MiB).
            val input = resolver.openInputStream(uri) ?: error("The selected image could not be opened")
            try {
                // Copy with a 64 MiB limit so we don't OOM on large images.
                val out = partial.outputStream()
                val buf = ByteArray(1 << 16)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (total > 1L << 26) { // 64 MiB
                        error("The selected image is too large")
                    }
                }
                out.close()
            } finally {
                try { input.close() } catch (_: Exception) /* ignore */
            }
            if (partial.length() <= 0) error("The selected file is empty")

            // Decode bounds from the partial file (single open, no URI re-use).
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(partial.path, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                error("The selected file is not a supported image")
            }

            // Compute inSampleSize so the decoded bitmap fits within 1600x1600.
            var sample = 1
            while (boundsOpts.outWidth / sample > 1600 || boundsOpts.outHeight / sample > 1600) {
                sample *= 2
                if (sample > 1 shl 14) error("The selected image is too large")
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(partial.path, decodeOpts)
            if (bitmap == null) error("The selected image could not be decoded")

            // Compress as JPEG quality 90 into the final file atomically.
            try {
                val tmp = File(context.filesDir, "launcher-background.tmp")
                tmp.outputStream().buffered().use { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) {
                        error("The selected image could not be saved")
                    }
                }
                Files.move(
                    tmp.toPath(),
                    jpg.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                bitmap.recycle()
                // Clean up partial on success (it's no longer needed).
                partial.delete()
                Unit
            } catch (e: Exception) {
                // Ensure temp files are deleted on any failure.
                try { tmp.delete() } catch (_: Exception) /* ignore */
                try { partial.delete() } catch (_: Exception) /* ignore */
                throw e
            }.onFailure { e ->
                // Log the actual failure reason so it's visible in Logcat for debugging.
                Log.e("Horizon", "background import failed", e)
                // Delete partial temp file if it still exists.
                partial.delete()
            }
        }
    }
