package dev.horizon.android.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Entry point kept for the rest of the launcher. The landing page, category
 * cards, detail pages, search and About block live in [SettingsRoot] and its
 * `settings/sections` helpers; the dialogs live in `SettingsDialogs.kt`,
 * `AccountSheet.kt` and `StorageDialogs.kt`. This wrapper only owns the
 * storage dialog state.
 */
@Composable
fun SettingsScreen(
    state: Snapshot,
    wide: Boolean,
    extraWide: Boolean,
    actions: LauncherActions,
    onGameFiles: () -> Unit,
) {
    // Survives rotation: the storage dialog reopens instead of vanishing.
    var storageOpen by rememberSaveable { mutableStateOf(false) }
    dev.horizon.android.launcher.settings.SettingsRoot(
        state = state,
        wide = wide,
        extraWide = extraWide,
        actions = actions,
        onGameFiles = onGameFiles,
        onStorage = { storageOpen = true },
    )
    if (storageOpen) {
        StorageDialog(state.storage, onDismiss = { storageOpen = false })
    }
}
