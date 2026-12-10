package com.ShareDiary.ui

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException

internal fun lookupRelease(
    restBase: String, installed: String, installedCode: Int,
    read: (url: String, database: Boolean, allowMissing: Boolean) -> String?
): VerifiedRelease {
    val api = "https://api.github.com/repos/Sumnesoon/shared-diary"
    // GitHub 未认证 API 只有 60 次/小时且按出口 IP 共享，限流（403/429）或断网时
    // 不再直接报错，改为降级使用版本库数据；只有版本库也没有记录时才失败。
    val github = try {
        read("$api/releases/latest", false, true)?.let(::JSONObject)
    } catch (_: ReleaseFailure) {
        null
    }
    val rows = JSONArray(read(restBase + "/app_releases?platform=eq.android&select=version_name,version_code,release_url,changelog,published_at&order=version_code.desc&limit=1", true, false))
    if (rows.length() == 0) {
        throw ReleaseFailure(if (github == null) "暂无可用的正式发布版本。" else "版本数据库尚未同步，请稍后重试。")
    }
    val db = rows.getJSONObject(0)
    fun JSONObject.text(key: String) = (get(key) as? String)?.takeIf { it.isNotBlank() }
        ?: throw JSONException("Invalid field: $key")
    val name = db.text("version_name")
    val code = db.get("version_code") as? Int ?: throw JSONException("Invalid version_code")
    if (github == null) {
        return dbOnlyRelease(name, code, db.text("release_url"), db.text("changelog"), installed, installedCode)
    }
    val assets = github.getJSONArray("assets")
    return verifyRelease(name, code, db.text("release_url"), db.text("changelog"),
        db.text("published_at"), github.text("tag_name"), github.text("html_url"), github.text("body"),
        github.text("published_at"), !github.getBoolean("draft") && !github.getBoolean("prerelease"),
        (0 until assets.length()).map { assets.getJSONObject(it) }.filter { it.optLong("size") > 0 }
            .map { it.text("browser_download_url") }, installed, installedCode)
}
