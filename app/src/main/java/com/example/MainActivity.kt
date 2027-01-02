package com.example

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.ThemeMode
import com.example.integrations.ai.configureAppCheck
import com.example.integrations.notifications.EXTRA_REPORT_PERIOD
import com.example.ui.AboutMoneyRoot
import com.example.ui.MainViewModel
import com.example.ui.theme.AboutMoneyTheme
import com.example.widgets.EXTRA_WIDGET_DEST

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val widgetDestination = mutableStateOf<String?>(null)
    private val reportPeriodDeepLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        widgetDestination.value = intent?.getStringExtra(EXTRA_WIDGET_DEST)
        reportPeriodDeepLink.value = intent?.getStringExtra(EXTRA_REPORT_PERIOD)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val shouldBlockScreen = uiState.preferences.appLockEnabled &&
                uiState.preferences.blockScreenshotsWhenLocked

            // Apply FLAG_SECURE to prevent screenshots & Recents thumbnail leakage when protected
            LaunchedEffect(shouldBlockScreen) {
                if (shouldBlockScreen) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            val darkTheme = when (uiState.preferences.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            AboutMoneyTheme(darkTheme = darkTheme) {
                AboutMoneyRoot(
                    uiState = uiState,
                    viewModel = viewModel,
                    widgetDestination = widgetDestination.value,
                    onWidgetDestinationHandled = { widgetDestination.value = null },
                    reportPeriodDeepLink = reportPeriodDeepLink.value,
                    onReportPeriodHandled = { reportPeriodDeepLink.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        widgetDestination.value = intent.getStringExtra(EXTRA_WIDGET_DEST)
        reportPeriodDeepLink.value = intent.getStringExtra(EXTRA_REPORT_PERIOD)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshUpiListenerStatus()
        viewModel.autoSyncGmailIfDue()
    }

    override fun onStop() {
        super.onStop()
        viewModel.lockIfEnabled()
    }
}
