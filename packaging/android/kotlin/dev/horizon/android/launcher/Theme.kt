package dev.horizon.android.launcher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.core.view.WindowCompat

/** Horizon's violet, used where Android has no wallpaper colours (before Android 12). */
private val HorizonDark = darkColorScheme(
    primary = Color(0xFFCFBCFF),
    onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378A),
    onPrimaryContainer = Color(0xFFE9DDFF),
    secondary = Color(0xFFCBC2DB),
    onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458),
    onSecondaryContainer = Color(0xFFE8DEF8),
    tertiary = Color(0xFFEFB8C8),
    onTertiary = Color(0xFF4A2532),
    tertiaryContainer = Color(0xFF633B48),
    onTertiaryContainer = Color(0xFFFFD9E3),
    background = Color(0xFF141218),
    onBackground = Color(0xFFE6E0E9),
    surface = Color(0xFF141218),
    onSurface = Color(0xFFE6E0E9),
    surfaceVariant = Color(0xFF49454F),
    onSurfaceVariant = Color(0xFFCAC4D0),
    surfaceContainerLowest = Color(0xFF0F0D13),
    surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainer = Color(0xFF211F26),
    surfaceContainerHigh = Color(0xFF2B2930),
    surfaceContainerHighest = Color(0xFF36343B),
    outline = Color(0xFF948F99),
    outlineVariant = Color(0xFF49454F),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    inverseSurface = Color(0xFFE6E0E9),
    inverseOnSurface = Color(0xFF322F35),
    inversePrimary = Color(0xFF65558F),
)

/** The light twin of [HorizonDark]: the same violet roles, checked for light surfaces. */
private val HorizonLight = lightColorScheme(
    primary = Color(0xFF65558F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEADDFF),
    onPrimaryContainer = Color(0xFF21005D),
    secondary = Color(0xFF625B71),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8DEF8),
    onSecondaryContainer = Color(0xFF1D192B),
    tertiary = Color(0xFF7D5260),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD8E4),
    onTertiaryContainer = Color(0xFF31111D),
    background = Color(0xFFFDF8FD),
    onBackground = Color(0xFF1D1B20),
    surface = Color(0xFFFDF8FD),
    onSurface = Color(0xFF1D1B20),
    surfaceVariant = Color(0xFFE7E0EC),
    onSurfaceVariant = Color(0xFF49454F),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0E9F5),
    surfaceContainer = Color(0xFFE3D8EE),
    surfaceContainerHigh = Color(0xFFDCD0E6),
    surfaceContainerHighest = Color(0xFFD2C4DC),
    outline = Color(0xFF79747E),
    outlineVariant = Color(0xFFCAC4D0),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFF9DEDC),
    inverseSurface = Color(0xFF322F35),
    inverseOnSurface = Color(0xFFF5EFF7),
    inversePrimary = Color(0xFFCFBCFF),
)

/**
 * Material's default scale is sized for roomy screens; phones at high display density ran out of
 * room, so large styles step down further than body and label text.
 */
private val CompactTypography = Typography().run {
    // Letter spacing keeps its sp unit: text fields animate their label between styles, and Compose
    // cannot interpolate em against sp.
    fun TextStyle.scaled(factor: Float) = copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)
    Typography(
        displayLarge = displayLarge.scaled(0.75f),
        displayMedium = displayMedium.scaled(0.75f),
        displaySmall = displaySmall.scaled(0.75f),
        headlineLarge = headlineLarge.scaled(0.8f),
        headlineMedium = headlineMedium.scaled(0.8f),
        headlineSmall = headlineSmall.scaled(0.85f),
        titleLarge = titleLarge.scaled(0.85f),
        titleMedium = titleMedium.scaled(0.9f),
        titleSmall = titleSmall.scaled(0.92f),
        bodyLarge = bodyLarge.scaled(0.9f),
        bodyMedium = bodyMedium.scaled(0.92f),
        bodySmall = bodySmall,
        labelLarge = labelLarge.scaled(0.92f),
        labelMedium = labelMedium,
        labelSmall = labelSmall,
    )
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun String.toComposeColor(): Color? {
    val text = if (startsWith("#")) this else "#$this"
    return runCatching { Color(android.graphics.Color.parseColor(text)) }.getOrNull()
}

/**
 * Keeps Horizon's containers and neutrals and takes only the primary and tertiary roles from the
 * wallpaper scheme, so dynamic colour moves the accent without washing out the app's surfaces.
 */
private fun ColorScheme.withDynamicAccent(dynamic: ColorScheme): ColorScheme = copy(
    primary = dynamic.primary,
    onPrimary = dynamic.onPrimary,
    primaryContainer = dynamic.primaryContainer,
    onPrimaryContainer = dynamic.onPrimaryContainer,
    tertiary = dynamic.tertiary,
    onTertiary = dynamic.onTertiary,
    tertiaryContainer = dynamic.tertiaryContainer,
    onTertiaryContainer = dynamic.onTertiaryContainer,
    inversePrimary = dynamic.inversePrimary,
    surfaceTint = dynamic.primary,
)

/** Replace the primary roles while keeping Horizon's readable neutrals. */
private fun ColorScheme.withAccent(choice: AccentChoice?, dark: Boolean): ColorScheme {
    val colors = (if (dark) choice?.dark else choice?.light) ?: return this
    val primary = colors.primary.toComposeColor() ?: return this
    val inverse = (if (dark) choice?.light?.primary else choice?.dark?.primary)
        ?.toComposeColor()
        ?: inversePrimary
    val container = colors.primaryContainer.toComposeColor() ?: primaryContainer
    val onContainer = colors.onPrimaryContainer.toComposeColor() ?: onPrimaryContainer
    val onAccent = colors.onPrimary.toComposeColor() ?: onPrimary
    return copy(
        primary = primary,
        onPrimary = onAccent,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        // Tonal surfaces follow a custom accent so buttons and tiles don't stay on the old hue.
        secondary = primary,
        onSecondary = onAccent,
        secondaryContainer = container,
        onSecondaryContainer = onContainer,
        inversePrimary = inverse,
        surfaceTint = primary,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HorizonTheme(
    appearance: LauncherAppearance = LauncherAppearance(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (appearance.theme) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
    val context = LocalContext.current
    val systemAccent = appearance.accent == "system"
    val horizon = if (dark) HorizonDark else HorizonLight
    // Wallpaper colours need Android 12; Horizon's containers stay Horizon even when they exist.
    val base = if (systemAccent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        horizon.withDynamicAccent(
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context),
        )
    } else {
        horizon
    }
    val accent = appearance.accents.firstOrNull { it.key == appearance.accent }
    val colors = base.withAccent(accent, dark)

    // Explicit Light/Dark can differ from the system setting; keep the edge-to-edge icons readable.
    val view = LocalView.current
    SideEffect {
        if (!view.isInEditMode) {
            context.findActivity()?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }

    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = CompactTypography,
        content = content,
    )
}
