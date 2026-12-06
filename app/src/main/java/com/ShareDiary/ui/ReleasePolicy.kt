package com.ShareDiary.ui

internal const val RELEASES = "https://github.com/Sumnesoon/shared-diary/releases"
internal data class VerifiedRelease(val name: String, val code: Int, val notes: String, val newer: Boolean)
internal fun compareRelease(installed: String, code: Int, remote: String, remoteCode: Int): Boolean {
    fun parts(value: String) = value.removeSuffix("-debug").split(".").map { it.toInt().also { n -> require(n >= 0) } }
    val a = parts(installed)
    val b = parts(remote)
    val order = (0 until maxOf(a.size, b.size)).map { i -> (b.getOrNull(i) ?: 0).compareTo(a.getOrNull(i) ?: 0) }.firstOrNull { it != 0 } ?: 0
    val buildOrder = remoteCode.compareTo(code)
    require(order == 0 || order == buildOrder) { "Version name and code disagree" }
    return buildOrder > 0
}

internal fun verifyRelease(
    name: String, code: Int, dbUrl: String, dbNotes: String, dbTime: String,
    tag: String, gitUrl: String, gitNotes: String, gitTime: String,
    stable: Boolean, assets: List<String>, installed: String, installedCode: Int
): VerifiedRelease {
    require(code > 0 && Regex("""[0-9]+(\.[0-9]+){2}""").matches(name))
    val page = "$RELEASES/tag/v$name"
    val asset = "$RELEASES/download/v$name/shared-diary-$name-$code.apk"
    fun normalizeNotes(text: String) = text.replace("\r\n", "\n").trim()
    fun epoch(timestamp: String): Long {
        val normalized = timestamp.replace(Regex("[.][0-9]+"), "")
        val format = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)
        format.isLenient = false
        return requireNotNull(format.parse(normalized)).time
    }
    check(stable && tag == "v$name" && dbUrl == page && gitUrl == page && asset in assets &&
        normalizeNotes(gitNotes).isNotEmpty() && normalizeNotes(dbNotes) == normalizeNotes(gitNotes) &&
        epoch(dbTime) == epoch(gitTime)) {
        "Release mismatch: database=$name ($code), GitHub=$tag, expected asset=$asset"
    }
    return VerifiedRelease(name, code, gitNotes, compareRelease(installed, installedCode, name, code))
}

internal class ReleaseFailure(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun httpFailure(source: String, code: Int, limitHeader: Boolean) = when {
    code == 429 || (code == 403 && limitHeader) -> "服务器请求受到限制，请稍后重试。"
    code == 401 || code == 403 -> "${source}拒绝访问，请检查版本服务权限。"
    code == 404 -> if (source == "GitHub") "找不到更新仓库或无权访问。" else "版本数据表不可用。"
    code in 500..599 -> "${source}服务暂时不可用，请稍后重试。"
    else -> "${source}版本请求失败，请稍后重试。"
}
