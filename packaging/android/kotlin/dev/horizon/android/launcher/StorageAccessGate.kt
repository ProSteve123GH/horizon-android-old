package dev.horizon.android.launcher

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import dev.horizon.android.R

/** True when this install can read and write the shared storage folder. */
fun hasAllFilesAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED
    }

/**
 * Opens the per-app all-files-access page (Android 11+) or the application list
 * fallback for OEM skins that do not host it. Returns false if nothing could be
 * opened. Android 9/10 use the legacy permission instead (see the gate below).
 */
fun openAllFilesSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 30) return true
    val intent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    )
    if (runCatching { context.startActivity(intent) }.isFailure) {
        return openApplicationsSettings(context)
    }
    return true
}

/** The system app list, the last fallback when a per-app settings page is missing. */
fun openApplicationsSettings(context: Context): Boolean = runCatching {
    context.startActivity(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))
}.isSuccess

/**
 * This app's own settings page, where Android lists All files access under Permissions;
 * falls back to the application list when even that page cannot be opened.
 */
fun openAppSettings(context: Context): Boolean = runCatching {
    context.startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ),
    )
}.isSuccess || openApplicationsSettings(context)

/** The one shared folder, for every build: the dev/release distinction is gone. */
fun sharedStorageDir(): java.io.File =
    java.io.File(Environment.getExternalStorageDirectory(), "Horizon-Android")

/** Full-screen explanation shown until all-files access is granted. */
@Composable
fun StorageAccessGate(onRecheck: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf(false) }
    val requestLegacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onRecheck() else error = true
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            // Clear of the system bars, and scrollable so the explanation and both buttons
            // stay reachable in landscape, at large font scales or on short screens.
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = HorizonSpacing.lg, vertical = HorizonSpacing.xxl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // One hero card holds the whole gate: mark, what is needed, how to get it, the action.
            Surface(
                modifier = Modifier.widthIn(max = HorizonSizes.sheetMaxWidth).fillMaxWidth(),
                shape = HorizonShapeTokens.hero,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(
                    Modifier.padding(HorizonSpacing.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        shape = HorizonShapeTokens.iconTile,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(HorizonSizes.heroAction),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            HorizonMark(Modifier.size(HorizonSizes.iconTile))
                        }
                    }
                    Spacer(Modifier.height(HorizonSpacing.xl))
                    Text(
                        stringResource(R.string.gate_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(HorizonSpacing.sm))
                    Text(
                        stringResource(R.string.gate_body),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.widthIn(max = HorizonSizes.sheetMaxWidth),
                    )
                    Spacer(Modifier.height(HorizonSpacing.md))
                    Text(
                        stringResource(R.string.gate_step),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.widthIn(max = HorizonSizes.sheetMaxWidth),
                    )
                    Spacer(Modifier.height(HorizonSpacing.xl))
                    FilledTonalButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 30) {
                                error = !openAllFilesSettings(context)
                            } else {
                                requestLegacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            }
                        },
                        modifier = Modifier.heightIn(min = HorizonSizes.touch),
                    ) {
                        Text(stringResource(R.string.gate_button))
                    }
                    if (error) {
                        Spacer(Modifier.height(HorizonSpacing.md))
                        Text(
                            stringResource(R.string.gate_error),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(HorizonSpacing.sm))
                        TextButton(onClick = { if (openAppSettings(context)) error = false }) {
                            Text(stringResource(R.string.gate_open_app_settings))
                        }
                    }
                    Spacer(Modifier.height(HorizonSpacing.lg))
                    Text(
                        stringResource(R.string.gate_status),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
