package dev.horizon.android.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.horizon.android.R

/** The account bottom sheet: identity, saved accounts and every sign-in form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(state: Snapshot, actions: LauncherActions, onDismiss: () -> Unit) {
    var elyOpen by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // The padding is applied after the scroll, so it is part of the scroll range: the last
        // control can scroll above the bottom inset instead of ending on the sheet's clipped
        // edge, and the sheet still hugs its content when the form is short.
        val scroll = Modifier.verticalScroll(rememberScrollState())
        if (LocalLayoutConfig.current.wide) {
            // Wide windows: who you are on the left, how to sign in on the right.
            // The whole sheet scrolls; the identity column centres against the sign-in column's height.
            Row(
                Modifier.fillMaxWidth().then(scroll).padding(horizontal = HorizonSpacing.xl)
                    .padding(bottom = HorizonSpacing.xl).height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.xl),
            ) {
                Column(
                    Modifier.weight(0.85f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AccountIdentity(state, actions)
                    SavedAccounts(state.account, onDismiss)
                }
                Column(
                    Modifier.weight(1.15f),
                    verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AccountForm(
                        account = state.account,
                        elyOpen = elyOpen,
                        onEly = { elyOpen = true },
                        onBack = { elyOpen = false },
                    )
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().then(scroll).padding(horizontal = HorizonSpacing.xl)
                    .padding(bottom = HorizonSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AccountIdentity(state, actions)
                SavedAccounts(state.account, onDismiss)
                Spacer(Modifier.height(HorizonSpacing.md))
                AccountForm(
                    account = state.account,
                    elyOpen = elyOpen,
                    onEly = { elyOpen = true },
                    onBack = { elyOpen = false },
                )
            }
        }
    }
}

/**
 * The sign-in page and the Ely form swap in place inside the sheet; only the form area
 * crossfades, never the bottom sheet itself.
 */
@Composable
private fun AccountForm(account: Account, elyOpen: Boolean, onEly: () -> Unit, onBack: () -> Unit) {
    val reducedMotion = LocalReducedMotion.current
    AnimatedContent(
        targetState = elyOpen,
        transitionSpec = {
            if (reducedMotion) fadeIn(tween(100)) togetherWith fadeOut(tween(90))
            else fadeIn(tween(HorizonMotion.ShortIn)) togetherWith fadeOut(tween(HorizonMotion.ShortOut))
        },
        modifier = Modifier.fillMaxWidth(),
        label = "account-form",
    ) { open ->
        if (open) ElyForm(account, onBack = onBack) else Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { AccountSignIn(account, onEly = onEly) }
    }
}

@Composable
private fun SavedAccounts(account: Account, onDismiss: () -> Unit) {
    if (account.saved.isEmpty() && account.offlineName.isBlank()) return
    val playerDefault = stringResource(R.string.account_player_default)
    val offlineLabel = stringResource(
        R.string.account_offline_label,
        account.offlineName.ifBlank { playerDefault },
    )
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(HorizonSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.account_saved_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        val offlineSelected = account.saved.none { it.selected }
        SavedAccountRow(
            icon = Icons.Rounded.Person,
            title = offlineLabel,
            detail = null,
            selected = offlineSelected,
            onClick = {
                act("select_offline")
                onDismiss()
            },
        )
        account.saved.forEach { saved ->
            SavedAccountRow(
                icon = if (saved.provider == "ely") Icons.Rounded.Public else Icons.Rounded.Person,
                title = saved.name,
                detail = if (saved.provider == "ely") "Ely.by" else "Microsoft",
                selected = saved.selected,
                onClick = {
                    act("select_account", saved.key)
                    onDismiss()
                },
            )
        }
    }
}

