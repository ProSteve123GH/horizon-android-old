package dev.horizon.android.launcher

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.horizon.android.HorizonActivity
import dev.horizon.android.NativeBridge
import dev.horizon.android.R
import java.io.File
import java.util.concurrent.Executors

/**
 * The launcher players see first: Jetpack Compose over the Rust launcher logic.
 * The game itself runs in [HorizonActivity] in the separate `:game` process.
 *
 * All-files access is mandatory: the shared game folder is the only storage
 * mode. Until it is granted we show [StorageAccessGate] and do not start the
 * native bridge, so no native call ever sees a half-configured launcher.
 */
class LauncherActivity : ComponentActivity() {
    private val granted = mutableStateOf(false)
    // State, not a local val: the gate and the launcher are two different branches
    // of the same composition, and the notice must be consumed exactly once.
    private val crashNotice = mutableStateOf<String?>(null)
    // The engine tables are unpacked off the main thread; the gate or the splash shows until then.
    private val engineReady = mutableStateOf(false)
    private val engineError = mutableStateOf<String?>(null)
    private var bridgeStarted = false

    private companion object {
        /**
         * One copy at a time for the whole process: an activity recreated mid-copy queues
         * behind the running one instead of writing the same partial file twice. Daemon
         * threads, so a pending copy never keeps the process alive after the launcher exits.
         */
        val copyExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "engine-data-copy").apply { isDaemon = true }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Read the notice unconditionally, before any grant check: a crash from the
        // previous run must be shown as soon as the launcher composes, whether the
        // storage gate is up or the native bridge is already available.
        crashNotice.value = CrashHandler.pendingReport(this)
        granted.value = hasAllFilesAccess(this)
        prepareEngineData()
        setContent {
            CompositionLocalProvider(LocalReducedMotion provides rememberReducedMotion()) {
                // The startup branches render before the shell, so they need the theme too:
                // without it MaterialTheme falls back to its light scheme over a dark window.
                HorizonTheme {
                    val reducedMotion = LocalReducedMotion.current
                    val branch: StartupBranch = when {
                        !granted.value -> StartupBranch.Gate
                        engineError.value != null -> StartupBranch.EngineError(engineError.value)
                        else -> StartupBranch.Shell
                    }
                    // Fade between the gate, the engine error and the shell. The shell's own
                    // splash hand-off stays inside the Shell branch, untouched.
                    AnimatedContent(
                        targetState = branch,
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(tween(100)) togetherWith fadeOut(tween(0))
                            } else {
                                // Short crossfade between startup branches, on the shared motion scale.
                                fadeIn(tween(HorizonMotion.ShortIn)) togetherWith fadeOut(tween(HorizonMotion.ShortOut))
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        label = "startup",
                    ) { step ->
                        when (step) {
                            StartupBranch.Gate -> {
                                val context = LocalContext.current
                                LaunchedEffect(Unit) {
                                    crashNotice.value?.let { notice ->
                                        Toast.makeText(context, notice, Toast.LENGTH_LONG).show()
                                        CrashHandler.clear(context)
                                        crashNotice.value = null
                                    }
                                }
                                StorageAccessGate(onRecheck = ::recheck)
                            }
                            is StartupBranch.EngineError ->
                                EngineDataError(step.message, onRetry = ::prepareEngineData)
                            StartupBranch.Shell -> Box(Modifier.fillMaxSize()) {
                                if (engineReady.value) {
                                    LauncherApp(
                                        onPlay = ::startGame,
                                        onImport = { kind, uri ->
                                            NativeBridge.importDocument(this@LauncherActivity, kind, uri)
                                        },
                                        onImportNative = { uri ->
                                            NativeBridge.importNativeDocument(this@LauncherActivity, uri)
                                        },
                                        crashNotice = crashNotice.value,
                                    )
                                }
                                // The shell brings its own splash: keep this one composed on top
                                // while the engine data loads so the two cross-fade instead of cutting.
                                LaunchSplash(visible = !engineReady.value)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        recheck()
    }

    /** Re-check the grant after returning from the system settings page. */
    private fun recheck() {
        val now = hasAllFilesAccess(this)
        granted.value = now
        if (!now) return
        if (bridgeStarted) {
            // The launcher's own "resume" reload only makes sense once the bridge is up.
            // Through act(), so the composed shell also refreshes its snapshot.
            act("resume")
        } else {
            maybeStartBridge()
        }
    }

    /** NativeBridge.start registers the Activity and prepares the launcher once. */
    private fun maybeStartBridge() {
        if (bridgeStarted || !granted.value || !engineReady.value) return
        NativeBridge.start(this, filesDir.absolutePath)
        bridgeStarted = true
        // The cold start used to see a resume right after start; keep that first reload.
        NativeBridge.call("resume", "")
    }

    @Suppress("DEPRECATION") // overridePendingTransition covers every supported API; the replacement needs 34+.
    private fun startGame() {
        startActivity(Intent(this, HorizonActivity::class.java))
        // Cross-fade into the game process so its splash does not appear after a dark gap.
        overridePendingTransition(R.anim.fade_in, R.anim.fade_out)
    }

    /**
     * The engine tables ship inside the APK; the installer reads them from app storage.
     * The copy runs on a background thread, so a cold install shows the gate or the splash
     * instead of freezing the first frame. A failure keeps the partial file (it may be
     * resumed or inspected) and is surfaced with a retry.
     */
    private fun prepareEngineData() {
        engineError.value = null
        copyExecutor.execute {
            val error = runCatching {
                val target = File(filesDir, "engine-data.zip")
                val updated = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
                if (target.isFile && target.lastModified() >= updated) return@runCatching
                val partial = File(filesDir, "engine-data.partial")
                assets.open("engine-data.zip").use { input ->
                    partial.outputStream().use { input.copyTo(it) }
                }
                if (!partial.renameTo(target)) {
                    error("could not replace ${target.name}; kept ${partial.name}")
                }
            }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                engineReady.value = error == null
                engineError.value = error
                maybeStartBridge()
            }
        }
    }
}

/** The startup branches the activity fades between, carrying the error text through the fade. */
private sealed interface StartupBranch {
    data object Gate : StartupBranch
    data class EngineError(val message: String?) : StartupBranch
    data object Shell : StartupBranch
}
