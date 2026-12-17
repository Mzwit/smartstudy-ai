package com.smartstudy.ai

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.smartstudy.ai.data.features.LibraryRepository
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.notifications.Channels
import com.smartstudy.ai.notifications.Notifier
import com.smartstudy.ai.ui.navigation.SmartStudyRoot
import com.smartstudy.ai.ui.security.LockedScreen
import com.smartstudy.ai.ui.theme.SmartStudyTheme
import com.smartstudy.ai.work.Scheduler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject lateinit var settings: AppSettings
    @Inject lateinit var library: LibraryRepository
    @Inject lateinit var study: com.smartstudy.ai.domain.repository.StudyRepository

    private var openTarget by mutableStateOf<String?>(null)
    private var unlocked by mutableStateOf(false)
    private var lockEnabled by mutableStateOf<Boolean?>(null)
    private var dark by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openTarget = intent?.getStringExtra(Notifier.EXTRA_OPEN)
        Channels.create(this)
        Scheduler.start(this)
        lifecycleScope.launch { runCatching { library.resumeUnfinished() } }
        lifecycleScope.launch { runCatching { study.removeSampleModules() } }
        lifecycleScope.launch {
            settings.device.collect { d ->
                dark = d.darkTheme
                if (lockEnabled == null) { lockEnabled = d.biometricLock; if (d.biometricLock) authenticate() else unlocked = true }
                lockEnabled = d.biometricLock
            }
        }
        setContent {
            SmartStudyTheme(darkTheme = dark) {
                when {
                    lockEnabled == null -> Unit
                    lockEnabled == true && !unlocked -> LockedScreen(onUnlock = ::authenticate)
                    else -> SmartStudyRoot(openTarget = openTarget, onTargetHandled = { openTarget = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTarget = intent.getStringExtra(Notifier.EXTRA_OPEN)
    }

    override fun onStop() {
        super.onStop()
        // Lock again when the app goes to the background, if the student turned the lock on.
        lifecycleScope.launch { if (settings.device.first().biometricLock && !isChangingConfigurations) unlocked = false }
    }

    override fun onStart() {
        super.onStart()
        if (lockEnabled == true && !unlocked) authenticate()
    }

    private fun authenticate() {
        val allowed = BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
            unlocked = true // no lock method set up on the phone: do not lock the student out
            return
        }
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked = true }
        }).authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Unlock SmartStudy AI").setSubtitle("Your notes and progress are protected")
                .setAllowedAuthenticators(allowed).build(),
        )
    }
}
