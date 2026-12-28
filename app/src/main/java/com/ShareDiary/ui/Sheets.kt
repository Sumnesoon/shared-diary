package com.ShareDiary.ui

import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ShareDiary.data.Block
import com.ShareDiary.data.Member
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.LocalPalette
import com.ShareDiary.ui.theme.Palette

// ---------------- 通用容器 ----------------

/** 业务抽屉的模块样式：模块色 + 图标，只在本文件内部流转。 */
private data class SheetAccent(val color: Color, val icon: ImageVector)

private val LocalSheetAccent = staticCompositionLocalOf<SheetAccent?> { null }

/**
 * 模块色抽屉：把模块色与图标通过 CompositionLocal 传给 [BottomSheet]，
 * 这样 [BottomSheet] 的公开签名保持不变，其他调用点也照常能用。
 */
@Composable
private fun ModuleBottomSheet(
    accent: Color,
    icon: ImageVector,
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val style = remember(accent, icon) { SheetAccent(accent, icon) }
    CompositionLocalProvider(LocalSheetAccent provides style) {
        BottomSheet(title = title, onClose = onClose, content = content)
    }
}

/** 模块色提示条：弹窗内容顶部的图标 + 一句说明。 */
@Composable
private fun ModuleHint(accent: Color, icon: ImageVector, text: String) {
    val dark = LocalPalette.current.isDark
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SquircleShape(Dimens.RadiusSmall.dp))
            .background(accent.copy(alpha = if (dark) 0.14f else 0.08f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
    }
}

/** 模块色图标片：默认圆角方块，[circle] 为真时是圆形（历史记录用）。 */
@Composable
private fun ModuleIconChip(accent: Color, icon: ImageVector, size: Dp = 34.dp, circle: Boolean = false) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(if (circle) CircleShape else SquircleShape(10.dp))
            .background(accent.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
    }
}

/** 居中对话框：标题 + 内容 + 底部按钮。 */
@Composable
fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = { if (dismissible) onDismiss() }) {
        Surface(
            shape = SquircleShape(Dimens.RadiusLarge.dp),
            color = Palette.Surface,
            shadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 280.dp, max = 420.dp)
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 标题前的短竖条：用主色点明「这是当前操作的标题」
                    Box(
                        modifier = Modifier
                            .size(width = 4.dp, height = 18.dp)
                            .clip(SquircleShape(2.dp))
                            .background(Palette.Accent)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Palette.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(12.dp))
                content()
            }
        }
    }
}

