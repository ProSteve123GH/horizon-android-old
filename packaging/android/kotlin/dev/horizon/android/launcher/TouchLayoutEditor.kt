package dev.horizon.android.launcher

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.horizon.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One game touch texture: its atlas name and, for sheet icons, the region the game samples. */
private data class EditorTexture(
    val name: String,
    val sourceOffset: IntOffset? = null,
    val sourceSize: IntSize? = null,
)

/**
 * The exact game atlas texture names drawn by `horizon-client-render/src/touch.rs`, with the
 * 18x18 `gui` sheet regions it samples for Chat, Debug and Perspective.
 */
private val EDITOR_TEXTURES = listOf(
    EditorTexture("ui/joystick_frame"), // Move
    EditorTexture("ui/sprint"),         // Sprint
    EditorTexture("ui/jump"),           // Jump
    EditorTexture("ui/sneak"),          // Sneak
    EditorTexture("ui/attack"),         // Attack
    EditorTexture("ui/interact"),       // Use
    EditorTexture("gui", IntOffset(200, 82), IntSize(18, 18)), // Chat
    EditorTexture("ui/pause_icon"),     // Pause
    EditorTexture("ui/gear"),           // Settings
    EditorTexture("ui/more-dots"),      // Inventory
    EditorTexture("gui", IntOffset(236, 82), IntSize(18, 18)), // Debug
    EditorTexture("gui", IntOffset(236, 46), IntSize(18, 18)), // Perspective
    EditorTexture("ui/joystick_knob"),  // Offhand
    EditorTexture("ui/joystick_knob"),  // Shield
)

private val CONTROL_LABEL_KEYS = listOf(
    R.string.touch_control_move, R.string.touch_control_sprint, R.string.touch_control_jump,
    R.string.touch_control_sneak, R.string.touch_control_attack, R.string.touch_control_use,
    R.string.touch_control_chat, R.string.touch_control_pause, R.string.touch_control_settings,
    R.string.touch_control_inventory, R.string.touch_control_debug, R.string.touch_control_perspective,
    R.string.touch_control_offhand, R.string.touch_control_shield,
)

