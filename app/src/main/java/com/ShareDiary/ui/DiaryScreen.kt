package com.ShareDiary.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.CancellationException
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ShareDiary.data.Annotation
import com.ShareDiary.data.Block
import com.ShareDiary.data.CommentReply
import com.ShareDiary.data.Entry
import com.ShareDiary.data.EntryComment
import com.ShareDiary.data.LogicalDate
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.LocalPalette
import com.ShareDiary.ui.theme.Palette
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberCoroutineScope

@Composable
fun DiaryScreen(
    vm: AppViewModel,
    state: UiState,
    screen: Screen.Diary,
    pendingDate: String?,
    onPendingConsumed: () -> Unit
) {
    var showReader by rememberSaveable(screen.room.id) { mutableStateOf(false) }
    var editor by remember { mutableStateOf<EditorRequest?>(null) }
    var showMembers by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDeleteEntry by remember { mutableStateOf(false) }
    var showDeleteRoomFirst by remember { mutableStateOf(false) }
    var showDeleteRoomFinal by remember { mutableStateOf(false) }
    var showNickname by remember { mutableStateOf(false) }
    var pendingComment by remember { mutableStateOf<SelectionTarget?>(null) }
    var pendingEmoji by remember { mutableStateOf<SelectionTarget?>(null) }

    val context = LocalContext.current
    val tutorial = LocalTutorial.current
    val entry = state.currentEntry
    val isCreator = entry != null && entry.createdBy == state.myUid

    // 新手引导需要跨页跳转：教程请求打开/关闭阅读态时在这里响应
    LaunchedEffect(tutorial?.visible, tutorial?.readerRequest, state.currentEntryId) {
        if (tutorial?.visible != true) return@LaunchedEffect
        when (tutorial.readerRequest) {
            true -> if (state.currentEntry != null) showReader = true
            false -> showReader = false
            null -> Unit
        }
    }

    // 返回键：先关最上层的浮层，再退出阅读态，最后回大厅；根页面不退出 App。
    // 浮层自己的 BackHandler 会先消费返回键，这里只在没有浮层时生效。
    val overlayOpen = editor != null || showMembers || showHistory ||
        showMore || showRename || showDeleteEntry || showDeleteRoomFirst || showDeleteRoomFinal ||
        showNickname || state.conflict != null ||
        pendingComment != null || pendingEmoji != null
    LaunchedEffect(entry, state.busy) { if (entry == null && !state.busy) showReader = false }
    val reduced = PaperMotion.reducedMotion(context)
    val focus = LocalFocusManager.current
    val slide = remember(screen.room.id) { Animatable(if (showReader) 1f else 0f) }
    var dragging by remember { mutableStateOf(false) }
    val motion = remember(screen.room.id) { ReaderMotion(slide) }
    var query by rememberSaveable(screen.room.id) { mutableStateOf("") }
    val roomId = screen.room.id
    val term = query.trim()
    var index by remember(roomId) { mutableStateOf<Map<Long, List<String>>?>(null) }
    var failed by remember(roomId) { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    LaunchedEffect(roomId, term.isNotEmpty(), !showReader, retry) {
        if (term.isEmpty()) {
            index = null
            failed = false
            return@LaunchedEffect
        }
        if (showReader) return@LaunchedEffect
        while (true) {
            failed = false
            try {
                index = vm.roomSearchText(roomId)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                failed = true
                break
            }
            delay(20_000)
        }
    }
    val browseList = rememberLazyListState()
    val resultList = rememberLazyListState()
    LaunchedEffect(query) { if (query.isNotBlank()) resultList.scrollToItem(0) }
    LaunchedEffect(showReader, reduced) {
        if (reduced) {
            slide.snapTo(if (showReader) 1f else 0f)
        } else {
            motion.prepare(entry?.id, showReader)
            slide.animateTo(if (showReader) 1f else 0f, tween(360, easing = PaperMotion.RevealEasing))
        }
        if (!showReader) motion.clear()
        dragging = false
        motion.gesture = false
    }
    BackHandler(enabled = !overlayOpen && !showReader) {
        if (query.isNotEmpty()) { query = ""; focus.clearFocus() } else vm.openLobby()
    }
    PredictiveBackHandler(enabled = !overlayOpen && showReader) { events ->
        try {
            events.collect {
                dragging = true
                motion.gesture = true
                if (!reduced) slide.snapTo(1f - it.progress)
            }
            showReader = false
        } catch (cancel: CancellationException) {
            if (showReader) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { slide.animateTo(1f, tween(150)) }
            }
            dragging = false
            motion.gesture = false
            throw cancel
        }
    }

    // 从通知点进来：定位到那一天；找不到就停在列表
    LaunchedEffect(pendingDate, state.entries) {
        val target = pendingDate ?: return@LaunchedEffect
        if (state.entries.isEmpty()) return@LaunchedEffect
        val hit = state.entries.firstOrNull { it.diaryDate == target }
        if (hit != null) {
            vm.openEntry(hit.id)
            showReader = true
        }
        onPendingConsumed()
    }

    // 阅读态轮询：编辑/冲突时暂停，避免把正在写的内容冲掉
    LaunchedEffect(showReader, entry?.id, editor, showMembers, showHistory, state.conflict) {
        if (!showReader || entry == null) return@LaunchedEffect
        while (true) {
            delay(2500)
            if (editor == null && !showMembers && !showHistory && state.conflict == null) {
                vm.pollReader()
            }
        }
    }

    // 列表/成员内容定时刷新：在线状态由 ViewModel 的 presence 循环单独维护，
    // 这里只负责日记列表与字数，降到 20 秒一次以减轻服务器压力。
    LaunchedEffect(screen.room.id, editor) {
        while (true) {
            delay(20_000)
            if (editor == null) vm.pollRoom()
        }
    }

    CompositionLocalProvider(LocalReaderMotion provides motion) {
    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        if (!showReader || entry == null || slide.value < 1f) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                translationX = -0.24f * size.width * slide.value
            }) {
            // Measure inside the translated layer, not its outer modifier
            // coordinates: shared-title endpoints must be in pane-local space.
            Box(Modifier.fillMaxSize().onGloballyPositioned { motion.listCoordinates = it }) {
            EntryListPane(
                backgroundProgress = { slide.value },
                query = query,
                changeQuery = { query = it },
                listState = if (query.isBlank()) browseList else resultList,
                index = index,
                failed = failed,
                retrySearch = { retry++ },
                vm = vm,
                state = state,
                roomTitle = screen.room.title,
                onOpenEntry = { id ->
                    focus.clearFocus()
                    vm.openEntry(id)
                    showReader = true
                },
                onNewToday = { editor = EditorRequest(EditorMode.New) },
                onBackfill = { date -> editor = EditorRequest(EditorMode.Backfill, date = date) },
                onBack = { vm.openLobby() },
                onOpenMembers = { showMembers = true },
                onOpenMore = { showMore = true }
            )
            }
            }
        }
        if ((showReader || slide.value > 0f) && entry != null) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                translationX = size.width * (1f - slide.value)
                alpha = 1f
            }) {
            Box(Modifier.fillMaxSize().onGloballyPositioned { motion.readerCoordinates = it }) {
            ReaderPane(
                state = state,
                entry = entry,
                isCreator = isCreator,
                onBack = { showReader = false },
                onEditBlock = { block -> editor = EditorRequest(EditorMode.Edit, block = block, initialContent = block.content, initialMarks = block.marks) },
                onAppend = { editor = EditorRequest(EditorMode.Append) },
                onTogglesTraces = vm::toggleTraces,
                onOpenHistory = {
                    vm.openHistory()
                    showHistory = true
                },
                onOpenMore = { showMore = true },
                onAction = { block, start, end, kind, color ->
                    when (kind) {
                        "comment" -> pendingComment = SelectionTarget(block, start, end)
                        "emoji" -> pendingEmoji = SelectionTarget(block, start, end)
                        else -> vm.addAnnotation(block, start, end, "highlight", null, color) {}
                    }
                },
                onDeleteAnnotation = vm::deleteAnnotation,
                onAddComment = { content -> vm.addEntryComment(content) {} },
                onDeleteComment = vm::deleteEntryComment,
                onAddReply = { rootId, name, text -> vm.addReply(rootId, name, text) {} }
            )
            }
            }
        }
        TitleFlight(motion, entry)
    }
    }

    // ---------------- 浮层：编辑器 / 各种抽屉与弹窗 ----------------

    editor?.let { request ->
        EditorSheet(vm, request) { editor = null }
    }

    state.conflict?.let { latest ->
        ConflictDialog(vm, latest) { vm.cancelConflict() }
    }

    var appearance by remember { mutableStateOf(false) }
    if (showMembers) {
            MembersSheet(vm, state, onClose = { showMembers = false })
    }
    if (showHistory) {
        HistorySheet(vm, state, onClose = { showHistory = false })
    }
    if (appearance) AppDialog("外观模式", { appearance = false }) {
        listOf(ThemeMode.System to "跟随系统", ThemeMode.Light to "浅色", ThemeMode.Dark to "深色").forEach { (mode, label) ->
            SettingRow(label, if (mode == state.themeMode) "已选择" else "", { vm.setThemeMode(mode); appearance = false })
        }
    }
    if (showMore) {
        MoreSheet(
            state = state,
            isReader = showReader,
            isCreator = isCreator,
            isRoomCreator = screen.room.isCreator,
            onClose = { showMore = false },
            onMembers = {
                showMore = false
                showMembers = true
            },
            onAppearance = { showMore = false; appearance = true },
            onReminder = {
                showMore = false
                vm.openSettings(screen.room)
            },
            onTutorial = {
                showMore = false
                tutorial?.start()
            },
            onNickname = {
                showMore = false
                showNickname = true
            },
            onCopyInvite = {
                copyToClipboard(context, "共同日记邀请码", screen.room.inviteCode)
                vm.toastPublic("邀请码已复制：" + screen.room.inviteCode)
            },
            onRename = {
                showMore = false
                showRename = true
            },
            onDeleteEntry = {
                showMore = false
                showDeleteEntry = true
            },
            onDeleteRoom = {
                showMore = false
                showDeleteRoomFirst = true
            },
            onSignOut = {
                showMore = false
                vm.signOut()
            }
        )
    }
    if (showNickname) {
        NicknameDialog(vm) { showNickname = false }
    }

    pendingComment?.let { target ->
        AnnotationInputDialog(
            quote = target.quote(),
            onDismiss = { pendingComment = null },
            onConfirm = { text ->
                vm.addAnnotation(target.block, target.start, target.end, "comment", text, null) {
                    pendingComment = null
                }
            }
        )
    }

    pendingEmoji?.let { target ->
        EmojiPickerDialog(
            recent = state.recentEmojis,
            onDismiss = { pendingEmoji = null },
            onPick = { emoji ->
                vm.recordEmojiUsed(emoji)
                vm.addAnnotation(target.block, target.start, target.end, "emoji", emoji, null) {
                    pendingEmoji = null
                }
            }
        )
    }

    if (showRename && entry != null) {
        var title by remember(entry.id) { mutableStateOf(entry.title) }
        AppDialog(title = "修改标题", onDismiss = { showRename = false }) {
            FormField("标题", title, { title = it.take(80) })
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextAction("取消") { showRename = false }
                Spacer(Modifier.width(8.dp))
                FilledButton("保存", { vm.renameEntry(entry.id, title) { showRename = false } }, icon = AppIcons.Check)
            }
        }
    }

    if (showDeleteEntry && entry != null) {
        AppDialog(title = "删除整篇日记", onDismiss = { showDeleteEntry = false }) {
            Text("删除后，这篇正文、批注与历史都会一起删除，无法恢复。只有设立者本人可以删除。", color = Palette.Text)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextAction("取消") { showDeleteEntry = false }
                Spacer(Modifier.width(8.dp))
                FilledButton(
                    text = "删除",
                    icon = AppIcons.Delete,
                    onClick = {
                        showDeleteEntry = false
                        vm.deleteEntry(entry.id) {
                            showReader = false
                        }
                    },
                    container = Palette.DangerSoft, contentColor = Palette.Danger
                )
            }
        }
    }

    // 删除整本日记：第一层提醒后果，第二层要求输入「删除」两个字
    if (showDeleteRoomFirst) {
        AppDialog(title = "删除整本日记", onDismiss = { showDeleteRoomFirst = false }) {
            Text(
                text = "将永久删除《${screen.room.title}》以及其中所有日记、评论、批注和历史记录，删除后无法恢复。只有日记本创建者可以执行。",
                color = Palette.Text
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextAction("取消") { showDeleteRoomFirst = false }
                Spacer(Modifier.width(8.dp))
                FilledButton(
                    text = "继续",
                    icon = AppIcons.ChevronRight,
                    onClick = {
                        showDeleteRoomFirst = false
                        showDeleteRoomFinal = true
                    },
                    container = Palette.DangerSoft, contentColor = Palette.Danger
                )
            }
        }
    }
    if (showDeleteRoomFinal) {
        var typed by remember { mutableStateOf("") }
        val ready = typed.trim() == "删除"
        AppDialog(title = "最后确认", onDismiss = { showDeleteRoomFinal = false }) {
            Text("请输入「删除」两个字确认；删除后无法恢复。", color = Palette.Text)
            Spacer(Modifier.height(10.dp))
            FormField("输入：删除", typed, { typed = it.take(6) })
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextAction("取消") { showDeleteRoomFinal = false }
                Spacer(Modifier.width(8.dp))
                FilledButton(
                    text = "永久删除",
                    icon = AppIcons.Delete,
                    onClick = {
                        showDeleteRoomFinal = false
                        vm.deleteRoom {}
                    },
                    enabled = ready && !state.busy,
                    container = Palette.DangerSoft, contentColor = Palette.Danger
                )
            }
        }
    }
}

