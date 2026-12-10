package com.ShareDiary.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 4 点制逻辑日：先把时间戳减 4 小时，再按本地时区取日期。
 * 与网页版 js/date.js 的 `new Date(t - DAY_START_HOUR*3600*1000)` 完全同口径，
 * 00:00–03:59 归前一天。
 */
object LogicalDate {
    fun of(date: Date = Date()): String {
        val shifted = Date(date.time - Config.DAY_START_HOUR * 3_600_000L)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(shifted)
    }

    fun daysAgo(days: Int): String =
        of(Date(System.currentTimeMillis() - days * 86_400_000L))
}

data class Room(
    val id: Long,
    val title: String,
    val inviteCode: String,
    val creatorId: String,
    val role: String,
    val nickname: String
) {
    val isCreator: Boolean get() = role == "creator"
}

/** 邮箱自动认领预览：只读，不改任何数据。 */
data class ClaimPreview(
    val matched: Boolean,
    val oldUid: String,
    val oldNickname: String,
    val rooms: Int,
    val entries: Int,
    val blocks: Int
)

/** 手动认领候选：某个旧日记本里还没被认领的旧身份。 */
data class ClaimCandidate(
    val oldUid: String,
    val nickname: String,
    val role: String,
    val joinedAt: String,
    val roomId: Long = 0L
)

/** 自动认领结果：claimed=false 表示没有可认领的邮箱映射或已被认领。 */
data class AutoClaimResult(
    val claimed: Boolean,
    val rooms: Int,
    val entries: Int,
    val blocks: Int
)

/** 手动认领结果：服务端返回的汇总。 */
data class ClaimResult(
    val roomId: Long,
    val roomTitle: String,
    val members: Int,
    val entries: Int,
    val blocks: Int,
    val history: Int,
    val annotations: Int,
    val rooms: Int
)

data class Entry(
    val id: Long,
    val roomId: Long,
    val diaryDate: String,
    val title: String,
    val createdBy: String,
    val createdName: String,
    val updatedName: String,
    val updatedAt: String,
    val isBackfill: Boolean,
    val createdAt: String = ""
)

data class Mark(
    val start: Int,
    val end: Int,
    val bold: Boolean,
    val underline: Boolean,
    val strike: Boolean,
    val color: String?
) {
    fun sameStyle(other: Mark): Boolean =
        bold == other.bold && underline == other.underline && strike == other.strike &&
            (color ?: "") == (other.color ?: "")
}

data class Block(
    val id: Long,
    val entryId: Long,
    val roomId: Long,
    val position: Int,
    val content: String,
    val marks: List<Mark>,
    val authorId: String,
    val authorName: String,
    val editorName: String,
    val version: Int,
    val updatedAt: String
) {
    /** 与网页版 countChars 同口径：去掉空白后按码点计数。 */
    val charCount: Int get() = content.count { !it.isWhitespace() }
    val effectiveAuthorName: String get() = authorName.ifEmpty { editorName.ifEmpty { "未署名" } }
}

data class Member(
    val id: Long,
    val ownerId: String,
    val nickname: String,
    val role: String,
    val lastSeen: String?
)

data class ReminderSetting(
    val remindTime: String,
    val enabled: Boolean
)

/** 批注 / emoji / 荧光笔：三种 kind 共用一张表，按 kind 区分渲染。 */
data class Annotation(
    val id: Long,
    val entryId: Long,
    val blockId: Long,
    val start: Int,
    val end: Int,
    val quote: String,
    val kind: String,
    val content: String?,
    val color: String?,
    val actorId: String,
    val actorName: String,
    val createdAt: String
) {
    val isHighlight: Boolean get() = kind == "highlight"
    val isEmoji: Boolean get() = kind == "emoji"
}

/** 修改历史条目：before/after 都只存纯文本，恢复时 marks 会清空（与网页版一致）。 */
data class HistoryItem(
    val id: Long,
    val entryId: Long,
    val blockId: Long?,
    val op: String,
    val before: String?,
    val after: String?,
    val actorName: String,
    val createdAt: String
)

/**
 * 整篇评论（针对某一篇日记，不选中任何文字）。
 * 为了不要求线上数据库先做 DDL，评论复用 annotations 表：约定 block_id = 0、kind = comment。
 * 原生端把 block_id = 0 的记录单独渲染成「评论区」，与按块定位的批注完全分开。
 */
data class EntryComment(
    val id: Long,
    val entryId: Long,
    val content: String,
    val actorId: String,
    val actorName: String,
    val createdAt: String
)

/** 评论复用 annotations 表时的约定：block_id = 0 表示「整篇评论」。 */
const val ENTRY_COMMENT_BLOCK_ID = 0L

/**
 * 二级回复复用 annotations 表的约定：block_id = -rootId，表示对某条一级评论 / 批注的回复；
 * quote 存被回复人的昵称（用于显示「回复 XX」）。只允许两级：回复的回复仍挂在同一个 root 下。
 */
