package com.ShareDiary.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import com.ShareDiary.data.Annotation
import com.ShareDiary.data.Block
import com.ShareDiary.data.Mark
import com.ShareDiary.ui.theme.LocalPalette
import com.ShareDiary.ui.theme.PaletteColors

/**
 * 富文本区间代数。正文永远存纯文本，格式单独存成「字符区间」。
 * 与网页版 js/marks.js 同口径：区间互不重叠、已排序，一个区间形如
 * `{ s, e, b, u, st, c }`，只写出现过的键。
 *
 * 原生实现用「逐字符样式数组」做切换，再重建区间——比网页那套 split/merge
 * 更好懂：选区里没有样式时也能直接加上样式。
 */
data class InkToken(val key: String, val label: String, val color: Color)

/** 六色字色，随主题（浅色 / 深色）取值。 */
@Composable
fun inkTokens(): List<InkToken> {
    val c = LocalPalette.current
    return listOf(
        InkToken("ochre", "赭", c.inkOchre),
        InkToken("crimson", "朱", c.inkCrimson),
        InkToken("slate", "黛", c.inkSlate),
        InkToken("pine", "松", c.inkPine),
        InkToken("indigo", "靛", c.inkIndigo),
        InkToken("plum", "紫", c.inkPlum)
    )
}

/** 荧光笔只有三色淡色，且只改背景，不影响阅读。深色下同样可用。 */
val HIGHLIGHT_COLORS: List<InkToken> = listOf(
    InkToken("yellow", "淡黄", Color(0x55F2D98A)),
    InkToken("green", "淡绿", Color(0x5559A57A)),
    InkToken("red", "淡红", Color(0x55D47C74))
)

private const val MAX_RUNS = 400

fun inkColor(colors: PaletteColors, key: String?): Color? = when (key) {
    "ochre" -> colors.inkOchre
    "crimson" -> colors.inkCrimson
    "slate" -> colors.inkSlate
    "pine" -> colors.inkPine
    "indigo" -> colors.inkIndigo
    "plum" -> colors.inkPlum
    else -> null
}

fun highlightColor(key: String?): Color? = when (key) {
    "yellow" -> Color(0x55F2D98A)
    "green" -> Color(0x5559A57A)
    "red" -> Color(0x55D47C74)
    else -> null
}

/** 与「字数」口径一致：去空白后按码点计数（emoji 算 1 个字）。 */
fun countChars(text: String): Int {
    val body = text.filterNot { it.isWhitespace() }
    return body.codePointCount(0, body.length)
}

private class CharStyle {
    var bold = false
    var underline = false
    var strike = false
    var color: String? = null

    fun toMark(start: Int, end: Int) = Mark(start, end, bold, underline, strike, color)
    fun isEmpty(): Boolean = !bold && !underline && !strike && color.isNullOrEmpty()
    fun same(other: CharStyle): Boolean =
        bold == other.bold && underline == other.underline && strike == other.strike && (color ?: "") == (other.color ?: "")

    fun copyFrom(other: CharStyle) {
        bold = other.bold
        underline = other.underline
        strike = other.strike
        color = other.color
    }
}

private fun styleArray(marks: List<Mark>, len: Int): Array<CharStyle> {
    val chars = Array(len) { CharStyle() }
    for (m in marks) {
        val s = m.start.coerceIn(0, len)
        val e = m.end.coerceIn(0, len)
        if (e <= s) continue
        for (i in s until e) {
            val c = chars[i]
            if (m.bold) c.bold = true
            if (m.underline) c.underline = true
            if (m.strike) c.strike = true
            if (!m.color.isNullOrEmpty()) c.color = m.color
        }
    }
    return chars
}

private fun marksFromArray(chars: Array<CharStyle>): List<Mark> {
    val out = ArrayList<Mark>()
    var runStart = -1
    var runStyle: CharStyle? = null
    for (i in chars.indices) {
        val c = chars[i]
        if (c.isEmpty()) {
            if (runStart >= 0 && runStyle != null) out.add(runStyle.toMark(runStart, i))
            runStart = -1
            runStyle = null
            continue
        }
        if (runStart < 0) {
            runStart = i
            runStyle = CharStyle().also { it.copyFrom(c) }
        } else if (runStyle != null && !runStyle.same(c)) {
            out.add(runStyle.toMark(runStart, i))
            runStart = i
            runStyle = CharStyle().also { it.copyFrom(c) }
        }
    }
    if (runStart >= 0 && runStyle != null) out.add(runStyle.toMark(runStart, chars.size))
    return out.take(MAX_RUNS)
}

