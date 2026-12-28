package com.ShareDiary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import com.ShareDiary.data.Entry
import com.ShareDiary.ui.theme.Palette
import kotlin.math.roundToInt

internal val LocalReaderMotion = staticCompositionLocalOf<ReaderMotion?> { null }
internal val LocalSheetDepth = staticCompositionLocalOf<MutableFloatState?> { null }

internal class ReaderMotion(val progress: Animatable<Float, AnimationVector1D>) {
    var entryId by mutableStateOf<Long?>(null)
    var source by mutableStateOf(Offset.Zero)
    var destination by mutableStateOf<Offset?>(null)
    var readerOrigin by mutableStateOf(Offset.Zero)
    var origin by mutableStateOf(Offset.Zero)
    var gesture by mutableStateOf(false)
    fun select(id: Long, position: Offset) {
        entryId = id
        source = position
        destination = null
    }
    fun moving(id: Long) = !gesture && id == entryId && destination != null &&
        progress.value > 0f && progress.value < 1f
}

@Composable
internal fun MovingEntryTitle(entry: Entry, style: TextStyle, color: Color, maxLines: Int, overflow: TextOverflow) {
    val motion = LocalReaderMotion.current
    Text(entry.title, Modifier.onGloballyPositioned {
        if (motion?.entryId == entry.id) motion.destination = it.positionInRoot() - motion.readerOrigin + motion.origin
    }.graphicsLayer { alpha = if (motion?.moving(entry.id) == true) 0f else 1f },
        color = color, style = style, maxLines = maxLines, overflow = overflow)
}

@Composable
internal fun TitleFlight(motion: ReaderMotion, entry: Entry?) {
    if (entry == null || !motion.moving(entry.id)) return
    val to = motion.destination ?: return
    val point = androidx.compose.ui.geometry.lerp(motion.source, to, motion.progress.value) - motion.origin
    Text(entry.title, Modifier.offset { IntOffset(point.x.roundToInt(), point.y.roundToInt()) },
        color = Palette.Text, style = androidx.compose.ui.text.lerp(
            MaterialTheme.typography.bodyLarge, MaterialTheme.typography.titleLarge, motion.progress.value),
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}
