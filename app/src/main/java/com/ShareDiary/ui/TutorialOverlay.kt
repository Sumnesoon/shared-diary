package com.ShareDiary.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.Palette
import kotlinx.coroutines.delay

// ---------------- 教程数据 ----------------

/** 教程步骤所在的页面层级：决定切到这一步时要把 App 导航到哪一屏。 */
enum class TutorialScreen { Lobby, DiaryList, Reader, Settings }

/**
 * 一步引导：标题 + 详解 + 目标控件。
 * targetKey 为 null 时只显示居中卡片（没有可高亮的控件）。
 */
data class TutorialStep(
    val title: String,
    val body: String,
    val screen: TutorialScreen,
    val targetKey: String? = null
)

/**
 * 19 步完整引导，覆盖大厅、日记列表、阅读/批注/评论、写作、提醒与外观。
 * 文案与网页版 js/tutorial.js 的 12 步对应，并补上原生端新增的评论、返回键、深色模式等。
 */
val TUTORIAL_STEPS: List<TutorialStep> = listOf(
    TutorialStep(
        "欢迎使用共同日记",
        "这本日记由你和同伴共同维护：网页版与 App 共用同一份数据，登录后看到的是同一批日记本。\n\n接下来用十几步，把每个功能都点一遍。",
        TutorialScreen.Lobby
    ),
    TutorialStep(
        "创建日记本",
        "在大厅点「创建日记本」：填写日记本名称、你的昵称，再输入许可码（需要向管理员索取）。\n\n创建成功后会生成邀请码，把它发给同伴，对方就能加入。",
        TutorialScreen.Lobby,
        "lobby.create"
    ),
    TutorialStep(
        "加入日记本",
        "如果同伴已经建好日记本，点「加入日记本」，填写邀请码和昵称即可加入。\n\n加入后的日记本会出现在「我的日记本」列表里。",
        TutorialScreen.Lobby,
        "lobby.join"
    ),
    TutorialStep(
        "我的日记本",
        "这里列出你加入的所有日记本，点卡片进入。\n\n每个日记本有独立的成员和邀请码；不同日记本之间的内容互不可见。",
        TutorialScreen.Lobby,
        "lobby.room"
    ),
    TutorialStep(
        "写今天的日记",
        "进入日记本后，最上方是「写今天的日记」：\n· 日期由系统锁定为「今天」（4 点制：凌晨 4:00 前算前一天）\n· 填写标题与正文\n· 支持加粗、下划线、删除线、六色字色\n\n正文以纯文本保存，格式存为字符区间，所以字数统计、批注定位和跨端同步都不受影响。",
        TutorialScreen.DiaryList,
        "diary.new_today"
    ),
    TutorialStep(
        "日期 → 日记两级目录",
        "日记按日期分组：一级是日期，二级是该日的各篇日记。\n\n点日期可以展开/收起；每篇下方标出「设立者」和「最近修改」，补写的篇目还会显示实际写作时间。",
        TutorialScreen.DiaryList,
        "diary.date_group"
    ),
    TutorialStep(
        "补日记",
        "展开某个日期后，底部有「补写这一天的日记」：可以补过去某一天的内容。\n\n补写会归入被补的那一天，并标注「实际写于 …」，不会混进今天的记录。",
        TutorialScreen.DiaryList,
        "diary.backfill"
    ),
    TutorialStep(
        "成员与今日字数",
        "顶栏「成员」：查看成员列表、在线状态，以及今天各写了多少字（按 4 点制日期归属，按字数降序）。\n\n创建者可以在这里移除成员。",
        TutorialScreen.DiaryList,
        "diary.members"
    ),
    TutorialStep(
        "更多菜单",
        "顶栏「更多」里是低频操作：\n· 成员与今日字数\n· 通知设置与外观模式\n· 重新打开使用教程\n· 复制邀请码\n· 修改昵称\n· 退出登录",
        TutorialScreen.DiaryList,
        "diary.more"
    ),
    TutorialStep(
        "篇头与设立者",
        "点进一篇日记就是阅读模式：篇头显示日期、设立者、总字数。\n\n「设立者」是这篇日记的最初创建者，由数据库锁定，创建后不可更改。",
        TutorialScreen.Reader,
        "reader.header"
    ),
    TutorialStep(
        "阅读与编辑权限",
        "正文按段落分块显示，加粗/下划线/删除线/字色都会还原。\n\n只有「设立者」可以修改正文；其他成员默认只读，但可以批注、贴 emoji、画荧光笔。",
        TutorialScreen.Reader,
        "reader.block"
    ),
    TutorialStep(
        "批注 / emoji / 荧光笔",
        "长按选中任意文字，段下方会出现工具条：\n· 批注：写下你的评论\n· emoji：在批注区贴表情\n· 三色荧光笔：淡黄 / 淡绿 / 淡红，只改背景，不影响阅读\n\n提交后会以小字标记插在对应文字旁边，并在段下方的独立批注区按「批注人 → 内容 → 引用」展示。",
        TutorialScreen.Reader,
        "reader.block"
    ),
    TutorialStep(
        "隐藏痕迹",
        "顶栏眼睛图标：一键隐藏 / 显示所有批注与荧光笔，只看干净正文。\n\n隐藏只是不渲染，数据仍在，随时能再显示。",
        TutorialScreen.Reader,
        "reader.traces"
    ),
    TutorialStep(
        "整篇评论",
        "正文和批注下方是独立的「评论区」：针对整篇日记，不需要选中文字，与按文字定位的批注完全分开。\n\n所有成员都能评论，并且只能删除自己的评论。",
        TutorialScreen.Reader,
        "reader.comments"
    ),
    TutorialStep(
        "修改历史与恢复",
        "顶栏历史图标：查看最近 100 条修改记录（操作人、时间、内容）。\n\n可以恢复到某条记录「之前」的内容；恢复同样受版本锁保护，不会覆盖同伴的新修改。",
        TutorialScreen.Reader,
        "reader.history"
    ),
    TutorialStep(
        "续写 / 编辑",
        "设立者可以编辑正文：底部「续写一段」追加新段落，每段右上角「编辑」可修改或删除。\n\n多人同时修改同一段时会出现冲突弹窗，由你决定保留哪一版，避免互相覆盖。",
        TutorialScreen.Reader,
        "reader.append"
    ),
    TutorialStep(
        "提醒设置",
        "设置页可以开启每日提醒并选择时间。\n\n提醒由系统闹钟触发，关掉 App 也会收到；点击通知可以直接回到当天的日记。",
        TutorialScreen.Settings,
        "settings.reminder"
    ),
    TutorialStep(
        "检查版本更新",
        "从首页右上角「账号与成员」进入「通知设置」，点击底部「关于」，再点击「检查更新」，即可查看最新版本并前往 GitHub 下载。\n\n首次安装默认开启自动检查，也可以自行关闭。每次检查后需等待 15 秒才能再次检查。",
        TutorialScreen.Settings,
        "settings.about"
    ),
    TutorialStep(
        "返回键与结束",
        "返回键会按层级退：先关浮层 → 阅读页回列表 → 列表回大厅 → 大厅退到后台，不会直接退出 App。\n\n教程随时可以从大厅或「更多」里重新打开。",
        TutorialScreen.Lobby
    )
)