/** 底部抽屉：占屏幕 85% 高，内部滚动。 */
@Composable
fun BottomSheet(
    title: String,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    // 业务抽屉会注入模块色与图标；「更多」等通用抽屉回落到主色 + 书本图标
    val accent = LocalSheetAccent.current ?: SheetAccent(Palette.Primary, AppIcons.Book)
    val scrimInteraction = remember { MutableInteractionSource() }

    val reveal = remember { androidx.compose.animation.core.Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val reduced = PaperMotion.reducedMotion(LocalContext.current)
    val depth = LocalSheetDepth.current
    fun requestClose() { closing = true }
    LaunchedEffect(closing, reduced) {
        val target = if (closing) 0f else 1f
        if (reduced) reveal.snapTo(target)
        else reveal.animateTo(target, tween(if (closing) 190 else 280, easing = FastOutSlowInEasing))
        if (closing) onClose()
    }
    DisposableEffect(depth) { onDispose { depth?.floatValue = 0f } }
    var drag by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var sheetHeight by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var settle by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scrimAlpha = reveal.value * (1f - drag)
    androidx.compose.runtime.SideEffect { depth?.floatValue = if (reduced) 0f else scrimAlpha }
    BackHandler { requestClose() }
    val scrimColor = Palette.Scrim
    val window = LocalContext.current.findActivity()?.window
    val sheetSurface = Palette.Surface
    if (window != null) {
        val baseStatus = remember(window) { window.statusBarColor }
        val baseNav = remember(window) { window.navigationBarColor }
        val controller = remember(window) { androidx.core.view.WindowCompat.getInsetsController(window, window.decorView) }
        val baseLightNav = remember(window) { controller.isAppearanceLightNavigationBars }
        DisposableEffect(window) {
            onDispose {
                window.statusBarColor = baseStatus
                window.navigationBarColor = baseNav
                controller.isAppearanceLightNavigationBars = baseLightNav
            }
        }
        androidx.compose.runtime.SideEffect {
            window.statusBarColor = scrimColor.copy(alpha = scrimColor.alpha * scrimAlpha)
                .compositeOver(Color(baseStatus)).toArgb()
            window.navigationBarColor = androidx.compose.ui.graphics.lerp(Color(baseNav), sheetSurface, scrimAlpha).toArgb()
            controller.isAppearanceLightNavigationBars = sheetSurface.luminance() > 0.5f
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor.copy(alpha = scrimColor.alpha * scrimAlpha))
                .clickable(interactionSource = scrimInteraction, indication = null) { requestClose() }
        )
        Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { sheetHeight = it.height.toFloat().coerceAtLeast(1f) }.graphicsLayer {
            translationY = size.height * (1f - scrimAlpha)
        }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .clip(SquircleShape(Dimens.RadiusLarge.dp))
                .background(Palette.Surface)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
        ) {
            // 顶部居中的拖拽条
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .pointerInput(Unit) {
                        fun restore() {
                            settle = scope.launch {
                                androidx.compose.animation.core.animate(drag, 0f, animationSpec = PaperMotion.Overdamped) { value, _ ->
                                    drag = value.coerceIn(0f, 1f)
                                }
                            }
                        }
                        detectVerticalDragGestures(
                            onDragStart = { settle?.cancel() },
                            onDragCancel = { restore() },
                            onDragEnd = { if (drag > .19f) requestClose() else restore() }
                        ) { change, delta ->
                            change.consume()
                            if (!closing) drag = (drag + delta / sheetHeight).coerceIn(0f, 1f)
                        }
                    }
                    .padding(horizontal = 36.dp, vertical = 10.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(SquircleShape(2.dp))
                    .background(Palette.Border)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    ModuleIconChip(accent = accent.color, icon = accent.icon, size = 36.dp)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TonalIconButton(
                    icon = AppIcons.Close,
                    contentDescription = "关闭",
                    onClick = { requestClose() },
                    tint = Palette.TextMuted,
                    container = Palette.Surface2,
                    buttonSize = 36.dp,
                    iconSize = 18.dp
                )
            }
            Spacer(Modifier.height(8.dp))
            Divider()
            Spacer(Modifier.height(8.dp))
            Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                content()
            }
        }
        }
    }
}

/** 表单输入框：统一样式。 */
@Composable
fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    minLines: Int = 1,
    placeholder: String? = null
) {
    val interaction = remember { MutableInteractionSource() }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = if (label.isBlank()) null else { { Text(label) } },
        placeholder = placeholder?.let { hint ->
            { Text(hint, style = MaterialTheme.typography.bodyMedium, color = Palette.TextFaint) }
        },
        singleLine = singleLine,
        enabled = enabled,
        minLines = minLines,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        interactionSource = interaction,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
            focusedContainerColor = Palette.Surface2,
            unfocusedContainerColor = Palette.Surface2,
            cursorColor = Palette.Primary,
            focusedLabelColor = Palette.TextMuted,
            unfocusedLabelColor = Palette.TextFaint,
            focusedTextColor = Palette.Text,
            unfocusedTextColor = Palette.Text
        ),
        shape = SquircleShape(Dimens.RadiusCard.dp),
        modifier = Modifier.fillMaxWidth().then(paperFocusRing(interaction, Dimens.RadiusCard.dp))
    )
}

// ---------------- 创建 / 加入日记本 ----------------

@Composable
fun CreateRoomDialog(vm: AppViewModel, onClose: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf(vm.state.value.nickname) }
    var license by remember { mutableStateOf("") }
    val busy = vm.state.value.busy

    AppDialog(title = "创建日记本", onDismiss = onClose) {
        ModuleHint(
            accent = Palette.ModuleWrite,
            icon = AppIcons.Add,
            text = "创建后会生成邀请码，把邀请码发给同伴就能一起写。"
        )
        Spacer(Modifier.height(12.dp))
        FormField("日记本名称", title, { title = it })
        Spacer(Modifier.height(10.dp))
        FormField("你的昵称", nickname, { nickname = it })
        Spacer(Modifier.height(10.dp))
        FormField("许可码", license, { license = it })
        Spacer(Modifier.height(8.dp))
        Hint("许可码需要向管理员索取。")
        Spacer(Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(Modifier.weight(1f))
            TextAction("取消") { onClose() }
            FilledButton(
                text = if (busy) "创建中……" else "创建",
                onClick = { vm.createRoom(title, nickname, license) { onClose() } },
                icon = AppIcons.Add,
                enabled = !busy,
                container = Palette.Primary
            )
        }
    }
}

