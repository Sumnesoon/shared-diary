package com.ShareDiary.ui

import android.icu.text.BreakIterator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import com.ShareDiary.data.Entry
import com.ShareDiary.ui.theme.Palette

internal val LocalReaderMotion = staticCompositionLocalOf<ReaderMotion?> { null }

// Capture the real Text layout, not another Text that re-wraps during flight.
internal class TitleAnchor {
    var layout: TextLayoutResult? = null
    var coordinates: LayoutCoordinates? = null
}

internal data class TitleSnapshot(val layout: TextLayoutResult, val position: Offset)
internal data class TitlePiece(val path: Path, val bounds: Rect)
internal data class TitleSegment(val source: TitlePiece, val target: TitlePiece)
internal data class TitlePlan(
    val source: TitleSnapshot,
    val target: TitleSnapshot,
    val sourceMask: Path,
    val targetMask: Path,
    val segments: List<TitleSegment>
)

internal class ReaderMotion(val progress: Animatable<Float, AnimationVector1D>) {
    var entryId by mutableStateOf<Long?>(null)
        private set
    var gesture by mutableStateOf(false)
    var listCoordinates: LayoutCoordinates? = null
    var readerCoordinates: LayoutCoordinates? = null
    private var sourceAnchor: TitleAnchor? = null
    private var targetAnchor: TitleAnchor? = null
    private var tappedSource: TitleSnapshot? = null
    var flight by mutableStateOf<TitlePlan?>(null)
        private set

    fun select(id: Long, anchor: TitleAnchor) {
        entryId = id
        sourceAnchor = anchor
        targetAnchor = null
        flight = null
        tappedSource = snapshot(anchor, listCoordinates)
    }

    fun bindSource(id: Long, anchor: TitleAnchor) {
        if (entryId == id) sourceAnchor = anchor
    }

    fun bindTarget(id: Long, anchor: TitleAnchor) {
        if (entryId == id) targetAnchor = anchor
    }

    // Pane-local coordinates cancel the animated translation of the whole pane.
    private fun snapshot(anchor: TitleAnchor?, pane: LayoutCoordinates?): TitleSnapshot? {
        val layout = anchor?.layout ?: return null
        val coordinates = anchor.coordinates ?: return null
        if (pane?.isAttached != true || !coordinates.isAttached) return null
        val position = pane.localPositionOf(coordinates, Offset.Zero)
        if (!position.x.isFinite() || !position.y.isFinite()) return null
        return TitleSnapshot(layout, position)
    }

    suspend fun prepare(id: Long?, opening: Boolean) {
        flight = null
        if (id == null || id != entryId || gesture) return
        // Pre-layout the reader offscreen or restore the lazy list before moving.
        // Do not activate a shared element halfway through an animation.
        repeat(3) {
            val source = if (opening) tappedSource else snapshot(sourceAnchor, listCoordinates)
            val target = snapshot(targetAnchor, readerCoordinates)
            val targetVisible = opening || targetAnchor?.coordinates?.takeIf { it.isAttached }
                ?.boundsInRoot()?.let { it.width > 0f && it.height >= (target?.layout?.size?.height ?: 0) - 1f } == true
            if (source != null && target != null && targetVisible) {
                flight = createPlan(source, target)
                return
            }
            withFrameNanos { }
        }
        // Missing or scrolled-out title: keep the ordinary page transition.
    }

    fun clear() {
        entryId = null
        sourceAnchor = null
        targetAnchor = null
        tappedSource = null
        flight = null
    }

    fun moving(id: Long) = !gesture && id == entryId && flight != null &&
        progress.value > 0f && progress.value < 1f
}

private fun visibleEnd(layout: TextLayoutResult): Int =
    if (layout.lineCount == 0) 0 else layout.getLineEnd(layout.lineCount - 1, visibleEnd = true)

