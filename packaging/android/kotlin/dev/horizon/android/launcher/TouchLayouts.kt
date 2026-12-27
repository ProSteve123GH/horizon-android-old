package dev.horizon.android.launcher

import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import org.json.JSONObject

private fun JSONObject.nullableString(key: String): String? {
    val value = opt(key)
    return (value as? String)?.takeIf { it.isNotBlank() }
}

/** The fixed controls, in the engine's `Control::ALL` order (bridge.rs CONTROL_LABELS). */
private val TOUCH_CONTROL_LABEL_KEYS = listOf(
    R.string.touch_control_move,
    R.string.touch_control_sprint,
    R.string.touch_control_jump,
    R.string.touch_control_sneak,
    R.string.touch_control_attack,
    R.string.touch_control_use,
    R.string.touch_control_chat,
    R.string.touch_control_pause,
    R.string.touch_control_settings,
    R.string.touch_control_inventory,
    R.string.touch_control_debug,
    R.string.touch_control_perspective,
    R.string.touch_control_offhand,
    R.string.touch_control_shield,
)

/** Which placements row a snapshot's control mode draws, the engine's `Mode::index`. */
private val TOUCH_MODE_ROWS = mapOf("crosshair" to 0, "tap" to 1, "dpad" to 2)

internal data class TouchProfile(
    val id: String,
    val name: String,
    val selected: Boolean,
    val valid: Boolean,
    val snapshot: JSONObject,
) {
    companion object {
        fun parse(item: JSONObject): TouchProfile = TouchProfile(
            id = item.optString("id"),
            name = item.optString("name"),
            selected = item.optBoolean("selected"),
            valid = item.optBoolean("valid", true),
            snapshot = item.optJSONObject("snapshot") ?: JSONObject(),
        )
    }
}

internal data class TouchLayoutsState(
    val instance: String,
    val instanceId: Int,
    val selected: String?,
    val selectedName: String?,
    val profiles: List<TouchProfile>,
    val modeLabel: String,
    val warning: String?,
) {
    companion object {
        fun parse(root: JSONObject): TouchLayoutsState = TouchLayoutsState(
            instance = root.optString("instance"),
            instanceId = root.optInt("instance_id"),
            selected = root.nullableString("selected"),
            selectedName = root.nullableString("selected_name"),
            profiles = root.optJSONArray("profiles")?.let { list ->
                List(list.length()) { index -> TouchProfile.parse(list.getJSONObject(index)) }
            }.orEmpty(),
            modeLabel = root.optString("mode_label"),
            warning = root.nullableString("warning"),
        )
    }
}

