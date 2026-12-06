package com.ShareDiary.ui

import com.ShareDiary.data.Annotation
import com.ShareDiary.data.Entry
import com.ShareDiary.data.Member

internal enum class NoticeType { OWN, FOLLOWED }
internal data class Notice(
    val room: Long, val event: Long, val entry: Long, val title: String,
    val actor: String, val nickname: String, val type: NoticeType,
    val comment: Boolean, val createdAt: String
) {
    val key = "$room:$event:${type.name}"
    val message get() = when (type) {
        NoticeType.OWN -> "您的《${title}》有新的内容增加！"
        NoticeType.FOLLOWED -> "您关注的${nickname}在《${title}》有新内容！"
    }
}

internal data class NoticePrefs(val own: Boolean = true, val followed: Boolean = true,
    val seconds: Int = 3, val people: Set<String> = emptySet())

internal fun notices(room: Long, uid: String, entries: List<Entry>, members: List<Member>,
                     events: List<Annotation>, prefs: NoticePrefs): List<Notice> {
    val byEntry = entries.filter { it.roomId == room }.associateBy { it.id }
    val byMember = members.associateBy { it.ownerId }
    if (uid.isBlank() || uid !in byMember) return emptyList()
    return buildList {
        events.forEach { e ->
            val entry = byEntry[e.entryId] ?: return@forEach
            if (e.actorId == uid || e.actorId.isBlank() || e.blockId < 0) return@forEach
            val member = byMember[e.actorId]
            val base = Notice(room, e.id, entry.id, entry.title, e.actorId,
                member?.nickname?.ifBlank { e.actorName } ?: e.actorName, NoticeType.OWN, e.blockId == 0L, e.createdAt)
            if (prefs.own && entry.createdBy == uid) add(base)
            if (prefs.followed && member != null && member.ownerId in prefs.people) add(base.copy(type = NoticeType.FOLLOWED))
        }
    }.distinctBy { it.key }.sortedWith(compareByDescending<Notice> { it.createdAt }.thenByDescending { it.event })
}

/** Already-visible entries keep their clocks. Waiting entries acquire a fresh duration on admission. */
internal fun nextNotices(candidates: List<Notice>, visible: List<String>, capacity: Int,
                         wasShown: (String) -> Boolean): List<Notice> =
    candidates.asSequence().filter { it.key !in visible && !wasShown(it.key) }
        .take((capacity - visible.size).coerceAtLeast(0)).toList()

internal fun remainingNoticeMillis(initial: Long, elapsed: Long): Long =
    (initial - elapsed.coerceAtLeast(0)).coerceAtLeast(0)
