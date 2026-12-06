package com.ShareDiary.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 带用户可读中文说明的接口异常。 */
class ApiException(message: String, val httpCode: Int = 0) : Exception(message)

/** Supabase 邮箱验证码校验成功后返回的会话。 */
data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
    val userId: String,
    val email: String
)

/**
 * 唯一 HTTP 出口。原生端不依赖第三方 SDK，直接使用 Supabase HTTP 契约：
 *  - 鉴权：apikey + Authorization: Bearer <access_token>
 *  - 会话：登录由网页版完成，这里负责刷新（/auth/v1/token?grant_type=refresh_token）
 *    与退出（/auth/v1/logout）；原生不发验证码。
 *  - 数据：PostgREST /rest/v1/<table>、/rest/v1/rpc/<fn>
 */
class CloudApi(private val session: SessionStore) {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .dns(ResilientDns)            // 系统 DNS 失败时走 IP 直连 DoH / 内置 IP 兜底
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * 备用通道：强制 HTTP/1.1。
     * 部分中间设备在 TLS 的 ALPN 协商里看到 h2 就直接 RST，换协议版本往往能过去。
     * 只在主通道失败后使用，正常情况不会多花一次请求。
     */
    private val clientHttp11 = client.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .build()

    /**
     * 手机网络下 `Unable to resolve host` 与 `Connection reset` 会交替出现，且是**间歇性**的
     * （同一张卡前几分钟能通、后几分钟不通）。所以重试要做两件事：
     *   1. 换解析结果——每次重试前清 DNS 缓存，可能落到另一个 Cloudflare 边缘 IP；
     *   2. 换协议版本——HTTP/2 失败后改走 HTTP/1.1。
     * 只对幂等请求（GET/HEAD）重试，避免重复写入。
     */
    private fun executeWithRetry(request: Request): Pair<Int, String> {
        val idempotent = request.method == "GET" || request.method == "HEAD"
        val primaryAttempts = if (idempotent) 3 else 1
        var lastError: IOException? = null

        for (attempt in 1..primaryAttempts) {
            try {
                return client.newCall(request).execute().use { response ->
                    response.code to (response.body?.string() ?: "")
                }
            } catch (e: IOException) {
                lastError = e
                if (attempt == primaryAttempts) break
                runCatching { Thread.sleep(250L * attempt) }
                ResilientDns.clear()
            }
        }

        if (idempotent) {
            for (attempt in 1..2) {
                try {
                    return clientHttp11.newCall(request).execute().use { response ->
                        Log.i("CloudApi", "HTTP/1.1 备用通道成功：${request.url.encodedPath}")
                        response.code to (response.body?.string() ?: "")
                    }
                } catch (e: IOException) {
                    lastError = e
                    if (attempt == 2) break
                    runCatching { Thread.sleep(400L * attempt) }
                    ResilientDns.clear()
                }
            }
        }

        Log.e("CloudApi", "请求最终失败：${request.url.encodedPath} — ${lastError?.message}")
        throw lastError ?: IOException("网络请求失败")
    }

    private val refreshLock = Mutex()

    // ---------------- 会话 ----------------

    suspend fun signOut() {
        withContext(Dispatchers.IO) {
            val token = session.accessToken
            if (token.isNotEmpty()) {
                runCatching { authPost("/logout", JSONObject(), token) }
            }
            session.clear()
        }
    }