@Composable
fun TouchLayoutsSheet(
    onDismiss: () -> Unit,
    onImportTouch: (String?) -> Unit,
    onEdit: (String) -> Unit,
) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<TouchLayoutsState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var applying by remember { mutableStateOf<TouchProfile?>(null) }
    var applyError by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<TouchProfile?>(null) }
    var deleting by remember { mutableStateOf<TouchProfile?>(null) }
    var resetting by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }
    val reduced = LocalReducedMotion.current
    // SAF document picker: the native side handles kind="touch" (importDocument).
    val touchPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportTouch(uri.toString())
    }

    fun reload() {
        val reply = act("touch_layouts")
        val root = reply.ok as? JSONObject
        if (root == null) {
            error = reply.error ?: context.getString(R.string.touch_load_failed)
        } else {
            state = TouchLayoutsState.parse(root)
            error = null
        }
    }

    // L5: the bridge call and its parse run after composition, not while remembering state.
    LaunchedEffect(Unit) { reload() }

    /** Runs an action, reloads, and returns the action's (or else the reload's) error for the caller. */
    fun applyAction(action: () -> Reply): String? {
        val reply = action()
        reload()
        return reply.error ?: error
    }

    HorizonSheet(
        title = stringResource(R.string.touch_title),
        subtitle = state?.let { stringResource(R.string.touch_subtitle, it.instance, it.modeLabel) },
        headerAction = {
            PrimaryAction(
                label = stringResource(R.string.touch_new),
                icon = Icons.Rounded.Add,
                onClick = {
                    error = null
                    dialogError = null
                    naming = true
                },
            )
        },
        onDismiss = onDismiss,
    ) {
        val current = state
        if (current == null) {
            item(key = "loading") {
                if (error == null) {
                    HorizonLoading(label = stringResource(R.string.touch_loading))
                } else {
                    HorizonErrorBanner(message = error.orEmpty(), retry = { reload() })
                }
            }
        } else {
            item(key = "hint") {
                Text(
                    stringResource(R.string.touch_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = HorizonSpacing.sm),
                )
            }
            current.selectedName?.let { name ->
                item(key = "active") {
                    Text(
                        // M27: this is the profile already in force, not one being applied.
                        stringResource(R.string.touch_active, name),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = HorizonSpacing.xs),
                    )
                }
            }
            item(key = "warning") {
                val shown = rememberFadingText(current.warning)
                AnimatedVisibility(
                    visible = current.warning != null,
                    enter = noticeEnter(reduced),
                    exit = noticeExit(reduced),
                ) {
                    Text(
                        shown.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = HorizonSpacing.xs),
                    )
                }
            }
            item(key = "error") {
                val shown = rememberFadingText(error)
                AnimatedVisibility(
                    visible = error != null,
                    enter = noticeEnter(reduced),
                    exit = noticeExit(reduced),
                ) {
                    HorizonErrorBanner(
                        message = shown.orEmpty(),
                        dismiss = { error = null },
                    )
                }
            }
            if (current.profiles.isEmpty()) {
                item(key = "empty") {
                    HorizonEmptyState(
                        icon = Icons.Rounded.TouchApp,
                        title = stringResource(R.string.touch_empty_title),
                        body = stringResource(R.string.touch_empty_body),
                    )
                }
            }
            items(current.profiles, key = { it.id }) { profile ->
                Box(
                    Modifier
                        .then(if (reduced) Modifier else Modifier.animateItem())
                        .padding(bottom = HorizonSpacing.xs),
                ) {
                    ProfileCard(
                        profile = profile,
                        shape = HorizonShapeTokens.panel,
                        onApply = {
                            applyError = null
                            applying = profile
                        },
                        onRename = {
                            dialogError = null
                            renaming = profile
                        },
                        onSave = { error = applyAction { act("touch_layout_save", profile.id) } },
                        onDuplicate = { error = applyAction { act("touch_layout_duplicate", profile.id) } },
                        onDelete = { deleting = profile },
                        onEdit = { onEdit(profile.id) },
                    )
                }
            }
            item(key = "tools") {
                Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                    OutlinedButton(
                        onClick = { touchPicker.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = HorizonSpacing.sm)
                            .heightIn(min = HorizonSizes.touch),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(HorizonSpacing.sm))
                        Text(stringResource(R.string.touch_import))
                    }
                    val draftProfile = current.profiles.firstOrNull { it.selected }
                        ?: current.profiles.firstOrNull()
                    if (draftProfile != null) {
                        OutlinedButton(
                            onClick = { onEdit(draftProfile.id) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
                        ) {
                            Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(HorizonSpacing.sm))
                            Text(stringResource(R.string.touch_editor))
                        }
                    }
                }
            }
            item(key = "reset") {
                OutlinedButton(
                    onClick = { resetting = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = HorizonSpacing.md)
                        .heightIn(min = HorizonSizes.touch),
                ) {
                    Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(HorizonSpacing.sm))
                    Text(stringResource(R.string.touch_reset))
                }
            }
            item(key = "note") {
                Text(
                    stringResource(R.string.touch_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        start = HorizonSpacing.sm,
                        top = HorizonSpacing.sm,
                        end = HorizonSpacing.sm,
                    ),
                )
            }
        }
    }

    applying?.let { profile ->
        AlertDialog(
            onDismissRequest = { applying = null },
            title = { Text(stringResource(R.string.touch_apply_title, profile.name)) },
            text = {
                Column(Modifier.heightIn(max = 460.dp)) {
                    if (profile.valid) {
                        TouchPreview(
                            profile.snapshot,
                            Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .padding(bottom = HorizonSpacing.sm),
                        )
                    } else {
                        Text(
                            stringResource(R.string.touch_apply_unreadable),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = HorizonSpacing.sm),
                        )
                    }
                    Text(
                        stringResource(R.string.touch_apply_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    applyError?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = HorizonSpacing.sm),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = profile.valid,
                    onClick = {
                        // L33: keep the dialog open with the error when applying fails.
                        val failure = applyAction { act("touch_layout_apply", profile.id) }
                        applyError = failure
                        if (failure == null) applying = null
                    },
                ) { Text(stringResource(R.string.touch_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { applying = null }) {
                    Text(stringResource(R.string.touch_cancel))
                }
            },
        )
    }

    renaming?.let { profile ->
        NameDialog(
            title = stringResource(R.string.touch_rename_title),
            initial = profile.name,
            confirm = stringResource(R.string.touch_save),
            errorProvider = { dialogError },
            onDismiss = {
                renaming = null
                dialogError = null
            },
        ) { name ->
            val request = JSONObject().put("id", profile.id).put("name", name)
            dialogError = applyAction { act("touch_layout_rename", request.toString()) }
        }
    }

    if (naming) {
        NameDialog(
            title = stringResource(R.string.touch_new_title),
            initial = "",
            confirm = stringResource(R.string.touch_save),
            errorProvider = { dialogError },
            onDismiss = {
                naming = false
                dialogError = null
            },
        ) { name ->
            dialogError = applyAction { act("touch_layout_create", name) }
        }
    }

    deleting?.let { profile ->
        HorizonConfirmDialog(
            title = stringResource(R.string.touch_delete_title, profile.name),
            body = stringResource(R.string.touch_delete_body),
            confirmLabel = stringResource(R.string.touch_delete),
            dismissLabel = stringResource(R.string.touch_cancel),
            destructive = true,
            onConfirm = {
                error = applyAction { act("touch_layout_delete", profile.id) }
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }

    if (resetting) {
        HorizonConfirmDialog(
            title = stringResource(R.string.touch_reset_title),
            body = stringResource(R.string.touch_reset_body),
            confirmLabel = stringResource(R.string.touch_reset_action),
            dismissLabel = stringResource(R.string.touch_cancel),
            destructive = true,
            onConfirm = {
                error = applyAction { act("touch_layout_reset") }
                resetting = false
            },
            onDismiss = { resetting = false },
        )
    }
}

@Composable
private fun ProfileCard(
    profile: TouchProfile,
    shape: Shape,
    onApply: () -> Unit,
    onRename: () -> Unit,
    onSave: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = shape,
        color = if (profile.selected) colors.primaryContainer else colors.surfaceContainerLow,
        onClick = onApply,
    ) {
        Column(Modifier.padding(HorizonSpacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(HorizonSizes.iconTile),
                    shape = HorizonShapeTokens.iconTile,
                    color = if (profile.selected) colors.secondaryContainer else colors.surfaceContainerHigh,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (profile.selected) {
                            Icon(Icons.Rounded.Check, null, tint = colors.onSecondaryContainer)
                        } else {
                            Icon(Icons.Rounded.TouchApp, null, tint = colors.onSurfaceVariant)
                        }
                    }
                }
                Column(Modifier.padding(start = HorizonSpacing.md).weight(1f)) {
                    Text(
                        profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (profile.selected) {
                            stringResource(R.string.touch_applied)
                        } else {
                            stringResource(R.string.touch_tap_to_apply)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (profile.selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Rounded.MoreVert, stringResource(R.string.touch_more, profile.name))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.touch_save_current)) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menu = false; onSave() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.touch_editor)) },
                            leadingIcon = { Icon(Icons.Rounded.TouchApp, null) },
                            onClick = { menu = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.touch_rename)) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menu = false; onRename() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.touch_duplicate)) },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                            onClick = { menu = false; onDuplicate() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.touch_delete)) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                            onClick = { menu = false; onDelete() },
                        )
                    }
                }
            }
            Spacer(Modifier.height(HorizonSpacing.sm))
            if (profile.valid) {
                TouchPreview(
                    profile.snapshot,
                    Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                )
            } else {
                Text(
                    stringResource(R.string.touch_unreadable),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
        }
    }
}