// ---------------- 控制器 ----------------

/**
 * 教程运行时状态：当前步骤、是否显示、目标控件在窗口中的位置。
 * 由 SharedDiaryApp 创建并通过 [LocalTutorial] 下发，目标控件用 [tutorialTarget] 注册位置。
 */
class TutorialController {
    var visible by mutableStateOf(false)
        private set
    var stepIndex by mutableIntStateOf(0)
        private set

    /** 目标控件的窗口坐标；控件滚出屏幕/未组合时会被移除。 */
    val bounds = mutableStateMapOf<String, Rect>()

    /** true = 请求日记页打开阅读态；false = 请求回到列表；null = 不干预。 */
    var readerRequest by mutableStateOf<Boolean?>(null)
        private set

    fun requestReader(open: Boolean) {
        readerRequest = open
    }

    val step: TutorialStep get() = TUTORIAL_STEPS[stepIndex]
    val isLast: Boolean get() = stepIndex == TUTORIAL_STEPS.lastIndex

    fun start() {
        readerRequest = null
        stepIndex = 0
        visible = true
    }

    fun next() {
        if (isLast) finish() else stepIndex += 1
    }

    fun previous() {
        if (stepIndex > 0) stepIndex -= 1
    }

    fun finish() {
        visible = false
        readerRequest = null
    }

