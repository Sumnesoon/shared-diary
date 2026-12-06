package com.ShareDiary.ui

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ShareDiary.data.LegacyBundle
import com.ShareDiary.data.LegacyMigrationApi
import com.ShareDiary.data.LegacySession
import com.ShareDiary.data.LegacyStatus
import com.ShareDiary.data.Room
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class LegacyType(val label: String, val table: String)

private val LEGACY_TYPES = listOf(
    LegacyType("日记本", "rooms"),
    LegacyType("成员关系", "members"),
    LegacyType("日记篇目", "entries"),
    LegacyType("正文段落", "blocks"),
    LegacyType("修改历史", "history"),
    LegacyType("批注与评论", "annotations"),
    LegacyType("提醒设置", "reminders")
)

/**
 * 大厅第三个入口：旧 workbuddy / 腾讯云 → Supabase 迁移。
 *
 * 这个对话框允许两种来源：
 *   1. 旧库恢复后，用旧账号邮箱验证码直接导出；
 *   2. 已经拿到 dump JSON 时，离线载入并生成恢复脚本。
 * 旧库当前被资源隔离时，界面显示真实 402，而不是假装修好了。
 */
@Composable
fun LegacyMigrationDialog(rooms: List<Room> = emptyList(), onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { LegacyMigrationApi() }

    var status by remember { mutableStateOf<LegacyStatus?>(null) }
    var checking by remember { mutableStateOf(true) }
    var email by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf("") }
    var isExistingUser by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<LegacySession?>(null) }
    var dumps by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var bundle by remember { mutableStateOf<LegacyBundle?>(null) }
    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var targetRoomId by remember { mutableStateOf<Long?>(null) }
    var sourceRoomId by remember { mutableStateOf<Long?>(null) }
    var targetMenu by remember { mutableStateOf(false) }
    var sourceMenu by remember { mutableStateOf(false) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    fun targetTitle(): String = rooms.firstOrNull { it.id == targetRoomId }?.title ?: ""

    fun legacyRooms(): List<Pair<Long, String>> {
        val seen = LinkedHashMap<Long, String>()
        dumps.forEach { dump ->
            val arr = dump.optJSONObject("tables")?.optJSONArray("rooms") ?: return@forEach
            for (i in 0 until arr.length()) {
                val room = arr.optJSONObject(i) ?: continue
                val id = room.optLong("id", 0)
                if (id > 0) seen.putIfAbsent(id, room.optString("title").ifEmpty { "旧日记本 #$id" })
            }
        }
        return seen.entries.map { it.key to it.value }
    }

    fun rebuild(nextDumps: List<JSONObject>) {
        dumps = nextDumps
        bundle = null
        bundle = LegacyMigrationApi.buildBundle(nextDumps, targetRoomId, sourceRoomId, targetTitle())
    }

    fun applyRooms(nextTarget: Long?, nextSource: Long?) {
        targetRoomId = nextTarget
        sourceRoomId = nextSource
        if (dumps.isEmpty()) return
        bundle = null
        try {
            bundle = LegacyMigrationApi.buildBundle(dumps, nextTarget, nextSource, targetTitle())
            error = ""
        } catch (e: Throwable) {
            error = e.message ?: "合并脚本生成失败"
        }
    }

    fun exportCurrent(current: LegacySession) {
        scope.launch {
            busy = true
            busyLabel = "正在导出旧库……"
            progress = ""
            error = ""
            try {
                val dump = withContext(Dispatchers.IO) {
                    api.exportAll(current) { text ->
                        Handler(Looper.getMainLooper()).post { progress = text }
                    }
                }
                rebuild(dumps + dump)
                toast("导出完成，已生成 Supabase 恢复脚本")
            } catch (e: Throwable) {
                error = e.message ?: "导出失败"
                toast(error)
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = bundle?.dumpJson
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = writeText(context, uri, text)
            toast(if (ok) "原样 JSON 已保存" else "保存失败")
        }
    }
    val saveSql = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/sql")) { uri ->
        val text = bundle?.sql
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = writeText(context, uri, text)
            toast(if (ok) (if (bundle?.mode == "merge") "合并脚本已保存" else "Supabase 恢复脚本已保存") else "保存失败")
        }
    }
    val openDumps = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            busyLabel = "正在读取迁移包……"
            error = ""
            try {
                val loaded = withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            ?: throw IllegalArgumentException("无法读取 ${uri.lastPathSegment}")
                        if (text.length > 120 * 1024 * 1024) {
                            throw IllegalArgumentException("迁移包超过 120MB")
                        }
                        JSONObject(text.removePrefix("\uFEFF"))
                    }
                }
                rebuild(dumps + loaded)
                toast("已载入 ${loaded.size} 份迁移包")
            } catch (e: Throwable) {
                error = e.message ?: "迁移包无法读取"
                toast(error)
            } finally {
                busy = false
                busyLabel = ""
            }
        }
    }

    LaunchedEffect(Unit) {
        checking = true
        status = api.probe()
        checking = false
    }

    AppDialog(title = "旧数据迁移", onDismiss = onClose) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
        ) {
            StatusCard(status, checking)
            Spacer(Modifier.height(12.dp))

            Text(
                "会被原样保留的 7 类数据",
                style = MaterialTheme.typography.titleSmall,
                color = Palette.Text
            )
            Spacer(Modifier.height(8.dp))
            LEGACY_TYPES.forEach { type ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(SquircleShape(8.dp))
                        .background(Palette.Surface2)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(type.label, style = MaterialTheme.typography.bodySmall, color = Palette.Text)
                    Spacer(Modifier.width(8.dp))
                    Spacer(Modifier.weight(1f))
                    Text(
                        bundle?.counts?.get(type.table)?.let { "$it 行" } ?: "待导出",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextMuted
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        type.table,
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Hint("保留主键、外键、批注坐标与修改历史。")
            Spacer(Modifier.height(10.dp))
            if (error.isNotEmpty()) {
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Danger,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SquircleShape(8.dp))
                        .background(Palette.DangerSoft)
                        .padding(10.dp)
                )
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(4.dp))

            if (session == null) {
                Text("第 1 步 · 登录旧库并导出", style = MaterialTheme.typography.titleSmall, color = Palette.Text)
                Spacer(Modifier.height(8.dp))
                FormField("旧账号邮箱", email, { email = it.trim().take(120) }, enabled = !busy)
                Spacer(Modifier.height(8.dp))
                if (verificationId.isEmpty()) {
                    FilledButton(
                        text = if (busy) "发送中……" else "发送旧库验证码",
                        onClick = {
                            if (email.isBlank()) {
                                error = "请先填写旧账号邮箱"
                                return@FilledButton
                            }
                            scope.launch {
                                busy = true
                                busyLabel = "发送验证码"
                                error = ""
                                try {
                                    val start = api.sendCode(email)
                                    verificationId = start.verificationId
                                    isExistingUser = start.isExistingUser
                                    toast("验证码已发送；若邮件是链接，请重新发送一次")
                                } catch (e: Throwable) {
                                    error = e.message ?: "发送失败"
                                    toast(error)
                                } finally {
                                    busy = false
                                    busyLabel = ""
                                }
                            }
                        },
                        icon = AppIcons.Send,
                        enabled = !busy,
                        container = Palette.ModuleHistory
                    )
                } else {
                    FormField("验证码", code, { code = it.trim().take(12) }, enabled = !busy)
                    Spacer(Modifier.height(8.dp))
                    FilledButton(
                        text = if (busy) "正在验证并导出……" else "验证并导出",
                        onClick = {
                            if (code.isBlank()) {
                                error = "请填写邮件里的验证码"
                                return@FilledButton
                            }
                            scope.launch {
                                busy = true
                                busyLabel = "验证并导出"
                                error = ""
                                try {
                                    val signed = api.verifyAndSignIn(
                                        email, code, verificationId, isExistingUser
                                    )
                                    session = signed
                                    verificationId = ""
                                    code = ""
                                    exportCurrent(signed)
                                } catch (e: Throwable) {
                                    error = e.message ?: "验证失败"
                                    toast(error)
                                } finally {
                                    busy = false
                                    busyLabel = ""
                                }
                            }
                        },
                        icon = AppIcons.Download,
                        enabled = !busy,
                        container = Palette.ModuleHistory
                    )
                }
                Spacer(Modifier.height(6.dp))
                Hint("旧库当前若被资源隔离，发码会直接返回 402；服务恢复后同一条链路即可导出。")
                Spacer(Modifier.height(14.dp))
            } else {
                val current = session
                if (current != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(AppIcons.Check, contentDescription = null, tint = Palette.ModuleHistory, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "已连接 ${current.email.ifEmpty { "旧账号" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Palette.Text
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    FilledButton(
                        text = if (busy) "正在导出……" else "重新导出全部 7 类数据",
                        onClick = { exportCurrent(current) },
                        icon = AppIcons.Download,
                        enabled = !busy,
                        container = Palette.ModuleHistory
                    )
                    Spacer(Modifier.height(14.dp))
                }
            }

            if (busy && progress.isNotEmpty()) {
                Text(
                    progress,
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextMuted
                )
                Spacer(Modifier.height(8.dp))
            }

            Text("已有迁移包？", style = MaterialTheme.typography.titleSmall, color = Palette.Text)
            Spacer(Modifier.height(4.dp))
            Hint("可载入之前的 dump JSON。多份会按主键去重，旧库继续隔离时也能先生成恢复脚本。")
            Spacer(Modifier.height(8.dp))
            TextAction("载入 JSON 迁移包", enabled = !busy, color = Palette.ModuleHistory) {
                openDumps.launch(arrayOf("application/json", "text/json", "*/*"))
            }
            Spacer(Modifier.height(14.dp))

            Text("合并到哪个日记本？", style = MaterialTheme.typography.titleSmall, color = Palette.Text)
            Spacer(Modifier.height(4.dp))
            Hint("选择已经存在的同名日记本也可以合并：旧篇目会作为新篇目追加，同一天允许新旧两篇并存，不覆盖你后写的内容；已经在目标里的成员不会重复加入。")
            Spacer(Modifier.height(6.dp))
            Box {
                TextAction(
                    "目标：${rooms.firstOrNull { it.id == targetRoomId }?.title ?: "不合并 · 空库全量恢复"}",
                    color = Palette.ModuleHistory
                ) { targetMenu = true }
                DropdownMenu(expanded = targetMenu, onDismissRequest = { targetMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("不合并 · 空库全量恢复") },
                        onClick = {
                            targetMenu = false
                            sourceRoomId = null
                            applyRooms(null, null)
                        }
                    )
                    rooms.forEach { room ->
                        DropdownMenuItem(
                            text = { Text(room.title.ifEmpty { "日记本 #${room.id}" }) },
                            onClick = {
                                targetMenu = false
                                val olds = legacyRooms()
                                applyRooms(room.id, if (olds.size == 1) olds[0].first else sourceRoomId)
                            }
                        )
                    }
                }
            }
            if (rooms.isEmpty()) {
                Hint("还没有可选的当前日记本；先在大厅创建或加入一本同名日记本，再回来。")
            }
            val olds = legacyRooms()
            if (targetRoomId != null && olds.size > 1) {
                Spacer(Modifier.height(6.dp))
                Box {
                    TextAction(
                        "旧日记本：${olds.firstOrNull { it.first == sourceRoomId }?.second ?: "请选择要合并的一本"}",
                        color = Palette.ModuleHistory
                    ) { sourceMenu = true }
                    DropdownMenu(expanded = sourceMenu, onDismissRequest = { sourceMenu = false }) {
                        olds.forEach { (id, title) ->
                            DropdownMenuItem(
                                text = { Text(title) },
                                onClick = {
                                    sourceMenu = false
                                    applyRooms(targetRoomId, id)
                                }
                            )
                        }
                    }
                }
                Hint("旧库有多本日记时，一次只合并所选的一本；其余请分别导出。")
            }
            Spacer(Modifier.height(14.dp))

            val built = bundle
            if (built != null) {
                Text("合并结果", style = MaterialTheme.typography.titleSmall, color = Palette.Text)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val summary = listOf(
                        "rooms" to "日记本",
                        "entries" to "篇目",
                        "blocks" to "段落",
                        "annotations" to "批注"
                    )
                    summary.forEach { (table, label) ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(SquircleShape(8.dp))
                                .background(Palette.Surface2)
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                (built.counts[table] ?: 0).toString(),
                                style = MaterialTheme.typography.titleMedium,
                                color = Palette.Text
                            )
                            Text(label, style = MaterialTheme.typography.labelSmall, color = Palette.TextMuted)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                built.warnings.take(5).forEach {
                    Text("· $it", style = MaterialTheme.typography.labelSmall, color = Palette.TextMuted)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledButton(
                        text = "保存 JSON",
                        onClick = { saveJson.launch("shared-diary-legacy-${stamp()}.json") },
                        icon = AppIcons.Download,
                        container = Palette.ModuleHistory,
                        modifier = Modifier.weight(1f)
                    )
                    FilledButton(
                        text = if (built.mode == "merge") "保存脚本" else "保存恢复脚本",
                        onClick = {
                            val prefix = if (built.mode == "merge") "merge" else "restore"
                            saveSql.launch("shared-diary-supabase-$prefix-${stamp()}.sql")
                        },
                        icon = AppIcons.Upload,
                        container = Palette.ModuleWrite,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SquircleShape(8.dp))
                        .background(Palette.Surface2)
                        .border(1.dp, Palette.Border, SquircleShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        if (built.mode == "merge") {
                            "入库方式：Supabase Dashboard → SQL Editor → 粘贴 .sql → Run。合并脚本会把旧日记本的成员、篇目、段落、历史和批注追加到目标日记本；不覆盖目标已有内容，同一天允许新旧篇目并存，同一批数据重复执行会被拦截。"
                        } else {
                            "入库方式：Supabase Dashboard → SQL Editor → 粘贴 .sql → Run。脚本会先幂等补齐缺失列，再检查目标库为空；非空时整体中止，不覆盖现有数据。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.TextMuted
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            Text(
                "旧库 endpoint：${com.ShareDiary.data.Config.LEGACY_ENDPOINT}\n旧 access token 只留在本次对话框，不写入本地会话。",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.TextFaint
            )
            Spacer(Modifier.height(12.dp))
        }

        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextAction("关闭") { onClose() }
        }
    }
}

@Composable
private fun StatusCard(status: LegacyStatus?, checking: Boolean) {
    val color = when {
        checking -> Palette.TextMuted
        status?.ok == true -> Color(0xFF4E9B67)
        status?.blockedByIsolation == true -> Color(0xFFC79335)
        else -> Palette.Danger
    }
    val title = when {
        checking -> "正在检测旧库……"
        status?.ok == true -> "旧库可读取"
        status?.blockedByIsolation == true -> "旧库被资源隔离"
        status != null -> "旧库不可用"
        else -> "尚未检测"
    }
    val detail = when {
        checking -> "正在请求旧库的公开数据面。"
        status?.ok == true -> "可以发送旧的邮箱验证码并开始导出。"
        status?.blockedByIsolation == true -> "腾讯云返回 HTTP 402。数据仍在旧库，但当前任何客户端都读不到；服务恢复后本页可直接导出。"
        status != null -> status.message.ifEmpty { "请稍后重试。" }
        else -> ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SquircleShape(10.dp))
            .background(Palette.Surface2)
            .border(1.dp, Palette.Border, SquircleShape(10.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(modifier = Modifier.size(9.dp).clip(SquircleShape(5.dp)).background(color))
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = Palette.Text, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Text(detail, style = MaterialTheme.typography.labelSmall, color = Palette.TextMuted)
            if (status != null && !status.ok) {
                Spacer(Modifier.height(3.dp))
                Text(
                    "HTTP ${status.http} ${status.code}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.TextFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun writeText(context: Context, uri: Uri, text: String): Boolean {
    return runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use {
            it.write(text.toByteArray(Charsets.UTF_8))
        } ?: return false
        true
    }.getOrDefault(false)
}

private fun stamp(): String {
    val fmt = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
    return fmt.format(java.util.Date())
}