private data class SelectionTarget(val block: Block, val start: Int, val end: Int) {
    fun quote(): String {
        val from = start.coerceIn(0, block.content.length)
        val to = end.coerceIn(0, block.content.length)
        return if (to > from) block.content.substring(from, to) else ""
    }
}

// ---------------- 列表：日期为一级、日记为二级 ----------------

@Composable
private fun EntryListPane(
    backgroundProgress: () -> Float,
    query: String,
    changeQuery: (String) -> Unit,
    listState: androidx.compose.foundation.lazy.LazyListState,
    index: Map<Long, List<String>>?,
    failed: Boolean,
    retrySearch: () -> Unit,
    vm: AppViewModel,
    state: UiState,
    roomTitle: String,
    onOpenEntry: (Long) -> Unit,
    onNewToday: () -> Unit,
    onBackfill: (String) -> Unit,
    onBack: () -> Unit,
    onOpenMembers: () -> Unit,
    onOpenMore: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(Palette.Bg)) {
        TopBar(
            title = roomTitle,
            subtitle = "邀请码 ${state.currentRoom?.inviteCode.orEmpty().ifEmpty { "—" }}",
            leather = true,
            onBack = onBack
        ) {
            TonalIconButton(
                icon = AppIcons.Leaderboard,
                contentDescription = "成员与今日字数",
                onClick = onOpenMembers,
                modifier = Modifier.tutorialTarget("diary.members"),
                tint = Palette.ToolbarInk,
                container = Color.Transparent
            )
            TonalIconButton(
                icon = AppIcons.More,
                contentDescription = "更多",
                onClick = onOpenMore,
                modifier = Modifier.tutorialTarget("diary.more"),
                tint = Palette.ToolbarInk,
                container = Color.Transparent
            )
        }
        // The toolbar is outside both the route and list fade layers.
        Column(Modifier.fillMaxSize().pageContentMotion().graphicsLayer {
            alpha = 1f - backgroundProgress() * .22f
        }) listBody@{
        val term = query.trim()
        DiarySearchField(query, changeQuery)
        val entries = remember(state.entries, term, index) {
            filterDiaryEntries(state.entries, term, index.orEmpty())
        }
        if (term.isNotEmpty() && failed) {
            TextAction("正文与批注搜索未能刷新，点此重试", onClick = retrySearch)
        } else if (term.isNotEmpty() && index == null) {
            Hint("正在查找正文和批注…")
        }

        // 写今天：纯纸面主卡
        if (term.isEmpty()) Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(SquircleShape(Dimens.RadiusCard.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.Border.copy(alpha = 0.72f), SquircleShape(Dimens.RadiusCard.dp))
                .tutorialTarget("diary.new_today")
                .actionFeedback(true) { onNewToday() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(SquircleShape(Dimens.RadiusSmall.dp))
                        .background(Palette.Surface2)
                        .border(1.dp, Palette.Border.copy(alpha = 0.55f), SquircleShape(Dimens.RadiusSmall.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(AppIcons.Write, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "写今天的日记",
                        style = MaterialTheme.typography.titleMedium,
                        color = Palette.Text
                    )
                    Text(
                        "今天：" + dateLabel(LogicalDate.of()),
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.TextMuted
                    )
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(SquircleShape(Dimens.RadiusSmall.dp))
                        .background(Palette.PrimarySoft)
                        .border(1.dp, Palette.Primary.copy(alpha = 0.28f), SquircleShape(Dimens.RadiusSmall.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(AppIcons.Add, contentDescription = null, tint = Palette.Primary, modifier = Modifier.size(20.dp))
                }
            }
        }

        if (entries.isEmpty()) {
            if (term.isNotEmpty()) {
                if (index != null && !failed && !state.busy) EmptyState("没有找到匹配的日记或批注", icon = AppIcons.Search)
                return@listBody
            }
            EmptyState(if (state.busy) "正在读取……" else "这本日记还没有内容。", icon = AppIcons.Book)
            return@listBody
        }

        val groups = entries.groupBy { it.diaryDate }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            groups.entries.forEachIndexed { index, group ->
                val date = group.key
                val list = group.value
                item(key = "d-$date") {
                    DateGroupCard(
                        date = date,
                        entries = list,
                        expanded = term.isNotEmpty() || date in state.expandedDates,
                        searching = term.isNotEmpty(),
                        currentEntryId = state.currentEntryId,
                        isFirst = index == 0,
                        onToggle = { vm.toggleDate(date) },
                        onOpenEntry = onOpenEntry,
                        onBackfill = { onBackfill(date) }
                    )
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
        }
    }
}

@Composable
private fun DateGroupCard(
    date: String,
    entries: List<Entry>,
    expanded: Boolean,
    searching: Boolean,
    currentEntryId: Long?,
    isFirst: Boolean,
    onToggle: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onBackfill: () -> Unit
) {
    val shape = SquircleShape(Dimens.RadiusCard.dp)
    val headerColor by androidx.compose.animation.animateColorAsState(
        if (expanded) Palette.PrimarySoft else Palette.Surface, tween(220), label = "dateColor")
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, tween(260, easing = PaperMotion.RevealEasing), label = "dateArrow")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isFirst) Modifier.tutorialTarget("diary.date_group") else Modifier)
            .drawWithContent {
                drawContent()
                val y = 30.dp.toPx()
                val hole = androidx.compose.ui.geometry.Offset(3.dp.toPx(), y)
                drawCircle(Color(0xFF786858), 3.8.dp.toPx(), hole)
                drawCircle(Color(0xFF4F453C), 2.8.dp.toPx(), hole)
                val metal = androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(Color(0xFF83796E), Color(0xFFF3EEE5), Color(0xFFA99C8B), Color(0xFF60594F)),
                    startY = y - 3.dp.toPx(), endY = y + 3.dp.toPx()
                )
                val band = androidx.compose.ui.graphics.Path().apply {
                    moveTo(-5.dp.toPx(), y + 1.dp.toPx())
                    cubicTo(-5.dp.toPx(), y - 3.dp.toPx(), 1.dp.toPx(), y - 5.dp.toPx(), hole.x, y)
                }
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(3.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawContext.transform.translate(0f, 1.dp.toPx())
                drawPath(band, Color.Black.copy(alpha = 0.20f), style = stroke)
                drawContext.transform.translate(0f, -1.dp.toPx())
                drawPath(band, metal, style = stroke)
            }
            .clip(shape)
            .background(Palette.Surface)
            .border(1.dp, Palette.Border.copy(alpha = 0.72f), shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerColor)
                .actionFeedback(!searching, onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(36.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.Date, contentDescription = null, tint = Palette.ModuleHistory, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(dateLabel(date), style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                Text("${entries.size} 篇日记", style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
            }
            
            Spacer(Modifier.width(8.dp))
            if (!searching) Icon(
                AppIcons.ChevronDown,
                contentDescription = if (expanded) "收起" else "展开",
                tint = Palette.TextMuted,
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = arrow }
            )
        }
        Collapse(visible = expanded) {
            Column {
                entries.forEachIndexed { index, entry ->
                    EntryRow(entry, entry.id == currentEntryId) { onOpenEntry(entry.id) }
                    if (index != entries.lastIndex) Divider()
                }
                if (!searching) Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isFirst) Modifier.tutorialTarget("diary.backfill") else Modifier)
                        .clickable(onClick = onBackfill)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(AppIcons.Add, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("补写这一天的日记", style = MaterialTheme.typography.bodySmall, color = Palette.Accent)
                }
            }
        }
    }
}

