package dev.horizon.android.launcher.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.horizon.android.R
import dev.horizon.android.launcher.HorizonSpacing
import dev.horizon.android.launcher.LauncherActions
import dev.horizon.android.launcher.SettingRow
import dev.horizon.android.launcher.Snapshot
import dev.horizon.android.launcher.settings.SettingsCategory

/** Shared parameter set for every category page. */
internal data class SectionScope(
    val state: Snapshot,
    val actions: LauncherActions,
    val extraWide: Boolean,
    val onStorage: () -> Unit,
    val onGameFiles: () -> Unit,
)

/**
 * One category page. Storage, Mods and Accounts add their own access row, hint or shortcut;
 * every other category is just the connected row list.
 */
@Composable
internal fun CategorySection(category: SettingsCategory, rows: List<SettingRow>, scope: SectionScope) {
    when (category) {
        SettingsCategory.Storage -> StorageSection(rows, scope)
        SettingsCategory.Mods -> ModsSection(rows, scope)
        SettingsCategory.Accounts -> AccountsSection(rows, scope)
        else -> SettingsRowList(rows, scope.state, scope.actions, scope.extraWide, scope.onStorage, scope.onGameFiles)
    }
}

@Composable
private fun StorageSection(rows: List<SettingRow>, scope: SectionScope) {
    Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
        StorageAccessRow(scope.extraWide)
        SettingsRowList(rows, scope.state, scope.actions, scope.extraWide, scope.onStorage, scope.onGameFiles)
        ShortcutRow(
            icon = Icons.Rounded.Folder,
            label = stringResource(R.string.settings_game_files_browse),
            detail = stringResource(R.string.category_storage_subtitle),
            extraWide = scope.extraWide,
            onClick = scope.onGameFiles,
        )
    }
}

@Composable
private fun ModsSection(rows: List<SettingRow>, scope: SectionScope) {
    Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
        if (rows.isNotEmpty()) {
            SettingsRowList(rows, scope.state, scope.actions, scope.extraWide, scope.onStorage, scope.onGameFiles)
        }
        Text(
            stringResource(R.string.settings_mods_tabs_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = HorizonSpacing.xs),
        )
    }
}

@Composable
private fun AccountsSection(rows: List<SettingRow>, scope: SectionScope) {
    Column(verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md)) {
        if (rows.isNotEmpty()) {
            SettingsRowList(rows, scope.state, scope.actions, scope.extraWide, scope.onStorage, scope.onGameFiles)
        }
        ShortcutRow(
            icon = Icons.Rounded.Person,
            label = stringResource(R.string.settings_account_shortcut),
            detail = scope.state.account.status.ifBlank { stringResource(R.string.category_accounts_subtitle) },
            extraWide = scope.extraWide,
            onClick = scope.actions.openAccount,
        )
    }
}