/** A dedicated screen for editing one saved layout with the in-game textures. */
@Composable
fun TouchLayoutEditor(profileId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val reduced = LocalReducedMotion.current
    var snapshot by remember { mutableStateOf<JSONObject?>(null) }
    var profileName by remember { mutableStateOf("") }
    var textures by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var selected by remember { mutableStateOf(-1) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var confirmClose by remember { mutableStateOf(false) }
    val missingProfile = stringResource(R.string.touch_profile_missing)
    val dragHint = stringResource(R.string.touch_drag_hint)

    fun requestClose() {
        if (dirty) confirmClose = true else onDismiss()
    }
    BackHandler { requestClose() }

    LaunchedEffect(profileId) {
        val reply = act("touch_layouts")
        val root = reply.ok as? JSONObject
        val profiles = root?.optJSONArray("profiles")
        var found: JSONObject? = null
        if (profiles != null) {
            for (index in 0 until profiles.length()) {
                val item = profiles.optJSONObject(index) ?: continue
                if (item.optString("id") == profileId) {
                    found = item.optJSONObject("snapshot")
                    profileName = item.optString("name")
                    break
                }
            }
        }
        val loaded = found?.let { runCatching { JSONObject(it.toString()) }.getOrNull() }
        snapshot = loaded
        if (loaded == null) error = reply.error ?: missingProfile

        // The texture JNI calls stay on the main thread; Base64 and bitmap decoding do not.
        val encoded = EDITOR_TEXTURES.map { it.name }.distinct().mapNotNull { key ->
            (act("touch_texture", key).ok as? String)?.let { key to it }
        }
        val decoded = withContext(Dispatchers.IO) {
            encoded.mapNotNull { (key, value) ->
                val bitmap = runCatching {
                    val bytes = Base64.decode(value, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
                if (bitmap == null) null else key to bitmap
            }.toMap()
        }
        textures = decoded.mapValues { it.value.asImageBitmap() }
    }

    val current = snapshot
    val mode = current?.optString("mode", "crosshair") ?: "crosshair"
    val rowIndex = when (mode) {
        "tap" -> 1
        "dpad" -> 2
        else -> 0
    }
    val modeLabel = stringResource(
        when (mode) {
            "tap" -> R.string.touch_mode_tap
            "dpad" -> R.string.touch_mode_dpad
            else -> R.string.touch_mode_crosshair
        },
    )
    val controlNames = CONTROL_LABEL_KEYS.map { stringResource(it) }

    fun row(): JSONArray? = snapshot?.optJSONArray("layouts")?.optJSONArray(rowIndex)

    fun place(index: Int, x: Double, y: Double) {
        val root = snapshot ?: return
        val placement = row()?.optJSONObject(index) ?: return
        placement.put(
            "center",
            JSONArray().put(x.coerceIn(0.0, 1.0)).put(y.coerceIn(0.0, 1.0)),
        )
        snapshot = JSONObject(root.toString())
        status = null
        dirty = true
    }

    fun toggleVisibility(index: Int) {
        val root = snapshot ?: return
        val visibility = root.optJSONArray("button_visibility") ?: return
        val value = visibility.optInt(index, 0)
        visibility.put(index, if (value == 2) 0 else 2)
        snapshot = JSONObject(root.toString())
        dirty = true
    }

    fun nudge(dx: Double, dy: Double) {
        if (selected < 0) return
        val center = row()?.optJSONObject(selected)?.optJSONArray("center") ?: return
        place(selected, center.optDouble(0) + dx, center.optDouble(1) + dy)
    }

    fun save() {
        val root = snapshot ?: return
        val request = JSONObject()
            .put("id", profileId)
            .put("snapshot", JSONObject(root.toString()))
        val reply = act("touch_snapshot_save", request.toString())
        error = reply.error
        if (reply.error == null) {
            status = context.getString(R.string.touch_saved, profileName)
            dirty = false
        } else {
            status = null
        }
    }

    val colors = MaterialTheme.colorScheme
    // Only the ring's alpha animates: while dragging, the finger drives the placement itself.
    val ringAlpha by animateFloatAsState(
        targetValue = if (selected >= 0) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduced) 0 else 120),
        label = "selectionRing",
    )
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
    ) {
        HorizonTopBar(
            title = if (profileName.isBlank()) {
                stringResource(R.string.touch_edit_layout)
            } else {
                stringResource(R.string.touch_edit_named, profileName)
            },
            subtitle = stringResource(R.string.touch_mode_line, modeLabel),
            leading = {
                IconButton(onClick = { requestClose() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.touch_close))
                }
            },
        )

        Canvas(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = HorizonSpacing.lg)
                .pointerInput(rowIndex) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val row = row() ?: return@detectDragGestures
                            val slop = viewConfiguration.touchSlop
                            selected = (0 until minOf(row.length(), EDITOR_TEXTURES.size))
                                .mapNotNull { index ->
                                    val placement = row.optJSONObject(index) ?: return@mapNotNull null
                                    val center = placement.optJSONArray("center")
                                        ?: return@mapNotNull null
                                    val x = center.optDouble(0).toFloat() * size.width
                                    val y = center.optDouble(1).toFloat() * size.height
                                    val side = (
                                        placement.optDouble("size").takeIf { !it.isNaN() } ?: 0.15
                                        ).toFloat() * size.height
                                    val distance = hypot(offset.x - x, offset.y - y)
                                    if (distance <= side / 2f + slop) index to distance else null
                                }
                                .minByOrNull { it.second }
                                ?.first ?: -1
                        },
                        onDrag = { change, _ ->
                            if (selected >= 0) {
                                place(
                                    selected,
                                    (change.position.x / size.width).toDouble(),
                                    (change.position.y / size.height).toDouble(),
                                )
                            }
                        },
                    )
                },
        ) {
            val row = row() ?: return@Canvas
            val visibility = snapshot?.optJSONArray("button_visibility")
            for (index in 0 until minOf(row.length(), EDITOR_TEXTURES.size)) {
                val placement = row.optJSONObject(index) ?: continue
                val center = placement.optJSONArray("center") ?: continue
                val x = center.optDouble(0).toFloat() * size.width
                val y = center.optDouble(1).toFloat() * size.height
                val side = (
                    placement.optDouble("size").takeIf { !it.isNaN() } ?: 0.15
                    ).toFloat() * size.height
                val drawSize = side.coerceAtLeast(1f)
                val hidden = visibility?.optInt(index, 0) == 2
                val texture = EDITOR_TEXTURES[index]
                val image = textures[texture.name]
                if (image != null) {
                    drawImage(
                        image = image,
                        srcOffset = texture.sourceOffset ?: IntOffset.Zero,
                        srcSize = texture.sourceSize ?: IntSize(image.width, image.height),
                        dstOffset = IntOffset(
                            (x - drawSize / 2f).roundToInt(),
                            (y - drawSize / 2f).roundToInt(),
                        ),
                        dstSize = IntSize(drawSize.roundToInt(), drawSize.roundToInt()),
                        alpha = if (hidden) 0.35f else 1f,
                    )
                } else {
                    drawCircle(
                        color = if (hidden) Color.Gray else colors.primary,
                        radius = drawSize / 2f,
                        center = Offset(x, y),
                    )
                }
                if (index == selected) {
                    drawCircle(
                        color = colors.primary,
                        radius = drawSize / 2f + 4.dp.toPx(),
                        center = Offset(x, y),
                        alpha = ringAlpha,
                        style = Stroke(2.dp.toPx()),
                    )
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = HorizonSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
        ) {
            Spacer(Modifier.height(HorizonSpacing.xs))
            val rowLength = row()?.length() ?: 0
            if (rowLength > 0) {
                Text(
                    stringResource(R.string.touch_select_control),
                    style = MaterialTheme.typography.titleSmall,
                )
                val chipScroll = rememberScrollState()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            drawContent()
                            // Edge fade hinting at the chips past the right edge, sized to the row.
                            if (chipScroll.canScrollForward) {
                                val w = HorizonSpacing.xxl.toPx()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(Color.Transparent, colors.surface),
                                    ),
                                    topLeft = Offset(size.width - w, 0f),
                                    size = Size(w, size.height),
                                )
                            }
                        },
                ) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(chipScroll),
                        horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
                    ) {
                        for (index in 0 until minOf(rowLength, controlNames.size)) {
                            FilterChip(
                                selected = selected == index,
                                onClick = { selected = index },
                                label = { Text(controlNames[index]) },
                                shape = HorizonShapeTokens.chip,
                                modifier = Modifier.heightIn(min = HorizonSizes.touch),
                            )
                        }
                    }
                }
            }
            if (selected >= 0) {
                Text(
                    stringResource(
                        R.string.touch_selected,
                        controlNames.getOrNull(selected)
                            ?: stringResource(R.string.touch_editor_custom_key),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.xs),
                ) {
                    IconButton(onClick = { nudge(-0.01, 0.0) }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            stringResource(R.string.touch_move_left),
                        )
                    }
                    IconButton(onClick = { nudge(0.01, 0.0) }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForward,
                            stringResource(R.string.touch_move_right),
                        )
                    }
                    IconButton(onClick = { nudge(0.0, -0.01) }) {
                        Icon(
                            Icons.Rounded.ArrowUpward,
                            stringResource(R.string.touch_move_up),
                        )
                    }
                    IconButton(onClick = { nudge(0.0, 0.01) }) {
                        Icon(
                            Icons.Rounded.ArrowDownward,
                            stringResource(R.string.touch_move_down),
                        )
                    }
                }
            } else {
                Text(dragHint, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                Button(
                    onClick = { save() },
                    enabled = current != null,
                    modifier = Modifier.weight(1f).heightIn(min = HorizonSizes.touch),
                ) { Text(stringResource(R.string.touch_save_layout)) }
                OutlinedButton(
                    onClick = { if (selected >= 0) toggleVisibility(selected) },
                    enabled = selected >= 0,
                    modifier = Modifier.weight(1f).heightIn(min = HorizonSizes.touch),
                ) { Text(stringResource(R.string.touch_toggle_visibility)) }
            }
            Text(
                stringResource(R.string.touch_custom_keys_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            error?.let { HorizonErrorBanner(it, dismiss = { error = null }) }
            Spacer(Modifier.height(HorizonSpacing.xs))
        }
    }

    if (confirmClose) {
        HorizonConfirmDialog(
            title = stringResource(R.string.touch_discard_title),
            body = stringResource(R.string.touch_discard_body),
            confirmLabel = stringResource(R.string.touch_discard_confirm),
            dismissLabel = stringResource(R.string.touch_keep_editing),
            destructive = true,
            onConfirm = {
                confirmClose = false
                onDismiss()
            },
            onDismiss = { confirmClose = false },
        )
    }
}
