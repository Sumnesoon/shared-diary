package com.ShareDiary.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** 旧库探测结果。402 / DATABASE_RESOURCE_ISOLATED 不是网络故障，而是数据面被资源隔离。 */
data class LegacyStatus(
    val ok: Boolean,
    val http: Int,
    val code: String,
    val message: String
) {
    val blockedByIsolation: Boolean get() = code == "DATABASE_RESOURCE_ISOLATED" || http == 402
}

data class LegacyOtpStart(val verificationId: String, val isExistingUser: Boolean)
data class LegacySession(val accessToken: String, val uid: String, val email: String)

/** 合并后的迁移包 + 可直接粘贴到 Supabase SQL Editor 的恢复脚本。 */
data class LegacyBundle(
    val dumpJson: String,
    val sql: String,
    val counts: Map<String, Int>,
    val warnings: List<String>,
    val emailCount: Int,
    val mode: String = "restore",
    val mergeBatch: String = ""
)

/**
 * 旧 workbuddy / 腾讯云迁移客户端。
 *
 * 它只服务大厅里的“旧数据迁移”，与当前 Supabase 的 CloudApi 完全分开：
 *   - 发码/验码走旧 /.cloud/auth/v1
 *   - 数据走旧 /.cloud/database/rest
 *   - access token 只留在本次对话框内存，不写 SessionStore
 *
 * 恢复脚本选择保留原始 id 并要求目标库为空：
 * 主键由 GENERATED ALWAYS AS IDENTITY 管理，REST 无法插入指定 id；SQL 的
 * OVERRIDING SYSTEM VALUE 才能保留外键关系。若允许导入非空库，主键冲突时
 * 要么覆盖现有数据，要么留下引用错行，两者都不能接受的“成功”。
 */
