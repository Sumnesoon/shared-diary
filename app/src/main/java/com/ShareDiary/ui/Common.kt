package com.ShareDiary.ui

import androidx.compose.ui.graphics.graphicsLayer
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.Palette

@Composable
internal fun Modifier.actionFeedback(enabled: Boolean, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val shape = SquircleShape(8.dp)
    val reduced = PaperMotion.reducedMotion(androidx.compose.ui.platform.LocalContext.current)
    val scale = androidx.compose.animation.core.animateFloatAsState(
        if (pressed && !reduced) 0.965f else 1f,
        if (pressed) androidx.compose.animation.core.tween(95) else PaperMotion.Overdamped,
        label = "pressScale"
    )
    val ink = androidx.compose.animation.core.animateFloatAsState(
        if (pressed) .12f else 0f, androidx.compose.animation.core.tween(if (reduced) 0 else 130), label = "pressInk"
    )
    return this.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .background(Palette.Accent.copy(alpha = ink.value), shape)
        .then(if (focused) Modifier.border(1.dp, Palette.Accent, shape) else Modifier)
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

/**
 * 通用组件：平直细框卡片、主色按钮、线性图标动作、标签与空状态。
 * 与网页一致：不再使用纸纹、模块彩虹色、纸纹投影；只保留 1px 细框和克制圆角。
 */

/** 圆形背景的图标按钮（顶栏、卡片右上角等）。 */
@Composable
fun TonalIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Palette.Text,
    container: Color = Color.Transparent,
    buttonSize: Dp = 48.dp,
    iconSize: Dp = 24.dp
) {
    Box(
        modifier = modifier
            .size(buttonSize.coerceAtLeast(48.dp))
            .clip(SquircleShape(Dimens.RadiusSmall.dp))
            .actionFeedback(true, onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(buttonSize).background(container, SquircleShape(Dimens.RadiusSmall.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    }
}

/** 图标 + 文字的轻量动作（抽屉、设置项、抽屉底部等）。 */
@Composable
fun IconTextAction(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Palette.Primary,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(SquircleShape(8.dp))
            .actionFeedback(enabled, onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = text, tint = if (enabled) tint else Palette.TextFaint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) tint else Palette.TextFaint
        )
    }
}

/** 顶栏：返回是圆形图标按钮，标题区自适应省略，右侧放图标动作。 */
@Composable
fun TopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    leather: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val rule = Palette.Border
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (leather) Palette.Toolbar else Palette.Surface)
            .drawBehind {
                drawLine(
                    color = rule.copy(alpha = 0.55f),
                    start = androidx.compose.ui.geometry.Offset(0f, size.height),
                    end = androidx.compose.ui.geometry.Offset(size.width, size.height),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            TonalIconButton(
                icon = AppIcons.Back,
                contentDescription = "返回",
                onClick = onBack,
                container = Color.Transparent,
                tint = if (leather) Palette.ToolbarInk else Palette.Text
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (leather) Palette.ToolbarInk else Palette.Text,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = if (leather) Color(0xFFE3D2BF) else Palette.TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions
        )
    }
}

/** 文字动作：保留给临时/次要操作，触摸目标固定 44dp。 */
@Composable
fun TextAction(text: String, enabled: Boolean = true, color: Color = Palette.Primary, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = Dimens.TouchTarget.dp)
            .heightIn(min = 48.dp)
            .clip(SquircleShape(8.dp))
            .actionFeedback(enabled, onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) color else Palette.TextFaint,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/** 主按钮：圆角、可带图标。 */
@Composable
fun FilledButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    container: Color = Palette.PrimarySoft,
    contentColor: Color = Palette.Text
) {
    Row(
        modifier = modifier
            .heightIn(min = Dimens.ButtonHeight.dp)
            .clip(SquircleShape(Dimens.RadiusSmall.dp))
            .background(if (enabled) container else Palette.Border)
            .actionFeedback(enabled, onClick)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (enabled) contentColor else Palette.TextMuted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = if (enabled) contentColor else Palette.TextMuted,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/** 兼容旧调用的主按钮（无图标）。 */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    FilledButton(text = text, onClick = onClick, modifier = modifier.fillMaxWidth(), enabled = enabled)
}

/** 小标签：补写 / 创建者 / 在线 / 字数等。 */
@Composable
fun Tag(text: String, color: Color = Palette.TextMuted) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .clip(SquircleShape(4.dp))
            .background(Palette.Surface2)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

/** 圆角卡片（基础容器）。 */
@Composable
fun CardBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    PaperCard(modifier = modifier, content = content)
}

/**
 * 分区卡片：细框纸面 + 线性图标；不再用模块彩虹色或纹理区分。
 */
@Composable
fun SectionCard(
    accent: Color,
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    PaperCard(modifier = modifier, pad = 14.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextMuted)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

/** 头像圆片：取昵称首字，颜色按人固定。 */
@Composable
fun AvatarCircle(name: String, size: Dp = 32.dp) {
    val key = name.trim()
    val color = actorColor(key)
    val initial = remember(key) { memberInitial(key) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = color,
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
fun Hint(text: String, color: Color = Palette.TextMuted) {
    Text(
        text = text,
        color = color,
        style = MaterialTheme.typography.bodySmall
    )
}

@Composable
fun EmptyState(text: String, icon: ImageVector = AppIcons.Info) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = Palette.TextFaint, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, color = Palette.TextMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 设置项：左标题 + 右值/控件，垂直居中对齐。 */
@Composable
fun SettingRow(
    title: String,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (onClick != null) Modifier.actionFeedback(true, onClick) else Modifier)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Palette.TextMuted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Palette.Text, style = MaterialTheme.typography.bodyMedium)
            if (value != null) {
                Spacer(Modifier.height(2.dp))
                Text(value, color = Palette.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (trailing != null) trailing()
    }
}

@Composable
fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.BorderSoft))
}

/**
 * 从 Compose 的 Context 里找到宿主 Activity。
 * 返回键在根页面要「退到后台」而不是退出 App，需要 Activity 来调 moveTaskToBack。
 */
fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
