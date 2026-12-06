package com.ShareDiary

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import com.ShareDiary.ui.Screen
import com.ShareDiary.ui.theme.LocalPalette
import com.ShareDiary.ui.theme.Palette
import com.ShareDiary.ui.theme.forSettings
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ShareDiary.notify.ReminderScheduler
import com.ShareDiary.ui.AppViewModel
import com.ShareDiary.ui.SharedDiaryApp
import com.ShareDiary.ui.ThemeMode
import com.ShareDiary.ui.theme.SharedDiaryTheme

/**
 * 唯一 Activity。界面完全由 Compose 绘制。
 *
 * 主题分三层：
 *  1. 用户在设置里选「跟随系统 / 浅色 / 深色」，存在 SharedPreferences；
 *  2. 这里把选择 + 系统深色状态合成 darkTheme，交给 SharedDiaryTheme；
 *  3. 同步系统状态栏 / 导航栏颜色与图标明暗，避免深色界面配白底状态栏。
 */
class MainActivity : ComponentActivity() {

    private var pendingDate by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleReminderIntent(intent)

        setContent {
            val vm: AppViewModel = viewModel()
            val state by vm.state.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val dark = when (state.themeMode) {
                ThemeMode.System -> systemDark
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            val base = LocalDensity.current
            val clamped = if (base.fontScale > 1.3f) 1.3f else base.fontScale

            SharedDiaryTheme(darkTheme = dark) {
                val settings = state.screen is Screen.Settings
                val palette = LocalPalette.current.let { if (settings) it.forSettings() else it }
                val status = when (state.screen) {
                    is Screen.Settings -> palette.surface
                    is Screen.Login -> palette.bg
                    else -> Palette.Toolbar
                }
                DisposableEffect(status, palette.bg) {
                    window.statusBarColor = status.toArgb()
                    window.navigationBarColor = palette.bg.toArgb()
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = status.luminance() > 0.5f
                        isAppearanceLightNavigationBars = palette.bg.luminance() > 0.5f
                    }
                    onDispose { }
                }
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, clamped)
                ) {
                    SharedDiaryApp(
                        vm = vm,
                        pendingDate = pendingDate,
                        onPendingConsumed = { pendingDate = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReminderIntent(intent)
    }

    private fun handleReminderIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getStringExtra(ReminderScheduler.EXTRA_OPEN) == "write") {
            pendingDate = intent.getStringExtra(ReminderScheduler.EXTRA_DATE)
            intent.removeExtra(ReminderScheduler.EXTRA_OPEN)
        }
    }
}
