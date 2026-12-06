package com.ShareDiary.data

import android.util.Log
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 抗干扰 DNS（第三版）。
 *
 * 手机网络访问 `*.supabase.co` 会被**间歇性**打断，表现为两种错误交替出现：
 *   - `Unable to resolve host`：运营商 DNS 对该域名不给答案（DNS 层干扰）
 *   - `Connection reset`：拿到 IP 后 TLS 握手被 RST（连接层干扰）
 * 两者都时好时坏（同一台手机同一张卡，前几分钟能通、后几分钟不通）。
 *
 * 解析顺序（命中即返回）：
 *   1. 内存缓存（5 分钟）
 *   2. 系统解析器
 *   3. **DoH 用 IP 直连**（https://223.5.5.5/resolve）——不依赖任何域名解析，
 *      这是上一版失败的原因：DoH 端点写成域名后，DNS 一坏兜底跟着坏
 *   4. DoH 用域名（dns.alidns.com / doh.pub）——IP 端点被限时作补充
 *   5. **静态 IP 兜底**（已知的 Cloudflare anycast 地址）——DNS 全废时的最后手段
 *
 * 只返回 IP，不改 SNI、不改证书校验：TLS 仍按原域名握手。
 */
object ResilientDns : Dns {

    private const val TAG = "ResilientDns"
    private const val TTL_MS = 5 * 60 * 1000L
    private const val STATIC_TTL_MS = 10 * 60 * 1000L

    private data class CacheEntry(val addrs: List<InetAddress>, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    /** 客户端内置的 DoH 端点：IP 直连优先，域名作补充。 */
    private val dohEndpoints = listOf(
        "https://223.5.5.5/resolve?type=A&name=",        // 阿里 DoH，IP 直连（证书含 IP SAN）
        "https://dns.alidns.com/resolve?type=A&name=",
        "https://doh.pub/dns-query?type=A&name=",
    )

    /**
     * 静态 IP 兜底：只给业务必须的域名准备。
     * Cloudflare anycast 地址相对稳定，但**不是永久不变**；因此只在 DNS 与 DoH 全失败时用，
     * 且缓存 10 分钟就会重试正常解析路径。
     */
    private val staticFallback = mapOf(
        "xrndgpsennircrpunzit.supabase.co" to listOf("104.18.38.10", "172.64.149.246"),
    )

    override fun lookup(hostname: String): List<InetAddress> {
        val cached = cache[hostname]
        if (cached != null && cached.expiresAt > System.currentTimeMillis()) return cached.addrs

        val fromSystem = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull()
        if (!fromSystem.isNullOrEmpty()) {
            remember(hostname, fromSystem, TTL_MS)
            return fromSystem
        }

        for (endpoint in dohEndpoints) {
            val ips = runCatching { queryDoh(endpoint, hostname) }.getOrNull()
            if (ips.isNullOrEmpty()) continue
            val addrs = ips.mapNotNull { ip -> runCatching { InetAddress.getByName(ip) }.getOrNull() }
            if (addrs.isNotEmpty()) {
                Log.i(TAG, "系统 DNS 失败，DoH(${endpoint.substringAfter("//").substringBefore("/")}) 解析 $hostname -> ${addrs.joinToString()}")
                remember(hostname, addrs, TTL_MS)
                return addrs
            }
        }

        val fallback = staticFallback[hostname]
        if (!fallback.isNullOrEmpty()) {
            val addrs = fallback.mapNotNull { ip -> runCatching { InetAddress.getByName(ip) }.getOrNull() }
            if (addrs.isNotEmpty()) {
                Log.w(TAG, "DNS 与 DoH 均失败，使用内置 IP $hostname -> ${addrs.joinToString()}")
                remember(hostname, addrs, STATIC_TTL_MS)
                return addrs
            }
        }

        return Dns.SYSTEM.lookup(hostname)
    }

    private fun remember(hostname: String, addrs: List<InetAddress>, ttlMs: Long) {
        cache[hostname] = CacheEntry(addrs, System.currentTimeMillis() + ttlMs)
    }

    /** 查询 DoH 的 JSON 接口，只取 A 记录。 */
    private fun queryDoh(endpoint: String, hostname: String): List<String> {
        val encoded = URLEncoder.encode(hostname, "UTF-8")
        val request = Request.Builder()
            .url(endpoint + encoded)
            .header("Accept", "application/dns-json")
            .build()
        dohClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val text = response.body?.string().orEmpty()
            if (text.isBlank()) return emptyList()
            val answers = runCatching { JSONObject(text).optJSONArray("Answer") }.getOrNull()
                ?: return emptyList()
            val result = ArrayList<String>(answers.length())
            for (i in 0 until answers.length()) {
                val answer = answers.optJSONObject(i) ?: continue
                if (answer.optInt("type") != 1) continue
                val data = answer.optString("data")
                if (data.isNotEmpty()) result.add(data)
            }
            return result
        }
    }

    /** 清空缓存，供重试时强制重新解析（可能换到另一个边缘 IP）。 */
    fun clear() = cache.clear()
}
