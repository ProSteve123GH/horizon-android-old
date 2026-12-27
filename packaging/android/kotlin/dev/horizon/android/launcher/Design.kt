package dev.horizon.android.launcher

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/**
 * The launcher's shared design tokens: window size classes, corner shapes and spacing. Screens read
 * these instead of hardcoding their own sizes, so the Material 3 redesign stays consistent.
 */

/** How much horizontal room the window has, following Material's window size classes. */
enum class WindowWidth { Compact, Medium, Expanded }

/**
 * The layout decisions one window size implies. [wide] is true whenever [width] is not Compact.
 */
data class LayoutConfig(val width: WindowWidth, val short: Boolean, val wide: Boolean)

/**
 * Compact below 600dp, medium from 600dp and expanded from 840dp. [short] marks a window too low
 * for tall headers and side-by-side sheets (a phone in landscape).
 */
fun layoutConfigFor(widthDp: Float, heightDp: Float): LayoutConfig {
    val width = when {
        widthDp < 600f -> WindowWidth.Compact
        widthDp < 840f -> WindowWidth.Medium
        else -> WindowWidth.Expanded
    }
    return LayoutConfig(width = width, short = heightDp < 520f, wide = width != WindowWidth.Compact)
}

val LocalLayoutConfig = staticCompositionLocalOf { LayoutConfig(WindowWidth.Compact, false, false) }

/** True when the system asks for less motion; animations should then cut instead of slide. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Durations in ms (Horizon's motion): exits are always shorter than enters. */
object HorizonMotion {
    const val MicroOut = 90
    const val MicroIn = 150
    const val ShortOut = 150
    const val ShortIn = 200
    const val MediumOut = 220
    const val MediumIn = 300
    const val LongOut = 300
    const val LongIn = 400
}

/** Reads the current window's size and classifies it with [layoutConfigFor]. */
@Composable
fun rememberLayoutConfig(): LayoutConfig {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        layoutConfigFor(
            widthDp = configuration.screenWidthDp.toFloat(),
            heightDp = configuration.screenHeightDp.toFloat(),
        )
    }
}

/** The launcher's corner scale: hero surfaces, cards, connected rows, tiles and chips. */
data class HorizonShapes(
    val hero: Shape,
    val card: Shape,
    val rowOuter: Shape,
    val rowInner: Shape,
    val tile: Shape,
    val iconTile: Shape,
    val chip: Shape,
    val dialog: Shape,
    val panel: Shape = RoundedCornerShape(20.dp),
    val nested: Shape = RoundedCornerShape(18.dp),
    val media: Shape = RoundedCornerShape(12.dp),
    val badge: Shape = RoundedCornerShape(10.dp),
)

val HorizonShapeTokens = HorizonShapes(
    hero = RoundedCornerShape(28.dp),
    card = RoundedCornerShape(24.dp),
    rowOuter = RoundedCornerShape(20.dp),
    rowInner = RoundedCornerShape(6.dp),
    tile = RoundedCornerShape(16.dp),
    iconTile = RoundedCornerShape(14.dp),
    chip = CircleShape,
    dialog = RoundedCornerShape(28.dp),
)

/** The shared shape tokens; screens read them through this local as the redesign adopts them. */
val LocalHorizonShapes = staticCompositionLocalOf { HorizonShapeTokens }

/** The launcher's shared spacing scale (2/4/8/12/16/24/32/48dp); screens use it instead of ad-hoc padding. */
object HorizonSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val huge = 48.dp
}

/** The launcher's shared element sizes, so targets stay thumb-sized and pages stay readable. */
object HorizonSizes {
    val touch = 48.dp
    val row = 56.dp
    val rowWide = 72.dp
    val heroAction = 72.dp
    val heroIcon = 56.dp
    val iconTile = 40.dp
    val iconTileWide = 48.dp
    val pageMaxWidth = 960.dp
    val sheetMaxWidth = 720.dp
}

/** The launcher's elevation scale: flat surfaces, raised cards and overlays. */
object HorizonElevation {
    val flat = 0.dp
    val raised = 1.dp
    val overlay = 6.dp
}
