package dev.horizon.android.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import kotlin.math.roundToInt

/** Numeric settings: a slider reads better than a list of presets. */
private val SLIDER_ROWS = setOf("render_scale", "display_hz", "worker_limit", "cache_budget_mib")

/**
 * Numeric settings open a slider instead of a preset list. Render scale is continuous (5% steps);
 * refresh rates stop at the launcher's supported values.
 */
@Composable
private fun SliderDialog(choose: Overlay.Choose, renderScale: Int, onDismiss: () -> Unit) {
    val choices = choose.options.choices
    val continuous = choose.id == "render_scale"
    var value by remember {
        mutableFloatStateOf(
            if (continuous) renderScale.toFloat() else choices.indexOfFirst { it.selected }.coerceAtLeast(0).toFloat()
        )
    }
    val label = if (continuous) "${value.roundToInt()}%" else choices.getOrNull(value.roundToInt())?.label.orEmpty()
    var error by remember { mutableStateOf<String?>(null) }
    val reducedMotion = LocalReducedMotion.current
    val apply = {
        val arg = if (continuous) value.roundToInt().toString() else choices.getOrNull(value.roundToInt())?.value
        if (arg == null) {
            onDismiss()
        } else {
            val reply = act("choose", "${choose.id}=$arg")
            if (reply.error == null) {
                onDismiss()
            } else {
                error = reply.error
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(choose.options.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = HorizonSpacing.xs)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
                if (choose.options.help.isNotBlank()) {
                    Text(
                        choose.options.help,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    label,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                if (continuous) {
                    Slider(value = value, onValueChange = { value = it }, valueRange = 25f..100f, steps = 14)
                } else if (choices.size > 1) {
                    Slider(
                        value = value,
                        onValueChange = { value = it },
                        valueRange = 0f..(choices.size - 1).toFloat(),
                        steps = choices.size - 2,
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    val ends = if (continuous) "25%" to "100%" else choices.first().label to choices.last().label
                    Text(ends.first, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(ends.second, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AnimatedVisibility(
                    visible = error != null,
                    enter = fadeIn(tween(if (reducedMotion) 100 else HorizonMotion.ShortIn)),
                    exit = fadeOut(tween(if (reducedMotion) 90 else HorizonMotion.ShortOut)),
                ) {
                    error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { SaveButton(onClick = apply) },
        dismissButton = { DiscardButton(onDismiss) },
    )
}

@Composable
fun ChooseDialog(choose: Overlay.Choose, renderScale: Int, onDismiss: () -> Unit) {
    if (choose.id in SLIDER_ROWS && choose.options.choices.isNotEmpty()) {
        SliderDialog(choose, renderScale, onDismiss)
        return
    }
    val choices = choose.options.choices
    var picked by remember { mutableStateOf(choices.firstOrNull { it.selected }?.value) }
    var error by remember { mutableStateOf<String?>(null) }
    val reducedMotion = LocalReducedMotion.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(choose.options.title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = HorizonSpacing.xs)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (choose.options.help.isNotBlank()) {
                    Text(
                        choose.options.help,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = HorizonSpacing.md),
                    )
                }
                if (isLandscape() && choices.size > 2) {
                    // Sideways the dialog is short: tiles pair up so most lists fit without scrolling.
                    Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                        choices.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm), modifier = Modifier.height(IntrinsicSize.Min)) {
                                pair.forEach { c ->
                                    Box(Modifier.weight(1f).fillMaxHeight()) {
                                        ChoiceTile(c.label, c.detail, picked == c.value, RoundedCornerShape(16.dp)) { picked = c.value }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xxs)) {
                        choices.forEachIndexed { i, c ->
                            ChoiceTile(c.label, c.detail, picked == c.value, connectedShape(i, choices.size)) {
                                picked = c.value
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = error != null,
                    enter = fadeIn(tween(if (reducedMotion) 100 else HorizonMotion.ShortIn)),
                    exit = fadeOut(tween(if (reducedMotion) 90 else HorizonMotion.ShortOut)),
                ) {
                    error?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = HorizonSpacing.sm),
                        )
                    }
                }
            }
        },
        confirmButton = {
            SaveButton(enabled = picked != null && picked != choices.firstOrNull { it.selected }?.value) {
                val reply = act("choose", "${choose.id}=$picked")
                if (reply.error == null) {
                    onDismiss()
                } else {
                    error = reply.error
                }
            }
        },
        dismissButton = { DiscardButton(onDismiss) },
    )
}

@Composable
fun EditDialog(edit: Overlay.Edit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(edit.value) }
    var error by remember { mutableStateOf<String?>(null) }
    val reducedMotion = LocalReducedMotion.current
    val save = {
        val reply = act("text", "${edit.id}=$value")
        if (reply.error == null) {
            onDismiss()
        } else {
            error = reply.error
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(edit.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = if (edit.id == "name") it.take(16) else it },
                    singleLine = true,
                    supportingText = { Text(edit.hint) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (edit.id == "render_scale") KeyboardType.Number else KeyboardType.Text,
                    ),
                    shape = HorizonShapeTokens.nested,
                )
                AnimatedVisibility(
                    visible = error != null,
                    enter = fadeIn(tween(if (reducedMotion) 100 else HorizonMotion.ShortIn)),
                    exit = fadeOut(tween(if (reducedMotion) 90 else HorizonMotion.ShortOut)),
                ) {
                    error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { SaveButton(onClick = save) },
        dismissButton = { DiscardButton(onDismiss) },
    )
}

@Composable
fun RemoveDialog(item: LocalItem, onDismiss: () -> Unit) {
    HorizonConfirmDialog(
        title = stringResource(R.string.settings_remove_addon_title),
        body = stringResource(R.string.settings_remove_addon_body, item.file),
        confirmLabel = stringResource(R.string.settings_remove_confirm),
        dismissLabel = stringResource(R.string.settings_cancel),
        destructive = true,
        onConfirm = {
            act("remove_local", item.index.toString())
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

@Composable
fun RemoveNativeDialog(id: String, onDismiss: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    HorizonConfirmDialog(
        title = stringResource(R.string.settings_remove_native_title),
        body = stringResource(R.string.settings_remove_native_body, id) + (error?.let { "\n\n$it" } ?: ""),
        confirmLabel = stringResource(R.string.settings_remove_confirm),
        dismissLabel = stringResource(R.string.settings_cancel),
        destructive = true,
        onConfirm = {
            val reply = act("native_remove", id)
            if (reply.error == null) onDismiss() else error = reply.error
        },
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ImportDialogs(documents: Documents) {
    val conflict = documents.conflict
    if (conflict != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.settings_import_conflict_title)) },
            text = { Text(stringResource(R.string.settings_import_conflict_body, conflict.name)) },
            confirmButton = {
                // Keeping both files is the safe choice; replacing is destructive and reads as one.
                if (conflict.keepBoth) {
                    Button(onClick = { act("import_conflict", "keep_both") }) {
                        Text(stringResource(R.string.settings_import_keep_both))
                    }
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { act("import_conflict", "replace") }) {
                        Text(
                            stringResource(R.string.settings_import_replace),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    TextButton(onClick = { act("import_conflict", "cancel") }) {
                        Text(stringResource(R.string.settings_cancel))
                    }
                }
            },
        )
    } else if (documents.working) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.settings_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.lg)) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    Text(documents.text ?: stringResource(R.string.settings_import_reading))
                }
            },
            confirmButton = {
                TextButton(onClick = { act("import_cancel") }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }
}
