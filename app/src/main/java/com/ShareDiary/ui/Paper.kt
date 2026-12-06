package com.ShareDiary.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 日系简约复古・纸感支撑层：纯色纸底 + 平直细框卡片 + 动效铁律。
 * 与网页最终视觉同步：不再使用亚麻 / 纤维 / 颗粒 / 吊牌等纸纹资源。
 */

/** 动效铁律：拖拽过阻尼零回弹；点赞 / 对勾欠阻尼微弹；逐字显现指定 easing。 */
object PaperMotion {
    val RevealEasing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)

    /** k=1200 c=80 → dampingRatio = c / (2√k) ≈ 1.155（过阻尼，零回弹） */
    val Overdamped = SpringSpec<Float>(dampingRatio = 1.155f, stiffness = 1200f)
    val OverdampedOffset = SpringSpec<androidx.compose.ui.unit.IntOffset>(dampingRatio = 1.155f, stiffness = 1200f)

    /** k=380 c=18 → dampingRatio ≈ 0.462（欠阻尼，微弹） */
    val Underdamped = SpringSpec<Float>(dampingRatio = 0.462f, stiffness = 380f)

    const val CharMs = 90L
    const val StaggerMs = 30L

    fun reducedMotion(ctx: Context): Boolean =
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/** 全屏底：单一暖纸色，不含任何纹理或渐变。 */
@Composable
fun PaperBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier.background(Palette.Bg),
        content = content
    )
}

/** 卡片：纯色卡面 + 1px 细框，不使用纹理、不做纸纹投影。 */
@Composable
fun PaperCard(
    modifier: Modifier = Modifier,
    pad: Dp = 16.dp,
    content: @Composable () -> Unit
) {
    val shape = SquircleShape(Dimens.RadiusCard.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(2.dp, shape)
            .clip(shape)
            .background(Palette.Surface)
            .border(1.dp, Palette.Border.copy(alpha = 0.72f), shape)
            .padding(pad)
    ) { content() }
}

/** 抽屉 / 对话框入场：过阻尼弹簧上滑，零回弹。 */
val SheetEnter = slideInVertically(
    animationSpec = PaperMotion.OverdampedOffset,
    initialOffsetY = { it / 2 }
) + fadeIn(tween(160))

/** 丝滑折叠：尺寸动画免手算高度（Grid 0fr→1fr 的原生等价）。 */
@Composable
fun Collapse(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(tween(260, easing = PaperMotion.RevealEasing)) + fadeIn(tween(160)),
        exit = shrinkVertically(tween(220, easing = PaperMotion.RevealEasing)) + fadeOut(tween(140))
    ) { content() }
}

/**
 * 流式打字：单字 90ms 淡入、相邻字错开 30ms、指定 easing；超过 cap 的尾部整段直出。
 * 原生无逐字 blur 后端，用同参数的逐字透明度显现等价表达；系统关闭动画时直出。
 */
@Composable
fun StreamText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    cap: Int = 200,
    maxLines: Int = Int.MAX_VALUE,
    overflow: androidx.compose.ui.text.style.TextOverflow = androidx.compose.ui.text.style.TextOverflow.Clip
) {
    val ctx = LocalContext.current
    val reduced = remember { PaperMotion.reducedMotion(ctx) }
    if (reduced || text.isEmpty()) {
        Text(text, modifier = modifier, style = style, color = color, maxLines = maxLines, overflow = overflow)
        return
    }
    var elapsed by remember(text) { mutableStateOf(0L) }
    LaunchedEffect(text) {
        val start = withFrameMillis { it }
        val total = minOf(text.length, cap) * PaperMotion.StaggerMs + PaperMotion.CharMs + 60L
        while (elapsed < total) {
            elapsed = withFrameMillis { it } - start
        }
    }
    val revealed: AnnotatedString = buildAnnotatedString {
        text.forEachIndexed { i, c ->
            val alpha = if (i >= cap) 1f else {
                val t = ((elapsed - i * PaperMotion.StaggerMs).coerceAtLeast(0L).toFloat() / PaperMotion.CharMs).coerceIn(0f, 1f)
                PaperMotion.RevealEasing.transform(t)
            }
            withStyle(SpanStyle(color = color.copy(alpha = color.alpha * alpha))) { append(c) }
        }
    }
    Text(revealed, modifier = modifier, style = style, maxLines = maxLines, overflow = overflow)
}

/** 输入聚焦：与网页一致，只用 1px 细框变化，不做投影。 */
@Composable
fun paperFocusRing(interactionSource: MutableInteractionSource, radius: Dp = 10.dp): Modifier {
    val focused by interactionSource.collectIsFocusedAsState()
    val lineColor by animateColorAsState(
        targetValue = if (focused) Palette.Primary.copy(alpha = 0.62f) else Palette.Border.copy(alpha = 0.68f),
        animationSpec = tween(160),
        label = "fieldBorder"
    )
    return Modifier.border(1.dp, lineColor, SquircleShape(radius))
}

/** 复制对勾状态：2.5s 后自熄，220ms 淡出恢复原图标。 */
class CopyCheck {
    var shown by mutableStateOf(false)
        private set
    var fading by mutableStateOf(false)
        private set

    fun trigger(scope: CoroutineScope) {
        if (shown) return
        shown = true
        scope.launch {
            delay(2500)
            fading = true
            delay(220)
            shown = false
            fading = false
        }
    }
}

@Composable
fun rememberCopyCheck(): CopyCheck = remember { CopyCheck() }

/** 原图标与对勾交叉淡入淡出，占位不变避免布局跳动。 */
@Composable
fun CopySwapIcon(check: CopyCheck, original: ImageVector, tint: Color, size: Dp = 20.dp) {
    val alpha by animateFloatAsState(
        if (check.shown && !check.fading) 1f else 0f,
        tween(220),
        label = "copyCheck"
    )
    Box(modifier = Modifier.size(size), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Icon(original, contentDescription = null, tint = tint, modifier = Modifier.size(size).graphicsLayer { this.alpha = 1f - alpha })
        Icon(AppIcons.Check, contentDescription = null, tint = Palette.Success, modifier = Modifier.size(size).graphicsLayer { this.alpha = alpha })
    }
}
