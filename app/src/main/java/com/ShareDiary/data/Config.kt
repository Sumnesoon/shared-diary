package com.ShareDiary.data

/**
 * 云服务公开配置。
 *
 * 正常业务只连 Supabase：认证走 /auth/v1，数据走 /rest/v1。
 * 旧 workbuddy / 腾讯云数据面仅用于大厅的「旧数据迁移」，不参与登录。
 */
object Config {
    /** Supabase API 源与公开客户端密钥，与网页版 js/config.js 保持一致。 */
    val SUPABASE_ENDPOINT = com.ShareDiary.BuildConfig.SUPABASE_ENDPOINT
    val PUBLISHABLE_KEY = com.ShareDiary.BuildConfig.PUBLISHABLE_KEY

    val AUTH_BASE = "$SUPABASE_ENDPOINT/auth/v1"
    val REST_BASE = "$SUPABASE_ENDPOINT/rest/v1"

    /** 旧 workbuddy / 腾讯云数据面：只用于大厅的“旧数据迁移”，不参与正常业务。 */
    val LEGACY_ENDPOINT = com.ShareDiary.BuildConfig.LEGACY_ENDPOINT
    val LEGACY_PUBLISHABLE_KEY = com.ShareDiary.BuildConfig.LEGACY_PUBLISHABLE_KEY
    const val LEGACY_AUTH = "/.cloud/auth/v1"
    const val LEGACY_REST = "/.cloud/database/rest"

    /** 一天从凌晨 4 点开始：00:00–03:59 归前一天，与 js/date.js 的 DAY_START_HOUR 一致 */
    const val DAY_START_HOUR = 4

    /** 显示在登录页底部，便于确认装的是哪一版 */
    val APP_VERSION: String get() = com.ShareDiary.BuildConfig.VERSION_NAME
}
