package dev.horizon.android.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        val scroll = Modifier.verticalScroll(rememberScrollState())
        if (LocalLayoutConfig.current.wide) {
            // Wide windows: who you are on the left, how to sign in on the right.
            // The whole sheet scrolls; the identity column centres against the sign-in column's height.
            Row(
                Modifier.fillMaxWidth().then(scroll).padding(horizontal = 24.dp).padding(bottom = 24.dp).height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(
                    Modifier.weight(0.85f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AccountIdentity(state, actions)
                    SavedAccounts(state.account, onDismiss)
                }
                VerticalDivider()
                Column(
                    Modifier.weight(1.15f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp).then(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AccountIdentity(state, actions)
                SavedAccounts(state.account, onDismiss)
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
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
        if (open) ElyForm(account, onBack = onBack) else AccountSignIn(account, onEly = onEly)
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
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Saved accounts",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        val offlineSelected = account.saved.none { it.selected }
        Surface(
            onClick = {
                act("select_offline")
                onDismiss()
            },
            shape = RoundedCornerShape(18.dp),
            color = if (offlineSelected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Person, null, Modifier.size(20.dp))
                Text(
                    offlineLabel,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (offlineSelected) Icon(Icons.Rounded.Check, "Selected")
            }
        }
        account.saved.forEach { saved ->
            Surface(
                onClick = {
                    act("select_account", saved.key)
                    onDismiss()
                },
                shape = RoundedCornerShape(18.dp),
                color = if (saved.selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        if (saved.provider == "ely") Icons.Rounded.Public else Icons.Rounded.Person,
                        null,
                        Modifier.size(20.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(saved.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (saved.provider == "ely") "Ely.by" else "Microsoft",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (saved.selected) Icon(Icons.Rounded.Check, "Selected")
                }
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Ely.by account", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            "Credentials go only to authserver.ely.by and are not saved on this device.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username or email") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None
            else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { showPassword = !showPassword }) {
                    Text(if (showPassword) "Hide" else "Show")
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = otp,
            onValueChange = { otp = it },
            label = { Text("Two-factor code (optional)") },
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
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Sign in with Ely.by") }
        if (account.pending) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = { act("cancel_login") }) { Text("Cancel sign-in") }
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
                    Spacer(Modifier.width(8.dp))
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
        ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Log out")
        }
    } else {
        FilledTonalButton(
            onClick = { actions.edit("name", "Offline player name", "", "Up to 16 characters") },
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Login, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Log in offline")
        }
    }
}

/** Microsoft sign-in: the device code when one is open, the message, and the sign-in buttons. */
@Composable
private fun AccountSignIn(account: Account, onEly: () -> Unit) {
    account.code?.let { code ->
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.account_code_heading), style = MaterialTheme.typography.labelLarge)
                Text(
                    code.userCode,
                    style = MaterialTheme.typography.displaySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { act("copy_code") }) {
                        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(18.dp))
                        Text("  Copy")
                    }
                    Button(onClick = { act("open_link") }) {
                        Icon(Icons.Rounded.OpenInBrowser, null, Modifier.size(18.dp))
                        Text("  Open Microsoft")
                    }
                }
            }
        }
    }
    val message = account.message.ifBlank {
        if (account.signedIn) "Account saved securely. Sessions renew automatically."
        else "Your password is entered in Microsoft's browser, never here."
    }
    Text(message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (account.needsReview) {
        OutlinedButton(onClick = { act("review_app") }) { Text("Request Minecraft API approval") }
    }
    if (account.pending) {
        LinearWavyProgressIndicatorCompat()
        OutlinedButton(onClick = { act("cancel_login") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Cancel sign-in")
        }
    } else {
        Button(onClick = { act("sign_in") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (account.signedIn) "Switch Microsoft account" else "Sign in with Microsoft")
        }
        FilledTonalButton(onClick = { act("device_sign_in") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Use a device code instead")
        }
        OutlinedButton(onClick = onEly, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.Public, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sign in with Ely.by")
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LinearWavyProgressIndicatorCompat() {
    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
}
