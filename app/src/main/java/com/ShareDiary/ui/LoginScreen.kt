package com.ShareDiary.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ShareDiary.data.Config
import com.ShareDiary.ui.theme.Palette
import kotlinx.coroutines.delay

/**
 * 邮箱验证码登录，直接请求 Supabase Auth。
 *
 * 旧版这里是一个加载线上网页的 WebView，登录其实走的是旧 WorkBuddy 服务。
 * 旧服务停掉后网页发码直接报 ResourceExhausted，所以现在改成原生表单：
 * POST /auth/v1/otp 发码、POST /auth/v1/verify 换会话，与网页版同一套 Supabase 契约。
 *
 * 邮件里可能是 6 位验证码，也可能是一整条登录链接；两种都可以直接填进第二个框。
 */
@Composable
fun LoginScreen(vm: AppViewModel, state: UiState) {
    val activity = LocalContext.current.findActivity()
    // 登录页是根页面：返回键退到后台，不退出 App
    BackHandler { activity?.moveTaskToBack(true) }

    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var codeSent by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var cooldown by remember { mutableStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1000)
            cooldown -= 1
        }
    }

    val busy = sending || verifying
    val error = problem ?: state.lastError

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(20.dp))

            Text(
                text = "共同日记",
                style = MaterialTheme.typography.headlineMedium,
                color = Palette.Text
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "用邮箱验证码登录，与同伴一起写同一本日记。",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.TextMuted,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(26.dp))

            PaperCard(
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
                pad = 20.dp
            ) {
                Column {
                    Text(
                        text = "邮箱",
                        style = MaterialTheme.typography.labelLarge,
                        color = Palette.Text
                    )
                    Spacer(Modifier.height(6.dp))
                    FormField(
                        label = "",
                        placeholder = "your@email.com",
                        value = email,
                        onValueChange = {
                            email = it
                            notice = null
                            problem = null
                            vm.clearError()
                        },
                        enabled = !busy
                    )

                    Spacer(Modifier.height(12.dp))

                    PrimaryButton(
                        text = when {
                            sending -> "正在发送……"
                            cooldown > 0 -> "${cooldown}s 后可重新发送"
                            codeSent -> "重新发送验证码"
                            else -> "发送验证码"
                        },
                        onClick = {
                            sending = true
                            notice = null
                            problem = null
                            vm.clearError()
                            vm.sendLoginCode(email) { err ->
                                sending = false
                                if (err != null) {
                                    problem = err
                                } else {
                                    codeSent = true
                                    cooldown = 45
                                    notice = "验证码已发送，请查收邮箱（也看看垃圾箱）"
                                }
                            }
                        },
                        enabled = !busy && email.isNotBlank() && cooldown == 0
                    )

                    if (notice != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = notice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.Primary
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    Text(
                        text = "验证码",
                        style = MaterialTheme.typography.labelLarge,
                        color = Palette.Text
                    )
                    Spacer(Modifier.height(6.dp))
                    FormField(
                        label = "",
                        placeholder = "邮件里的验证码或整条登录链接",
                        value = code,
                        onValueChange = {
                            code = it
                            notice = null
                            problem = null
                            vm.clearError()
                        },
                        enabled = !busy
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "如果邮件里是一整条登录链接，直接长按复制、整条粘贴进来即可。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.TextFaint
                    )

                    Spacer(Modifier.height(16.dp))

                    PrimaryButton(
                        text = if (verifying) "正在验证……" else "验证并进入",
                        onClick = {
                            verifying = true
                            notice = null
                            problem = null
                            vm.clearError()
                            vm.verifyLoginCode(email, code) { err ->
                                verifying = false
                                if (err != null) problem = err
                            }
                        },
                        enabled = !busy && email.isNotBlank() && code.isNotBlank()
                    )

                    if (error != null) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.Danger
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = "第一次使用这个邮箱会自动创建账号。",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextMuted,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "版本 " + Config.APP_VERSION,
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}