/** 把任意（可能重叠）的区间整理成互不重叠、已排序的规范区间。 */
fun normalizeMarks(marks: List<Mark>, len: Int): List<Mark> {
    if (marks.isEmpty() || len <= 0) return emptyList()
    return marksFromArray(styleArray(marks, len))
}

/** 在 [s,e) 上切换加粗 / 下划线 / 删除线：整段都有就全部去掉，否则全部加上。 */
fun toggleStyle(marks: List<Mark>, s: Int, e: Int, key: String, len: Int): List<Mark> {
    if (e <= s || len <= 0) return marks
    val from = s.coerceIn(0, len)
    val to = e.coerceIn(0, len)
    if (to <= from) return marks
    val chars = styleArray(marks, len)
    var allOn = true
    for (i in from until to) {
        val c = chars[i]
        val on = when (key) {
            "b" -> c.bold
            "u" -> c.underline
            "st" -> c.strike
            else -> false
        }
        if (!on) {
            allOn = false
            break
        }
    }
    for (i in from until to) {
        val c = chars[i]
        when (key) {
            "b" -> c.bold = !allOn
            "u" -> c.underline = !allOn
            "st" -> c.strike = !allOn
        }
    }
    return marksFromArray(chars)
}

/** 上色：选同色再点一次即取消，符合「再点一次取消」的直觉。 */
fun applyColor(marks: List<Mark>, s: Int, e: Int, color: String?, len: Int): List<Mark> {
    if (e <= s || len <= 0) return marks
    val from = s.coerceIn(0, len)
    val to = e.coerceIn(0, len)
    if (to <= from) return marks
    val target = color ?: ""
    val chars = styleArray(marks, len)
    var allSame = true
    for (i in from until to) {
        if ((chars[i].color ?: "") != target) {
            allSame = false
            break
        }
    }
    for (i in from until to) {
        chars[i].color = if (allSame || target.isEmpty()) null else target
    }
    return marksFromArray(chars)
}

/**
 * 输入 / 删除后把格式区间搬到新文本上：公共前缀之前不变，之后整体偏移；
 * 落在被替换区间内的格式收缩到替换末尾，整段被删掉的格式自然消失。
 */
fun remapMarks(marks: List<Mark>, oldText: String, newText: String): List<Mark> {
    if (marks.isEmpty() || oldText == newText) return marks
    val a = oldText
    val b = newText
    var pre = 0
    val max = minOf(a.length, b.length)
    while (pre < max && a[pre] == b[pre]) pre += 1
    var suf = 0
    while (suf < a.length - pre && suf < b.length - pre &&
        a[a.length - 1 - suf] == b[b.length - 1 - suf]
    ) suf += 1
    val removed = a.length - pre - suf
    val added = b.length - pre - suf
    if (removed == 0 && added == 0) return marks
    fun shift(pos: Int): Int = when {
        pos <= pre -> pos
        pos >= pre + removed -> pos + (added - removed)
        else -> pre + added
    }
    val out = ArrayList<Mark>()
    for (m in marks) {
        val s = shift(m.start)
        val e = shift(m.end)
        if (e <= s) continue
        out.add(m.copy(start = s, end = e))
    }
    return normalizeMarks(out, b.length)
}

/** 取某个字符位置的样式，用于编辑器的光标态提示。 */
fun styleAt(marks: List<Mark>, pos: Int): Mark? {
    for (m in marks) {
        if (pos >= m.start && pos < m.end) return m
        if (m.start > pos) break
    }
    return null
}

// ---------------- 渲染 ----------------

