package com.ShareDiary.ui

import android.app.DatePickerDialog
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ShareDiary.data.LogicalDate
import com.ShareDiary.data.Mark
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.LocalPalette
import com.ShareDiary.ui.theme.Palette
import java.util.Calendar
import java.util.Locale

enum class EditorMode { New, Backfill, Append, Edit }

/** 编辑器的一次打开请求。New = 今天新建；Backfill = 补往日；Append = 续写一段；Edit = 改某一段。 */
data class EditorRequest(
    val mode: EditorMode,
    val date: String = LogicalDate.of(),
    val entryTitle: String = "",
    val block: com.ShareDiary.data.Block? = null,
    val initialContent: String = "",
    val initialMarks: List<Mark> = emptyList()
) {
    val isEntryLevel: Boolean get() = mode == EditorMode.New || mode == EditorMode.Backfill
}

/**
 * 写作编辑器：新建 / 补写 / 续写 / 编辑正文共用。
 *
 * 与网页版一致：正文永远是纯文本，格式单独存在区间里；输入后按「公共前后缀」
 * 把格式搬到新文本上；输入框随内容自动增高，长文可以一直往下写。
 */
@Composable
fun EditorSheet(vm: AppViewModel, request: EditorRequest, onClose: () -> Unit) {
    val context = LocalContext.current
    val reduced = PaperMotion.reducedMotion(context)
    val reveal = remember { Animatable(if (reduced) 1f else 0f) }
    var closing by remember { mutableStateOf(false) }
    fun dismiss() { closing = true }
    LaunchedEffect(closing) {
        val target = if (closing) 0f else 1f
        if (reduced) reveal.snapTo(target)
        else reveal.animateTo(target, tween(if (closing) 230 else 340, easing = PaperMotion.RevealEasing))
        if (closing) onClose()
    }
    BackHandler { dismiss() }
    var title by remember { mutableStateOf(if (request.isEntryLevel) request.entryTitle else "") }
    var date by remember { mutableStateOf(request.date) }
    var value by remember {
        mutableStateOf(TextFieldValue(request.initialContent, selection = TextRange(request.initialContent.length, request.initialContent.length)))
    }
    var marks by remember { mutableStateOf(request.initialMarks) }
    var confirmDelete by remember { mutableStateOf(false) }
    val busy = vm.state.value.busy

    fun requireSelection(): IntRange? {
        val sel = value.selection
        return if (sel.collapsed || sel.min >= sel.max) {
            vm.toastPublic("先选中要设置的文字，再用工具栏")
            null
        } else {
            sel.min until sel.max
        }
    }

    fun applyStyle(key: String) {
        val range = requireSelection() ?: return
        marks = toggleStyle(marks, range.first, range.last + 1, key, value.text.length)
    }

    fun applyInk(color: String) {
        val range = requireSelection() ?: return
        marks = applyColor(marks, range.first, range.last + 1, color, value.text.length)
    }

    fun save() {
        if (value.text.isBlank()) {
            vm.toastPublic("正文不能为空")
            return
        }
        when (request.mode) {
            EditorMode.New, EditorMode.Backfill -> {
                if (title.isBlank()) {
                    vm.toastPublic("请填写标题")
                    return
                }
                vm.createEntry(
                    date = if (request.mode == EditorMode.New) LogicalDate.of() else date,
                    title = title,
                    content = value.text,
                    marks = marks,
                    isBackfill = request.mode == EditorMode.Backfill
                ) { dismiss() }
            }
            EditorMode.Append -> vm.appendBlock(value.text, marks) { dismiss() }
            EditorMode.Edit -> {
                val block = request.block ?: return
                vm.updateBlock(block.id, block.version, value.text, marks) { dismiss() }
            }
        }
    }

    val interaction = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Scrim.copy(alpha = Palette.Scrim.alpha * reveal.value))
            .clickable(interactionSource = interaction, indication = null) { },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.97f)
                .graphicsLayer { translationY = size.height * (1f - reveal.value) }
                .background(Palette.Surface, SquircleShape(22.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(SquircleShape(11.dp))
                        .background(Palette.ModuleWrite.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(AppIcons.Edit, contentDescription = null, tint = Palette.ModuleWrite, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = when (request.mode) {
                        EditorMode.New -> "新建日记 · " + dateLabel(LogicalDate.of())
                        EditorMode.Backfill -> "补日记 · " + dateLabel(date)
                        EditorMode.Append -> "续写一段"
                        EditorMode.Edit -> "编辑这一段"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.Text,
                    modifier = Modifier.weight(1f)
                )
                TonalIconButton(
                    icon = AppIcons.Close,
                    contentDescription = "取消",
                    onClick = { dismiss() },
                    buttonSize = 36.dp,
                    iconSize = 18.dp,
                    tint = Palette.TextMuted,
                    container = Palette.Surface2
                )
            }
            Spacer(Modifier.height(8.dp))
            Divider()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                if (request.isEntryLevel) {
                    Spacer(Modifier.height(8.dp))
                    FormField("标题", title, { title = it.take(80) })
                    Spacer(Modifier.height(8.dp))
                    if (request.mode == EditorMode.Backfill) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("补写日期：", style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
                            TextAction(dateLabel(date), color = Palette.Primary) {
                                pickPastDate(context, date) { date = it }
                            }
                            Spacer(Modifier.width(8.dp))
                            Hint("只能补今天之前；会标注实际写作时间。")
                        }
                    } else {
                        Hint("日期由系统锁定为「今天」（4 点制），创建后不可修改。")
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // 工具栏：先选中文字，再点格式（与网页版同一套直觉）
                val cursorStyle = styleAt(marks, value.selection.min)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ToolChip("加粗", AppIcons.Bold, selected = cursorStyle?.bold == true) { applyStyle("b") }
                    Spacer(Modifier.width(6.dp))
                    ToolChip("下划线", AppIcons.Underline, selected = cursorStyle?.underline == true) { applyStyle("u") }
                    Spacer(Modifier.width(6.dp))
                    ToolChip("删除线", AppIcons.Strike, selected = cursorStyle?.strike == true) { applyStyle("st") }
                    Spacer(Modifier.width(12.dp))
                    inkTokens().forEach { ink ->
                        val selected = cursorStyle?.color == ink.key
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 3.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(ink.color)
                                .then(
                                    if (selected) Modifier.border(2.dp, Palette.Text, CircleShape) else Modifier
                                )
                                .clickable { applyInk(ink.key) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Hint("先选中要设置的文字，再点格式；正文里可以直接粘贴。")

                Spacer(Modifier.height(10.dp))
                val inputInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(paperFocusRing(inputInteraction, Dimens.RadiusCard.dp))
                        .clip(SquircleShape(Dimens.RadiusCard.dp))
                        .background(Palette.Surface)
                        .padding(start = 22.dp, end = 14.dp, top = 16.dp, bottom = 16.dp)
                ) {
                    if (value.text.isEmpty()) {
                        Text(
                            "开始写……",
                            style = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontSize = 17.sp, lineHeight = 32.sp),
                            color = Palette.TextFaint
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { next ->
                            if (next.text != value.text) {
                                marks = remapMarks(marks, value.text, next.text)
                            }
                            value = next
                        },
                        textStyle = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontSize = 17.sp, lineHeight = 32.sp, color = Palette.Text),
                        visualTransformation = marksTransformation(LocalPalette.current, marks),
                        interactionSource = inputInteraction,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("共 ${countChars(value.text)} 字", style = MaterialTheme.typography.labelMedium, color = Palette.TextMuted)
                    Spacer(Modifier.weight(1f))
                    if (request.mode == EditorMode.Edit && request.block != null) {
                        TextAction("删除这段", color = Palette.Danger) { confirmDelete = true }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            Divider()
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Hint(
                    text = if (value.text.isBlank()) "正文不能为空" else "记得保存",
                    color = Palette.TextMuted
                )
                Spacer(Modifier.weight(1f))
                FilledButton(
                    text = if (busy) "保存中……" else "保存",
                    icon = AppIcons.Check,
                    onClick = { save() },
                    enabled = !busy && value.text.isNotBlank()
                )
            }
        }
    }

    if (confirmDelete && request.block != null) {
        AppDialog(title = "删除这一段", onDismiss = { confirmDelete = false }) {
            Text("删除后可在「修改历史」里看到记录，但不能直接撤销删除。", color = Palette.Text)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextAction("取消") { confirmDelete = false }
                Spacer(Modifier.width(8.dp))
                FilledButton("删除", {
                    confirmDelete = false
                    vm.deleteBlock(request.block.id, request.block.version) { dismiss() }
                }, icon = AppIcons.Delete, container = Palette.DangerSoft, contentColor = Palette.Danger)
            }
        }
    }
}

@Composable
private fun ToolChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(48.dp).clip(SquircleShape(8.dp))
            .background(if (selected) Palette.PrimarySoft else Color.Transparent)
            .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.Checkbox, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = Palette.Text, modifier = Modifier.size(20.dp)) }
}

private fun pickPastDate(context: android.content.Context, current: String, onPick: (String) -> Unit) {
    val cal = Calendar.getInstance()
    runCatching {
        val parts = current.split("-")
        if (parts.size == 3) {
            cal.set(parts[0].toInt(), parts[1].toInt() - 1, parts[2].toInt())
        }
    }
    val dialog = DatePickerDialog(
        context,
        { _, y, m, d -> onPick(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)) },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    )
    // 最晚只能选「今天之前」：用昨天作为上限
    val yesterday = Calendar.getInstance()
    yesterday.add(Calendar.DAY_OF_YEAR, -1)
    dialog.datePicker.maxDate = yesterday.timeInMillis
    // 最多回溯一年，避免误选远古日期
    val earliest = Calendar.getInstance()
    earliest.add(Calendar.YEAR, -1)
    dialog.datePicker.minDate = earliest.timeInMillis
    dialog.show()
}