@Composable
private fun EntryRow(entry: Entry, selected: Boolean, onClick: () -> Unit) {
    val motion = LocalReaderMotion.current
    val titleAnchor = remember(entry.id) { TitleAnchor() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) Palette.Surface else Color.Transparent)
            .actionFeedback(true) { motion?.select(entry.id, titleAnchor); onClick() }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(34.dp)
                .clip(SquircleShape(999.dp))
                .background(if (selected) Palette.ModuleWrite else Color.Transparent)
        )
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SharedTitle(
                    entry = entry,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Palette.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    anchor = titleAnchor,
                    target = false,
                    modifier = Modifier.weight(1f)
                )
                if (entry.isBackfill) {
                    Spacer(Modifier.width(6.dp))
                    Tag("补写", color = Palette.Accent)
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = "设立者 ${entry.createdName.ifEmpty { "未署名" }}",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "最近修改 ${timeLabel(entry.updatedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint
            )
            if (entry.isBackfill && entry.createdAt.isNotEmpty()) {
                Text(
                    text = "实际写于 " + timeLabel(entry.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint
                )
            }
        }
        Icon(
            AppIcons.ChevronRight,
            contentDescription = null,
            tint = Palette.TextFaint,
            modifier = Modifier.size(18.dp)
        )
    }
}

