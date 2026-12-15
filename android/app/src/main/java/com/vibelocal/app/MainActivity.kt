package com.vibelocal.app

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.vibelocal.app.data.ThemeMode
import com.vibelocal.app.ui.MainScreen
import com.vibelocal.app.ui.common.SplashZoom
import com.vibelocal.app.ui.theme.VibeLocalTheme
import com.vibelocal.app.ui.theme.resolveDarkTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Framework theme must match the resolved Compose theme before the
        // window is created, or the launch background flashes the wrong
        // colour. AUTO follows the OS night flag.
        val container = (application as VibeLocalApp).container
        val themeMode = container.prefs.themeMode
        val systemDark =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val darkTheme = resolveDarkTheme(themeMode, systemDark)
        setTheme(if (darkTheme) R.style.Theme_VibeLocal_Dark else R.style.Theme_VibeLocal)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
        setContent {
            // Accent AND light/dark mode are collected as state:
            // picking a colour or a mode in Settings re-themes
            // the running app immediately. No activity recreate
            // and no launcher-alias switching anywhere on this
            // path — both threw the user out of the app
            // (2026-12-12: disabling the running activity-alias
            // finished the activity despite DONT_KILL_APP, and
            // mode changes recreated it).
            val accent by container.accentColorFlow.collectAsStateWithLifecycle()
            val liveThemeMode by container.themeModeFlow.collectAsStateWithLifecycle()
            val surfaceEffect by container.surfaceEffectFlow.collectAsStateWithLifecycle()
            val chatBackground by container.chatBackgroundFlow.collectAsStateWithLifecycle()
            val liveDark = resolveDarkTheme(liveThemeMode, systemDark)
            // Touch the bar appearance only when it actually
            // flips: re-applying it on every recomposition (every
            // accent tap) invalidates the window insets on some
            // OEM builds and the page ticks up/down.
            var appliedDark by remember { mutableStateOf<Boolean?>(null) }
            SideEffect {
                if (appliedDark != liveDark) {
                    appliedDark = liveDark
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !liveDark
                        isAppearanceLightNavigationBars = !liveDark
                    }
                }
            }
            VibeLocalTheme(
                themeMode = liveThemeMode,
                accent = accent,
                surfaceEffect = surfaceEffect,
                chatBackground = chatBackground,
            ) {
                // X-style cold-start zoom through the VL star; the
                // app composes underneath, so startup is not delayed.
                // Restored activities (saved state) skip it.
                SplashZoom(play = savedInstanceState == null) {
                    MainScreen()
                }
            }
        }
    }
}
