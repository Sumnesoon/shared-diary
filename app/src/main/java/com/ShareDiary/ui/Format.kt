package com.ShareDiary.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

/** "2026-11-11" → "11 月 11 日 · 周三"；解析失败原样返回。 */
fun dateLabel(key: String): String = runCatching {
    val parsed = dateFmt.parse(key) ?: return key
    val cal = Calendar.getInstance().apply { time = parsed }
    val week = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")[cal.get(Calendar.DAY_OF_WEEK) - 1]
    "${cal.get(Calendar.MONTH) + 1} 月 ${cal.get(Calendar.DAY_OF_MONTH)} 日 · $week"
}.getOrDefault(key)

/**
 * 解析服务端返回的 ISO-8601 时间戳（Supabase timestamptz，通常形如
 * "2026-12-10T03:13:14.59781+00:00"）。
 *
 * 关键：小数秒可以丢，**时区偏移必须保留**。旧实现用 substringBefore(".") 把偏移也截掉了，
 * 等于把 UTC 的墙上时间当成设备本地时间，导致所有时间少 8 小时。
 * 兼容 "…Z"、"…+08:00"、"+0800"、空格分隔以及不带偏移（按 UTC 处理）。
 */
private fun parseInstant(iso: String): Date? {
    val trimmed = iso.trim()
    if (trimmed.isEmpty()) return null
    // 只去掉小数秒，保留后面的时区偏移
    val compact = trimmed.replace(" ", "T").replace(Regex("""\.\d+"""), "")
    val match = Regex("""^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(Z|[+-]\d{2}:?\d{2})?$""").find(compact) ?: return null
    val local = match.groupValues[1]
    val offset = when (val raw = match.groupValues[2]) {
        "", "Z" -> "+0000"
        else -> if (raw.length == 6) raw.replace(":", "") else raw // +08:00 → +0800
    }
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply { isLenient = false }
            .parse("$local$offset")
    }.getOrNull()
}

/** ISO 时间 → "11-11 21:03"（按设备本地时区）；解析失败返回「时间未知」。 */
fun timeLabel(iso: String): String {
    if (iso.isEmpty()) return "时间未知"
    val date = parseInstant(iso) ?: return "时间未知"
    return SimpleDateFormat("MM-dd HH:mm", Locale.US).format(date)
}

/** ISO 时间 → 本地日期 "2026-11-11"；用于「加入日期」这类只显示日期的场景。 */
fun dateKeyOf(iso: String): String {
    if (iso.isEmpty()) return ""
    val date = parseInstant(iso) ?: return iso.take(10)
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)
}
