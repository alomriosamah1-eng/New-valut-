package com.khaznati.app

import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.khaznati.app.core.designsystem.theme.KhaznatiTheme
import com.khaznati.app.core.navigation.KhaznatiNavHost
import com.khaznati.app.core.session.SessionManager
import com.khaznati.app.data.local.prefs.AppSettings
import com.khaznati.app.data.local.prefs.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var sessionManager: SessionManager

    private val settingsFlow by lazy {
        settingsRepository.settings.stateIn(
            scope = lifecycleScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings(),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                // Lock state changes propagate through SessionManager.unlockedVaultId,
                // which the NavHost watchdog observes — no manual navigation needed.
                sessionManager.onAppForegrounded(settingsFlow.value.autoLockDelay)
                applyScreenshotPolicy(settingsFlow.value)
            }

            override fun onStop(owner: LifecycleOwner) {
                sessionManager.onAppBackgrounded()
                sessionManager.lockIfImmediate(settingsFlow.value.autoLockDelay)
            }
        })

        setContent {
            val settings by settingsFlow.collectAsState()
            applyScreenshotPolicy(settings)
            KhaznatiTheme(themeMode = settings.themeMode) {
                KhaznatiNavHost(sessionManager = sessionManager)
            }
        }
    }

    private fun applyScreenshotPolicy(settings: AppSettings) {
        if (settings.screenshotsAllowed) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE,
            )
        }
    }
}