data class CommentReply(
    val id: Long,
    val entryId: Long,
    val rootId: Long,
    val content: String,
    val actorId: String,
    val actorName: String,
    val replyToName: String,
    val createdAt: String
)

/** block_id 为负数代表二级回复；绝对值是它所属的一级评论 / 批注 id。 */
val Annotation.isReply: Boolean get() = blockId < 0
val Annotation.replyRootId: Long get() = if (blockId < 0) -blockId else id

fun Annotation.toCommentReply(rootId: Long = replyRootId): CommentReply = CommentReply(
    id = id,
    entryId = entryId,
    rootId = rootId,
    content = content.orEmpty(),
    actorId = actorId,
    actorName = actorName,
    replyToName = quote,
    createdAt = createdAt
)

fun Annotation.toEntryComment(): EntryComment = EntryComment(
    id = id,
    entryId = entryId,
    content = content.orEmpty(),
    actorId = actorId,
    actorName = actorName,
    createdAt = createdAt
)

/** 成员今日字数（room_word_stats RPC 的返回）。 */
data class WordStat(val ownerId: String, val chars: Int)

// ---------------- JSON 解析 ----------------

internal fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key, "")
internal fun JSONObject.longOrZero(key: String): Long = if (isNull(key)) 0L else optLong(key, 0L)
internal fun JSONObject.intOrZero(key: String): Int = if (isNull(key)) 0 else optInt(key, 0)

internal fun parseMarks(raw: String?): List<Mark> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val s = o.optInt("s", 0)
            val e = o.optInt("e", 0)
            if (e <= s) return@mapNotNull null
            Mark(
                start = s,
                end = e,
                bold = o.optInt("b", 0) == 1,
                underline = o.optInt("u", 0) == 1,
                strike = o.optInt("st", 0) == 1,
                color = if (o.isNull("c")) null else o.optString("c", "").ifEmpty { null }
            )
        }
    }.getOrDefault(emptyList())
}

internal fun parseRoom(o: JSONObject, role: String, nickname: String): Room = Room(
    id = o.longOrZero("id"),
    title = o.str("title"),
    inviteCode = o.str("invite_code"),
    creatorId = o.str("creator_id"),
    role = role,
    nickname = nickname
)

internal fun parseEntry(o: JSONObject): Entry = Entry(
    id = o.longOrZero("id"),
    roomId = o.longOrZero("room_id"),
    diaryDate = o.str("diary_date"),
    title = o.str("title"),
    createdBy = o.str("created_by"),
    createdName = o.str("created_name"),
    updatedName = o.str("updated_name"),
    updatedAt = o.str("updated_at"),
    isBackfill = o.optBoolean("is_backfill", false),
    createdAt = o.str("created_at")
)

internal fun parseBlock(o: JSONObject): Block = Block(
    id = o.longOrZero("id"),
    entryId = o.longOrZero("entry_id"),
    roomId = o.longOrZero("room_id"),
    position = o.intOrZero("position"),
    content = o.str("content"),
    marks = parseMarks(if (o.isNull("marks")) null else o.get("marks").toString()),
    authorId = o.str("author_id"),
    authorName = o.str("author_name"),
    editorName = o.str("editor_name"),
    version = o.intOrZero("version"),
    updatedAt = o.str("updated_at")
)

internal fun parseMember(o: JSONObject): Member = Member(
    id = o.longOrZero("id"),
    ownerId = o.str("owner_id"),
    nickname = o.str("nickname"),
    role = o.str("role"),
    lastSeen = if (o.isNull("last_seen")) null else o.str("last_seen")
)

internal fun parseAnnotation(o: JSONObject): Annotation = Annotation(
    id = o.longOrZero("id"),
    entryId = o.longOrZero("entry_id"),
    blockId = o.longOrZero("block_id"),
    start = o.intOrZero("start_offset"),
    end = o.intOrZero("end_offset"),
    quote = o.str("quote"),
    kind = o.str("kind"),
    content = if (o.isNull("content")) null else o.str("content"),
    color = if (o.isNull("color")) null else o.str("color"),
    actorId = o.str("actor_id"),
    actorName = o.str("actor_name"),
    createdAt = o.str("created_at")
)

internal fun parseHistory(o: JSONObject): HistoryItem = HistoryItem(
    id = o.longOrZero("id"),
    entryId = o.longOrZero("entry_id"),
    blockId = if (o.isNull("block_id")) null else o.longOrZero("block_id"),
    op = o.str("op"),
    before = if (o.isNull("before_content")) null else o.str("before_content"),
    after = if (o.isNull("after_content")) null else o.str("after_content"),
    actorName = o.str("actor_name"),
    createdAt = o.str("created_at")
)

/** 服务端要求的时间格式：UTC ISO8601（与网页 new Date().toISOString() 一致）。 */
internal fun nowIso(): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    fmt.timeZone = TimeZone.getTimeZone("UTC")
    return fmt.format(Date())
}

internal fun newClientToken(): String = java.util.UUID.randomUUID().toString()
