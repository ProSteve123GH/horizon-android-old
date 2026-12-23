// Owned by the Compose launcher redesign (Android fork). This file holds the
// cold-start splash and the small loading-state types shared with LauncherApp.
package dev.horizon.android.launcher

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.horizon.android.R

/**
 * The lifecycle of the very first native snapshot. Kept here, next to the splash that
 * consumes it, so [LauncherApp] can drive one state machine for both the overlay and
 * the page underneath. [Failed] is terminal only until a retry or the poll recovers.
 */
internal sealed interface SnapshotState {
    data object Loading : SnapshotState
    data class Ready(val snapshot: Snapshot) : SnapshotState
    data class Failed(val message: String) : SnapshotState
}

/** True when the user turned animations off in Android's accessibility settings. */
@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    // Read the scale again on configuration changes instead of caching the first value forever.
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Full-screen splash shown while the first snapshot loads. It overlays [LauncherContent]
 * and animates out (fade) once the load reaches either [SnapshotState.Ready] or
 * [SnapshotState.Failed]; on failure the retry panel lives in the mounted scaffold beneath.
 * When the OS animator scale is 0, every duration collapses to zero and nothing animates.
 */
@Composable
internal fun LaunchSplash(visible: Boolean, modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    // The mark only scales 0.95 -> 1; alpha is the visibility fade below, so it is not doubled here.
    val appear: Float by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween<Float>(durationMillis = if (reduced) 0 else HorizonMotion.LongIn),
        label = "splash-appear",
    )
    val markScale = if (reduced) 1f else 0.95f + 0.05f * appear
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween<Float>(durationMillis = if (reduced) 0 else HorizonMotion.LongIn)),
        exit = fadeOut(tween<Float>(durationMillis = if (reduced) 0 else HorizonMotion.LongOut)),
        modifier = modifier,
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Box(
                Modifier.fillMaxSize().padding(HorizonSpacing.xl),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // The mark sits in a hero plate so the splash reads as the app's cover,
                    // not as a spinner on an empty surface.
                    Surface(
                        shape = HorizonShapeTokens.hero,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.size(128.dp),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            HorizonMark(
                                Modifier
                                    .size(72.dp)
                                    .graphicsLayer {
                                        scaleX = markScale
                                        scaleY = markScale
                                    },
                            )
                        }
                    }
                    Spacer(Modifier.height(HorizonSpacing.xl))
                    LoadingIndicator()
                    Spacer(Modifier.height(HorizonSpacing.md))
                    Text(
                        stringResource(R.string.splash_starting),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Shown when the engine tables could not be unpacked: the launcher cannot start the native
 * bridge without them, so this replaces the gate until a retry succeeds.
 */
@Composable
internal fun EngineDataError(message: String?, onRetry: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            // Keep the message and the retry button clear of the system bars, and scrollable
            // so they stay reachable in landscape, at large font scales or on short screens.
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = HorizonSpacing.xxl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HorizonMark(Modifier.size(72.dp))
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.launcher_engine_data_failed),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            if (!message.isNullOrBlank()) {
                Spacer(Modifier.height(HorizonSpacing.sm))
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(HorizonSpacing.xl))
            FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.launcher_retry)) }
        }
    }
}
