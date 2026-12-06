package com.ShareDiary.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private class Showing(val notice: Notice, val seconds: Int) {
    var remaining by mutableLongStateOf(seconds * 1_000L)
    var exiting by mutableStateOf(false)
}

@Composable
internal fun FloatingDiaryStack(vm: AppViewModel, uid: String, room: Long) {
    val owner = LocalLifecycleOwner.current
    var started by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var authorized by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf(emptyList<Notice>()) }
    val visible = remember { mutableStateListOf<Showing>() }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            started = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (!started) authorized = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(started) {
        if (!started || uid.isBlank()) return@LaunchedEffect
        while (true) {
            try {
                val snapshot = vm.fetchNotices(room, uid)
                val keys = snapshot.mapTo(hashSetOf()) { it.key }
                visible.removeAll { it.notice.key !in keys }
                candidates = snapshot
                authorized = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                authorized = false
            }
            delay(if (authorized) 30_000 else 5_000)
        }
    }
    if (!started || !authorized) return
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val capacity = (maxHeight.value / 115).toInt().coerceIn(1, 3)
        val shownKeys = visible.map { it.notice.key }
        LaunchedEffect(candidates, capacity, shownKeys) {
            val incoming = nextNotices(candidates, shownKeys, capacity) { vm.alreadyNotified(uid, it) }
                .map { Showing(it, vm.noticePrefs(uid).seconds) }
            visible.addAll(0, incoming)
        }
        visible.take(capacity).forEachIndexed { index, item ->
            key(item.notice.key) {
                LaunchedEffect(Unit) { vm.markNotified(uid, item.notice.key) }
                NoticeCapsule(item, index) { visible.remove(item) }
            }
        }
    }
}

@Composable
private fun NoticeCapsule(item: Showing, index: Int, remove: () -> Unit) {
    val still by rememberUpdatedState(remove)
    val reduced = PaperMotion.reducedMotion(LocalContext.current)
    val top by animateDpAsState((8 + index * 52).dp, if (reduced) snap() else spring(stiffness = 410f), label = "notice-slot")
    val launch = remember { Animatable(0f) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    LaunchedEffect(item.exiting) {
        if (item.exiting) {
            if (!reduced) {
                launch.animateTo(-.04f, tween(70))
                launch.animateTo(1f, spring(dampingRatio = .78f, stiffness = 440f))
            }
            still()
        } else {
            val start = withFrameMillis { it }
            val initial = item.remaining
            while (item.remaining > 0) {
                withFrameMillis { item.remaining = remainingNoticeMillis(initial, it - start) }
            }
            item.exiting = true
        }
    }
    Box(Modifier.padding(horizontal = 18.dp).widthIn(max = 390.dp).fillMaxWidth().height(44.dp)
        .offset(y = top).zIndex(if (item.exiting) 1f else 0f)
        .graphicsLayer {
            translationY = -(172.dp.toPx()) * launch.value
            alpha = (1f - launch.value).coerceIn(0f, 1f)
            scaleX = if (pressed || launch.value < 0f) .98f else 1f
            scaleY = scaleX
        }
        .shadow(4.dp, CircleShape).clip(CircleShape)
        .background(if (pressed || item.exiting) Color(0xF09B704F) else Color(0xEE604936))
        .clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = "收起提醒") { item.exiting = true }) {
        Canvas(Modifier.matchParentSize()) {
            val w = 1.4.dp.toPx()
            val rect = Rect(w/2, w/2, size.width-w/2, size.height-w/2)
            val outline = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(rect.height/2))) }
            val measure = PathMeasure().apply { setPath(outline, true) }
            val path = Path()
            val fraction = item.remaining.toFloat() / (item.seconds * 1000f)
            measure.getSegment(0f, measure.length * fraction.coerceIn(0f,1f), path, true)
            drawPath(outline, Color(0xFFA88A70), style = Stroke(w))
            drawPath(path, Brush.linearGradient(listOf(Color(0xFFF2D2A7), Color(0xFFC19870), Color(0xFFE8C8A6))), style = Stroke(w, cap = StrokeCap.Round))
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (item.notice.type == NoticeType.FOLLOWED) AppIcons.People else AppIcons.Comment,
                null, Modifier.size(18.dp), tint = Color(0xFFFFE9D0))
            Spacer(Modifier.width(8.dp))
            Text(item.notice.message, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            Text("${(item.remaining + 999) / 1000}s", color = Color(0xFFFFE9D0), style = MaterialTheme.typography.labelMedium)
        }
    }
}
