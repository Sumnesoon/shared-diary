package com.ShareDiary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ShareDiary.data.ClaimCandidate
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.Palette

/** 邮箱匹配到旧身份后的确认弹窗。确认才会改数据；否认转手动认领。 */
@Composable
fun EmailClaimDialog(vm: AppViewModel, state: UiState) {
    val claim = state.claim
    val preview = claim.autoPrompt ?: return

    AppDialog(title = "发现旧身份", onDismiss = {}, dismissible = false) {
        ClaimIntro(
            accent = Palette.ModuleMember,
            icon = AppIcons.Person,
            text = "当前登录邮箱匹配到了旧日记里的一个身份。请确认这是不是你。"
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "旧昵称：${preview.oldNickname.ifBlank { preview.oldUid.take(8) + "…" }}",
            style = MaterialTheme.typography.titleSmall,
            color = Palette.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "认领后，旧日记里的成员身份、作者身份和创建者权限都会归到当前账号。",
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextMuted
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ClaimStat("日记本", preview.rooms, Modifier.weight(1f))
            ClaimStat("篇目", preview.entries, Modifier.weight(1f))
            ClaimStat("段落", preview.blocks, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Hint("如果你不是这个旧身份，点「不是我的」，再到手动认领里按邀请码选择。")
        if (!claim.autoError.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            ClaimError(claim.autoError)
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextAction("不是我的", enabled = !claim.autoBusy, color = Palette.TextMuted) {
                vm.denyEmailClaim()
            }
            Spacer(Modifier.weight(1f))
            FilledButton(
                text = if (claim.autoBusy) "认领中……" else "确认认领",
                onClick = { vm.confirmEmailClaim() },
                icon = AppIcons.Check,
                enabled = !claim.autoBusy,
                container = Palette.Primary
            )
        }
    }
}

/** 手动认领：输入旧日记本邀请码，列出旧成员，选中自己。 */
@Composable
fun ManualClaimDialog(vm: AppViewModel, state: UiState) {
    val claim = state.claim
    if (!claim.manualOpen) return

    AppDialog(
        title = "认领旧身份",
        onDismiss = { vm.closeManualClaim() },
        dismissible = !claim.manualBusy
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            ClaimIntro(
                accent = Palette.ModuleComment,
                icon = AppIcons.Person,
                text = "输入旧日记本的邀请码，找到里面还没被认领的旧成员，选中你自己。"
            )
            if (claim.fromAutoDeny) {
                Spacer(Modifier.height(8.dp))
                Hint("邮箱自动匹配已跳过；这里仍可以按旧日记本手动认领。")
            }
            if (claim.pendingJoin) {
                Spacer(Modifier.height(8.dp))
                Hint("你正在加入的这本日记里有旧身份。先确认是不是你；都不是再按普通成员加入。")
            }
            Spacer(Modifier.height(12.dp))
            FormField(
                "旧日记本邀请码",
                claim.manualCode,
                { vm.setClaimCode(it) },
                enabled = !claim.manualBusy
            )
            Spacer(Modifier.height(8.dp))
            FormField(
                "认领后的昵称（可选）",
                claim.manualNickname,
                { vm.setClaimNickname(it) },
                enabled = !claim.manualBusy
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledButton(
                    text = if (claim.manualBusy) "查找中……" else "查找可认领身份",
                    onClick = { vm.loadClaimCandidates() },
                    icon = AppIcons.Person,
                    enabled = !claim.manualBusy,
                    container = Palette.Primary
                )
                Spacer(Modifier.weight(1f))
                TextAction("关闭", enabled = !claim.manualBusy) { vm.closeManualClaim() }
            }

            if (!claim.manualError.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                ClaimError(claim.manualError)
            }

            if (claim.candidates.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "找到 ${claim.candidates.size} 个待认领身份",
                    style = MaterialTheme.typography.titleSmall,
                    color = Palette.Text
                )
                Spacer(Modifier.height(6.dp))
                claim.candidates.forEach { candidate ->
                    ClaimCandidateRow(
                        candidate = candidate,
                        enabled = !claim.manualBusy,
                        onClaim = { vm.claimCandidate(candidate) }
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (claim.pendingJoin) {
                Spacer(Modifier.height(4.dp))
                TextAction(
                    "都不是我，按普通成员加入",
                    enabled = !claim.manualBusy,
                    color = Palette.ModuleComment
                ) {
                    vm.joinClaimRoomAnyway()
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun ClaimIntro(accent: Color, icon: ImageVector, text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SquircleShape(Dimens.RadiusSmall.dp))
            .background(accent.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(SquircleShape(10.dp))
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = Palette.Text
        )
    }
}

@Composable
private fun ClaimStat(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(SquircleShape(10.dp))
            .background(Palette.Surface2)
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Text(
            value.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Palette.Text
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = Palette.TextMuted
        )
    }
}

@Composable
private fun ClaimCandidateRow(candidate: ClaimCandidate, enabled: Boolean, onClaim: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SquircleShape(10.dp))
            .border(1.dp, Palette.Surface2, SquircleShape(10.dp))
            .background(Palette.Surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                candidate.nickname.ifBlank { "未命名成员" },
                style = MaterialTheme.typography.titleSmall,
                color = Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${if (candidate.role == "creator") "创建者" else "成员"} · ${dateKeyOf(candidate.joinedAt)} 加入",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextMuted
            )
        }
        Spacer(Modifier.width(8.dp))
        FilledButton(
            text = "这是我",
            onClick = onClaim,
            icon = AppIcons.Check,
            enabled = enabled,
            container = Palette.Primary
        )
    }
}

@Composable
private fun ClaimError(message: String) {
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        color = Palette.Danger,
        modifier = Modifier
            .fillMaxWidth()
            .clip(SquircleShape(8.dp))
            .background(Palette.DangerSoft)
            .padding(10.dp)
    )
}

/** 登录后自动弹出的「认领旧身份」：直接列出全库未认领的旧身份，不需要邀请码。 */
@Composable
fun AutoClaimDialog(vm: AppViewModel, state: UiState) {
    val claim = state.claim
    if (!claim.autoOpen) return

    AppDialog(
        title = "认领旧身份",
        onDismiss = { vm.dismissAutoClaim() },
        dismissible = !claim.manualBusy
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            ClaimIntro(
                accent = Palette.ModuleMember,
                icon = AppIcons.Person,
                text = "这些是旧日记里还没被认领的身份，请选择你自己。认领后旧成员、篇目、段落、批注都会合并到当前账号。"
            )
            Spacer(Modifier.height(12.dp))
            if (claim.candidates.isEmpty() && claim.candidatesLoaded && claim.manualError.isNullOrBlank()) {
                Text(
                    "没有找到可认领的旧身份：可能已经被认领。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextMuted
                )
            }
            claim.candidates.forEach { candidate ->
                SelectableCandidateRow(
                    candidate = candidate,
                    selected = claim.selected?.oldUid == candidate.oldUid,
                    enabled = !claim.manualBusy,
                    onClick = { vm.selectAutoCandidate(candidate) }
                )
                Spacer(Modifier.height(8.dp))
            }
            if (!claim.manualError.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                ClaimError(claim.manualError)
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextAction("取消", enabled = !claim.manualBusy) { vm.dismissAutoClaim() }
                Spacer(Modifier.width(8.dp))
                FilledButton(
                    text = "确定",
                    onClick = { vm.requestAutoClaimConfirm() },
                    icon = AppIcons.Check,
                    enabled = claim.selected != null && !claim.manualBusy,
                    container = Palette.Primary
                )
            }
        }
    }
}

