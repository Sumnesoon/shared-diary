package com.ShareDiary.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.os.SystemClock
import androidx.compose.runtime.*
import com.ShareDiary.BuildConfig
import com.ShareDiary.data.Config
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class ReleaseUpdates(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val network = context.getSystemService(ConnectivityManager::class.java)
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private var pending: Deferred<Result<VerifiedRelease>>? = null
    var checking by mutableStateOf(false)
        private set
    var automatic by mutableStateOf(prefs.getBoolean("auto", true))
        private set
    var lastCheck by mutableLongStateOf(prefs.getLong("checked", 0L))
        private set
    var lastSuccess by mutableLongStateOf(prefs.getLong("success", 0L))
        private set
    var message by mutableStateOf(prefs.getString("lastError", "").orEmpty())
        private set
    var latest by mutableStateOf(prefs.getString("latest", "").orEmpty())
        private set
    var prompt by mutableStateOf(false)
    var about by mutableStateOf(false)
    /** 自动检查最多 6 小时一次；失败不重试，避免把 GitHub 的 60 次/小时配额打满。 */
    private val autoIntervalMs = 6L * 60 * 60 * 1000

    private var cooldownUntil = SystemClock.elapsedRealtime() +
        restoredUpdateCooldown(lastCheck, System.currentTimeMillis())
    var cooldownSeconds by mutableIntStateOf(updateCooldownSeconds(remainingCooldown()))
        private set
    private var cooldownTicker: Job? = null

    init { refreshCooldown() }

    private fun remainingCooldown() = (cooldownUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0L)

    private fun refreshCooldown() {
        cooldownTicker?.cancel()
        cooldownSeconds = updateCooldownSeconds(remainingCooldown())
        if (cooldownSeconds > 0) cooldownTicker = scope.launch {
            while (isActive) {
                val remaining = remainingCooldown()
                cooldownSeconds = updateCooldownSeconds(remaining)
                if (remaining == 0L) break
                delay(minOf(1000L, remaining))
            }
        }
    }

    private fun etagKey(url: String) = "etag:$url"
    private fun bodyKey(url: String) = "body:$url"
    fun enable(value: Boolean) {
        automatic = value
        if (!value) prompt = false
        prefs.edit().putBoolean("auto", value).apply()
    }
    private fun online() = network.getNetworkCapabilities(network.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    private fun read(url: String, db: Boolean, allowMissing: Boolean): String? {
        val source = if (db) "Supabase" else "GitHub"
        val builder = Request.Builder().url(url).header("User-Agent", "SharedDiary-Android/" + BuildConfig.VERSION_NAME)
        if (db) {
            builder.header("apikey", Config.PUBLISHABLE_KEY)
        } else {
            builder.header("Accept", "application/vnd.github+json")
            // 条件请求：304 不计入 GitHub 配额，重复检查几乎零消耗。
            prefs.getString(etagKey(url), "").orEmpty().takeIf { it.isNotBlank() }?.let {
                builder.header("If-None-Match", it)
            }
        }
        try {
            client.newCall(builder.build()).execute().use { response ->
                Log.i("ReleaseUpdates", "$source HTTP ${response.code}")
                if (!db && response.code == 304) {
                    return prefs.getString(bodyKey(url), null)
                        ?: throw ReleaseFailure("版本缓存已失效，请稍后重试。")
                }
                if (response.code == 404 && allowMissing) return null
                if (!response.isSuccessful) throw ReleaseFailure(httpFailure(source, response.code,
                    response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null))
                val body = response.body?.string() ?: throw ReleaseFailure("版本数据异常，请稍后重试。")
                if (!db) {
                    response.header("ETag")?.takeIf { it.isNotBlank() }?.let { etag ->
                        prefs.edit().putString(etagKey(url), etag).putString(bodyKey(url), body).apply()
                    }
                }
                return body
            }
        } catch (e: IOException) {
            // Keep stack frames and transport type without logging request headers or response bodies.
            throw ReleaseFailure("暂时无法连接${source}，请稍后重试。", e)
        }
    }

    private fun query(): VerifiedRelease {
        if (!online()) throw ReleaseFailure("网络连接异常，请稍后重试。")
        return lookupRelease(Config.REST_BASE, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, ::read)
    }

    // All callers enter on Main. A page leaving composition cancels its wait only.
    suspend fun checkRelease(): VerifiedRelease {
        pending?.let { return it.await().getOrThrow() }
        if (remainingCooldown() > 0L) throw ReleaseFailure("请等待检查更新冷却结束。")
        // Reserve the request slot before any suspension, for both manual and automatic checks.
        cooldownUntil = SystemClock.elapsedRealtime() + UPDATE_COOLDOWN_MS
        lastCheck = System.currentTimeMillis()
        prefs.edit().putLong("checked", lastCheck).apply()
        refreshCooldown()
        checking = true
        message = ""
        val task = scope.async(start = CoroutineStart.LAZY) {
            try {
                val result = withContext(Dispatchers.IO) { query() }
                if (!result.newer) prompt = false
                latest = result.name
                lastSuccess = System.currentTimeMillis()
                message = if (result.verified) "" else "GitHub 暂时无法校验，已按版本库信息显示最新版本。"
                val editor = prefs.edit().putString("latest", latest).putLong("success", lastSuccess)
                if (result.verified) editor.remove("lastError") else editor.putString("lastError", message)
                editor.apply()
                Result.success(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val failure = when (e) {
                    is ReleaseFailure -> e
                    is IllegalStateException -> ReleaseFailure("GitHub 与版本数据库尚未同步。", e)
                    else -> ReleaseFailure("版本数据异常，请稍后重试。", e)
                }
                message = failure.message.orEmpty()
                prefs.edit().putString("lastError", message).apply()
                val detail = failure.cause ?: failure
                Log.w("ReleaseUpdates", message + " " + detail.javaClass.name + "\n" + detail.stackTrace.joinToString("\n"))
                Result.failure(failure)
            } finally { checking = false; pending = null }
        }
        pending = task
        return task.await().getOrThrow()
    }

    fun onDisconnected() {
        // 断网不再重置节流：重连后仍按「距上次检查满 6 小时」才自动检查。
    }

    suspend fun onConnected() {
        if (!automatic || !online()) return
        if (System.currentTimeMillis() - lastCheck < autoIntervalMs) return
        try {
            val result = checkRelease()
            if (automatic && result.newer && prefs.getInt("prompted", 0) != result.code) {
                prompt = true
                prefs.edit().putInt("prompted", result.code).apply()
            }
        } catch (_: ReleaseFailure) { /* checkRelease has recorded the failure. */ }
    }
}

internal val LocalUpdates = staticCompositionLocalOf<ReleaseUpdates> { error("Missing update manager") }
