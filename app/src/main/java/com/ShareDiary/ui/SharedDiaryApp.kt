package com.ShareDiary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

// Content screens keep their opaque toolbar outside the route animation.
internal val LocalPageContentMotion = staticCompositionLocalOf<Modifier> { Modifier }

@Composable
internal fun Modifier.pageContentMotion(): Modifier = this.then(LocalPageContentMotion.current)

/**
 * 根界面。除登录这一屏用 WebView 承载网页版登录外，其余页面都是 Compose 直接绘制。
 *
 * 新手引导也挂在这一层：它需要跨屏存在（大厅 → 日记列表 → 阅读 → 设置），
 * 用 [TutorialController] + [LocalTutorial] 让目标控件注册位置，遮罩层再挖洞提亮。
 */
@Composable
fun SharedDiaryApp(
    vm: AppViewModel,
    pendingDate: String?,
    onPendingConsumed: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val updateScope = androidx.compose.runtime.rememberCoroutineScope()
    val updates = remember(ctx, updateScope) { ReleaseUpdates(ctx, updateScope) }
    UpdateConnectivity(updates)
    val state by vm.state.collectAsState()
    val tutorial = remember { TutorialController() }
    var autoStarted by remember { mutableStateOf(false) }

    // 在线状态跟随 App 生命周期：前台开始心跳，切到后台立即标记离线
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> vm.setForeground(true)
                Lifecycle.Event.ON_STOP -> vm.setForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 登录后第一次进入大厅自动开始引导；教程已看过就不再自动弹
    LaunchedEffect(state.tutorialSeen, state.screen) {
        if (!autoStarted && !state.tutorialSeen && state.screen is Screen.Lobby) {
            autoStarted = true
            tutorial.start()
        }
    }

    PaperBackdrop(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalTutorial provides tutorial, LocalUpdates provides updates) {
            Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                val route = if (updates.about) "about" else when (val screen = state.screen) {
                    is Screen.Login -> "login"
                    is Screen.Lobby -> "lobby"
                    is Screen.Diary -> "diary/${screen.room.id}"
                    is Screen.Settings -> "settings"
                }
                val pageMotion = remember { Animatable(1f) }
                var previousRoute by remember { mutableStateOf(route) }
                var direction by remember { mutableStateOf(1f) }
                LaunchedEffect(route) {
                    if (previousRoute != route) {
                        direction = if (route == "lobby" || previousRoute == "settings" || previousRoute == "about") -1f else 1f
                        previousRoute = route
                        if (!PaperMotion.reducedMotion(ctx)) {
                            pageMotion.snapTo(0f)
                            pageMotion.animateTo(1f, tween(340, easing = PaperMotion.RevealEasing))
                        } else pageMotion.snapTo(1f)
                    }
                }
                val fixedToolbar = !updates.about && (state.screen is Screen.Lobby || state.screen is Screen.Diary)
                val routeMotion = Modifier.graphicsLayer {
                    translationX = size.width * .13f * (1f - pageMotion.value) * direction
                    alpha = .65f + .35f * pageMotion.value
                }
                CompositionLocalProvider(LocalPageContentMotion provides
                    if (fixedToolbar) routeMotion else Modifier) {
                Box(Modifier.fillMaxSize().clipToBounds().then(if (fixedToolbar) Modifier else routeMotion)) {
                if (updates.about) AboutScreen { updates.about = false } else when (val screen = state.screen) {
                    is Screen.Login -> LoginScreen(vm, state)
                    is Screen.Lobby -> LobbyScreen(vm, state)
                    is Screen.Diary -> DiaryScreen(vm, state, screen, pendingDate, onPendingConsumed)
                    is Screen.Settings -> SettingsScreen(vm, state)
                }
                }
                }
                state.currentRoom?.let { room ->
                    androidx.compose.runtime.key(state.myUid, room.id) {
                        if (!updates.about && !tutorial.visible) FloatingDiaryStack(vm, state.myUid, room.id)
                    }
                }
                if (updates.prompt && !updates.about) androidx.compose.material3.Snackbar(
                    modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
                    action = { TextAction("关于") { updates.prompt = false; updates.about = true } },
                    dismissAction = { TextAction("关闭") { updates.prompt = false } }
                ) { androidx.compose.material3.Text("发现新版本，前往『关于』查看更新。") }
                if (tutorial.visible && !updates.about) {
                    TutorialOverlay(vm, tutorial)
                }
            }
        }
    }
}
