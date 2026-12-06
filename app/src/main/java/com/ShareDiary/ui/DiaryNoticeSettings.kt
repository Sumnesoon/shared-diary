package com.ShareDiary.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ShareDiary.data.Member
import com.ShareDiary.ui.theme.Palette
import kotlinx.coroutines.CancellationException

@Composable
internal fun DiaryNoticeSettings(vm: AppViewModel, uid: String) {
    if (uid.isBlank()) return
    var prefs by remember(uid) { mutableStateOf(vm.noticePrefs(uid)) }
    var dialog by remember(uid) { mutableStateOf("") }
    fun update(value: NoticePrefs) { vm.saveNoticePrefs(uid, value); prefs = value }
    SectionCard(Palette.ModuleReminder, AppIcons.Comment, "评论与批注提醒") {
        SettingRow("我的日记有新评论/批注", trailing = { NeutralSwitch(prefs.own, { update(prefs.copy(own = it)) }) })
        Divider()
        SettingRow("特别关注动态提醒", trailing = { NeutralSwitch(prefs.followed, { update(prefs.copy(followed = it)) }) })
        Divider()
        SettingRow("特别关注的人", "${prefs.people.size} 位", { dialog = "people" }, icon = AppIcons.People)
        Divider()
        SettingRow("弹窗显示时长", "${prefs.seconds} 秒", { dialog = "duration" }, icon = AppIcons.Clock)
    }
    if (dialog == "duration") AppDialog("弹窗显示时长", { dialog = "" }) {
        listOf(3,5,8,10).forEach { value ->
            SettingRow("$value 秒", onClick = { update(prefs.copy(seconds = value)); dialog = "" },
                trailing = { if (value == prefs.seconds) Icon(AppIcons.Check, "当前时长") })
        }
    }
    if (dialog == "people") AppDialog("特别关注的人", { dialog = "" }) {
        var query by remember { mutableStateOf("") }
        var attempt by remember { mutableIntStateOf(0) }
        var members by remember { mutableStateOf<List<Member>?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(uid, attempt) {
            failed = false
            try { members = vm.followCandidates(uid) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
        FormField("搜索成员", query, { query = it })
        when {
            failed -> TextAction("读取失败，点此重试") { attempt++ }
            members == null -> Hint("正在读取成员…")
            else -> Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                val filtered = members.orEmpty().filter { it.nickname.contains(query.trim(), ignoreCase = true) }
                    .sortedByDescending { it.ownerId in prefs.people }
                if (filtered.isEmpty()) Hint("没有匹配的成员")
                filtered.forEach { member ->
                    val selected = member.ownerId in prefs.people
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarCircle(member.nickname, size = 32.dp)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) { Text(member.nickname, color = Palette.Text) }
                        NeutralSwitch(selected, { on -> update(prefs.copy(people = if (on) prefs.people + member.ownerId else prefs.people - member.ownerId)) })
                    }
                }
            }
        }
        TextAction("完成") { dialog = "" }
    }
}