// ---------------- 阅读 ----------------

@Composable
private fun ReaderPane(
    state: UiState,
    entry: Entry,
    isCreator: Boolean,
    onBack: () -> Unit,
    onEditBlock: (Block) -> Unit,
    onAppend: () -> Unit,
    onTogglesTraces: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenMore: () -> Unit,
    onAction: (Block, Int, Int, String, String?) -> Unit,
    onDeleteAnnotation: (Long) -> Unit,
    onAddComment: (String) -> Unit,
    onDeleteComment: (Long) -> Unit,
    onAddReply: (Long, String, String) -> Unit
) {
    val total = state.blocks.sumOf { it.charCount }
    var showCommentInput by remember { mutableStateOf(false) }
    // 二级回复目标：rootId + 被回复人昵称（评论和批注共用）
    var replyTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val controller = LocalTutorial.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    // 教程高亮「续写 / 评论区」时，先把对应区块滚进屏幕
    LaunchedEffect(controller?.stepIndex, controller?.visible, state.blocks.size) {
        if (controller == null || !controller.visible) return@LaunchedEffect
        val key = controller.step.targetKey
        if (key == null || state.blocks.isEmpty()) return@LaunchedEffect
        delay(180)
        when (key) {
            "reader.append" -> runCatching { listState.animateScrollToItem(state.blocks.size + 1) }
            "reader.comments" -> runCatching { listState.animateScrollToItem(state.blocks.size + 2) }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Palette.Bg)) {
        TopBar(
            title = entry.title,
            subtitle = "${dateLabel(entry.diaryDate)} · ${entry.createdName.ifEmpty { "未署名" }}",
            leather = true,
            onBack = onBack
        ) {
            TonalIconButton(
                icon = if (state.showTraces) AppIcons.Eye else AppIcons.EyeOff,
                contentDescription = if (state.showTraces) "隐藏痕迹" else "显示痕迹",
                onClick = onTogglesTraces,
                modifier = Modifier.tutorialTarget("reader.traces"),
                tint = Palette.ToolbarInk,
                container = Color.Transparent
            )
            TonalIconButton(
                icon = AppIcons.History,
                contentDescription = "修改历史",
                onClick = onOpenHistory,
                modifier = Modifier.tutorialTarget("reader.history"),
                tint = Palette.ToolbarInk,
                container = Color.Transparent
            )
            TonalIconButton(
                icon = AppIcons.More,
                contentDescription = "更多",
                onClick = onOpenMore,
                modifier = Modifier.tutorialTarget("diary.more"),
                tint = Palette.ToolbarInk,
                container = Color.Transparent
            )
        }
        Divider()


        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "entry-header") {
                EntryHeaderCard(entry, total, modifier = Modifier.tutorialTarget("reader.header"))
            }
            items(state.blocks.size, key = { i -> "b-${state.blocks[i].id}" }) { i ->
                val block = state.blocks[i]
                BlockRow(
                    state = state,
                    block = block,
                    annotations = state.annotations.filter { it.blockId == block.id },
                    showTraces = state.showTraces,
                    isCreator = isCreator,
                    modifier = if (i == 0) Modifier.tutorialTarget("reader.block") else Modifier,
                    revealDelayMs = (i * 45).coerceAtMost(270),
                    annotationReplies = state.annotationReplies,
                    onEdit = { onEditBlock(block) },
                    onAction = onAction,
                    onDeleteAnnotation = onDeleteAnnotation,
                    onReply = { rootId, name -> replyTarget = rootId to name }
                )
            }
            item {
                if (isCreator) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(SquircleShape(14.dp))
                            .background(Palette.PrimarySoft)
                            .tutorialTarget("reader.append")
                            .clickable { onAppend() }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(AppIcons.Add, contentDescription = null, tint = Palette.Primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("续写一段", color = Palette.Primary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            // 评论区：针对整篇日记，独立于按文本定位的批注
            item(key = "comments") {
                CommentsSection(
                    comments = state.comments,
                    myUid = state.myUid,
                    modifier = Modifier.tutorialTarget("reader.comments"),
                    commentReplies = state.commentReplies,
                    onWrite = { showCommentInput = true },
                    onDelete = onDeleteComment,
                    onReply = { rootId, name -> replyTarget = rootId to name }
                )
            }
        }

        if (showCommentInput) {
            CommentInputDialog(
                onDismiss = { showCommentInput = false },
                onSend = { text ->
                    onAddComment(text)
                    showCommentInput = false
                }
            )
        }

        replyTarget?.let { (rootId, name) ->
            ReplyInputDialog(
                toName = name,
                onDismiss = { replyTarget = null },
                onSend = { text ->
                    onAddReply(rootId, name, text)
                    replyTarget = null
                }
            )
        }
    }
}

/** 篇头信息卡：标题、日期/字数、设立者及修改时间统一左对齐。 */
@Composable
private fun EntryHeaderCard(entry: Entry, total: Int, modifier: Modifier = Modifier) {
    PaperCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
                MovingEntryTitle(
                    entry = entry,
                    style = MaterialTheme.typography.titleLarge,
                    color = Palette.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tag(dateLabel(entry.diaryDate))
                    Tag("共 $total 字")
                    if (entry.isBackfill) Tag("补写", color = Palette.Accent)
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "设立者 ${entry.createdName.ifEmpty { "未署名" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "最近修改 ${timeLabel(entry.updatedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint
                )
        }
    }
}

/** 一段正文：只读文本 + 选区工具条 + 批注区。 */
@Composable
private fun BlockRow(
    state: UiState,
    block: Block,
    annotations: List<Annotation>,
    showTraces: Boolean,
    isCreator: Boolean,
    modifier: Modifier = Modifier,
    revealDelayMs: Int = 0,
    annotationReplies: Map<Long, List<Annotation>> = emptyMap(),
    onEdit: () -> Unit,
    onAction: (Block, Int, Int, String, String?) -> Unit,
    onDeleteAnnotation: (Long) -> Unit,
    onReply: (Long, String) -> Unit
) {
    var value by remember(block.id) { mutableStateOf(TextFieldValue(block.content)) }
    LaunchedEffect(block.content) {
        if (value.text != block.content) {
            value = TextFieldValue(block.content, selection = TextRange(block.content.length, block.content.length))
        }
    }
    val colors = LocalPalette.current
    val ruleColor = Palette.Text.copy(alpha = 0.14f)
    var textLayout by remember(block.id) { mutableStateOf<TextLayoutResult?>(null) }
    val context = LocalContext.current
    val reducedMotion = remember { PaperMotion.reducedMotion(context) }
    var revealStarted by rememberSaveable(block.id) { mutableStateOf(false) }
    val revealTarget = if (reducedMotion || revealStarted) 1f else 0f
    val revealProgress by animateFloatAsState(
        targetValue = revealTarget,
        animationSpec = tween(
            durationMillis = (block.charCount * 14 + 260).coerceIn(320, 1600),
            easing = PaperMotion.RevealEasing
        ),
        label = "bodyReveal"
    )
    LaunchedEffect(block.id) {
        if (!revealStarted) {
            if (revealDelayMs > 0) delay(revealDelayMs.toLong())
            revealStarted = true
        }
    }
    val blockReplies = remember(annotationReplies, annotations) {
        annotationReplies.filterKeys { id -> annotations.any { it.id == id } }
    }
    val transformation = remember(colors, block, annotations, showTraces, blockReplies, revealProgress) {
        InlineReaderTransformation(
            colors = colors,
            block = block,
            annotations = annotations,
            showTraces = showTraces,
            replies = blockReplies,
            revealProgress = revealProgress
        )
    }
    val hasSelection = !value.selection.collapsed

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(SquircleShape(Dimens.RadiusCard.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.Border.copy(alpha = 0.72f), SquircleShape(Dimens.RadiusCard.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarCircle(block.effectiveAuthorName, 30.dp)
            Spacer(Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = block.effectiveAuthorName,
                    style = MaterialTheme.typography.labelMedium,
                    color = Palette.Text
                )
                Text(
                    text = "${block.charCount} 字",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint
                )
            }
            if (isCreator) {
                TonalIconButton(
                    icon = AppIcons.Edit,
                    contentDescription = "编辑这一段",
                    onClick = onEdit,
                    buttonSize = 34.dp,
                    iconSize = 17.dp,
                    tint = Palette.Primary,
                    container = Palette.PrimarySoft
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    // 与网页 js/rules.js 同口径：实测每行底边，横线画在底边下 1px。
                    val layout = textLayout ?: return@drawBehind
                    val stroke = 1.dp.toPx()
                    for (line in 0 until layout.lineCount) {
                        val y = layout.getLineBottom(line) + 1.dp.toPx()
                        drawLine(ruleColor, Offset(0f, y), Offset(size.width, y), stroke)
                    }
                }
        ) {
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                readOnly = true,
                textStyle = TextStyle(fontSize = 16.sp, lineHeight = 32.sp, color = Palette.Text),
                visualTransformation = transformation,
                onTextLayout = { textLayout = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            )
        }

        if (hasSelection) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SquircleShape(Dimens.RadiusCard.dp))
                    .background(Palette.Surface2)
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("已选中", style = MaterialTheme.typography.labelSmall, color = Palette.TextMuted)
                Spacer(Modifier.width(6.dp))
                TonalIconButton(
                    icon = AppIcons.Comment,
                    contentDescription = "添加批注",
                    onClick = { onAction(block, value.selection.min, value.selection.max, "comment", null) },
                    buttonSize = 32.dp,
                    iconSize = 17.dp,
                    tint = Palette.ModuleAnnotate,
                    container = Palette.ModuleAnnotate.copy(alpha = 0.16f)
                )
                Spacer(Modifier.width(6.dp))
                TonalIconButton(
                    icon = AppIcons.Emoji,
                    contentDescription = "贴 emoji",
                    onClick = { onAction(block, value.selection.min, value.selection.max, "emoji", null) },
                    buttonSize = 32.dp,
                    iconSize = 17.dp,
                    tint = Palette.ModuleAnnotate,
                    container = Palette.ModuleAnnotate.copy(alpha = 0.16f)
                )
                Spacer(Modifier.width(8.dp))
                HIGHLIGHT_COLORS.forEach { token ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .size(22.dp)
                            .clip(SquircleShape(7.dp))
                            .background(token.color)
                            .clickable {
                                onAction(block, value.selection.min, value.selection.max, "highlight", token.key)
                            }
                    )
                }
                Spacer(Modifier.weight(1f))
                TonalIconButton(
                    icon = AppIcons.Close,
                    contentDescription = "取消选择",
                    onClick = {
                        value = value.copy(selection = TextRange(value.selection.max, value.selection.max))
                    },
                    buttonSize = 30.dp,
                    iconSize = 15.dp,
                    tint = Palette.TextMuted,
                    container = Palette.Surface
                )
            }
        }

        if (showTraces && annotations.isNotEmpty()) {
            val cards = annotations.filter { !it.isHighlight }
            if (cards.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SquircleShape(12.dp))
                        .background(Palette.ModuleAnnotate.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(AppIcons.Comment, contentDescription = null, tint = Palette.ModuleAnnotate, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("批注 · ${cards.size}", style = MaterialTheme.typography.labelMedium, color = Palette.ModuleAnnotate)
                    }
                    Spacer(Modifier.height(4.dp))
                    cards.forEachIndexed { index, a ->
                        // 排序口径：批注人 → 批注内容 → 简略引用原文
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            AvatarCircle(a.actorName, 24.dp)
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = a.actorName.ifBlank { "未署名" },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = actorColor(a.actorId)
                                    )
                                    if (a.isEmoji) {
                                        Spacer(Modifier.width(5.dp))
                                        Tag("emoji", color = Palette.ModuleAnnotate)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        text = timeLabel(a.createdAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Palette.TextFaint
                                    )
                                    TonalIconButton(
                                        icon = AppIcons.Comment,
                                        contentDescription = "回复这条批注",
                                        onClick = { onReply(a.id, a.actorName) },
                                        buttonSize = 26.dp,
                                        iconSize = 13.dp,
                                        tint = Palette.ModuleAnnotate,
                                        container = Palette.ModuleAnnotate.copy(alpha = 0.12f)
                                    )
                                    if (a.actorId == state.myUid) {
                                        TonalIconButton(
                                            icon = AppIcons.Delete,
                                            contentDescription = "删除这条批注",
                                            onClick = { onDeleteAnnotation(a.id) },
                                            buttonSize = 28.dp,
                                            iconSize = 14.dp,
                                            tint = Palette.Danger,
                                            container = Palette.DangerSoft
                                        )
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = a.content.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Palette.Text
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "引用：" + a.quote.take(30) + (if (a.quote.length > 30) "…" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Palette.TextFaint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val replies = annotationReplies[a.id].orEmpty()
                                if (replies.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Column(modifier = Modifier.padding(start = 24.dp)) {
                                        replies.forEach { r ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Icon(AppIcons.Comment, null, tint = Palette.TextFaint, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            text = r.actorName.ifBlank { "未署名" },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = actorColor(r.actorId)
                                                        )
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(
                                                            text = "回复 ${r.quote.ifBlank { "成员" }}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = Palette.TextMuted,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier
                                                                .weight(1f, fill = false)
                                                                .padding(end = 6.dp)
                                                        )
                                                        Text(
                                                            text = timeLabel(r.createdAt),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = Palette.TextFaint
                                                        )
                                                        TonalIconButton(
                                                            icon = AppIcons.Comment,
                                                            contentDescription = "回复这条回复",
                                                            onClick = { onReply(a.id, r.actorName) },
                                                            buttonSize = 24.dp,
                                                            iconSize = 12.dp,
                                                            tint = Palette.ModuleAnnotate,
                                                            container = Palette.ModuleAnnotate.copy(alpha = 0.10f)
                                                        )
                                                        if (r.actorId == state.myUid) {
                                                            TonalIconButton(
                                                                icon = AppIcons.Delete,
                                                                contentDescription = "删除这条回复",
                                                                onClick = { onDeleteAnnotation(r.id) },
                                                                buttonSize = 24.dp,
                                                                iconSize = 12.dp,
                                                                tint = Palette.Danger,
                                                                container = Palette.DangerSoft
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = r.content.orEmpty(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Palette.TextMuted
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (index != cards.lastIndex) Divider()
                    }
                }
            }
        }
    }
}

// ---------------- 整篇评论区（独立于批注） ----------------

/**
 * 评论区：针对整篇日记，不需要选中文字。
 * 视觉上单独成块，和正文里的行内批注、下方的批注区都分开。
 */
@Composable
private fun CommentsSection(
    comments: List<EntryComment>,
    myUid: String,
    modifier: Modifier = Modifier,
    commentReplies: Map<Long, List<CommentReply>> = emptyMap(),
    onWrite: () -> Unit,
    onDelete: (Long) -> Unit,
    onReply: (Long, String) -> Unit
) {
    SectionCard(
        accent = Palette.ModuleComment,
        icon = AppIcons.Comment,
        title = "评论",
        modifier = modifier.fillMaxWidth()
    ) {
        if (comments.isEmpty()) {
            Hint("还没有评论，来说两句吧。", color = Palette.TextFaint)
        } else {
            comments.forEach { c ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    AvatarCircle(c.actorName, 30.dp)
                    Spacer(Modifier.width(9.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = c.actorName.ifBlank { "未署名" },
                                style = MaterialTheme.typography.labelMedium,
                                color = actorColor(c.actorId)
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = timeLabel(c.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.TextFaint
                            )
                            TonalIconButton(
                                icon = AppIcons.Comment,
                                contentDescription = "回复这条评论",
                                onClick = { onReply(c.id, c.actorName) },
                                buttonSize = 26.dp,
                                iconSize = 13.dp,
                                tint = Palette.ModuleComment,
                                container = Palette.Primary.copy(alpha = 0.12f)
                            )
                            if (c.actorId == myUid) {
                                TonalIconButton(
                                    icon = AppIcons.Delete,
                                    contentDescription = "删除评论",
                                    onClick = { onDelete(c.id) },
                                    buttonSize = 28.dp,
                                    iconSize = 14.dp,
                                    tint = Palette.Danger,
                                    container = Palette.DangerSoft
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(c.content, style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                        val replies = commentReplies[c.id].orEmpty()
                        if (replies.isNotEmpty()) {
                            Spacer(Modifier.height(5.dp))
                            Column(modifier = Modifier.padding(start = 4.dp)) {
                                replies.forEach { r ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        AvatarCircle(r.actorName, 22.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = r.actorName.ifBlank { "未署名" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = actorColor(r.actorId)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = "回复 ${r.replyToName.ifBlank { "成员" }}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Palette.TextMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .weight(1f, fill = false)
                                                        .padding(end = 6.dp)
                                                )
                                                Text(
                                                    text = timeLabel(r.createdAt),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Palette.TextFaint
                                                )
                                                TonalIconButton(
                                                    icon = AppIcons.Comment,
                                                    contentDescription = "回复这条回复",
                                                    onClick = { onReply(c.id, r.actorName) },
                                                    buttonSize = 24.dp,
                                                    iconSize = 12.dp,
                                                    tint = Palette.ModuleComment,
                                                    container = Palette.Primary.copy(alpha = 0.10f)
                                                )
                                                if (r.actorId == myUid) {
                                                    TonalIconButton(
                                                        icon = AppIcons.Delete,
                                                        contentDescription = "删除这条回复",
                                                        onClick = { onDelete(r.id) },
                                                        buttonSize = 24.dp,
                                                        iconSize = 12.dp,
                                                        tint = Palette.Danger,
                                                        container = Palette.DangerSoft
                                                    )
                                                }
                                            }
                                            Text(
                                                text = r.content,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Palette.TextMuted
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Divider()
            }
        }
        Spacer(Modifier.height(10.dp))
        FilledButton(
            text = "写评论",
            icon = AppIcons.Add,
            onClick = onWrite,
            modifier = Modifier.fillMaxWidth(),
            container = Palette.Primary,
            contentColor = if (LocalPalette.current.isDark) Palette.OnPrimary else Color.White
        )
    }
}

/** 写评论弹窗。放在 ReaderPane 层，避免评论区滚出屏幕时把弹窗状态一起回收。 */
@Composable
private fun CommentInputDialog(
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    AppDialog(title = "写评论", onDismiss = onDismiss) {
        FormField("评论整篇日记", text, { text = it.take(500) }, singleLine = false, minLines = 4)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextAction("取消") { onDismiss() }
            Spacer(Modifier.width(8.dp))
            FilledButton(
                text = "发表",
                icon = AppIcons.Send,
                onClick = { onSend(text.trim()) },
                enabled = text.isNotBlank(),
                container = Palette.Primary,
                contentColor = if (LocalPalette.current.isDark) Palette.OnPrimary else Color.White
            )
        }
    }
}

@Composable
private fun ReplyInputDialog(
    toName: String,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    AppDialog(title = "回复 ${toName.ifBlank { "成员" }}", onDismiss = onDismiss) {
        FormField("回复内容", text, { text = it.take(500) }, singleLine = false, minLines = 3)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextAction("取消") { onDismiss() }
            Spacer(Modifier.width(8.dp))
            FilledButton(
                text = "回复",
                icon = AppIcons.Send,
                onClick = { onSend(text.trim()) },
                enabled = text.isNotBlank()
            )
        }
    }
}

// ---------------- 更多 ----------------

@Composable
private fun MoreSheet(
    state: UiState,
    isReader: Boolean,
    isCreator: Boolean,
    isRoomCreator: Boolean,
    onClose: () -> Unit,
    onMembers: () -> Unit,
    onAppearance: () -> Unit,
    onReminder: () -> Unit,
    onTutorial: () -> Unit,
    onNickname: () -> Unit,
    onCopyInvite: () -> Unit,
    onRename: () -> Unit,
    onDeleteEntry: () -> Unit,
    onDeleteRoom: () -> Unit,
    onSignOut: () -> Unit
) {
    val inviteCheck = rememberCopyCheck()
    val copyScope = rememberCoroutineScope()
    BottomSheet(title = "更多", onClose = onClose) {
        MoreItem("成员与今日字数", "谁在线、今天各写了多少字", AppIcons.Leaderboard, Palette.ModuleMember) { onMembers() }
        MoreItem("外观模式", "跟随系统、浅色或深色", AppIcons.Moon, Palette.ModuleTutorial) { onAppearance() }
        MoreItem("通知设置", "每日提醒、评论与批注", AppIcons.Bell, Palette.ModuleReminder) { onReminder() }
        MoreItem("使用教程", "19 步新手引导", AppIcons.Book, Palette.ModuleTutorial) { onTutorial() }
        MoreItem("复制邀请码", state.currentRoom?.inviteCode.orEmpty(), AppIcons.Copy, Palette.ModuleWrite, check = inviteCheck) {
            inviteCheck.trigger(copyScope)
            onCopyInvite()
        }
        Divider()
        MoreItem("修改昵称", "对当前日记本生效", AppIcons.UserEdit, Palette.ModuleMember) { onNickname() }
        if (isReader && isCreator) {
            MoreItem("修改标题", "只有设立者可以改", AppIcons.Edit, Palette.ModuleWrite) { onRename() }
            MoreItem("删除整篇", "正文、批注与历史一起删除", AppIcons.Delete, Palette.Danger, danger = true) { onDeleteEntry() }
        }
        Divider()
        if (isRoomCreator) {
            MoreItem("删除整本日记", "所有篇目与数据一起删除，仅创建者可用", AppIcons.Delete, Palette.Danger, danger = true) { onDeleteRoom() }
        }
        MoreItem("退出登录", "下次需要重新登录", AppIcons.Exit, Palette.TextMuted) { onSignOut() }
    }
}

@Composable
private fun MoreItem(
    title: String,
    hint: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    danger: Boolean = false,
    check: CopyCheck? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .actionFeedback(true, onClick)
            .padding(horizontal = 4.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp),
            contentAlignment = Alignment.Center
        ) {
            if (check != null) {
                CopySwapIcon(check, icon, color, 18.dp)
            } else {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (danger) Palette.Danger else Palette.Text)
            if (hint.isNotEmpty()) {
                Text(hint, style = MaterialTheme.typography.labelSmall, color = Palette.TextMuted)
            }
        }
        Icon(AppIcons.ChevronRight, contentDescription = null, tint = Palette.TextFaint, modifier = Modifier.size(18.dp))
    }
}
