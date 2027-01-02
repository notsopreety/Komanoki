package app.komanoki.ui

import app.komanoki.data.Manga
import app.komanoki.data.hidesScreen
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.komanoki.R
import app.komanoki.ui.components.Message
import app.komanoki.ui.theme.LocalSettings

/** Keeps what is on screen out of screenshots while one title is open, where the user asked for it. */
@Composable
fun Private(manga: Manga?) {
    val s = LocalSettings.current
    val window = LocalActivity.current?.window
    val base = s.hideInRecents || s.hidesScreen(null)
    val own = s.hidesScreen(manga)
    DisposableEffect(window, base, own) {
        if (own && !base) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (own && !base) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

fun canLock(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

/** Covers the app until its owner proves themself. The content is not even composed before that. */
@Composable
fun Locked(content: @Composable () -> Unit) {
    val s = LocalSettings.current
    val activity = LocalActivity.current
    var open by rememberSaveable { mutableStateOf(false) }
    var leftAt by rememberSaveable { mutableLongStateOf(0L) }
    var asking by remember { mutableStateOf(false) }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> asking = false; if (r.resultCode == Activity.RESULT_OK) open = true }
    val secure = s.hideInRecents || s.hidesScreen(null)
    DisposableEffect(secure) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        if (secure) activity?.window?.addFlags(flag) else activity?.window?.clearFlags(flag)
        onDispose {}
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (activity?.isChangingConfigurations != true && !asking) leftAt = SystemClock.elapsedRealtime() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt >= s.lockAfterMinutes * 60_000L) open = false; leftAt = 0 }
    if (!s.appLock || open || activity == null || !canLock(activity)) {
        // Switching the lock on should not lock the person who just did it out.
        if (!s.appLock) LaunchedEffect(Unit) { open = true }
        return content()
    }
    fun ask() {
        asking = true
        if (Build.VERSION.SDK_INT >= 30) {
            BiometricPrompt.Builder(activity).setTitle("Open Komanoki").setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build().authenticate(
                CancellationSignal(), activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { asking = false; open = true }
                    override fun onAuthenticationError(code: Int, text: CharSequence) { asking = false }
                },
            )
        } else {
            @Suppress("DEPRECATION")
            activity.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent("Open Komanoki", null)?.let(legacy::launch)
        }
    }
    LaunchedEffect(Unit) { ask() }
    Box(Modifier.fillMaxSize(), Alignment.Center) { Message(R.drawable.ic_lock, "Komanoki is locked", "Only you get to see what you read.", action = "Unlock", onAction = ::ask) }
}
