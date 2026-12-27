package dev.horizon.android.launcher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.horizon.android.R

/**
 * The launcher's shared content card: soft tonal surface, generous radius and even padding.
 * Screens build their sections from this so spacing and elevation read as one app.
 */
@Composable
fun HorizonCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tonal: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = HorizonShapeTokens.card
    val background = if (tonal) colors.secondaryContainer else colors.surfaceContainerLow
    val foreground = if (tonal) colors.onSecondaryContainer else colors.onSurface
    val body: @Composable () -> Unit = { Column(Modifier.padding(HorizonSpacing.lg), content = content) }
    // Material's clickable Surface overload takes a non-null lambda; keep the
    // plain overload for static cards so callers can omit onClick.
    if (onClick != null) {
        Surface(
            modifier = modifier,
            shape = shape,
            color = background,
            contentColor = foreground,
            onClick = onClick,
            content = body,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = background,
            contentColor = foreground,
            content = body,
        )
    }
}

/**
 * The launcher's top bar: a title with an optional subtitle, a leading control and trailing
 * actions. Every call site lives inside a container that already pads the window insets, so the
 * app bar applies none of its own.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HorizonTopBar(
    title: String,
    subtitle: String? = null,
    leading: @Composable (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val titleText: @Composable () -> Unit = {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    // The bar sits on the screen's own background: no tinted container of its own.
    val barColors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
    if (subtitle != null) {
        TopAppBar(
            title = titleText,
            subtitle = {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = { leading?.invoke() },
            actions = actions,
            colors = barColors,
            windowInsets = WindowInsets(0),
        )
    } else {
        TopAppBar(
            title = titleText,
            navigationIcon = { leading?.invoke() },
            actions = actions,
            colors = barColors,
            windowInsets = WindowInsets(0),
        )
    }
}

/**
 * A modal bottom sheet with a standard header and lazy body. [content] receives the sheet's
 * [LazyListScope], so callers add items with the usual `item`/`items` builders.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HorizonSheet(
    title: String,
    subtitle: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
    onDismiss: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        // The sheet spans the window, but its content stays a readable column, centred on wide ones.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = HorizonSizes.sheetMaxWidth).fillMaxWidth(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = HorizonSpacing.xl),
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = HorizonSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (subtitle != null) {
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        headerAction?.invoke()
                    }
                }
                content()
            }
        }
    }
}

/**
 * One row of a settings or list section: a Material list item inside a shaped surface. With
 * [onClick] the whole row reports the tap; without it the row is static.
 */
@Composable
fun HorizonListRow(
    leading: @Composable (() -> Unit)? = null,
    title: String,
    supporting: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    shape: Shape = HorizonShapeTokens.nested,
    onClick: (() -> Unit)? = null,
) {
    val row: @Composable () -> Unit = {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = if (supporting != null) {
                { Text(supporting) }
            } else {
                null
            },
            leadingContent = leading,
            trailingContent = trailing,
        )
    }
    val container = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.row)
    if (onClick != null) {
        Surface(
            modifier = container,
            shape = shape,
            onClick = onClick,
            content = row,
        )
    } else {
        Surface(
            modifier = container,
            shape = shape,
            content = row,
        )
    }
}

/** Section heading with an optional trailing action, used above cards and grids. */
@Composable
fun HorizonSectionHeader(title: String, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = HorizonSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

/** Centered icon, title and explanation for a list or screen with nothing to show yet. */
@Composable
fun HorizonEmptyState(
    icon: ImageVector,
    title: String,
    body: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = HorizonSpacing.xl, vertical = HorizonSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
    ) {
        Surface(
            modifier = Modifier.size(HorizonSizes.iconTile),
            shape = HorizonShapeTokens.iconTile,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        action?.invoke()
    }
}

/** Inline error surface with optional retry and dismiss controls. */
@Composable
fun HorizonErrorBanner(message: String, retry: (() -> Unit)? = null, dismiss: (() -> Unit)? = null) {
    Surface(
        shape = HorizonShapeTokens.nested,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = HorizonSpacing.lg, vertical = HorizonSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (retry != null) {
                TextButton(onClick = retry) { Text(stringResource(R.string.launcher_retry)) }
            }
            if (dismiss != null) {
                IconButton(onClick = dismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.launcher_dismiss))
                }
            }
        }
    }
}

/** The launcher's busy indicator, with an optional one-line label under it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HorizonLoading(label: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LoadingIndicator()
        if (label != null) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A single-choice segmented control for two to five short options. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HorizonSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier
            .fillMaxWidth()
            .heightIn(min = HorizonSizes.touch)
            .height(IntrinsicSize.Min),
    ) {
        options.forEachIndexed { index, label ->
            SegmentedButton(
                selected = selected == index,
                onClick = { onSelect(index) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                modifier = Modifier.fillMaxHeight(),
                label = {
                    Text(
                        label,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                },
            )
        }
    }
}

/** A whole-row switch: the row toggles, the switch only reports the state. */
@Composable
fun HorizonSwitchRow(
    title: String,
    supporting: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = HorizonSizes.row)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = HorizonSpacing.lg, vertical = HorizonSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) {
                Text(
                    supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Confirmation dialog; [destructive] paints the confirm button with the error roles. */
@Composable
fun HorizonConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String = stringResource(R.string.launcher_ok),
    dismissLabel: String = stringResource(R.string.launcher_cancel),
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = HorizonShapeTokens.dialog,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismissLabel) }
        },
    )
}

/** The standard filled action button, at the 48dp touch height the launcher keeps everywhere. */
@Composable
fun PrimaryAction(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
}

/** Switch with its state drawn in the thumb, so on and off read without relying on colour. */
@Composable
fun HorizonSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        thumbContent = {
            Icon(
                if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}

/**
 * One option of a single-choice list: a tonal tile instead of a bare radio button. The picked one
 * fills with the secondary container and gets the same check badge as the active profile.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ChoiceTile(label: String, detail: String, selected: Boolean, shape: RoundedCornerShape, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = shape,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHighest,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(
            Modifier.heightIn(min = HorizonSizes.row).padding(horizontal = HorizonSpacing.lg, vertical = HorizonSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Corner shape for row [i] of [count] connected rows: large at the ends, small between. */
fun connectedShape(i: Int, count: Int, outer: Int = 20, inner: Int = 6): RoundedCornerShape {
    val top = if (i == 0) outer.dp else inner.dp
    val bottom = if (i == count - 1) outer.dp else inner.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** Dialog actions, styled like the profiles' New button: icon, label, pill. */
@Composable
fun SaveButton(enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
        Icon(Icons.Rounded.Save, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.launcher_save))
    }
}

@Composable
fun DiscardButton(onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
        Icon(Icons.Rounded.Close, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.launcher_discard))
    }
}

/** A phone held sideways (or any window wider than tall): sheets and dialogs lay out in columns. */
@Composable
fun isLandscape(): Boolean = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