private fun createPlan(source: TitleSnapshot, target: TitleSnapshot): TitlePlan? {
    val text = source.layout.layoutInput.text.text
    if (text != target.layout.layoutInput.text.text || text.isEmpty()) return null
    // ICU grapheme boundaries handle surrogate pairs, combining marks and emoji.
    val boundaries = BreakIterator.getCharacterInstance().apply { setText(text) }
    fun safeEnd(end: Int): Int {
        val n = end.coerceIn(0, text.length)
        return if (boundaries.isBoundary(n)) n else boundaries.preceding(n).coerceAtLeast(0)
    }
    val end = safeEnd(minOf(visibleEnd(source.layout), visibleEnd(target.layout)))
    if (end == 0) return null
    val cuts = sortedSetOf(0, end)
    for (layout in listOf(source.layout, target.layout)) {
        for (line in 0 until layout.lineCount) {
            val cut = safeEnd(layout.getLineEnd(line, visibleEnd = true))
            if (cut in 1 until end) cuts.add(cut)
            val start = safeEnd(layout.getLineStart(line))
            if (start in 1 until end) cuts.add(start)
        }
    }
    fun piece(layout: TextLayoutResult, from: Int, to: Int): TitlePiece? {
        val path = layout.getPathForRange(from, to)
        val bounds = path.getBounds()
        return if (bounds.width > 0f && bounds.height > 0f) TitlePiece(path, bounds) else null
    }
    val segments = cuts.zipWithNext().mapNotNull { (from, to) ->
        // Spaces or newlines at a soft wrap must not create a flying rectangle
        // that spans two lines. The fixed layouts still retain that whitespace.
        if (text.substring(from, to).isBlank()) return@mapNotNull null
        val a = piece(source.layout, from, to)
        val b = piece(target.layout, from, to)
        if (a != null && b != null) TitleSegment(a, b) else null
    }
    if (segments.isEmpty()) return null
    return TitlePlan(source, target, source.layout.getPathForRange(0, end),
        target.layout.getPathForRange(0, end), segments)
}

private fun smooth(value: Float): Float {
    val x = value.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

// The underlying full Text retains its exact layout and accessibility semantics.
// Mask only the shared prefix; the source ellipsis fades out while the reader's
// unshared suffix moves with its page and fades in.
@Composable
internal fun SharedTitle(
    entry: Entry,
    style: TextStyle,
    color: Color,
    maxLines: Int,
    overflow: TextOverflow,
    anchor: TitleAnchor,
    target: Boolean,
    modifier: Modifier = Modifier
) {
    val motion = LocalReaderMotion.current
    fun bind() {
        if (target) motion?.bindTarget(entry.id, anchor) else motion?.bindSource(entry.id, anchor)
    }
    Text(
        text = entry.title,
        modifier = modifier
            .onGloballyPositioned { anchor.coordinates = it; bind() }
            .graphicsLayer {
                alpha = if (motion?.moving(entry.id) == true) {
                    val p = motion.progress.value
                    if (target) smooth((p - .24f) / .56f) else 1f - smooth(p / .24f)
                } else 1f
            }
            .drawWithContent {
                val plan = motion?.flight
                if (motion?.moving(entry.id) == true && plan != null) {
                    val mask = if (target) plan.targetMask else plan.sourceMask
                    clipPath(mask, ClipOp.Difference) { this@drawWithContent.drawContent() }
                } else drawContent()
            },
        color = color,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = { anchor.layout = it; bind() }
    )
}

@Composable
internal fun MovingEntryTitle(entry: Entry, style: TextStyle, color: Color, maxLines: Int, overflow: TextOverflow) {
    val anchor = remember(entry.id) { TitleAnchor() }
    SharedTitle(entry, style, color, maxLines, overflow, anchor, target = true)
}

// Draw fixed measured paragraphs in moving segment masks. The same geometry
// is traversed on return. No new Text or line breaking on animation frames.
@Composable
internal fun TitleFlight(motion: ReaderMotion, entry: Entry?) {
    if (entry == null) return
    val plan = motion.flight ?: return
    val color = Palette.Text
    Canvas(Modifier.fillMaxSize()) {
        if (!motion.moving(entry.id)) return@Canvas
        val p = motion.progress.value
        val blend = smooth((p - .15f) / .70f)
        for (segment in plan.segments) {
            val a = segment.source.bounds.translate(plan.source.position)
            val b = segment.target.bounds.translate(plan.target.position)
            val rect = Rect(
                a.left + (b.left - a.left) * p,
                a.top + (b.top - a.top) * p,
                a.right + (b.right - a.right) * p,
                a.bottom + (b.bottom - a.bottom) * p
            )
            drawPiece(plan.source.layout, segment.source, rect, color, 1f - blend)
            drawPiece(plan.target.layout, segment.target, rect, color, blend)
        }
    }
}

private fun DrawScope.drawPiece(
    layout: TextLayoutResult, piece: TitlePiece, rect: Rect, color: Color, alpha: Float
) {
    if (alpha <= 0f) return
    translate(rect.left, rect.top) {
        scale(rect.width / piece.bounds.width, rect.height / piece.bounds.height, pivot = Offset.Zero) {
            translate(-piece.bounds.left, -piece.bounds.top) {
                clipPath(piece.path) { drawText(layout, color = color, alpha = alpha, topLeft = Offset.Zero) }
            }
        }
    }
}