/** 二级确认：红色按钮执行认领，取消返回上一级重新选择。 */
@Composable
fun AutoClaimConfirmDialog(vm: AppViewModel, state: UiState) {
    val claim = state.claim
    val candidate = claim.selected
    if (!claim.confirmOpen || candidate == null) return

    AppDialog(
        title = "确认认领",
        onDismiss = { vm.cancelAutoClaimConfirm() },
        dismissible = !claim.manualBusy
    ) {
        Text(
            "确认认领「${candidate.nickname.ifBlank { "未命名成员" }}」身份吗？认领之后所有数据将会合并！",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Text
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextAction("取消", enabled = !claim.manualBusy) { vm.cancelAutoClaimConfirm() }
            Spacer(Modifier.width(8.dp))
            FilledButton(
                text = if (claim.manualBusy) "合并中……" else "确认认领",
                onClick = { vm.confirmAutoClaim() },
                enabled = !claim.manualBusy,
                container = Palette.Danger,
                contentColor = Color.White
            )
        }
    }
}

@Composable
private fun SelectableCandidateRow(
    candidate: ClaimCandidate,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (selected) Palette.ModuleMember else Palette.Surface2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SquircleShape(Dimens.RadiusSmall.dp))
            .border(if (selected) 2.dp else 1.dp, borderColor, SquircleShape(Dimens.RadiusSmall.dp))
            .background(if (selected) Palette.Surface2 else Palette.Surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                candidate.nickname.ifBlank { "未命名成员" },
                style = MaterialTheme.typography.titleSmall,
                color = Palette.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${if (candidate.role == "creator") "创建者" else "成员"} · ${dateKeyOf(candidate.joinedAt)} 加入",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextMuted
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(AppIcons.Check, contentDescription = null, tint = Palette.ModuleMember, modifier = Modifier.size(18.dp))
        }
    }
}