/** One saved identity: an icon tile, the name and provider, and the selected state. */
@Composable
private fun SavedAccountRow(
    icon: ImageVector,
    title: String,
    detail: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = HorizonShapeTokens.nested,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .heightIn(min = HorizonSizes.row)
                .padding(horizontal = HorizonSpacing.md, vertical = HorizonSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
        ) {
            Surface(
                shape = HorizonShapeTokens.iconTile,
                color = if (selected) colors.secondaryContainer else colors.surfaceContainerHighest,
                modifier = Modifier.size(HorizonSizes.iconTile),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
            if (selected) {
                Icon(Icons.Rounded.Check, stringResource(R.string.account_selected), Modifier.size(20.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ElyForm(account: Account, onBack: () -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(HorizonSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.account_ely_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.account_ely_note),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text(stringResource(R.string.account_username)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.account_password)) },
            singleLine = true,
            visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None
            else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { showPassword = !showPassword }) {
                    Text(
                        stringResource(
                            if (showPassword) R.string.account_hide_password
                            else R.string.account_show_password,
                        ),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = otp,
            onValueChange = { otp = it },
            label = { Text(stringResource(R.string.account_two_factor)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                act(
                    "ely_sign_in",
                    org.json.JSONObject()
                        .put("username", username)
                        .put("password", password)
                        .put("otp", otp)
                        .toString(),
                )
                password = ""
            },
            enabled = username.isNotBlank() && password.isNotEmpty() && !account.pending,
            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
        ) { Text(stringResource(R.string.account_sign_in_ely)) }
        if (account.pending) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = { act("cancel_login") }) {
                Text(stringResource(R.string.account_cancel_sign_in))
            }
        }
        if (account.message.isNotBlank()) {
            Text(
                account.message,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onBack) { Text(stringResource(R.string.account_back_to_sign_in)) }
    }
}

/** Avatar, name and status, with Log out (or Log in offline) right under them. */
@Composable
private fun AccountIdentity(state: Snapshot, actions: LauncherActions) {
    val account = state.account
    val playerDefault = stringResource(R.string.account_player_default)
    val offlineNameTitle = stringResource(R.string.account_offline_name_title)
    val offlineNameHint = stringResource(R.string.account_offline_name_hint)
    Avatar(account, 64.dp)
    Text(
        account.profile ?: state.config.name.ifBlank { playerDefault },
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        account.status,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        color = if (account.signedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Someone is logged in with a Microsoft account or an offline name; logging out of either
    // turns the button into "Log in offline".
    val microsoft = account.profile != null
    var confirm by remember { mutableStateOf(false) }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
            title = { Text(stringResource(R.string.account_sign_out_title), fontWeight = FontWeight.Bold) },
            text = {
                // Provider-independent: Ely.by accounts also have a profile name, and signing out
                // never touches the worlds on this phone.
                Text(
                    if (microsoft) stringResource(R.string.account_sign_out_body, account.profile.orEmpty())
                    else stringResource(R.string.account_sign_out_offline_body),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (microsoft) act("sign_out") else act("text", "name=")
                        confirm = false
                    },
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(HorizonSpacing.sm))
                    Text(stringResource(R.string.account_sign_out))
                }
            },
            dismissButton = { DiscardButton { confirm = false } },
        )
    }
    if (microsoft || state.config.name.isNotBlank()) {
        OutlinedButton(
            onClick = { confirm = true },
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.heightIn(min = HorizonSizes.touch),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(18.dp))
            Spacer(Modifier.width(HorizonSpacing.sm))
            Text(stringResource(R.string.account_sign_out))
        }
    } else {
        FilledTonalButton(
            onClick = {
                actions.edit(
                    "name",
                    offlineNameTitle,
                    "",
                    offlineNameHint,
                )
            },
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.heightIn(min = HorizonSizes.touch),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Login, null, Modifier.size(18.dp))
            Spacer(Modifier.width(HorizonSpacing.sm))
            Text(stringResource(R.string.account_log_in_offline))
        }
    }
}

/** Microsoft sign-in: the device code when one is open, the message, and the sign-in buttons. */
@Composable
private fun AccountSignIn(account: Account, onEly: () -> Unit) {
    account.code?.let { code ->
        Surface(
            shape = HorizonShapeTokens.card,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(HorizonSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(HorizonSpacing.sm),
            ) {
                Text(stringResource(R.string.account_code_heading), style = MaterialTheme.typography.labelLarge)
                Text(
                    code.userCode,
                    style = MaterialTheme.typography.displaySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(HorizonSpacing.sm)) {
                    FilledTonalButton(
                        onClick = { act("copy_code") },
                        modifier = Modifier.heightIn(min = HorizonSizes.touch),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(HorizonSpacing.sm))
                        Text(stringResource(R.string.account_copy_code))
                    }
                    Button(
                        onClick = { act("open_link") },
                        modifier = Modifier.heightIn(min = HorizonSizes.touch),
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(HorizonSpacing.sm))
                        Text(stringResource(R.string.account_open_microsoft))
                    }
                }
            }
        }
    }
    val message = account.message.ifBlank {
        if (account.signedIn) stringResource(R.string.account_saved_secure)
        else stringResource(R.string.account_password_note)
    }
    Text(
        message,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
    if (account.needsReview) {
        OutlinedButton(
            onClick = { act("review_app") },
            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
        ) { Text(stringResource(R.string.account_request_approval)) }
    }
    if (account.pending) {
        LinearWavyProgressIndicatorCompat()
        OutlinedButton(
            onClick = { act("cancel_login") },
            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
        ) {
            Text(stringResource(R.string.account_cancel_sign_in))
        }
    } else {
        Button(
            onClick = { act("sign_in") },
            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
        ) {
            Text(
                stringResource(
                    if (account.signedIn) R.string.account_switch_microsoft
                    else R.string.account_sign_in_microsoft,
                ),
            )
        }
        FilledTonalButton(
            onClick = { act("device_sign_in") },
            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
        ) {
            Text(stringResource(R.string.account_use_device_code))
        }
        OutlinedButton(
            onClick = onEly,
            modifier = Modifier.fillMaxWidth().heightIn(min = HorizonSizes.touch),
        ) {
            Icon(Icons.Rounded.Public, null, Modifier.size(18.dp))
            Spacer(Modifier.width(HorizonSpacing.sm))
            Text(stringResource(R.string.account_sign_in_ely))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LinearWavyProgressIndicatorCompat() {
    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
}