class LegacyMigrationApi {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun probe(): LegacyStatus = withContext(Dispatchers.IO) {
        val url = "${Config.LEGACY_ENDPOINT}${Config.LEGACY_REST}/rooms?select=id&limit=1"
        val request = Request.Builder().url(url)
            .header("x-wb-webapp-access-key", Config.LEGACY_PUBLISHABLE_KEY)
            .header("Accept", "application/json")
            .get()
            .build()
        try {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val body = runCatching { JSONObject(text) }.getOrNull()
                LegacyStatus(
                    ok = resp.isSuccessful,
                    http = resp.code,
                    code = body?.optString("code", "").orEmpty(),
                    message = body?.optString("message", "")
                        .orEmpty()
                        .ifEmpty { body?.optString("error_description", "").orEmpty() }
                        .ifEmpty { text.take(220) }
                )
            }
        } catch (e: Throwable) {
            LegacyStatus(false, 0, "NETWORK", e.message ?: "网络请求失败")
        }
    }

    suspend fun sendCode(email: String): LegacyOtpStart = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("email", email)
            .put("usage", "email")
            .put("target", "ANY")
        val data = legacyRequest("POST", "${Config.LEGACY_AUTH}/verification", body.toString(), null, "发送旧库验证码")
        val id = data.optString("verification_id", "")
        if (id.isEmpty()) throw ApiException("旧库没有返回 verification_id")
        LegacyOtpStart(id, data.optBoolean("is_user", false))
    }

    suspend fun verifyAndSignIn(
        email: String,
        code: String,
        verificationId: String,
        isExistingUser: Boolean
    ): LegacySession = withContext(Dispatchers.IO) {
        if (!isExistingUser) throw ApiException("这个邮箱在旧库中不是已注册成员，无法导出历史数据")
        val verified = legacyRequest(
            "POST",
            "${Config.LEGACY_AUTH}/verification/verify",
            JSONObject()
                .put("verification_id", verificationId)
                .put("verification_code", code)
                .toString(),
            null,
            "验证旧库验证码"
        )
        val verificationToken = verified.optString("verification_token", "")
        if (verificationToken.isEmpty()) throw ApiException("旧库没有返回 verification_token")
        val signed = legacyRequest(
            "POST",
            "${Config.LEGACY_AUTH}/signin",
            JSONObject()
                .put("username", email)
                .put("verification_token", verificationToken)
                .toString(),
            null,
            "登录旧库"
        )
        val access = signed.optString("access_token", "")
        if (access.isEmpty()) throw ApiException("旧库没有返回 access_token")
        val claims = decodeJwt(access)
        val uid = claims.optString("sub", "")
        val tokenEmail = claims.optString("email", email).lowercase()
        LegacySession(access, uid, tokenEmail)
    }

    /**
     * 按表分页导出。PostgREST 必须带稳定排序，否则 offset 翻页会漏行或重行。
     * onProgress 从 IO 线程回调；调用方自行切回主线程。
     */
    suspend fun exportAll(
        session: LegacySession,
        onProgress: (String) -> Unit
    ): JSONObject = withContext(Dispatchers.IO) {
        val tables = JSONObject()
        val counts = JSONObject()
        for (table in TABLES) {
            val rows = JSONArray()
            var offset = 0
            while (true) {
                val path = "${Config.LEGACY_REST}/${table.name}?select=*&order=${table.pk}.asc&limit=$PAGE&offset=$offset"
                val page = legacyRequest("GET", path, null, session.accessToken, "读取 ${table.label}")
                if (page.length() == 0) break
                // exportAll 的 GET 分页返回值是数组；legacyRequest 统一包成 {data:...}
                val array = page.optJSONArray("data") ?: JSONArray()
                for (i in 0 until array.length()) rows.put(array.getJSONObject(i))
                onProgress("${table.label}：已读取 ${rows.length()} 行")
                if (array.length() < PAGE) break
                offset += PAGE
            }
            tables.put(table.name, rows)
            counts.put(table.name, rows.length())
        }
        JSONObject()
            .put("meta", JSONObject()
                .put("profile", "wb")
                .put("endpoint", Config.LEGACY_ENDPOINT)
                .put("exportedAt", nowIso())
                .put("tables", JSONArray(TABLES.map { it.name }))
                .put("counts", counts)
                .put("schemaVersion", 1)
                .put("target", "supabase"))
            .put("users", JSONArray().apply {
                if (session.email.isNotEmpty() && session.uid.isNotEmpty()) {
                    put(JSONObject().put("email", session.email).put("uid", session.uid))
                }
            })
            .put("tables", tables)
    }

    private fun legacyRequest(
        method: String,
        path: String,
        body: String?,
        token: String?,
        label: String
    ): JSONObject {
        val request = Request.Builder()
            .url("${Config.LEGACY_ENDPOINT}$path")
            .header("x-wb-webapp-access-key", Config.LEGACY_PUBLISHABLE_KEY)
            .header("Accept", "application/json")
            .apply { if (!token.isNullOrEmpty()) header("Authorization", "Bearer $token") }
            .method(method, if (body != null) body.toRequestBody(jsonMedia) else null)
            .build()
        try {
            client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val error = runCatching { JSONObject(text) }.getOrNull()
                    val flag = error?.optString("code", "").orEmpty()
                    val msg = error?.optString("message", "")
                        .orEmpty()
                        .ifEmpty { error?.optString("error_description", "").orEmpty() }
                        .ifEmpty { error?.optString("error", "").orEmpty() }
                        .ifEmpty { text.take(220) }
                    if (resp.code == 402 || flag == "DATABASE_RESOURCE_ISOLATED") {
                        throw ApiException("旧库被资源隔离（HTTP 402）：数据仍在，但当前不可读取；服务恢复后可重试。", 402)
                    }
                    throw ApiException("$label 失败：HTTP ${resp.code} $msg".take(220), resp.code)
                }
                val parsed = if (text.isBlank()) JSONObject() else runCatching { JSONObject(text) }.getOrNull()
                if (parsed != null) return parsed
                val array = runCatching { JSONArray(text) }.getOrNull()
                    ?: throw ApiException("$label 返回格式无法识别")
                return JSONObject().put("data", array)
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Throwable) {
            throw ApiException("$label 网络请求失败：${e.message ?: "请检查网络"}")
        }
    }

    private fun decodeJwt(token: String): JSONObject {
        return runCatching {
            val part = token.split('.').getOrNull(1) ?: return JSONObject()
            val bytes = Base64.decode(part, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            JSONObject(String(bytes, Charsets.UTF_8))
        }.getOrDefault(JSONObject())
    }

    companion object {
        private const val PAGE = 500

        private data class TableSpec(val name: String, val pk: String, val label: String)

        private val TABLES = listOf(
            TableSpec("rooms", "id", "日记本"),
            TableSpec("members", "id", "成员关系"),
            TableSpec("entries", "id", "日记篇目"),
            TableSpec("blocks", "id", "正文段落"),
            TableSpec("history", "id", "修改历史"),
            TableSpec("annotations", "id", "批注与评论"),
            TableSpec("reminders", "owner_id", "提醒设置")
        )

        private val ORDER = TABLES.map { it.name }

        private val COLUMNS = mapOf(
            "rooms" to listOf("id", "title", "invite_code", "creator_id", "created_at"),
            "members" to listOf("id", "room_id", "owner_id", "nickname", "role", "joined_at", "last_seen", "is_legacy"),
            "entries" to listOf("id", "room_id", "diary_date", "title", "created_by", "created_name",
                "created_at", "updated_at", "updated_name", "is_backfill"),
            "blocks" to listOf("id", "entry_id", "room_id", "position", "content", "marks",
                "author_id", "author_name", "editor_name", "version", "client_token", "created_at", "updated_at"),
            "history" to listOf("id", "room_id", "entry_id", "block_id", "op", "before_content", "after_content",
                "actor_id", "actor_name", "created_at"),
            "annotations" to listOf("id", "room_id", "entry_id", "block_id", "start_offset", "end_offset",
                "quote", "kind", "content", "color", "actor_id", "actor_name", "client_token", "created_at"),
            "reminders" to listOf("owner_id", "remind_time", "enabled", "wx_bind_code", "wx_openid",
                "wx_bound_at", "last_sent_on", "updated_at")
        )

        private val IDENTITY = setOf("rooms", "members", "entries", "blocks", "history", "annotations")
        private val JSON_COLUMNS = setOf("marks")

        private fun nowIso(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date())
        }

        /** 目标库 NOT NULL 约束的兜底：仅补旧数据缺失的字段，不覆盖已有值。 */
        private fun normalizeRow(table: String, row: JSONObject): JSONObject {
            val out = JSONObject(row.toString())
            val now = nowIso()
            fun missing(key: String) = !out.has(key) || out.isNull(key)
            when (table) {
                "rooms" -> if (missing("created_at")) out.put("created_at", now)
                "members" -> {
                    out.put("is_legacy", true)
                    if (missing("joined_at")) out.put("joined_at", now)
                    if (missing("last_seen")) out.put("last_seen", out.optString("joined_at", now))
                    if (missing("role")) out.put("role", "member")
                    if (missing("nickname")) out.put("nickname", "旧成员")
                }
                "entries" -> {
                    if (missing("created_at")) out.put("created_at", out.optString("updated_at", now))
                    if (missing("updated_at")) out.put("updated_at", out.optString("created_at", now))
                    if (missing("created_name")) out.put("created_name", "旧成员")
                    if (missing("is_backfill")) out.put("is_backfill", false)
                }
                "blocks" -> {
                    if (missing("created_at")) out.put("created_at", out.optString("updated_at", now))
                    if (missing("updated_at")) out.put("updated_at", out.optString("created_at", now))
                    if (missing("author_name")) out.put("author_name", "旧成员")
                }
                "history" -> {
                    if (missing("created_at")) out.put("created_at", now)
                    if (missing("actor_name")) out.put("actor_name", "旧成员")
                }
                "annotations" -> {
                    if (missing("created_at")) out.put("created_at", now)
                    if (missing("actor_name")) out.put("actor_name", "旧成员")
                }
                "reminders" -> {
                    if (missing("remind_time")) out.put("remind_time", "21:00")
                    if (missing("enabled")) out.put("enabled", false)
                    if (missing("updated_at")) out.put("updated_at", now)
                }
            }
            return out
        }

        /** 离线合并 + 生成恢复 SQL。只处理已导出的 JSON，不访问网络。 */
        fun buildBundle(
            dumps: List<JSONObject>,
            targetRoomId: Long? = null,
            sourceRoomId: Long? = null,
            targetRoomTitle: String = ""
        ): LegacyBundle {
            if (dumps.isEmpty()) throw ApiException("还没有载入迁移包")
            val merged = LinkedHashMap<String, MutableMap<String, JSONObject>>()
            val emailUid = LinkedHashMap<String, String>()
            val warnings = mutableListOf<String>()

            for ((index, dump) in dumps.withIndex()) {
                val tables = dump.optJSONObject("tables")
                    ?: throw ApiException("第 ${index + 1} 份迁移包没有 tables 字段")
                val users = dump.optJSONArray("users") ?: JSONArray()
                for (i in 0 until users.length()) {
                    val u = users.optJSONObject(i) ?: continue
                    val email = u.optString("email", "").trim().lowercase()
                    val uid = u.optString("uid", "").trim()
                    if (email.isEmpty() || uid.isEmpty()) continue
                    val prev = emailUid[email]
                    if (prev != null && prev != uid) {
                        warnings += "邮箱 $email 对应两个旧身份（$prev / $uid），保留先出现的一条"
                    } else if (prev == null) {
                        emailUid[email] = uid
                    }
                }
                for (table in ORDER) {
                    val rows = tables.optJSONArray(table) ?: continue
                    val bucket = merged.getOrPut(table) { LinkedHashMap() }
                    val pk = if (table == "reminders") "owner_id" else "id"
                    for (i in 0 until rows.length()) {
                        val row = rows.optJSONObject(i) ?: continue
                        val key = row.optString(pk, "")
                        if (key.isEmpty() || key == "null") {
                            warnings += "$table 有一行缺少主键 $pk，已跳过"
                            continue
                        }
                        if (!bucket.containsKey(key)) {
                            bucket[key] = JSONObject(row.toString())
                        }
                    }
                }
                val unknown = tables.keys()
                while (unknown.hasNext()) {
                    val table = unknown.next()
                    if (table !in ORDER) warnings += "跳过未知表 $table"
                }
            }

            val mergedTables = JSONObject()
            val counts = linkedMapOf<String, Int>()
            for (table in ORDER) {
                val bucket = merged[table] ?: LinkedHashMap()
                val pk = if (table == "reminders") "owner_id" else "id"
                val sorted = bucket.values.sortedWith { a, b ->
                    val av = a.opt(pk)
                    val bv = b.opt(pk)
                    if (av is Number && bv is Number) av.toDouble().compareTo(bv.toDouble())
                    else av?.toString().orEmpty().compareTo(bv?.toString().orEmpty())
                }
                val arr = JSONArray()
                for (row in sorted) {
                    arr.put(normalizeRow(table, row))
                }
                mergedTables.put(table, arr)
                counts[table] = sorted.size
            }

            val usersJson = JSONArray()
            for ((email, uid) in emailUid) {
                usersJson.put(JSONObject().put("email", email).put("uid", uid))
            }
            val meta = JSONObject()
                .put("schemaVersion", 1)
                .put("target", "supabase")
                .put("exportedAt", nowIso())
                .put("tables", JSONArray(ORDER))
                .put("counts", JSONObject().apply { counts.forEach { (k, v) -> put(k, v) } })
            val dumpJson = JSONObject()
                .put("meta", meta)
                .put("users", usersJson)
                .put("tables", mergedTables)

            if (targetRoomId != null) {
                val merge = buildMergeSql(
                    mergedTables, emailUid, warnings, targetRoomId, sourceRoomId, targetRoomTitle
                )
                return LegacyBundle(
                    dumpJson.toString(1), merge.sql, merge.counts, merge.warnings, emailUid.size,
                    mode = "merge", mergeBatch = merge.batch
                )
            }

            if (emailUid.isEmpty()) warnings += "迁移包没有 users 邮箱映射；导入后成员仍需手动认领旧身份"
            val out = StringBuilder()
            val sqlWarnings = mutableListOf<String>()
            out.append("-- 共同日记：workbuddy / 腾讯云旧库 → Supabase 恢复脚本\n")
            out.append("-- 生成时间：${nowIso()}\n")
            out.append("-- 生成器：共同日记 Android · 旧数据迁移\n--\n")
            out.append("-- 执行方式：Supabase Dashboard → SQL Editor → 整段粘贴 → Run\n")
            out.append("-- 特性：保留原始 id（OVERRIDING SYSTEM VALUE）、外键原样、末尾重置 identity、单事务\n")
            out.append("-- 安全：目标库必须为空；只要 7 张表中存在任何一行就整体中止，不覆盖现有数据。\n\n")
            out.append("BEGIN;\nSET LOCAL lock_timeout = '15s';\n\n")
            out.append("-- ---- 目标库结构补齐（幂等；兼容未执行完整增量的库） ----\n")
            out.append("ALTER TABLE IF EXISTS public.members ADD COLUMN IF NOT EXISTS is_legacy BOOLEAN NOT NULL DEFAULT false;\n")
            out.append("ALTER TABLE IF EXISTS public.entries ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT now();\n")
            out.append("ALTER TABLE IF EXISTS public.entries ADD COLUMN IF NOT EXISTS is_backfill BOOLEAN NOT NULL DEFAULT false;\n")
            out.append("ALTER TABLE IF EXISTS public.blocks ADD COLUMN IF NOT EXISTS marks JSONB;\n")
            out.append("ALTER TABLE IF EXISTS public.reminders ADD COLUMN IF NOT EXISTS wx_bind_code TEXT;\n")
            out.append("ALTER TABLE IF EXISTS public.reminders ADD COLUMN IF NOT EXISTS wx_openid TEXT;\n")
            out.append("ALTER TABLE IF EXISTS public.reminders ADD COLUMN IF NOT EXISTS wx_bound_at TIMESTAMPTZ;\n\n")
            out.append("-- ---- 空库保护 ----\nDO $$\nBEGIN\n")
            out.append("  IF EXISTS (SELECT 1 FROM public.rooms LIMIT 1)\n")
            out.append("     OR EXISTS (SELECT 1 FROM public.members LIMIT 1)\n")
            out.append("     OR EXISTS (SELECT 1 FROM public.entries LIMIT 1)\n")
            out.append("     OR EXISTS (SELECT 1 FROM public.blocks LIMIT 1)\n")
            out.append("     OR EXISTS (SELECT 1 FROM public.history LIMIT 1)\n")
            out.append("     OR EXISTS (SELECT 1 FROM public.annotations LIMIT 1)\n")
            out.append("     OR EXISTS (SELECT 1 FROM public.reminders LIMIT 1) THEN\n")
            out.append("    RAISE EXCEPTION '目标库已有数据，已中止迁移；请先备份并确认目标库为空，避免主键冲突或覆盖。';\n")
            out.append("  END IF;\nEND $$;\n\n")

            if (emailUid.isNotEmpty()) {
                out.append("-- 邮箱 → 旧身份对照（${emailUid.size} 条，登录后自动认领）\nDO $$\nBEGIN\n")
                out.append("  IF to_regclass('public.legacy_emails') IS NOT NULL THEN\n")
                out.append("    INSERT INTO public.legacy_emails (email, old_uid, note) VALUES\n")
                out.append(emailUid.entries.joinToString(",\n") { (email, uid) ->
                    "      (${sqlLiteral(email, "email")}, ${sqlLiteral(uid, "uid")}, '导出自动采集')"
                })
                out.append("\n    ON CONFLICT (email) DO UPDATE SET old_uid = EXCLUDED.old_uid\n")
                out.append("      WHERE public.legacy_emails.claimed_by IS NULL;\n")
                out.append("  ELSE\n    RAISE NOTICE 'legacy_emails 不存在：先执行 docs/AUTO-CLAIM.sql，本次跳过邮箱映射';\n")
                out.append("  END IF;\nEND $$;\n\n")
            }

            for (table in ORDER) {
                val rows = mergedTables.optJSONArray(table) ?: JSONArray()
                if (rows.length() == 0) continue
                val present = LinkedHashSet<String>()
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val keys = row.keys()
                    while (keys.hasNext()) present.add(keys.next())
                }
                val cols = COLUMNS[table].orEmpty().filter { it in present }.toMutableList()
                for (key in present) {
                    if (!cols.contains(key)) {
                        cols += key
                        sqlWarnings += "$table 出现规范列之外的字段 $key，已追加"
                    }
                }
                out.append("-- $table: ${rows.length()} 行\n")
                val overriding = if (table in IDENTITY) " OVERRIDING SYSTEM VALUE" else ""
                var start = 0
                while (start < rows.length()) {
                    val end = minOf(start + 200, rows.length())
                    val chunk = (start until end).joinToString(",\n  ") { idx ->
                        val row = rows.getJSONObject(idx)
                        "(" + cols.joinToString(", ") { col -> sqlLiteral(row.opt(col), col) } + ")"
                    }
                    out.append("INSERT INTO public.$table (${cols.joinToString(", ")})$overriding VALUES\n  $chunk;\n")
                    start = end
                }
                if (table in IDENTITY) {
                    out.append("SELECT setval(pg_get_serial_sequence('public.$table', 'id'), COALESCE((SELECT MAX(id) FROM public.$table), 1));\n")
                }
                out.append("\n")
            }
            out.append("COMMIT;\n")
            warnings += sqlWarnings
            return LegacyBundle(dumpJson.toString(1), out.toString(), counts, warnings, emailUid.size)
        }

        private data class MergeResult(
            val sql: String,
            val counts: Map<String, Int>,
            val warnings: List<String>,
            val batch: String
        )

        /**
         * 合并模式：只取一本旧日记本，把它的成员、篇目、段落、历史、批注重映射到目标日记本。
         * 旧 id 统一加高位批次偏移，保留外键；目标已有内容时追加，同一批只允许执行一次。
         */
        private fun buildMergeSql(
            mergedTables: JSONObject,
            emailUid: LinkedHashMap<String, String>,
            baseWarnings: List<String>,
            targetRoomId: Long,
            sourceRoomId: Long?,
            targetRoomTitle: String
        ): MergeResult {
            if (targetRoomId <= 0) throw ApiException("目标日记本 id 无效")
            val rooms = mergedTables.optJSONArray("rooms") ?: JSONArray()
            var source: JSONObject? = null
            val wanted = sourceRoomId
            if (wanted != null) {
                for (i in 0 until rooms.length()) {
                    val r = rooms.optJSONObject(i) ?: continue
                    if (r.optLong("id", 0) == wanted) { source = r; break }
                }
                if (source == null) throw ApiException("迁移包里没有旧日记本 #$wanted")
            } else if (rooms.length() == 1) {
                source = rooms.optJSONObject(0)
            } else if (rooms.length() > 1) {
                throw ApiException("迁移包里有多个旧日记本，请先选择要合并的那一本")
            }
            if (source == null) throw ApiException("迁移包里没有可合并的旧日记本")
            val srcId = source!!.optLong("id", 0)
            if (srcId <= 0) throw ApiException("旧日记本 id 无效")

            fun rowsFor(table: String): List<JSONObject> {
                val arr = mergedTables.optJSONArray(table) ?: return emptyList()
                val out = ArrayList<JSONObject>()
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    if (row.optLong("room_id", 0) == srcId) out.add(JSONObject(row.toString()))
                }
                return out
            }

            val members = rowsFor("members")
            val entries = rowsFor("entries")
            val blocks = rowsFor("blocks")
            val history = rowsFor("history")
            val annotations = rowsFor("annotations")

            val ids = { rows: List<JSONObject> -> rows.joinToString(",") { it.optLong("id", 0).toString() } }
            val seed = "{\"source\":\"$srcId\",\"target\":\"$targetRoomId\",\"entries\":[${ids(entries)}]," +
                "\"blocks\":[${ids(blocks)}],\"history\":[${ids(history)}],\"annotations\":[${ids(annotations)}]}"
            val hash = fnv1a(seed)
            val batch = String.format(Locale.US, "%08x", hash)
            val base = 1_000_000_000_000L + (hash % 1_000_000L) * 1_000_000L

            fun nextId(value: Long, label: String): Long {
                if (value <= 0) throw ApiException("$label 不是有效的正整数 id")
                return base + value
            }

            fun historyBlock(value: Any?): Any {
                if (value == null || value == JSONObject.NULL || value == "") return JSONObject.NULL
                val n = (value as? Number)?.toLong() ?: value.toString().toDoubleOrNull()?.toLong() ?: return JSONObject.NULL
                return when {
                    n == 0L -> 0L
                    n > 0L -> base + n
                    else -> n
                }
            }

            fun annotationBlock(value: Any?): Any {
                if (value == null || value == JSONObject.NULL || value == "") return JSONObject.NULL
                val n = (value as? Number)?.toLong() ?: value.toString().toDoubleOrNull()?.toLong() ?: return JSONObject.NULL
                return when {
                    n == 0L -> 0L
                    n > 0L -> base + n
                    else -> -(base + kotlin.math.abs(n))
                }
            }

            fun movedToken(row: JSONObject, oldId: Long): String {
                val token = row.optString("client_token", "")
                return "lm-$batch-${token.ifEmpty { oldId.toString() }}"
            }

            val mappedMembers = members.map {
                val row = JSONObject(it.toString())
                row.remove("id")
                row.put("room_id", targetRoomId)
                row.put("role", "member")
                row.put("is_legacy", true)
                row
            }
            val mappedEntries = entries.map {
                val row = JSONObject(it.toString())
                row.put("id", nextId(it.optLong("id", 0), "篇目"))
                row.put("room_id", targetRoomId)
                row
            }
            val mappedBlocks = blocks.map {
                val row = JSONObject(it.toString())
                val oldId = it.optLong("id", 0)
                row.put("id", nextId(oldId, "段落"))
                row.put("entry_id", nextId(it.optLong("entry_id", 0), "段落所属篇目"))
                row.put("room_id", targetRoomId)
                row.put("client_token", movedToken(it, oldId))
                row
            }
            val mappedHistory = history.map {
                val row = JSONObject(it.toString())
                row.put("id", nextId(it.optLong("id", 0), "历史"))
                row.put("room_id", targetRoomId)
                row.put("entry_id", nextId(it.optLong("entry_id", 0), "历史所属篇目"))
                row.put("block_id", historyBlock(it.opt("block_id")))
                row
            }
            val mappedAnnotations = annotations.map {
                val row = JSONObject(it.toString())
                val oldId = it.optLong("id", 0)
                row.put("id", nextId(oldId, "批注"))
                row.put("room_id", targetRoomId)
                row.put("entry_id", nextId(it.optLong("entry_id", 0), "批注所属篇目"))
                row.put("block_id", annotationBlock(it.opt("block_id")))
                row.put("client_token", movedToken(it, oldId))
                row
            }

            fun toArray(rows: List<JSONObject>): JSONArray {
                val arr = JSONArray()
                rows.forEach { arr.put(it) }
                return arr
            }

            val counts = linkedMapOf(
                "rooms" to 1,
                "members" to mappedMembers.size,
                "entries" to mappedEntries.size,
                "blocks" to mappedBlocks.size,
                "history" to mappedHistory.size,
                "annotations" to mappedAnnotations.size,
                "reminders" to 0
            )
            val warnings = baseWarnings.toMutableList()
            warnings += "合并模式：只处理旧日记本《${source!!.optString("title").ifEmpty { srcId.toString() }}》，目标已有内容时按“追加”处理：旧篇目作为新篇目加入，同一天不覆盖；已有成员按账号去重。"
            warnings += "提醒设置是账号级配置，不随日记本合并；目标账号现有提醒保持不变。"

            val out = StringBuilder()
            out.append("-- 共同日记：workbuddy / 腾讯云旧库 → Supabase 合并脚本\n")
            out.append("-- 生成时间：${nowIso()}\n")
            out.append("-- 生成器：共同日记 Android · 旧数据迁移（合并模式）\n")
            out.append("-- 源日记本：${source!!.optString("title").ifEmpty { srcId.toString() }}（旧 id $srcId）\n")
            out.append("-- 目标日记本：${targetRoomTitle.ifEmpty { "未命名" }}（Supabase id $targetRoomId）\n")
            out.append("-- 执行方式：Supabase Dashboard → SQL Editor → 整段粘贴 → Run\n")
            out.append("-- 特性：旧成员的房间关系、篇目、段落、历史和批注重映射到目标日记本；旧 id 加批次偏移，保留外键与批注坐标。\n")
            out.append("-- 追加：目标已有内容时不覆盖，旧篇目作为新篇目加入；同一天可以并存多篇。\n")
            out.append("-- 安全：同一批数据只允许合并一次；成员按 (room_id, owner_id) 去重。\n\n")
            out.append("BEGIN;\nSET LOCAL lock_timeout = '15s';\n\n")
            out.append("-- ---- 目标库结构补齐（幂等） ----\n")
            out.append("ALTER TABLE IF EXISTS public.members ADD COLUMN IF NOT EXISTS is_legacy BOOLEAN NOT NULL DEFAULT false;\n")
            out.append("ALTER TABLE IF EXISTS public.entries ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT now();\n")
            out.append("ALTER TABLE IF EXISTS public.entries ADD COLUMN IF NOT EXISTS is_backfill BOOLEAN NOT NULL DEFAULT false;\n")
            out.append("ALTER TABLE IF EXISTS public.blocks ADD COLUMN IF NOT EXISTS marks JSONB;\n")
            out.append("ALTER TABLE IF EXISTS public.reminders ADD COLUMN IF NOT EXISTS wx_bind_code TEXT;\n")
            out.append("ALTER TABLE IF EXISTS public.reminders ADD COLUMN IF NOT EXISTS wx_openid TEXT;\n")
            out.append("ALTER TABLE IF EXISTS public.reminders ADD COLUMN IF NOT EXISTS wx_bound_at TIMESTAMPTZ;\n\n")
            out.append("-- ---- 目标日记本保护 ----\nDO $$\nBEGIN\n")
            out.append("  IF NOT EXISTS (SELECT 1 FROM public.rooms WHERE id = $targetRoomId) THEN\n")
            out.append("    RAISE EXCEPTION 'TARGET_ROOM_NOT_FOUND: 目标日记本 #$targetRoomId 不存在';\n  END IF;\n")
            out.append("  IF EXISTS (SELECT 1 FROM public.history WHERE room_id = $targetRoomId AND op = 'restore' AND before_content = 'LEGACY_MERGE:$batch') THEN\n")
            out.append("    RAISE EXCEPTION 'ALREADY_MERGED: 这批旧数据已经合并过，未重复写入。';\n  END IF;\n")
            out.append("END $$;\n\n")

            if (emailUid.isNotEmpty()) {
                out.append("-- 邮箱 → 旧身份对照（${emailUid.size} 条，登录后自动认领）\nDO $$\nBEGIN\n")
                out.append("  IF to_regclass('public.legacy_emails') IS NOT NULL THEN\n")
                out.append("    INSERT INTO public.legacy_emails (email, old_uid, note) VALUES\n")
                out.append(emailUid.entries.joinToString(",\n") { (email, uid) ->
                    "      (${sqlLiteral(email, "email")}, ${sqlLiteral(uid, "uid")}, '导出自动采集')"
                })
                out.append("\n    ON CONFLICT (email) DO UPDATE SET old_uid = EXCLUDED.old_uid\n")
                out.append("      WHERE public.legacy_emails.claimed_by IS NULL;\n")
                out.append("  ELSE\n    RAISE NOTICE 'legacy_emails 不存在：先执行 docs/AUTO-CLAIM.sql，本次跳过邮箱映射';\n")
                out.append("  END IF;\nEND $$;\n\n")
            } else {
                warnings += "迁移包没有 users 邮箱映射；合并后成员仍需手动认领旧身份"
            }

            val mergeTables = JSONObject()
                .put("members", toArray(mappedMembers))
                .put("entries", toArray(mappedEntries))
                .put("blocks", toArray(mappedBlocks))
                .put("history", toArray(mappedHistory))
                .put("annotations", toArray(mappedAnnotations))

            for (table in listOf("members", "entries", "blocks", "history", "annotations")) {
                val rows = mergeTables.optJSONArray(table) ?: JSONArray()
                if (rows.length() == 0) continue
                val present = LinkedHashSet<String>()
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val keys = row.keys()
                    while (keys.hasNext()) present.add(keys.next())
                }
                val cols = COLUMNS[table].orEmpty().filter { it in present }.toMutableList()
                for (key in present) {
                    if (!cols.contains(key)) {
                        cols += key
                        warnings += "$table 出现规范列之外的字段 $key，已追加"
                    }
                }
                out.append("-- $table: ${rows.length()} 行（合并到目标日记本）\n")
                val overriding = if (table in IDENTITY) " OVERRIDING SYSTEM VALUE" else ""
                var start = 0
                while (start < rows.length()) {
                    val end = minOf(start + 200, rows.length())
                    val chunk = (start until end).joinToString(",\n  ") { idx ->
                        val row = rows.getJSONObject(idx)
                        "(" + cols.joinToString(", ") { col -> sqlLiteral(row.opt(col), col) } + ")"
                    }
                    val tail = if (table == "members") {
                        "\nON CONFLICT (room_id, owner_id) DO NOTHING;\n"
                    } else {
                        ";\n"
                    }
                    out.append("INSERT INTO public.$table (${cols.joinToString(", ")})$overriding VALUES\n  $chunk$tail")
                    start = end
                }
                if (table == "members") {
                    out.append("-- 成员按 (room_id, owner_id) 去重：目标里已有的账号不再重复加入。\n")
                }
                if (table in IDENTITY) {
                    out.append("SELECT setval(pg_get_serial_sequence('public.$table', 'id'), COALESCE((SELECT MAX(id) FROM public.$table), 1));\n")
                }
                out.append("\n")
            }

            out.append("-- 合并标记：写入一条 append-only history，防止同一批数据重复执行\n")
            out.append("INSERT INTO public.history (room_id, entry_id, block_id, op, before_content, after_content, actor_id, actor_name, created_at)\n")
            out.append("VALUES ($targetRoomId, 0, NULL, 'restore', 'LEGACY_MERGE:$batch', ${sqlLiteral("合并 ${mappedEntries.size} 篇 / ${mappedBlocks.size} 段旧内容", "after_content")}, 'legacy-migration', '旧数据迁移', now());\n\n")
            out.append("COMMIT;\n")
            return MergeResult(out.toString(), counts, warnings, batch)
        }

        private fun fnv1a(text: String): Long {
            var h = 0x811c9dc5L
            for (ch in text) {
                h = h xor ch.code.toLong()
                h = (h * 0x01000193L) and 0xffffffffL
            }
            return h and 0xffffffffL
        }

        private fun sqlLiteral(value: Any?, column: String): String {
            if (value == null || value == JSONObject.NULL) return "NULL"
            if (value is Number || value is Boolean) return value.toString()
            if (value is JSONObject || value is JSONArray) {
                val json = value.toString().replace("'", "''")
                return if (column in JSON_COLUMNS) "'$json'::jsonb" else "'$json'::json"
            }
            val quoted = value.toString().replace("'", "''")
            return if (column in JSON_COLUMNS) "'$quoted'::jsonb" else "'$quoted'"
        }
    }
}
