package com.ShareDiary.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.itemsIndexed

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ShareDiary.data.Room
import com.ShareDiary.ui.theme.forSettings
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.Palette

@Composable
fun LobbyScreen(vm: AppViewModel, state: UiState) {
    var showCreate by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
    val tutorial = LocalTutorial.current

    // 大厅是登录后的根页面：返回键退到后台，不退出 App
    val activity = LocalContext.current.findActivity()
    BackHandler { activity?.moveTaskToBack(true) }

    var account by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Palette.Bg)) {
        Row(Modifier.fillMaxWidth().background(Palette.Toolbar).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(48.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("共享日记", style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = Color.White)
            }
            TonalIconButton(AppIcons.Person, "账号与成员", { account = true }, tint = Color.White, container = Color.Transparent)
        }
        LazyColumn(Modifier.fillMaxSize().pageContentMotion().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Spacer(Modifier.height(2.dp)) }
            item {
                PaperCard(Modifier.actionFeedback(true) { state.rooms.firstOrNull()?.let { vm.openRoom(it) } ?: run { showCreate = true } }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverImage(com.ShareDiary.R.drawable.paper_book, Modifier.width(52.dp).height(65.dp))
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text("今天也写一句吧", style = androidx.compose.material3.MaterialTheme.typography.headlineMedium, color = Palette.Text)
                            Text("共 ${state.rooms.size} 本日记 · ${dateLabel(vm.logicalToday())}", style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
                        }
                        androidx.compose.material3.Icon(AppIcons.ChevronRight, null, tint = Palette.Accent)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModuleActionCard(Modifier.weight(1f).tutorialTarget("lobby.create"), AppIcons.NotebookAdd, "创建日记本", "开始一本共同日记") { showCreate = true }
                    ModuleActionCard(Modifier.weight(1f).tutorialTarget("lobby.join"), AppIcons.Join, "加入日记本", "通过邀请码加入") { showJoin = true }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(AppIcons.Notebook, null, tint = Palette.Text)
                    Spacer(Modifier.width(8.dp))
                    Text("我的日记本", Modifier.weight(1f), style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = Palette.Text)
                    Text("共 ${state.rooms.size} 本", color = Palette.TextMuted)
                }
            }
            if (state.rooms.isEmpty()) item { EmptyState(if (state.busy) "正在读取……" else "创建或加入你的第一本日记", icon = AppIcons.Book) }
            itemsIndexed(state.rooms, key = { _, room -> room.id }) { index, room ->
                RoomCard(room, if (index == 0) Modifier.tutorialTarget("lobby.room") else Modifier) { vm.openRoom(room) }
            }
            item {
                PaperCard {
                    Column {
                        SettingRow("使用教程", "新手引导 · 常见问题", { tutorial?.start() }, icon = AppIcons.Book)
                        Divider()
                        SettingRow(if (state.busy) "正在刷新…" else "刷新数据", "同步最新的日记与成员状态", if (state.busy) null else ({ vm.openLobby() }), icon = AppIcons.Refresh)
                        Divider()
                        SettingRow("认领旧身份", "把旧日记里的内容合并到当前账号", { vm.openAutoClaimList() }, icon = AppIcons.Person)
                        Divider()
                        SettingRow("账号与成员", "个人信息 · 成员管理", { account = true }, icon = AppIcons.People)
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
    if (account) androidx.compose.runtime.CompositionLocalProvider(
        com.ShareDiary.ui.theme.LocalPalette provides com.ShareDiary.ui.theme.LocalPalette.current.forSettings()
    ) { BottomSheet("账号与成员", onClose = { account = false }) {
        SettingRow("通知设置", "每日提醒、评论与批注", { account = false; vm.openSettings(null) })
        state.rooms.forEach { room -> SettingRow(room.title, "打开日记本查看成员", { account = false; vm.openRoom(room) }) }
        IconTextAction(AppIcons.Exit, "退出登录", { account = false; logout = true }, tint = Palette.TextMuted)
    }
    }
    if (logout) AppDialog("退出当前账号？", onDismiss = { logout = false }) {
        TextAction("取消") { logout = false }
        TextAction("退出登录", color = Palette.Danger) { logout = false; vm.signOut() }
    }
    if (showCreate) {
        CreateRoomDialog(vm) { showCreate = false }
    }
    if (showJoin) {
        JoinRoomDialog(vm) { showJoin = false }
    }
    if (tutorial?.visible != true) {
        EmailClaimDialog(vm, state)
        AutoClaimDialog(vm, state)
        AutoClaimConfirmDialog(vm, state)
        ManualClaimDialog(vm, state)
    }
}

@Composable
private fun ModuleActionCard(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    hint: String,
    onClick: () -> Unit
) {
    PaperCard(
        modifier = modifier.actionFeedback(true, onClick),
        pad = 14.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Icon(icon, contentDescription = null, tint = Palette.Primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
            Column { Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = Palette.Text)
            Text(hint, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = Palette.TextMuted) }
        }
    }
}

@Composable
private fun RoomCard(room: Room, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = if (room.isCreator) Palette.ModuleWrite else Palette.ModuleComment
    PaperCard(
        modifier = modifier.actionFeedback(true, onClick),
        pad = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CoverImage(com.ShareDiary.R.drawable.paper_book, Modifier.width(45.dp).height(56.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    room.title,
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = Palette.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tag(if (room.isCreator) "创建者" else "成员", color = accent)
                    Text(
                        "昵称 ${room.nickname.ifEmpty { "—" }}",
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        color = Palette.TextMuted
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "邀请码 ${room.inviteCode.ifEmpty { "—" }}",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Icon(
                AppIcons.ChevronRight,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun CoverImage(resource: Int, modifier: Modifier) {
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(resource), null,
        modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp)),
        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
}