@Composable
fun JoinRoomDialog(vm: AppViewModel, onClose: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf(vm.state.value.nickname) }
    val busy = vm.state.value.busy

    AppDialog(title = "加入日记本", onDismiss = onClose) {
        ModuleHint(
            accent = Palette.ModuleComment,
            icon = AppIcons.Person,
            text = "输入同伴发来的邀请码，就能加入同一本日记。"
        )
        Spacer(Modifier.height(12.dp))
        FormField("邀请码", code, { code = it.uppercase() })
        Spacer(Modifier.height(10.dp))
        FormField("你的昵称", nickname, { nickname = it })
        Spacer(Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(Modifier.weight(1f))
            TextAction("取消") { onClose() }
            FilledButton(
                text = if (busy) "加入中……" else "加入",
                onClick = { vm.joinRoom(code, nickname) { onClose() } },
                icon = AppIcons.Person,
                enabled = !busy,
                container = Palette.Primary
            )
        }
    }
}

@Composable
fun NicknameDialog(vm: AppViewModel, onClose: () -> Unit) {
    var nickname by remember { mutableStateOf(vm.state.value.nickname) }

    AppDialog(title = "修改昵称", onDismiss = onClose) {
        ModuleHint(
            accent = Palette.ModuleMember,
            icon = AppIcons.Edit,
            text = "昵称会显示在你写的段落与评论旁边。"
        )
        Spacer(Modifier.height(12.dp))
        FormField("昵称", nickname, { nickname = it })
        Spacer(Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(Modifier.weight(1f))
            TextAction("取消") { onClose() }
            FilledButton(
                text = "保存",
                onClick = { vm.setNickname(nickname) { onClose() } },
                icon = AppIcons.Check,
                container = Palette.Primary
            )
        }
    }
}

// ---------------- 批注 / emoji ----------------

@Composable
fun AnnotationInputDialog(
    quote: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }

    AppDialog(title = "添加批注", onDismiss = onDismiss) {
        // 被批注的原文：模块色卡片 + 评论图标，和批注区视觉一致
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SquircleShape(Dimens.RadiusSmall.dp))
                .background(Palette.ModuleAnnotate.copy(alpha = 0.10f))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                AppIcons.Comment,
                contentDescription = null,
                tint = Palette.ModuleAnnotate,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "「" + quote.take(60) + (if (quote.length > 60) "…" else "") + "」",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        FormField("批注内容", text, { text = it.take(500) }, singleLine = false, minLines = 3)
        Spacer(Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(Modifier.weight(1f))
            TextAction("取消") { onDismiss() }
            FilledButton(
                text = "保存",
                onClick = { onConfirm(text.trim()) },
                icon = AppIcons.Check,
                enabled = text.isNotBlank(),
                container = Palette.Primary
            )
        }
    }
}

// ---------------- 冲突弹窗 ----------------

@Composable
fun ConflictDialog(vm: AppViewModel, latest: Block, onClose: () -> Unit) {
    AppDialog(title = "这块内容已被别人修改", onDismiss = onClose, dismissible = false) {
        ModuleHint(
            accent = Palette.ModuleHistory,
            icon = AppIcons.Info,
            text = "保存前这块已经被同伴改过，请先选择要保留的版本。"
        )
        Spacer(Modifier.height(10.dp))
        Hint("保存前，这块已经被同伴改过了。请选择保留哪一版，或取消后手动整合。")
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SquircleShape(12.dp))
                .background(Palette.ModuleHistory.copy(alpha = 0.10f))
                .padding(10.dp)
        ) {
            Text("对方的最新内容", style = MaterialTheme.typography.labelMedium, color = Palette.ModuleHistory)
            Spacer(Modifier.height(4.dp))
            Text(latest.content.take(300), style = MaterialTheme.typography.bodySmall, color = Palette.Text)
            Spacer(Modifier.height(8.dp))
            Text(
                "最近修改 " + timeLabel(latest.updatedAt) + " · " + latest.effectiveAuthorName,
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextMuted
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Spacer(Modifier.weight(1f))
            TextAction("取消", color = Palette.TextMuted) { vm.cancelConflict() }
            TextAction("用对方的") { vm.resolveConflictUseLatest() }
            FilledButton(
                text = "保留我的",
                onClick = { vm.resolveConflictKeepMine() },
                icon = AppIcons.Check,
                container = Palette.Primary
            )
        }
    }
}