    private suspend fun authPost(path: String, body: JSONObject, token: String): JSONObject = withContext(Dispatchers.IO) {
        val (code, text) = execute("POST", Config.AUTH_BASE + path, body.toString(), token)
        if (code !in 200..299) throw ApiException(describe(text, code), code)
        if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    /**
     * 发送邮箱验证码。
     *
     * create_user=true：与旧版「邮箱首次登录即注册」保持一致；新邮箱直接建号。
     * Supabase 的邮件模板若只包含登录链接，用户也可以把整条链接粘进验证码框。
     */
    suspend fun sendEmailOtp(email: String) {
        val body = JSONObject()
            .put("email", email)
            .put("create_user", true)
        authPost("/otp", body, "")
    }

    /** 邮箱 + 邮件里的数字验证码换会话。 */
    suspend fun verifyEmailCode(email: String, token: String): AuthSession {
        val body = JSONObject()
            .put("type", "email")
            .put("email", email)
            .put("token", token)
        return parseAuthSession(authPost("/verify", body, ""))
    }

    /** 邮件里的整条登录链接 / token_hash 换会话。type 由链接里的 type 参数决定（signup / magiclink 等）。 */
    suspend fun verifyEmailLink(tokenHash: String, type: String): AuthSession {
        val body = JSONObject()
            .put("type", type.ifBlank { "magiclink" })
            .put("token_hash", tokenHash)
        return parseAuthSession(authPost("/verify", body, ""))
    }

    private fun parseAuthSession(data: JSONObject): AuthSession {
        val access = data.optString("access_token", "")
        if (access.isEmpty()) throw ApiException("验证通过但没拿到登录会话，请重新获取验证码")
        val user = data.optJSONObject("user")
        val uid = user?.optString("id", "").orEmpty()
        if (uid.isEmpty()) throw ApiException("登录会话缺少用户标识，请重新登录")
        return AuthSession(
            accessToken = access,
            refreshToken = data.optString("refresh_token", ""),
            expiresIn = data.optLong("expires_in", 0L),
            userId = uid,
            email = user?.optString("email", "").orEmpty()
        )
    }

    /** 用 refresh_token 换新会话；失败则视为登录失效。 */
    private suspend fun forceRefresh(): String = refreshLock.withLock {
        val rt = session.refreshToken
        if (rt.isEmpty()) throw ApiException("登录已失效，请重新登录", 401)
        val body = JSONObject()
            .put("refresh_token", rt)
        val (code, text) = execute(
            "POST",
            Config.AUTH_BASE + "/token?grant_type=refresh_token",
            body.toString(),
            null
        )
        if (code !in 200..299) {
            session.clear()
            throw ApiException("登录已过期，请重新登录", code)
        }
        val data = JSONObject(text)
        val access = data.optString("access_token", "")
        if (access.isEmpty()) {
            session.clear()
            throw ApiException("登录已过期，请重新登录", 401)
        }
        val user = data.optJSONObject("user")
        val userId = user?.optString("id", "").orEmpty().ifEmpty { session.uid }
        val email = user?.optString("email", "").orEmpty().ifEmpty { session.email }
        session.saveSession(
            access,
            data.optString("refresh_token", rt),
            data.optLong("expires_in", 0L),
            userId,
            email
        )
        access
    }

    private suspend fun ensureToken(): String {
        if (session.accessToken.isEmpty()) forceRefresh()
        else if (session.needsRefresh()) runCatching { forceRefresh() }
        return session.accessToken
    }

    // ---------------- 数据（PostgREST） ----------------

    suspend fun select(path: String): String = rest("GET", path, null, null)

    suspend fun insert(table: String, body: String): String =
        rest("POST", "/$table", body, "return=representation")

    suspend fun update(path: String, body: String): String =
        rest("PATCH", path, body, "return=representation")

    suspend fun delete(path: String): String =
        rest("DELETE", path, null, "return=representation")

    suspend fun rpc(fn: String, body: String): String = rest("POST", "/rpc/$fn", body, null)

    /** upsert：PostgREST 用 on_conflict 指定冲突列，Prefer 声明合并策略。 */
    suspend fun restUpsert(path: String, body: String): String =
        withContext(Dispatchers.IO) {
            val prefer = "resolution=merge-duplicates,return=representation"
            val result = executeAuthed("POST", path, body, prefer)
            if (result.first == 401) throw ApiException("登录已过期，请重新登录", 401)
            if (result.first !in 200..299) throw ApiException(describe(result.second, result.first), result.first)
            result.second
        }

    private suspend fun rest(method: String, path: String, body: String?, prefer: String?): String =
        withContext(Dispatchers.IO) {
            val result = executeAuthed(method, path, body, prefer)
            if (result.first == 401) throw ApiException("登录已过期，请重新登录", 401)
            if (result.first !in 200..299) throw ApiException(describe(result.second, result.first), result.first)
            result.second
        }

    /**
     * 带鉴权执行，并在 401 时自愈：
     * 先尝试用 refresh_token 续期，续不上就清空本地会话。
     * 不清会话的话，App 每次启动都会拿着一个已失效的 token 去请求，
     * 用户会一直卡在「the session is invalid, expired or issued for another client」。
     */
    private suspend fun executeAuthed(
        method: String,
        path: String,
        body: String?,
        prefer: String?
    ): Pair<Int, String> {
        val token = ensureToken()
        var result = executeRest(method, path, body, prefer, token)
        if (result.first == 401) {
            val refreshed = if (session.refreshToken.isNotEmpty()) {
                runCatching { forceRefresh() }.getOrNull()
            } else null
            if (refreshed != null) {
                result = executeRest(method, path, body, prefer, refreshed)
            } else {
                session.clear()
                return result
            }
        }
        if (result.first == 401) session.clear()
        return result
    }

    private fun executeRest(
        method: String,
        path: String,
        body: String?,
        prefer: String?,
        token: String
    ): Pair<Int, String> {
        val url = Config.REST_BASE + path
        val builder = Request.Builder().url(url)
            .header("apikey", Config.PUBLISHABLE_KEY)
            .header("Accept", "application/json")
        if (token.isNotEmpty()) builder.header("Authorization", "Bearer $token")
        if (!prefer.isNullOrEmpty()) builder.header("Prefer", prefer)
        val requestBody = if (body != null && method != "GET") body.toRequestBody(jsonMedia) else null
        builder.method(method, requestBody)
        return runCatching {
            executeWithRetry(builder.build())
        }.getOrElse { throw ApiException("网络请求失败：${it.message ?: "请检查网络后重试"}") }
    }

    private fun execute(method: String, url: String, body: String?, token: String?): Pair<Int, String> {
        val builder = Request.Builder().url(url)
            .header("apikey", Config.PUBLISHABLE_KEY)
            .header("Accept", "application/json")
        if (!token.isNullOrEmpty()) builder.header("Authorization", "Bearer $token")
        builder.method(method, if (body != null) body.toRequestBody(jsonMedia) else null)
        return runCatching {
            executeWithRetry(builder.build())
        }.getOrElse { throw ApiException("网络请求失败：${it.message ?: "请检查网络后重试"}") }
    }

    /**
     * 把服务端错误翻译成用户能看懂的话。两种错误体并存：
     *  - 认证服务：{ code, error, error_description }，没有 message
     *  - PostgREST：{ message, code, details, hint }
     * 只读 message 会把认证失败的真实原因整个吞掉，所以两个字段都读。
     */
    private fun describe(raw: String, code: Int): String {
        val body = runCatching { JSONObject(raw) }.getOrNull()
        val description = body?.optString("error_description", "").orEmpty().trim()
        val message = body?.optString("message", "").orEmpty().trim()
            .ifEmpty { body?.optString("msg", "").orEmpty().trim() }
        val error = body?.optString("error", "").orEmpty().trim()
        val flag = body?.optString("code", "").orEmpty().trim()
        val errorCode = body?.optString("error_code", "").orEmpty().trim()

        // GoTrue 的验证码错误把真实原因放在 error_code + msg 里，code 只是 HTTP 数字。
        when (errorCode) {
            "otp_expired" -> return "验证码已过期或已被使用，请重新获取"
            "invalid_otp", "invalid_token" -> return "验证码不正确，请核对后重试"
            "over_email_send_rate_limit", "over_request_rate_limit" ->
                return "发送太频繁了，请稍后再试（验证码有发送频率限制）"
            "email_address_invalid" -> return "邮箱地址无效，请检查后重试"
            "email_not_confirmed" -> return "邮箱尚未验证，请先完成邮箱验证"
            "signup_disabled" -> return "该邮箱尚未注册，当前项目也不允许新注册"
            "email_provider_disabled" -> return "当前项目没有开启邮箱登录"
        }

        when (flag) {
            "42501" -> return "没有权限执行此操作，请确认你是该日记本的成员"
            "23505" -> return "内容已存在，重复提交已被忽略"
            "23514" -> return "内容不符合要求，可能为空或超出长度限制"
            "23503" -> return "关联数据不存在，请刷新后重试"
        }

        val reason = description.ifEmpty { message }.ifEmpty { error }
        if (reason.isNotEmpty()) {
            val lower = reason.lowercase()
            when {
                lower.contains("rate limit") || lower.contains("too many") || lower.contains("resourceexhausted") ->
                    return "发送太频繁了，请稍后再试（验证码有发送频率限制）"
                lower.contains("expired") || (lower.contains("otp") && lower.contains("invalid")) ->
                    return "验证码已过期或已被使用，请重新获取"
                lower.contains("invalid") && (lower.contains("token") || lower.contains("credential")) ->
                    return "验证码不正确，请核对后重试"
                lower.contains("email address") && lower.contains("invalid") ->
                    return "邮箱地址无效，请检查后重试"
                lower.contains("sending") && lower.contains("email") ->
                    return "验证码邮件发送失败，请稍后重试"
            }
            val clean = reason.replace(Regex("%!\\(EXTRA.*"), "").trim().take(140)
            return if (code in 200..299) clean else clean + "（HTTP " + code + "）"
        }

        val text = description + " " + message + " " + flag + " " + errorCode
        return when {
            text.contains("NOT_ENTRY_CREATOR") -> "只能删除自己创建的日记"
            text.contains("ENTRY_NOT_FOUND") -> "这篇日记不存在，可能已被其他成员删除"
            text.contains("NOT_AUTHED") -> "登录已过期，请重新登录"
            text.contains("INVALID_INVITE_CODE") -> "邀请码无效，请向创建者确认后重试"
            text.contains("CLAIM_TARGET_NOT_FOUND") -> "这个旧身份已经被认领或不存在，请刷新候选后再试"
            text.contains("CLAIM_TARGET_REQUIRED") -> "没有选中要认领的旧身份"
            text.contains("CLAIM_SELF") -> "当前账号已经是这个身份，不需要重复认领"
            code == 401 -> "登录已过期，请重新登录"
            code == 403 -> "没有权限执行此操作"
            code == 404 -> "接口不存在，请确认服务已部署"
            else -> "请求失败（HTTP " + code + "）"
        }
    }
}