/**
 * A schematic preview of a snapshot: controls sit where the engine puts them,
 * at normalized coordinates on the given box. A hidden control is an outline.
 */
@Composable
private fun TouchPreview(snapshot: JSONObject, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    // Resolve the labels before the Canvas draw scope, which cannot call composables.
    val controlLabels = TOUCH_CONTROL_LABEL_KEYS.map { stringResource(it) }
    val keyLabel = stringResource(R.string.touch_preview_key)
    Canvas(modifier) {
        val mode = snapshot.optString("mode", "crosshair")
        val chosenRow = TOUCH_MODE_ROWS[mode] ?: 0
        val row = snapshot.optJSONArray("layouts")?.optJSONArray(chosenRow)
        val visibility = snapshot.optJSONArray("button_visibility")
        val fill = colors.primary.copy(alpha = 0.5f)
        val dim = colors.onSurfaceVariant.copy(alpha = 0.9f)
        if (row != null) {
            for (index in 0 until row.length()) {
                val placement = row.optJSONObject(index) ?: continue
                val center = placement.optJSONArray("center") ?: continue
                val x = center.optDouble(0)
                val y = center.optDouble(1)
                val controlSize = placement.optDouble("size")
                if (x.isNaN() || y.isNaN() || controlSize.isNaN()) continue
                val point = Offset(x.toFloat() * size.width, y.toFloat() * size.height)
                // The engine sizes a control by surface height, so both sides of
                // the placement rectangle are `size * height` pixels wide.
                val radius = (controlSize.toFloat() * size.height / 2f).coerceAtLeast(1f)
                val hidden = visibility?.optInt(index, 0) == 2
                drawCircle(
                    color = if (hidden) dim else fill,
                    radius = radius,
                    center = point,
                    style = if (hidden) Stroke(1.5.dp.toPx()) else Fill,
                )
                val label = controlLabels.getOrNull(index)
                if (label != null && radius >= 11.dp.toPx()) {
                    drawIntoCanvas { canvas ->
                        val paint = Paint()
                        paint.isAntiAlias = true
                        paint.textAlign = Paint.Align.CENTER
                        paint.textSize = 9.dp.toPx()
                        paint.color = if (hidden) dim.toArgb() else colors.onPrimary.toArgb()
                        canvas.nativeCanvas.drawText(
                            label,
                            point.x,
                            point.y + paint.textSize / 3f,
                            paint,
                        )
                    }
                }
            }
        }
        val buttons = snapshot.optJSONArray("custom_buttons")
        if (buttons != null) {
            for (button in 0 until buttons.length()) {
                val custom = buttons.optJSONObject(button) ?: continue
                val key = custom.optString("key")
                val placements = custom.optJSONArray("layouts")?.optJSONArray(chosenRow) ?: continue
                val placement = placements.optJSONObject(0) ?: continue
                val center = placement.optJSONArray("center") ?: continue
                val x = center.optDouble(0)
                val y = center.optDouble(1)
                val controlSize = placement.optDouble("size")
                if (x.isNaN() || y.isNaN() || controlSize.isNaN()) continue
                val point = Offset(x.toFloat() * size.width, y.toFloat() * size.height)
                val radius = (controlSize.toFloat() * size.height / 2f).coerceAtLeast(1f)
                drawRoundRect(
                    color = colors.tertiary.copy(alpha = 0.55f),
                    topLeft = Offset(point.x - radius, point.y - radius),
                    size = androidx.compose.ui.geometry.Size(2f * radius, 2f * radius),
                )
                if (radius >= 11.dp.toPx()) {
                    drawIntoCanvas { canvas ->
                        val paint = Paint()
                        paint.isAntiAlias = true
                        paint.textAlign = Paint.Align.CENTER
                        paint.textSize = 9.dp.toPx()
                        paint.color = colors.onTertiaryContainer.toArgb()
                        canvas.nativeCanvas.drawText(
                            customButtonLabel(key, keyLabel),
                            point.x,
                            point.y,
                            paint,
                        )
                    }
                }
            }
        }
    }
}

/** A short readable label for a custom key token in the preview. */
private fun customButtonLabel(key: String, fallback: String): String = when {
    key.isBlank() || key == "key.keyboard.unknown" -> fallback
    key.startsWith("action:") -> key.removePrefix("action:").replace('_', ' ')
    key.startsWith("key.keyboard.") -> key.removePrefix("key.keyboard.").replace('_', ' ')
        .replaceFirstChar { it.uppercase() }
    else -> fallback
}