// ---------------- 成员 ----------------

@Composable
fun MembersSheet(vm: AppViewModel, state: UiState, onClose: () -> Unit) {
    val room = state.currentRoom ?: return
    var confirmRemove by remember { mutableStateOf<Member?>(null) }

    // 抽屉打开期间把 presence 拉到 10s 一次；关闭后只保留自己的心跳，减少服务器压力
    DisposableEffect(Unit) {
        vm.setMembersSheetOpen(true)
        onDispose { vm.setMembersSheetOpen(false) }
    }

    ModuleBottomSheet(
        accent = Palette.ModuleMember,
        icon = AppIcons.Leaderboard,
        title = "成员与今日字数",
        onClose = onClose
    ) {
        val sorted = rankMembers(state.members, state.wordStats)
        Text(room.title, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
        MemberOrbit(sorted, state.wordStats)
        // 在线状态手动刷新：降低自动轮询，想立刻看最新状态时点一下
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            IconTextAction(
                icon = AppIcons.Refresh,
                text = if (state.refreshingMembers) "正在刷新…" else "刷新在线状态",
                enabled = !state.refreshingMembers,
                onClick = { vm.refreshPresence() },
                tint = Palette.ModuleMember
            )
        }
        Spacer(Modifier.height(2.dp))
        // 排行表头
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.width(36.dp))
            Text("在线状态", style = MaterialTheme.typography.labelSmall, color = Palette.TextMuted, modifier = Modifier.weight(1f))
            Text("今日字数", style = MaterialTheme.typography.labelSmall, color = Palette.TextFaint)
        }
        Spacer(Modifier.height(6.dp))
        
        val quietMotion = PaperMotion.reducedMotion(LocalContext.current)
        sorted.forEachIndexed { index, member ->
            androidx.compose.runtime.key(member.ownerId) {
            val rowAlpha = remember { androidx.compose.animation.core.Animatable(if (quietMotion) 1f else 0f) }
            LaunchedEffect(quietMotion) {
                if (quietMotion) rowAlpha.snapTo(1f)
                else rowAlpha.animateTo(1f, tween(150, delayMillis = 140 + minOf(index, 5) * 60))
            }
            if (index > 0) Divider()
            val online = member.ownerId in state.onlineOwners
            val chars = state.wordStats[member.ownerId] ?: 0
            Row(
                modifier = Modifier
                    .fillMaxWidth().graphicsLayer { alpha = rowAlpha.value }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 排名：前三名用模块色
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(SquircleShape(10.dp))
                        .background(if (index < 3) Palette.ModuleMember.copy(alpha = 0.16f) else Palette.Surface),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (index < 3) Palette.ModuleMember else Palette.TextMuted
                    )
                }
                Spacer(Modifier.width(8.dp))
                AvatarCircle(member.nickname, 34.dp)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            member.nickname.ifBlank { "未署名" } + if (member.ownerId == state.myUid) "（我）" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Palette.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(5.dp))
                        // 在线状态圆点
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(if (online) Palette.Success else Palette.Offline, CircleShape)
                        )
                    }
                    Text(
                        (if (member.role == "creator") "创建者 · " else "成员 · ") + if (online) "在线" else "离线",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (member.role == "creator") Palette.ModuleMember else Palette.TextMuted
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text("$chars 字", modifier = Modifier.widthIn(min = 48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    color = Palette.ModuleMember, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
                if (room.isCreator && member.ownerId != state.myUid) {
                    Spacer(Modifier.width(6.dp))
                    TonalIconButton(
                        icon = AppIcons.UserMinus,
                        contentDescription = "移除成员",
                        onClick = { confirmRemove = member },
                        tint = Palette.Danger,
                        container = Palette.DangerSoft,
                        buttonSize = 28.dp,
                        iconSize = 16.dp
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
            }
        if (state.members.isEmpty()) {
            EmptyState("正在读取成员……")
        }
    }

    confirmRemove?.let { member ->
        AppDialog(title = "移除成员", onDismiss = { confirmRemove = null }) {
            Text("确定把「${member.nickname.ifBlank { "未署名" }}」移出这本日记吗？", color = Palette.Text)
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Spacer(Modifier.weight(1f))
                TextAction("取消") { confirmRemove = null }
                FilledButton(
                    text = "移除",
                    onClick = {
                        vm.removeMember(member)
                        confirmRemove = null
                    },
                    icon = AppIcons.UserMinus,
                    container = Palette.DangerSoft, contentColor = Palette.Danger
                )
            }
        }
    }
}

// ---------------- 修改历史 ----------------

private fun opLabel(op: String): String = when (op) {
    "create_entry" -> "新建了这篇"
    "create_block" -> "追加了一段"
    "edit_block" -> "编辑了正文"
    "delete_block" -> "删除了一段"
    "rename_entry" -> "改了标题"
    "restore" -> "恢复了旧内容"
    else -> op
}

/** 每条历史记录左侧的图标：按操作类型区分。 */
private fun historyIcon(op: String): ImageVector = when (op) {
    "create_entry", "create_block" -> AppIcons.Add
    "edit_block", "rename_entry" -> AppIcons.Edit
    "delete_block" -> AppIcons.Delete
    "restore" -> AppIcons.History
    else -> AppIcons.Info
}

@Composable
fun HistorySheet(vm: AppViewModel, state: UiState, onClose: () -> Unit) {
    val entry = state.currentEntry
    val canRestore = entry != null && entry.createdBy == state.myUid

    ModuleBottomSheet(
        accent = Palette.ModuleHistory,
        icon = AppIcons.History,
        title = "修改历史 · " + (entry?.title ?: ""),
        onClose = onClose
    ) {
        Hint("只保留最近 100 条；恢复的是这条记录「之前」的内容，格式会清空。")
        Spacer(Modifier.height(10.dp))
        if (state.history.isEmpty()) {
            EmptyState("还没有修改记录。")
        }
        state.history.forEach { h ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SquircleShape(12.dp))
                    .background(Palette.Surface2)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModuleIconChip(accent = Palette.ModuleHistory, icon = historyIcon(h.op), size = 32.dp, circle = true)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(opLabel(h.op), style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            h.actorName.ifBlank { "未署名" },
                            style = MaterialTheme.typography.labelMedium,
                            color = Palette.Accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        timeLabel(h.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextFaint
                    )
                    val snippet = (h.after ?: h.before ?: "").trim()
                    if (snippet.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            snippet.take(120) + if (snippet.length > 120) "…" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (canRestore && h.blockId != null && !h.before.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    IconTextAction(
                        icon = AppIcons.Refresh,
                        text = "恢复到这里",
                        onClick = { vm.restoreHistory(h) },
                        tint = Palette.ModuleHistory
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ---------------- 小工具 ----------------

fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

@Composable
private fun MemberOrbit(ranked: List<Member>, counts: Map<String, Int>) {
    if (ranked.isEmpty()) return
    val track = Palette.Border
    val satellites = ranked.drop(1)
    val rings = remember(satellites.size) { orbitRingSizes(satellites.size) }
    val phase = if (satellites.isEmpty() || PaperMotion.reducedMotion(LocalContext.current)) null else {
        rememberInfiniteTransition(label = "memberOrbit").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(78000, easing = LinearEasing)), label = "phase")
    }
    val leader = ranked.first()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max = 250.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            val side = maxWidth
            val ringCount = maxOf(2, rings.size)
            val step = 0.20f / (ringCount - 1)
            val avatarSize = side * minOf(0.12f, step * 0.85f)
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                repeat(ringCount) { ring ->
                    drawCircle(track, size.minDimension * (0.24f + step * ring),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
            }
            var offset = 0
            rings.forEachIndexed { ring, count ->
                val radius = side * (0.24f + step * ring)
                repeat(count) { slot ->
                    val member = satellites[offset + slot]
                    val startAngle = Math.PI * 2 * slot / count + ring * 0.8 - 1.1
                    Box(Modifier.offset {
                        val angle = startAngle + (phase?.value ?: 0f) * 2 * Math.PI
                        androidx.compose.ui.unit.IntOffset(
                            (radius.toPx() * kotlin.math.cos(angle)).roundToInt(),
                            (radius.toPx() * kotlin.math.sin(angle)).roundToInt())
                    }) { AvatarCircle(member.nickname, avatarSize) }
                }
                offset += count
            }
            AvatarCircle(leader.nickname, side * 0.15f)
            Icon(AppIcons.Crown, "今日字数第一", tint = Palette.Accent,
                modifier = Modifier.offset(y = -side * 0.11f).size(side * 0.058f))
            Text("${leader.nickname} · ${counts[leader.ownerId] ?: 0} 字",
                modifier = Modifier.offset(y = side * 0.12f).widthIn(max = side * 0.27f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = Palette.Text,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}
