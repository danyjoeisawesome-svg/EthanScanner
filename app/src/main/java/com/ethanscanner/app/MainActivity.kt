package com.ethanscanner.app

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.ethanscanner.app.ui.EthanTheme
import com.ethanscanner.app.ui.Root
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        // Grey bars at top and bottom, so the phone's own icons must be dark.
        val bar = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bar, bar)
        setContent { EthanTheme { Root(model, ::unlock, ::canLock) } }
        if (saved == null) receive(intent)
        lifecycleScope.launch {
            // With the lock on, keep papers out of screenshots and the recent-apps preview.
            model.state.filterNotNull().collect {
                if (it.settings.lock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    /** Photos or PDFs shared from WhatsApp, email and so on. Added only once the vault is open. */
    private fun receive(i: Intent?) {
        val uris = when (i?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }.filter { it.scheme == "content" && it.authority != "$packageName.files" }
        lifecycleScope.launch {
            combine(model.state.filterNotNull(), model.unlocked) { s, open -> !s.settings.lock || open }.first { it }
            model.addFiles(uris, ScanTarget())
        }
    }

    override fun onStop() { super.onStop(); if (!isChangingConfigurations) model.leftAt = SystemClock.elapsedRealtime() }
    override fun onStart() {
        super.onStart()
        // A short trip to the camera or share sheet does not lock; anything longer does.
        if (model.leftAt > 0 && SystemClock.elapsedRealtime() - model.leftAt > 60_000) model.unlocked.value = false
    }

    private fun canLock() = getSystemService(KeyguardManager::class.java).isDeviceSecure

    private fun unlock(done: () -> Unit) {
        if (!canLock()) { model.say("Set a screen lock on this phone first."); return }
        val b = BiometricPrompt.Builder(this).setTitle("Unlock EthanScanner")
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        b.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = done()
        })
    }
}
