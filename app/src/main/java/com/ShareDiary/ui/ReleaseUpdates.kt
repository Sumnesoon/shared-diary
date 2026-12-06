package com.ShareDiary.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.compose.runtime.*
import com.ShareDiary.BuildConfig
import com.ShareDiary.data.Config
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal class ReleaseUpdates(context: Context) {
    private val prefs = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val network = context.getSystemService(ConnectivityManager::class.java)
    private val client = OkHttpClient()
    private val mutex = Mutex()
    var automatic by mutableStateOf(prefs.getBoolean("auto", false))
        private set
    var lastCheck by mutableLongStateOf(prefs.getLong("checked", 0L))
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
    fun online() = network.getNetworkCapabilities(network.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    private fun read(url: String, supabase: Boolean = false): String {
        val request = Request.Builder().url(url).apply { if (supabase) header("apikey", Config.PUBLISHABLE_KEY) }.build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP " + response.code }
            requireNotNull(response.body).string()
        }
    }
    suspend fun checkRelease(): VerifiedRelease = mutex.withLock {
        try {
            check(online())
            val release = withContext(Dispatchers.IO) {
                val db = JSONArray(read(Config.REST_BASE + "/app_releases?platform=eq.android&select=version_name,version_code,release_url,changelog,published_at&order=version_code.desc&limit=1", true)).getJSONObject(0)
                val gh = JSONObject(read("https://api.github.com/repos/Sumnesoon/shared-diary/releases/latest"))
                val name = db.getString("version_name")
                val code = db.getInt("version_code")
                val assets = gh.getJSONArray("assets")
                verifyRelease(name, code, db.getString("release_url"), db.getString("changelog"), db.getString("published_at"),
                    gh.getString("tag_name"), gh.getString("html_url"), gh.getString("body"), gh.getString("published_at"),
                    !gh.getBoolean("draft") && !gh.getBoolean("prerelease"),
                    (0 until assets.length()).map { assets.getJSONObject(it).getString("browser_download_url") },
                    BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
            }
            latest = release.name
            prefs.edit().putString("latest", latest).apply()
            release
        } finally {
            lastCheck = System.currentTimeMillis()
            prefs.edit().putLong("checked", lastCheck).apply()
        }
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
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { Log.w("ReleaseUpdates", "Automatic version check failed", e) }
    }
}

internal val LocalUpdates = staticCompositionLocalOf<ReleaseUpdates> { error("Missing update manager") }
