package com.ShareDiary.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape

import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ShareDiary.data.Config
import com.ShareDiary.ui.theme.toColorScheme
import com.ShareDiary.ui.theme.forSettings
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.LocalPalette
import com.ShareDiary.ui.theme.Palette

/**
 * 设置页：顶栏返回 + 四个模块色分区（每日提醒 / 通知与权限 / 外观 / 关于）。
 * 业务逻辑（保存提醒、申请权限、切换主题）与原实现一致，这里只重做视觉。
 */
@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState) {
    val paper = com.ShareDiary.ui.theme.LightPalette
    val functional = paper.forSettings()
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides functional) { MaterialTheme(colorScheme = functional.toColorScheme()) { SettingsContent(vm, state) } }
}

@Composable
private fun SettingsContent(vm: AppViewModel, state: UiState) {
    var about by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (about) { AboutScreen { about = false }; return }
    val ctx = LocalContext.current
    var permVersion by remember { mutableIntStateOf(0) }

    // 返回键与顶栏返回都走同一个出口，保持原有行为
    BackHandler { vm.backFromSettings() }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permVersion++ }

    // 教程高亮设置卡片时，自动把对应卡片滚进屏幕
    val scrollState = rememberScrollState()
    val tutorial = LocalTutorial.current
    LaunchedEffect(tutorial?.stepIndex, tutorial?.visible) {
        if (tutorial?.visible != true) return@LaunchedEffect
        when (tutorial.step.targetKey) {
            "settings.reminder" -> scrollState.animateScrollTo(0)
            "settings.about" -> {
                val bottom = snapshotFlow { scrollState.maxValue }.first { it != Int.MAX_VALUE }
                scrollState.animateScrollTo(bottom)
            }
        }
    }

    val enabled = state.reminder.enabled
    val time = state.reminder.remindTime

    val notificationsOn = remember(permVersion) { vm.notificationsEnabled() }
    val exactAlarmOk = remember(permVersion) { vm.exactAlarmAllowed() }
    val nextLabel = remember(state.reminder, permVersion) { vm.nextTriggerLabel() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Bg)
    ) {
        TopBar(title = "通知设置", onBack = { vm.backFromSettings() })
        Divider()

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(Dimens.Space16.dp),
            verticalArrangement = Arrangement.spacedBy(Dimens.Space12.dp)
        ) {
            val room = (state.screen as? Screen.Settings)?.from
            PaperCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.ShareDiary.R.drawable.paper_cloud), null, Modifier.size(44.dp).clip(CircleShape))
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(room?.title ?: "日记账号", style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                        Text(if (room == null) "已加入 ${state.rooms.size} 本日记" else "共享日记 · ${state.members.size} 位成员", style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
                    }
                }
            }
            DiaryNoticeSettings(vm, state.myUid)
            // ---------------- 每日提醒 ----------------
            SectionCard(
                accent = Palette.ModuleReminder,
                icon = AppIcons.Bell,
                title = "每日提醒",
                modifier = Modifier.tutorialTarget("settings.reminder"),
                subtitle = if (enabled) "按本机时间，每天提醒一次" else "当前未开启提醒"
            ) {
                SettingRow(
                    title = "每天提醒我写日记",
                    icon = AppIcons.Bell,
                    value = if (enabled) "到点会弹系统通知" else "当前已关闭",
                    trailing = {
                        NeutralSwitch(enabled) { vm.saveReminder(time, it) }
                    }
                )
                SectionDivider(Palette.ModuleReminder)
                SettingRow(
                    title = "提醒时间",
                    icon = AppIcons.Clock,
                    value = time,
                    onClick = {
                        showTimePicker(ctx, time) { h, m -> vm.saveReminder(formatTime(h, m), enabled) }
                    },
                    trailing = { Icon(AppIcons.ChevronRight, null, tint = Palette.TextMuted, modifier = Modifier.size(18.dp)) }
                )
                SectionDivider(Palette.ModuleReminder)
                SettingRow(
                    title = "下次提醒",
                    icon = AppIcons.Date,
                    value = if (enabled) nextLabel else "未开启"
                )
            }

            Text("每日 4:00 切换日期；凌晨记入前一天，提醒由系统闹钟触发。", style = MaterialTheme.typography.labelSmall, color = Palette.TextMuted)

            // ---------------- 通知与权限 ----------------
            SectionCard(
                accent = Palette.ModuleWrite,
                icon = AppIcons.Info,
                title = "通知与权限",
                subtitle = if (notificationsOn && exactAlarmOk) "权限齐全，提醒能准时送达" else "有权限未开启，提醒可能收不到或延后"
            ) {
                SettingRow(
                    title = "通知权限",
                    icon = AppIcons.Shield,
                    value = if (notificationsOn) "已允许，能正常弹通知" else "未允许，通知不会显示",
                    onClick = if (!notificationsOn) ({ if (Build.VERSION.SDK_INT >= 33) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS); openNotificationSettings(ctx) }) else null
                )
                SectionDivider(Palette.ModuleWrite)
                SettingRow(
                    title = "精确闹钟",
                    icon = AppIcons.Alarm,
                    value = if (exactAlarmOk) "已允许，按点提醒" else "未允许，可能延后几分钟",
                    onClick = if (!exactAlarmOk && Build.VERSION.SDK_INT >= 31) ({ openExactAlarmSettings(ctx) }) else null
                )
                SectionDivider(Palette.ModuleWrite)
                SettingRow(
                    title = "发一条测试通知",
                    icon = AppIcons.Send,
                    value = "只在本机弹出，不计入当天提醒",
                    onClick = { vm.sendTestNotification() }
                )
            }

            Hint("若系统限制了自启动或后台运行，提醒可能延后。可在系统设置里给「共同日记」允许自启动与后台运行。")

            Box(Modifier.fillMaxWidth().tutorialTarget("settings.about")) {
                SettingRow("关于", Config.APP_VERSION, onClick = { about = true }, icon = AppIcons.Info)
            }
            Spacer(Modifier.height(Dimens.Space8.dp))
        }
    }
}

/** 分区内的细分隔线：用模块色低透明度，不打断卡片底色。 */
@Composable
private fun SectionDivider(accent: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .height(1.dp)
            .background(accent.copy(alpha = 0.14f))
    )
}

private fun formatTime(h: Int, m: Int): String =
    h.toString().padStart(2, '0') + ":" + m.toString().padStart(2, '0')

private fun showTimePicker(ctx: Context, current: String, onPicked: (Int, Int) -> Unit) {
    val parts = current.split(":")
    val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 21
    val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    TimePickerDialog(ctx, { _, h, m -> onPicked(h, m) }, hour, minute, true).show()
}

private fun openNotificationSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun openExactAlarmSettings(ctx: Context) {
    if (Build.VERSION.SDK_INT < 31) return
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