/** 把区间格式映射成 AnnotatedString 的 SpanStyle。 */
fun annotatedWithMarks(colors: PaletteColors, text: String, marks: List<Mark>): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val len = text.length
        for (m in marks) {
            val s = m.start.coerceIn(0, len)
            val e = m.end.coerceIn(0, len)
            if (e <= s) continue
            addStyle(
                SpanStyle(
                    fontWeight = if (m.bold) FontWeight.SemiBold else null,
                    textDecoration = when {
                        m.underline && m.strike -> TextDecoration.combine(
                            listOf(TextDecoration.Underline, TextDecoration.LineThrough)
                        )
                        m.underline -> TextDecoration.Underline
                        m.strike -> TextDecoration.LineThrough
                        else -> null
                    },
                    color = inkColor(colors, m.color) ?: Color.Unspecified
                ),
                s,
                e
            )
        }
    }

/** 编辑器用：内容随 marks 实时显示格式，偏移映射是恒等（选区/光标不变）。 */
fun marksTransformation(colors: PaletteColors, marks: List<Mark>): VisualTransformation = VisualTransformation { text ->
    TransformedText(annotatedWithMarks(colors, text.text, marks), OffsetMapping.Identity)
}

/** 每个批注人一个固定颜色：内联批注与批注区姓名共用，方便一眼区分是谁写的。 */
private fun actorColors(colors: PaletteColors): List<Color> = listOf(
    colors.accent, colors.inkSlate, colors.inkPine,
    colors.inkIndigo, colors.inkPlum, colors.inkOchre
)

fun actorColor(colors: PaletteColors, actorId: String): Color {
    if (actorId.isEmpty()) return colors.textMuted
    var h = actorId.hashCode()
    if (h == Int.MIN_VALUE) h = 0
    val list = actorColors(colors)
    return list[Math.abs(h) % list.size]
}

/** Compose 场景下的便捷重载：按当前主题取色。 */
@Composable
fun actorColor(actorId: String): Color = actorColor(LocalPalette.current, actorId)

/**
 * 阅读器转换：正文格式 + 荧光笔底色 + **把批注直接插到被批注文字旁边**。
 *
 * 批注以「〔张三：内容〕」的小字标记插在该段文字的 end_offset 之后，
 * 字号 11sp、颜色按批注人区分、带淡底色，与 16sp 的正文有明显视觉区分。
 * 光标/选区仍然按原文本坐标（TextFieldValue.selection 是原文偏移），
 * 这里提供的 OffsetMapping 只负责把光标映射到插入标记之后的显示位置。
 */
