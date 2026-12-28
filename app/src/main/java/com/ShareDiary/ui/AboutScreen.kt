package com.ShareDiary.ui

import android.content.Intent
import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ShareDiary.BuildConfig
import com.ShareDiary.ui.theme.*
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun NeutralSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(checked, onCheckedChange, colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF777B80),
        checkedBorderColor = Color(0xFF777B80), uncheckedThumbColor = Color.White,
        uncheckedTrackColor = Color(0xFFE9EAEB), uncheckedBorderColor = Color(0xFFB9BBBD)))
}

@Composable
internal fun UpdateConnectivity(updates: ReleaseUpdates) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    DisposableEffect(updates, updates.automatic) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) { scope.launch { updates.onDisconnected() } }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) scope.launch { updates.onConnected() }
            }
        }
        val registered = updates.automatic && runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess
        if (updates.automatic) scope.launch { updates.onConnected() }
        onDispose { if (registered) cm.unregisterNetworkCallback(callback) }
    }
}

@Composable
internal fun AboutScreen(back: () -> Unit) {
    val palette = LightPalette.forSettings()
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = palette.toColorScheme()) { AboutContent(back) }
    }
}

@Composable
private fun AboutContent(back: () -> Unit) {
    BackHandler(onBack = back)
    val updates = LocalUpdates.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val busy = updates.checking
    val cooldown = updates.cooldownSeconds
    var message by remember { mutableStateOf("") }
    var offer by remember { mutableStateOf<VerifiedRelease?>(null) }
    Column(Modifier.fillMaxSize().background(Palette.Bg)) {
        TopBar(title = "关于", onBack = back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(Palette.ModuleHistory, AppIcons.Info, "共享日记") {
                SettingRow("当前安装版本", BuildConfig.VERSION_NAME)
                SettingRow("当前构建号", BuildConfig.VERSION_CODE.toString())
                SettingRow("最新可用版本", updates.latest.ifBlank { "尚未核实" })
                SettingRow("最近一次成功检查", if (updates.lastSuccess == 0L) "尚无成功时间记录" else DateFormat.getDateTimeInstance().format(Date(updates.lastSuccess)))
                SettingRow("最近一次检查", if (updates.lastCheck == 0L) "尚未检查" else DateFormat.getDateTimeInstance().format(Date(updates.lastCheck)))
            }
            SectionCard(Palette.ModuleReminder, AppIcons.Refresh, "版本更新") {
                SettingRow("自动检查版本更新", trailing = { NeutralSwitch(updates.automatic, updates::enable) })
                SettingRow(
                    title = when {
                        busy -> if (cooldown > 0) "正在检查更新…（${cooldown} 秒）" else "正在检查更新…"
                        cooldown > 0 -> "检查更新（${cooldown} 秒 后可重试）"
                        else -> "检查更新"
                    },
                    onClick = if (busy || cooldown > 0) null else ({
                    message = ""
                    scope.launch {
                        try {
                            val result = updates.checkRelease()
                            message = when {
                                result.newer -> ""
                                BuildConfig.VERSION_CODE > result.code -> "当前安装版本高于最新正式版本。"
                                else -> "当前已是最新版本"
                            }
                            if (result.newer) offer = result
                        } catch (e: CancellationException) { throw e }
                        catch (_: ReleaseFailure) { /* The shared state displays the recorded error. */ }
                    }
                }))
                if (!busy) (updates.message.ifBlank { message }).takeIf { it.isNotBlank() }?.let { Hint(it) }
            }
            PaperCard {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingRow("作者", "Wanpoyal")
                    SettingRow("鸣谢", "陪伴我的人们")
                }
            }
        }
    }
    offer?.let { release -> AppDialog("发现新版本，是否前往 GitHub 下载？", { offer = null }) {
        Hint("版本 " + release.name + "（" + release.code + "）")
        Box(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) { Hint(release.notes) }
        TextAction("前往 GitHub 下载") {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$RELEASES/tag/v" + release.name))) }
                .onFailure { message = "无法打开浏览器。" }
            offer = null
        }
        TextAction("取消") { offer = null }
    } }
}