    fun updateBounds(key: String, rect: Rect) {
        bounds[key] = rect
    }

    fun clearBounds(key: String) {
        bounds.remove(key)
    }
}

val LocalTutorial = staticCompositionLocalOf<TutorialController?> { null }

/**
 * 把一个控件注册为教程目标：教程会在这里挖一个圆角洞并提亮。
 * 控件被回收（例如滚出屏幕）时自动注销，教程会退化为居中说明卡。
 */
fun Modifier.tutorialTarget(key: String): Modifier = composed {
    val controller = LocalTutorial.current
    DisposableEffect(key) {
        onDispose { controller?.clearBounds(key) }
    }
    if (controller == null) this else onGloballyPositioned { coords ->
        controller.updateBounds(key, coords.boundsInWindow())
    }
}

// ---------------- 遮罩式引导 ----------------

/**
 * 局部提亮 + 其余压暗的遮罩式引导：
 *  - 用 EvenOdd 路径把整屏蒙层在目标控件位置挖一个圆角洞；
 *  - 洞的四周画一圈主色描边，视觉上聚焦目标；
 *  - 说明卡根据目标在屏幕上半/下半自动放在下方/上方，没有目标时居中。
 */
@Composable
fun TutorialOverlay(vm: AppViewModel, controller: TutorialController) {
    // 教程显示时返回键等同「跳过」，并阻止触摸穿透到下面的界面
    BackHandler {
        controller.finish()
        vm.markTutorialSeen()
    }

    val step = controller.step
    val density = LocalDensity.current
    val scrimColor = Palette.Scrim
    val accentColor = Palette.Primary
    val corner = with(density) { 14.dp.toPx() }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var cardHeight by remember { mutableIntStateOf(0) }

    // 切到某一步时，把 App 导航到该步所属的页面（拿不到日记/篇目就停在当前页）
    LaunchedEffect(controller.stepIndex, controller.visible) {
        if (!controller.visible) return@LaunchedEffect
        when (step.screen) {
            TutorialScreen.Reader -> controller.requestReader(true)
            TutorialScreen.DiaryList, TutorialScreen.Lobby -> controller.requestReader(false)
            TutorialScreen.Settings -> Unit
        }
        ensureScreen(vm, step.screen)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth.toFloat()
        val screenH = constraints.maxHeight.toFloat()
        val gap = with(density) { 18.dp.toPx() }
        val pad = with(density) { 16.dp.toPx() }

        // 目标控件坐标换算到遮罩根布局坐标系
        val raw = step.targetKey?.let { controller.bounds[it] }
        val hole = raw?.let {
            Rect(
                it.left - rootOrigin.x,
                it.top - rootOrigin.y,
                it.right - rootOrigin.x,
                it.bottom - rootOrigin.y
            )
        }?.takeIf { it.width > 8f && it.height > 8f && it.bottom > 0f && it.top < screenH }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { rootOrigin = it.boundsInWindow().topLeft }
        ) {
            // 吃触摸的透明层：防止点到下面被遮罩的控件
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                val path = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(0f, 0f, size.width, size.height))
                    if (hole != null) {
                        val padded = Rect(
                            (hole.left - 6.dp.toPx()).coerceAtLeast(0f),
                            (hole.top - 6.dp.toPx()).coerceAtLeast(0f),
                            (hole.right + 6.dp.toPx()).coerceAtMost(size.width),
                            (hole.bottom + 6.dp.toPx()).coerceAtMost(size.height)
                        )
                        addRoundRect(
                            RoundRect(
                                padded.left, padded.top, padded.right, padded.bottom,
                                CornerRadius(corner), CornerRadius(corner),
                                CornerRadius(corner), CornerRadius(corner)
                            )
                        )
                    }
                }
                drawPath(path, scrimColor)
                if (hole != null) {
                    drawRoundRect(
                        color = accentColor,
                        topLeft = Offset(
                            (hole.left - 6.dp.toPx()).coerceAtLeast(0f),
                            (hole.top - 6.dp.toPx()).coerceAtLeast(0f)
                        ),
                        size = Size(
                            (hole.width + 12.dp.toPx()).coerceAtMost(size.width),
                            (hole.height + 12.dp.toPx()).coerceAtMost(size.height)
                        ),
                        cornerRadius = CornerRadius(corner),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }

            val cardW = minOf(
                with(density) { 380.dp.toPx() },
                screenW - 2 * pad
            ).toInt().coerceAtLeast(with(density) { 240.dp.roundToPx() })
            val cardX = ((screenW - cardW) / 2f).toInt().coerceAtLeast(pad.toInt())
            val cardY = when {
                hole == null -> ((screenH - cardHeight) / 2f).toInt().coerceAtLeast(pad.toInt())
                hole.center.y < screenH / 2f -> (hole.bottom + gap).toInt().coerceAtMost((screenH - cardHeight - pad).toInt())
                else -> (hole.top - cardHeight - gap).toInt().coerceAtLeast(pad.toInt())
            }

            Column(
                modifier = Modifier
                    .offset { IntOffset(cardX, cardY) }
                    .width((cardW / density.density).dp)
                    .onSizeChanged { cardHeight = it.height }
                    .clip(SquircleShape(Dimens.RadiusLarge.dp))
                    .background(androidx.compose.ui.graphics.lerp(Palette.Surface, Palette.Surface2, 0.72f))
                    .border(1.dp, Palette.Border, SquircleShape(Dimens.RadiusLarge.dp))
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.Book, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = "新手引导",
                        style = MaterialTheme.typography.labelLarge,
                        color = Palette.ModuleTutorial,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${controller.stepIndex + 1} / ${TUTORIAL_STEPS.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Palette.TextMuted
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = step.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.Text
                )
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 230.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = step.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.TextMuted
                    )
                }
                Spacer(Modifier.height(12.dp))
                // 进度条
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(SquircleShape(999.dp))
                        .background(Palette.Surface2)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((controller.stepIndex + 1f) / TUTORIAL_STEPS.size)
                            .height(5.dp)
                            .clip(SquircleShape(999.dp))
                            .background(Palette.Primary)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextAction("跳过", color = Palette.TextMuted) {
                        controller.finish()
                        vm.markTutorialSeen()
                        vm.openLobby()
                    }
                    Spacer(Modifier.weight(1f))
                    if (controller.stepIndex > 0) {
                        TextAction("上一步", color = Palette.TextMuted) { controller.previous() }
                        Spacer(Modifier.width(6.dp))
                    }
                    FilledButton(
                        text = if (controller.isLast) "完成" else "下一步",
                        icon = if (controller.isLast) AppIcons.Check else AppIcons.ChevronRight,
                        onClick = {
                            if (controller.isLast) {
                                controller.finish()
                                vm.markTutorialSeen()
                                vm.openLobby()
                            } else {
                                controller.next()
                            }
                        }
                    )
                }
            }
        }
    }
}

