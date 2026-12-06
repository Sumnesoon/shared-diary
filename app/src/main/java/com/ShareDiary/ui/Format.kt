package com.ShareDiary.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

/** "2026-11-11" → "11 月 11 日 · 周三"；解析失败原样返回。 */
fun dateLabel(key: String): String = runCatching {
    val parsed = dateFmt.parse(key) ?: return key
    val cal = Calendar.getInstance().apply { time = parsed }
    val week = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")[cal.get(Calendar.DAY_OF_WEEK) - 1]
    "${cal.get(Calendar.MONTH) + 1} 月 ${cal.get(Calendar.DAY_OF_MONTH)} 日 · $week"
}.getOrDefault(key)

/** ISO 时间 → "11-11 21:03"；解析失败返回「时间未知」。 */
fun timeLabel(iso: String): String {
    if (iso.isEmpty()) return "时间未知"
    return runCatching {
        val cleaned = iso.replace(" ", "T").substringBefore(".")
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        val d = parser.parse(cleaned) ?: return "时间未知"
        SimpleDateFormat("MM-dd HH:mm", Locale.US).format(d)
    }.getOrDefault("时间未知")
}
