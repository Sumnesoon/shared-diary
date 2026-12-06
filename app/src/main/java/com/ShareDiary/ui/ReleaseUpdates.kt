package com.ShareDiary.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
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
    var automatic by mutableStateOf(prefs.getBoolean("auto", false))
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
    private var lastAuto = -60000L
    fun enable(value: Boolean) {
        automatic = value
        if (!value) prompt = false
        prefs.edit().putBoolean("auto", value).apply()
    }
    private fun online() = network.getNetworkCapabilities(network.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    private fun read(url: String, db: Boolean, allowMissing: Boolean): String? {
        val source = if (db) "Supabase" else "GitHub"
        val request = Request.Builder().url(url).header("User-Agent", "SharedDiary-Android/" + BuildConfig.VERSION_NAME)
        if (db) request.header("apikey", Config.PUBLISHABLE_KEY)
        else request.header("Accept", "application/vnd.github+json")
        try {
            client.newCall(request.build()).execute().use { response ->
                Log.i("ReleaseUpdates", "$source HTTP ${response.code}")
                if (response.code == 404 && allowMissing) return null
                if (!response.isSuccessful) throw ReleaseFailure(httpFailure(source, response.code,
                    response.header("X-RateLimit-Remaining") == "0" || response.header("Retry-After") != null))
                return response.body?.string() ?: throw ReleaseFailure("版本数据异常，请稍后重试。")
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
        val task = scope.async(start = CoroutineStart.LAZY) {
            checking = true
            lastCheck = System.currentTimeMillis()
            prefs.edit().putLong("checked", lastCheck).apply()
            message = ""
            try {
                val result = withContext(Dispatchers.IO) { query() }
                if (!result.newer) prompt = false
                latest = result.name
                lastSuccess = System.currentTimeMillis()
                prefs.edit().putString("latest", latest).putLong("success", lastSuccess).remove("lastError").apply()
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
        if (!online()) lastAuto = -60000L
    }

    suspend fun onConnected() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!automatic || !online() || now - lastAuto < 60000) return
        lastAuto = now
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
