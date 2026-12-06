package com.ShareDiary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ShareDiary.ui.theme.Dimens
import com.ShareDiary.ui.theme.Palette

/** 一组 emoji：标题只在选择器里出现，用于分组浏览。 */
private data class EmojiGroup(val title: String, val emojis: List<String>)

/**
 * emoji 目录：按使用场景分组，尽量覆盖表情、手势、爱心、自然、美食、活动与符号。
 * 顺序即默认展示顺序；最近使用的 emoji 会由 ViewModel 排到最前面单独成组。
 */
private val EMOJI_GROUPS = listOf(
    EmojiGroup(
        "表情",
        listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
            "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩",
            "😘", "😋", "😛", "😜", "🤪", "😝", "🤗", "🤭",
            "🤫", "🤔", "🤐", "😐", "😑", "😶", "😏", "😒",
            "🙄", "😬", "😌", "😔", "😪", "😴", "😷", "🤒",
            "🤕", "🤢", "🤮", "🥵", "🥶", "😵", "🤯", "🤠",
            "🥳", "😎", "🤓", "🧐", "😕", "😟", "🙁", "😮",
            "😯", "😲", "😳", "🥺", "😦", "😧", "😨", "😰",
            "😥", "😢", "😭", "😱", "😖", "😣", "😞", "😓",
            "😩", "😫", "🥱", "😤", "😡", "😠", "🤬", "😈",
            "👿", "💀", "💩", "🤡", "👻", "👽", "🤖"
        )
    ),
    EmojiGroup(
        "手势",
        listOf(
            "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏",
            "✌️", "🤞", "🤟", "🤘", "🤙", "👈", "👉", "👆",
            "👇", "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜",
            "👏", "🙌", "👐", "🤲", "🤝", "🙏", "✍️", "💪"
        )
    ),
    EmojiGroup(
        "爱心",
        listOf(
            "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
            "🤎", "💔", "❣️", "💕", "💞", "💓", "💗", "💖",
            "💘", "💝", "💟"
        )
    ),
    EmojiGroup(
        "自然",
        listOf(
            "🌱", "🌿", "🍀", "🌵", "🌴", "🌳", "🌲", "🌷",
            "🌹", "🌺", "🌻", "🌼", "🌸", "💐", "🍁", "🍂",
            "🍃", "🌾", "🌊", "🌈", "☀️", "🌤️", "⛅", "🌥️",
            "☁️", "🌧️", "⛈️", "❄️", "☃️", "⛄", "🌙", "⭐",
            "🌟", "✨", "💫", "☄️", "🌍"
        )
    ),
    EmojiGroup(
        "美食",
        listOf(
            "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓",
            "🫐", "🍈", "🍒", "🍑", "🥭", "🍍", "🥥", "🥝",
            "🍅", "🥑", "🥦", "🥬", "🥒", "🌶️", "🌽", "🥕",
            "🥐", "🍞", "🥖", "🧀", "🥚", "🍳", "🥞", "🧇",
            "🥓", "🍗", "🍖", "🌭", "🍔", "🍟", "🍕", "🥪",
            "🌮", "🌯", "🍲", "🍜", "🍝", "🍣", "🍤", "🍡",
            "🥟", "🍦", "🍩", "🍪", "🎂", "🍰", "🧁", "🍫",
            "🍬", "🍭", "☕", "🍵", "🥤", "🍺", "🍻", "🥂",
            "🍷", "🥃", "🍸", "🍹"
        )
    ),
    EmojiGroup(
        "活动",
        listOf(
            "⚽", "🏀", "🏈", "⚾", "🎾", "🏐", "🎱", "🏓",
            "🏸", "🏒", "🏑", "⛳", "🏹", "🎣", "🥊", "🥋",
            "🛹", "🛼", "⛸️", "🎿", "🏂", "🏋️", "🤸", "⛹️",
            "🤺", "🤾", "🏌️", "🏇", "🧘", "🏄", "🏊", "🚣",
            "🧗", "🚵", "🚴", "🏆", "🥇", "🥈", "🥉", "🏅",
            "🎫", "🎪", "🎭", "🎨", "🎬", "🎤", "🎧", "🎼",
            "🎹", "🥁", "🎷", "🎺", "🎸", "🎻", "🎲", "🎯",
            "🎳", "🎮", "🎰", "🧩"
        )
    ),
    EmojiGroup(
        "符号",
        listOf(
            "🔥", "💯", "✅", "❌", "❗", "❓", "⚠️", "📌",
            "📎", "🔗", "📝", "✏️", "🖊️", "🖋️", "✒️", "📖",
            "📚", "📕", "📗", "📘", "📙", "📒", "📓", "📃",
            "📄", "📑", "🧾", "🔖", "🏷️", "💡", "🔔", "🔕",
            "🎵", "🎶", "💤", "💬", "🗯️", "💭", "🔴", "🟠",
            "🟡", "🟢", "🔵", "🟣", "⚫", "⚪", "🟤", "🔺",
            "🔻", "🔸", "🔹", "🔶", "🔷"
        )
    )
)

/**
 * emoji 选择器：最近使用排在最前，其余按分组展示。
 * 选中的 emoji 由调用方交给 ViewModel 记录，下次打开就会排到第一个。
 */
@Composable
fun EmojiPickerDialog(
    recent: List<String>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    val recentDistinct = recent.distinct()
    AppDialog(title = "贴一个 emoji", onDismiss = onDismiss) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(7),
            modifier = Modifier
                .fillMaxWidth()
                .height(390.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (recentDistinct.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmojiGroupLabel("最近使用")
                }
                items(recentDistinct, key = { "recent_$it" }) { emoji ->
                    EmojiCell(emoji, onPick)
                }
            }
            EMOJI_GROUPS.forEach { group ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmojiGroupLabel(group.title)
                }
                items(group.emojis, key = { "${group.title}_$it" }) { emoji ->
                    EmojiCell(emoji, onPick)
                }
            }
        }
    }
}

@Composable
private fun EmojiGroupLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = Palette.TextMuted,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun EmojiCell(emoji: String, onPick: (String) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 1.12f else 1f, PaperMotion.Underdamped, label = "emojiPop")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(SquircleShape(Dimens.RadiusSmall.dp))
            .background(Palette.Surface2)
            .clickable(interactionSource = interaction, indication = null) { onPick(emoji) },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = emoji,
            fontSize = 22.sp,
            textAlign = TextAlign.Center
        )
    }
}