class InlineReaderTransformation(
    private val colors: PaletteColors,
    private val block: Block,
    private val annotations: List<Annotation>,
    private val showTraces: Boolean,
    private val replies: Map<Long, List<Annotation>> = emptyMap(),
    /** 0..1 的逐字显现进度；1 表示完全显示。 */
    private val revealProgress: Float = 1f
) : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val content = text.text
        val len = content.length
        // 与标题的 StreamText 一致：按字符下标做透明度渐入。
        // progress 已经过 RevealEasing，故这里直接线性铺开。
        fun alphaAt(i: Int): Float {
            if (revealProgress >= 0.999f) return 1f
            val visible = revealProgress * (len + 1)
            return (visible - i).coerceIn(0f, 1f)
        }

        val plain = buildAnnotatedString {
            for (i in content.indices) {
                val a = alphaAt(i)
                pushStyle(SpanStyle(color = colors.text.copy(alpha = a)))
                append(content[i])
                pop()
            }
            addMarkStyles(this, block.marks, len) { i -> alphaAt(i) }
        }
        if (!showTraces || annotations.isEmpty()) {
            return TransformedText(plain, OffsetMapping.Identity)
        }

        // 只把评论 / emoji 插到正文里；荧光笔继续用背景色表示
        val inline = annotations
            .filter { it.blockId == block.id && !it.isHighlight && it.start < len }
            .sortedWith(compareBy({ it.end }, { it.start }, { it.id }))
        val byEnd = inline.groupBy { it.end }
        val highlights = annotations.filter { it.blockId == block.id && it.isHighlight }

        val builder = AnnotatedString.Builder()
        val origToTrans = IntArray(len + 1)
        val transToOrig = ArrayList<Int>(len + 64)
        val charStart = IntArray(len)

        for (i in 0..len) {
            if (i > 0) {
                byEnd[i]?.forEach { a ->
                    val name = a.actorName.ifEmpty { "未署名" }
                    val raw = a.content.orEmpty().replace("\n", " ")
                    val body = raw.take(40) + if (raw.length > 40) "…" else ""
                    val color = actorColor(colors, a.actorId)
                    val marker = "〔$name：$body〕"
                    val ma = alphaAt(i)
                    builder.pushStyle(
                        SpanStyle(
                            fontSize = 11.sp,
                            color = color.copy(alpha = color.alpha * ma),
                            background = color.copy(alpha = 0.10f * ma)
                        )
                    )
                    for (ch in marker) {
                        builder.append(ch)
                        transToOrig.add(i)
                    }
                    builder.pop()

                    // 二级回复与一级批注并列显示：跟在父批注后面，用更淡的底色区分
                    replies[a.id].orEmpty().forEach { r ->
                        val rname = r.actorName.ifBlank { "未署名" }
                        val rto = r.quote.ifBlank { "成员" }
                        val rraw = r.content.orEmpty().replace("\n", " ")
                        val rbody = rraw.take(30) + if (rraw.length > 30) "…" else ""
                        val rcolor = actorColor(colors, r.actorId)
                        val rmarker = "〔↳ $rname 回复 $rto：$rbody〕"
                        val ra = alphaAt(i)
                        builder.pushStyle(
                            SpanStyle(
                                fontSize = 10.sp,
                                color = rcolor.copy(alpha = 0.90f * ra),
                                background = rcolor.copy(alpha = 0.06f * ra)
                            )
                        )
                        for (ch in rmarker) {
                            builder.append(ch)
                            transToOrig.add(i)
                        }
                        builder.pop()
                    }
                }
            }
            if (i < len) {
                origToTrans[i] = builder.length
                charStart[i] = builder.length
                builder.pushStyle(SpanStyle(color = colors.text.copy(alpha = alphaAt(i))))
                builder.append(content[i])
                builder.pop()
                transToOrig.add(i)
            } else {
                origToTrans[len] = builder.length
            }
        }

        for (a in highlights) {
            val s = a.start.coerceIn(0, len)
            val e = a.end.coerceIn(0, len)
            if (e <= s) continue
            val bg = highlightColor(a.color) ?: continue
            builder.addStyle(
                SpanStyle(background = bg.copy(alpha = bg.alpha * alphaAt(s))),
                charStart[s],
                charStart[e - 1] + 1
            )
        }
        for (m in block.marks) {
            val s = m.start.coerceIn(0, len)
            val e = m.end.coerceIn(0, len)
            if (e <= s || len == 0) continue
            builder.addStyle(markSpan(colors, m, alphaAt(s)), charStart[s], charStart[e - 1] + 1)
        }

        // 末尾再补一个映射：光标落在全文末尾时映射回 len
        transToOrig.add(len)

        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, len)]

            override fun transformedToOriginal(offset: Int): Int {
                if (transToOrig.isEmpty()) return 0
                return transToOrig[offset.coerceIn(0, transToOrig.size - 1)]
            }
        }
        return TransformedText(builder.toAnnotatedString(), mapping)
    }

    private fun addMarkStyles(
        builder: AnnotatedString.Builder,
        marks: List<Mark>,
        len: Int,
        alphaAt: (Int) -> Float = { 1f }
    ) {
        for (m in marks) {
            val s = m.start.coerceIn(0, len)
            val e = m.end.coerceIn(0, len)
            if (e <= s) continue
            builder.addStyle(markSpan(colors, m, alphaAt(s)), s, e)
        }
    }

    private fun markSpan(colors: PaletteColors, m: Mark, alpha: Float = 1f): SpanStyle = SpanStyle(
        fontWeight = if (m.bold) FontWeight.SemiBold else null,
        textDecoration = when {
            m.underline && m.strike -> TextDecoration.combine(
                listOf(TextDecoration.Underline, TextDecoration.LineThrough)
            )
            m.underline -> TextDecoration.Underline
            m.strike -> TextDecoration.LineThrough
            else -> null
        },
        color = (inkColor(colors, m.color) ?: Color.Unspecified).let { c ->
            if (c == Color.Unspecified) c else c.copy(alpha = c.alpha * alpha)
        }
    )
}