/** 把 App 导航到步骤所属页面；没有日记本 / 篇目时保持当前页，等高亮失败后走居中说明。 */
private suspend fun ensureScreen(vm: AppViewModel, target: TutorialScreen) {
    val deadline = System.currentTimeMillis() + 2500
    when (target) {
        TutorialScreen.Lobby -> {
            if (vm.state.value.screen !is Screen.Lobby) vm.openLobby()
        }
        TutorialScreen.DiaryList -> {
            if (vm.state.value.screen !is Screen.Diary) {
                val room = vm.state.value.rooms.firstOrNull() ?: return
                vm.openRoom(room)
            }
            while (System.currentTimeMillis() < deadline && vm.state.value.entries.isEmpty()) delay(80)
        }
        TutorialScreen.Reader -> {
            if (vm.state.value.screen !is Screen.Diary) {
                val room = vm.state.value.rooms.firstOrNull() ?: return
                vm.openRoom(room)
            }
            while (System.currentTimeMillis() < deadline && vm.state.value.entries.isEmpty()) delay(80)
            val entry = vm.state.value.entries.firstOrNull() ?: return
            if (vm.state.value.currentEntryId != entry.id) vm.openEntry(entry.id)
            while (System.currentTimeMillis() < deadline && vm.state.value.blocks.isEmpty()) delay(80)
        }
        TutorialScreen.Settings -> {
            if (vm.state.value.screen !is Screen.Settings) {
                vm.openSettings(vm.state.value.currentRoom ?: vm.state.value.rooms.firstOrNull())
            }
        }
    }
}
