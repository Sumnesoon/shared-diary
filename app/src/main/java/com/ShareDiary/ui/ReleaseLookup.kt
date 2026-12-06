package com.ShareDiary.ui

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException

internal fun lookupRelease(
    restBase: String, installed: String, installedCode: Int,
    read: (url: String, database: Boolean, allowMissing: Boolean) -> String?
): VerifiedRelease {
    val api = "https://api.github.com/repos/Sumnesoon/shared-diary"
    val github = read("$api/releases/latest", false, true)?.let(::JSONObject)
    if (github == null) read(api, false, false) // Distinguish a missing repository from its first unpublished release.
    val rows = JSONArray(read(restBase + "/app_releases?platform=eq.android&select=version_name,version_code,release_url,changelog,published_at&order=version_code.desc&limit=1", true, false))
    if (github == null && rows.length() == 0) throw ReleaseFailure("暂无可用的正式发布版本。")
    if (github == null || rows.length() == 0) throw ReleaseFailure("GitHub 与版本数据库尚未同步。")
    val db = rows.getJSONObject(0)
    fun JSONObject.text(key: String) = (get(key) as? String)?.takeIf { it.isNotBlank() }
        ?: throw JSONException("Invalid field: $key")
    val code = db.get("version_code") as? Int ?: throw JSONException("Invalid version_code")
    val assets = github.getJSONArray("assets")
    return verifyRelease(db.text("version_name"), code, db.text("release_url"), db.text("changelog"),
        db.text("published_at"), github.text("tag_name"), github.text("html_url"), github.text("body"),
        github.text("published_at"), !github.getBoolean("draft") && !github.getBoolean("prerelease"),
        (0 until assets.length()).map { assets.getJSONObject(it) }.filter { it.optLong("size") > 0 }
            .map { it.text("browser_download_url") }, installed, installedCode)
}
