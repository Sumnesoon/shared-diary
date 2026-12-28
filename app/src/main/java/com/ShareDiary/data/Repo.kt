package com.ShareDiary.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Calendar

/** 保存内容块的结果：成功返回新块；版本已经变化时把最新块带回来，由界面让用户决策。 */
sealed interface BlockSaveResult {
    data class Saved(val block: Block) : BlockSaveResult
    data class Conflict(val latest: Block) : BlockSaveResult
}

/**
 * 业务查询层：只描述「要什么」，HTTP 细节留在 CloudApi。
 * 查询语义与网页版 js/cloud.js 一一对应，表结构与 RLS 未改，所以两边读到的数据一致。
 *
 * 所有写操作都遵循网页版的同一套约定：
 *  - 新建篇目：先插 entries，再插首块；首块失败先回查，避免把已保存的内容连带 CASCADE 删除
 *  - 追加块：client_token 幂等，重复提交按成功处理
 *  - 修改块：version 条件更新，空结果视为冲突，回查最新块
 *  - 每次成功写入都追加 history，并 touch 篇的 updated_at / updated_name
 */
class Repo(private val api: CloudApi, private val session: SessionStore) {

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun uid(): String {
        val id = session.uid
        if (id.isEmpty()) throw ApiException("登录已失效，请重新登录", 401)
        return id
    }

    private fun isoNow(): String = nowIso()

    private fun marksJson(marks: List<Mark>): JSONArray {
        val arr = JSONArray()
        for (m in marks) {
            if (m.end <= m.start) continue
            val o = JSONObject()
            o.put("s", m.start)
            o.put("e", m.end)
            if (m.bold) o.put("b", 1)
            if (m.underline) o.put("u", 1)
            if (m.strike) o.put("st", 1)
            if (!m.color.isNullOrEmpty()) o.put("c", m.color)
            arr.put(o)
        }
        return arr
    }

    /** 历史与元信息属于「附加动作」，失败不能让已经成功的主写显示成失败。 */
    private suspend fun softHistory(roomId: Long, entryId: Long, blockId: Long?, op: String, before: String?, after: String?, actorName: String) {
        runCatching {
            val body = JSONObject()
                .put("room_id", roomId)
                .put("entry_id", entryId)
                .put("block_id", if (blockId == null) JSONObject.NULL else blockId)
                .put("op", op)
                .put("before_content", if (before == null) JSONObject.NULL else before)
                .put("after_content", if (after == null) JSONObject.NULL else after)
                .put("actor_name", actorName.ifBlank { "未署名成员" })
            api.insert("history", body.toString())
        }
    }

    private suspend fun touchEntry(entryId: Long, actorName: String) {
        runCatching {
            val body = JSONObject()
                .put("updated_at", isoNow())
                .put("updated_name", actorName.ifBlank { "未署名成员" })
            api.update("/entries?id=eq.$entryId", body.toString())
        }
    }

    // ---------------- 日记本与成员 ----------------

    /** 我加入的日记本：先查我的成员关系，再按 id 批量取 rooms（沿用网页版两次查询的写法）。 */
    suspend fun listMyRooms(): List<Room> {
        val me = uid()
        val mineJson = api.select("/members?select=room_id,role,nickname,last_seen&owner_id=eq.${enc(me)}")
        val mine = JSONArray(mineJson)
        if (mine.length() == 0) return emptyList()

        val roles = HashMap<Long, Pair<String, String>>()
        val ids = ArrayList<Long>(mine.length())
        for (i in 0 until mine.length()) {
            val m = mine.getJSONObject(i)
            val id = m.longOrZero("room_id")
            if (id == 0L) continue
            ids.add(id)
            roles[id] = m.str("role") to m.str("nickname")
        }
        if (ids.isEmpty()) return emptyList()

        val inList = ids.joinToString(",")
        val roomsJson = api.select("/rooms?select=id,title,invite_code,creator_id,created_at&id=in.($inList)")
        val arr = JSONArray(roomsJson)
        val out = ArrayList<Room>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.longOrZero("id")
            val meta = roles[id] ?: continue
            if (o.str("title").isEmpty()) continue
            out.add(parseRoom(o, meta.first, meta.second))
        }
        return ids.mapNotNull { id -> out.firstOrNull { it.id == id } }
    }

    /** 创建日记本：许可码只在服务端判定，客户端只透传。 */
    suspend fun createRoom(title: String, nickname: String, license: String): Pair<Long, String> {
        val body = JSONObject()
            .put("p_title", title)
            .put("p_nickname", nickname)
            .put("p_license", license)
        val rows = JSONArray(api.rpc("create_room", body.toString()))
        val row = if (rows.length() > 0) rows.getJSONObject(0) else throw ApiException("创建日记本失败：服务未返回房间信息")
        val roomId = row.longOrZero("room_id")
        if (roomId == 0L) throw ApiException("创建日记本失败：服务未返回房间编号与邀请码")
        return roomId to row.str("invite_code")
    }

    /** 加入日记本：邀请码无效时服务端会抛 INVALID_INVITE_CODE。 */
    suspend fun joinRoom(code: String, nickname: String): Long {
        val body = JSONObject()
            .put("p_code", code)
            .put("p_nickname", nickname)
        val rows = JSONArray(api.rpc("join_room", body.toString()))
        val row = if (rows.length() > 0) rows.getJSONObject(0) else throw ApiException("加入日记本失败：邀请码无效")
        val roomId = row.longOrZero("room_id")
        if (roomId == 0L) throw ApiException("加入日记本失败：邀请码无效或服务未返回房间信息")
        return roomId
    }

    // ---------------- 旧身份认领 ----------------

    /** 按当前登录邮箱预览：有没有旧身份、涉及多少本日记/篇目/段落。只读，不改数据。 */
    suspend fun previewEmailClaim(): ClaimPreview {
        val rows = JSONArray(api.rpc("preview_claim_by_email", "{}"))
        if (rows.length() == 0) return ClaimPreview(false, "", "", 0, 0, 0)
        val o = rows.getJSONObject(0)
        return ClaimPreview(
            matched = o.optBoolean("matched", false),
            oldUid = o.str("old_uid"),
            oldNickname = o.str("old_nickname"),
            rooms = o.intOrZero("rooms"),
            entries = o.intOrZero("entries"),
            blocks = o.intOrZero("blocks")
        )
    }

    /** 用户确认后：按邮箱把该旧身份的全部内容改写到当前账号。 */
    suspend fun autoClaimByEmail(): AutoClaimResult {
        val rows = JSONArray(api.rpc("auto_claim_by_email", "{}"))
        if (rows.length() == 0) return AutoClaimResult(false, 0, 0, 0)
        val o = rows.getJSONObject(0)
        return AutoClaimResult(
            claimed = o.optBoolean("claimed", false),
            rooms = o.intOrZero("rooms"),
            entries = o.intOrZero("entries"),
            blocks = o.intOrZero("blocks")
        )
    }

    /** 手动认领候选：凭旧日记本邀请码查这个房间还没被认领的旧身份。 */
    suspend fun listClaimable(code: String): List<ClaimCandidate> {
        val body = JSONObject().put("p_code", code)
        val rows = JSONArray(api.rpc("list_claimable", body.toString()))
        return (0 until rows.length()).map { i ->
            val o = rows.getJSONObject(i)
            ClaimCandidate(
                oldUid = o.str("uid_out"),
                nickname = o.str("nickname_out"),
                role = o.str("role_out"),
                joinedAt = o.str("joined_at_out")
            )
        }
    }

    /** 手动认领：把候选旧身份在指定日记本里的内容改写到当前账号。 */
    suspend fun claimIdentity(code: String, oldUid: String, nickname: String?): ClaimResult {
        val body = JSONObject()
            .put("p_code", code)
            .put("p_old_uid", oldUid)
            .put("p_nickname", if (nickname.isNullOrBlank()) JSONObject.NULL else nickname)
        val rows = JSONArray(api.rpc("claim_identity", body.toString()))
        return parseClaimResult(rows)
    }

    /**
     * 全库候选：members 对已登录用户可读，直接列出所有还没被认领的旧身份。
     * 用于登录后自动弹出「认领旧身份」，不需要邀请码。
     */
    suspend fun listLegacyCandidates(): List<ClaimCandidate> {
        val json = api.select("/members?select=room_id,owner_id,nickname,role,joined_at&is_legacy=eq.true&order=joined_at.asc")
        val rows = JSONArray(json)
        return (0 until rows.length()).map { i ->
            val o = rows.getJSONObject(i)
            ClaimCandidate(
                oldUid = o.str("owner_id"),
                nickname = o.str("nickname"),
                role = o.str("role"),
                joinedAt = o.str("joined_at"),
                roomId = o.longOrZero("room_id")
            )
        }
    }

    /** 按房间 id 认领（claim_identity_by_room 内部复用 claim_identity），客户端不需要邀请码。 */
    suspend fun claimIdentityByRoom(roomId: Long, oldUid: String, nickname: String?): ClaimResult {
        val body = JSONObject()
            .put("p_room", roomId)
            .put("p_old_uid", oldUid)
            .put("p_nickname", if (nickname.isNullOrBlank()) JSONObject.NULL else nickname)
        val rows = JSONArray(api.rpc("claim_identity_by_room", body.toString()))
        return parseClaimResult(rows)
    }

    private fun parseClaimResult(rows: JSONArray): ClaimResult {
        val o = if (rows.length() > 0) rows.getJSONObject(0) else throw ApiException("认领失败：服务未返回结果")
        return ClaimResult(
            roomId = o.longOrZero("room_id_out"),
            roomTitle = o.str("room_title_out"),
            members = o.intOrZero("n_members"),
            entries = o.intOrZero("n_entries"),
            blocks = o.intOrZero("n_blocks"),
            history = o.intOrZero("n_history"),
            annotations = o.intOrZero("n_annotations"),
            rooms = o.intOrZero("n_rooms")
        )
    }

    suspend fun setNickname(roomId: Long, nickname: String) {
        val body = JSONObject().put("nickname", nickname)
        api.update("/members?room_id=eq.$roomId&owner_id=eq.${enc(uid())}", body.toString())
    }

    suspend fun removeMember(memberId: Long) {
        api.delete("/members?id=eq.$memberId")
    }

    private fun roomFilter(roomId: Long?): String = if (roomId == null) "" else "&room_id=eq.$roomId"

    /** 在线心跳：把自己成员的 last_seen 更新到当前时间（默认只更新当前房间）。 */
    suspend fun heartbeat(roomId: Long? = null) {
        val body = JSONObject().put("last_seen", isoNow())
        api.update("/members?owner_id=eq.${enc(uid())}${roomFilter(roomId)}", body.toString())
    }

    /**
     * 主动离线：把 last_seen 写成很久以前，别的客户端下一次刷新就会判为离线。
     * App 被切到后台 / 退出房间时调用，避免「人已经不用了还显示在线」。
     */
    suspend fun markOffline(roomId: Long? = null) {
        runCatching {
            val body = JSONObject().put("last_seen", "2000-01-01T00:00:00.000Z")
            api.update("/members?owner_id=eq.${enc(uid())}${roomFilter(roomId)}", body.toString())
        }
    }

    suspend fun listMembers(roomId: Long): List<Member> {
        val json = api.select("/members?select=id,room_id,owner_id,nickname,role,joined_at,last_seen&room_id=eq.$roomId&order=joined_at.asc")
        val arr = JSONArray(json)
        return (0 until arr.length()).map { parseMember(arr.getJSONObject(it)) }
    }

    /** 今日字数榜：RPC 按 4 点制逻辑日的日期归属统计，每天改多少遍数字都稳定。 */
    suspend fun roomWordStats(roomId: Long, dateKey: String): Map<String, Int> {
        val body = JSONObject()
            .put("p_room", roomId)
            .put("p_date", dateKey)
        val rows = JSONArray(api.rpc("room_word_stats", body.toString()))
        val out = HashMap<String, Int>()
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            if (o.isNull("owner_id")) continue
            out[o.str("owner_id")] = o.intOrZero("chars")
        }
        return out
    }

    // ---------------- 日记篇 ----------------

    suspend fun listEntries(roomId: Long): List<Entry> {
        return pagedEntries(roomId, "diary_date.desc,updated_at.desc,id.asc")
    }

    /** 导出用：分页取全，避免服务端默认行数截断。 */
    suspend fun listAllEntries(roomId: Long): List<Entry> = pagedEntries(roomId, "diary_date.desc,id.asc")

    private suspend fun pagedEntries(roomId: Long, order: String): List<Entry> {
        val out = ArrayList<Entry>()
        var offset = 0
        val page = 500
        while (true) {
            val json = api.select("/entries?select=*&room_id=eq.$roomId&order=$order&limit=$page&offset=$offset")
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) out.add(parseEntry(arr.getJSONObject(i)))
            if (arr.length() < page) break
            offset += page
        }
        return out
    }

    /** Fetch searchable fields with the same room membership policies as the reader. */
    suspend fun roomSearchText(roomId: Long): Map<Long, List<String>> {
        val result = mutableMapOf<Long, MutableList<String>>()
        suspend fun collect(table: String, fields: List<String>) {
            var after = 0L
            while (true) {
                val columns = (listOf("id", "entry_id") + fields).joinToString(",")
                val rows = JSONArray(api.select("/$table?select=$columns&room_id=eq.$roomId&id=gt.$after&order=id.asc&limit=500"))
                if (rows.length() == 0) return
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val values = result.getOrPut(row.getLong("entry_id")) { mutableListOf() }
                    fields.map { row.str(it) }.filter { it.isNotBlank() }.forEach { values.add(it) }
                    after = row.getLong("id")
                }
                if (rows.length() < 500) return
            }
        }
        collect("blocks", listOf("content"))
        collect("annotations", listOf("quote", "content"))
        return result
    }

    suspend fun listAllBlocks(roomId: Long): List<Block> {
        val out = ArrayList<Block>()
        var offset = 0
        val page = 500
        while (true) {
            val json = api.select("/blocks?select=*&room_id=eq.$roomId&order=entry_id.asc,position.asc,id.asc&limit=$page&offset=$offset")
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) out.add(parseBlock(arr.getJSONObject(i)))
            if (arr.length() < page) break
            offset += page
        }
        return out
    }

    /** 新建一篇（可补写往日）：先插 entries，再插首段。 */
    suspend fun createEntry(
        roomId: Long,
        date: String,
        title: String,
        content: String,
        marks: List<Mark>,
        isBackfill: Boolean,
        actorName: String
    ): Entry {
        val name = actorName.ifBlank { "未署名成员" }
        val entryBody = JSONObject()
            .put("room_id", roomId)
            .put("diary_date", date)
            .put("title", title)
            .put("created_name", name)
            .put("updated_name", name)
            .put("updated_at", isoNow())
            .put("is_backfill", isBackfill)
        val entries = JSONArray(api.insert("entries", entryBody.toString()))
        if (entries.length() == 0) throw ApiException("新建日记失败：没有权限在该日记本新建篇目")
        val entry = parseEntry(entries.getJSONObject(0))

        val blockBody = JSONObject()
            .put("entry_id", entry.id)
            .put("room_id", roomId)
            .put("position", 1)
            .put("content", content)
            .put("marks", marksJson(marks))
            .put("author_name", name)
            .put("editor_name", name)
            .put("client_token", newClientToken())
        try {
            val blocks = JSONArray(api.insert("blocks", blockBody.toString()))
            if (blocks.length() == 0) throw ApiException("写入首段内容失败：没有权限写入内容")
            softHistory(roomId, entry.id, blocks.getJSONObject(0).longOrZero("id"), "create_entry", null, content, name)
            touchEntry(entry.id, name)
        } catch (e: Throwable) {
            // 首块失败先回查：可能已经落库（响应超时），而 blocks→entries 是 CASCADE，删篇会抹掉内容。
            val saved = runCatching { listBlocks(entry.id).firstOrNull() }.getOrNull()
            if (saved == null) {
                runCatching { api.delete("/entries?id=eq.${entry.id}") }
                throw e
            }
        }
        return entry
    }

    suspend fun renameEntry(entryId: Long, title: String, actorName: String) {
        val before = runCatching { getEntry(entryId) }.getOrNull()
        val name = actorName.ifBlank { "未署名成员" }
        val body = JSONObject().put("title", title)
        api.update("/entries?id=eq.$entryId", body.toString())
        if (before != null) softHistory(before.roomId, entryId, null, "rename_entry", before.title, title, name)
        touchEntry(entryId, name)
    }

    private suspend fun getEntry(entryId: Long): Entry? {
        val json = api.select("/entries?select=*&id=eq.$entryId&limit=1")
        val arr = JSONArray(json)
        return if (arr.length() > 0) parseEntry(arr.getJSONObject(0)) else null
    }

    /** 删除整篇：走 RPC，由数据库判定「是不是本人创建的」，伪造请求同样会被拒。 */
    suspend fun deleteEntry(entryId: Long) {
        val body = JSONObject().put("p_entry", entryId)
        val raw = api.rpc("delete_entry", body.toString())
        if (raw.isBlank() || raw == "null" || raw == "[]") throw ApiException("删除失败：这篇日记不存在，或不是你创建的")
    }

    /**
     * 删除整本日记（只有创建者可以；rooms_delete 策略在服务端兜底）。
     *
     * 服务端没有 delete_room RPC，而 entries.room_id 没有 ON DELETE CASCADE，
     * 所以按依赖顺序删：先删篇目（blocks 随 entries 级联），再删房间（members 随 rooms 级联）。
     * annotations / history 没有外键，删房间后留下的孤儿行不再可读；批注只能删自己的，尽力清理。
     */
    suspend fun deleteRoom(roomId: Long) {
        // 批注 RLS 只允许删自己的，能清一条是一条，失败不影响主流程
        runCatching { api.delete("/annotations?room_id=eq.$roomId") }
        api.delete("/entries?room_id=eq.$roomId")
        api.delete("/rooms?id=eq.$roomId")
        val left = api.select("/rooms?select=id&id=eq.$roomId")
        if (JSONArray(left).length() > 0) {
            throw ApiException("删除失败：只有日记本创建者可以删除整本")
        }
    }

    // ---------------- 内容块 ----------------

    suspend fun listBlocks(entryId: Long): List<Block> {
        val json = api.select("/blocks?select=*&entry_id=eq.$entryId&order=position.asc,id.asc")
        val arr = JSONArray(json)
        return (0 until arr.length()).map { parseBlock(arr.getJSONObject(it)) }
    }

    private suspend fun getBlock(blockId: Long): Block? {
        val json = api.select("/blocks?select=*&id=eq.$blockId&limit=1")
        val arr = JSONArray(json)
        return if (arr.length() > 0) parseBlock(arr.getJSONObject(0)) else null
    }

    private suspend fun blockByToken(token: String): Block? {
        val json = api.select("/blocks?select=*&client_token=eq.${enc(token)}&limit=1")
        val arr = JSONArray(json)
        return if (arr.length() > 0) parseBlock(arr.getJSONObject(0)) else null
    }

    /** 追加一段：position 取当前最大值 +1；client_token 保证重复提交幂等。 */
    suspend fun appendBlock(entryId: Long, roomId: Long, content: String, marks: List<Mark>, actorName: String): Block {
        val name = actorName.ifBlank { "未署名成员" }
        val top = runCatching {
            val json = api.select("/blocks?select=position&entry_id=eq.$entryId&order=position.desc&limit=1")
            val arr = JSONArray(json)
            if (arr.length() > 0) arr.getJSONObject(0).intOrZero("position") else 0
        }.getOrDefault(0)
        val token = newClientToken()
        val body = JSONObject()
            .put("entry_id", entryId)
            .put("room_id", roomId)
            .put("position", top + 1)
            .put("content", content)
            .put("marks", marksJson(marks))
            .put("author_name", name)
            .put("editor_name", name)
            .put("client_token", token)
        val block = try {
            val arr = JSONArray(api.insert("blocks", body.toString()))
            if (arr.length() == 0) throw ApiException("追加内容失败：没有权限写入内容")
            parseBlock(arr.getJSONObject(0))
        } catch (e: ApiException) {
            // 重复提交：同 client_token 已经保存过，回查已有块当成功返回
            if ((e.message ?: "").contains("已存在")) {
                blockByToken(token) ?: throw e
            } else throw e
        }
        softHistory(roomId, entryId, block.id, "create_block", null, content, name)
        touchEntry(entryId, name)
        return block
    }

    /**
     * 修改一段：先比对版本；条件更新返回空结果时回查最新块，区分「被抢先改」和「无权限/已删除」。
     * op 用于历史记录：普通编辑 edit_block，恢复历史 restore。
     */
    suspend fun updateBlock(
        blockId: Long,
        version: Int,
        content: String,
        marks: List<Mark>,
        actorName: String,
        op: String = "edit_block"
    ): BlockSaveResult {
        val before = getBlock(blockId) ?: throw ApiException("保存失败：该内容块已被删除，或你没有权限访问")
        if (before.version != version) return BlockSaveResult.Conflict(before)
        val name = actorName.ifBlank { "未署名成员" }
        val body = JSONObject()
            .put("content", content)
            .put("version", version + 1)
            .put("editor_name", name)
            .put("updated_at", isoNow())
            .put("marks", marksJson(marks))
        val arr = JSONArray(api.update("/blocks?id=eq.$blockId&version=eq.$version", body.toString()))
        if (arr.length() == 0) {
            val latest = getBlock(blockId)
                ?: throw ApiException("该块已被其他成员删除，或你没有权限修改，保存已取消")
            return BlockSaveResult.Conflict(latest)
        }
        val saved = parseBlock(arr.getJSONObject(0))
        softHistory(saved.roomId, saved.entryId, blockId, op, before.content, content, name)
        touchEntry(saved.entryId, name)
        return BlockSaveResult.Saved(saved)
    }

    suspend fun deleteBlock(blockId: Long, version: Int, actorName: String): BlockSaveResult {
        val before = getBlock(blockId) ?: throw ApiException("删除失败：该内容块已被删除，或你没有权限访问")
        if (before.version != version) return BlockSaveResult.Conflict(before)
        val name = actorName.ifBlank { "未署名成员" }
        val arr = JSONArray(api.delete("/blocks?id=eq.$blockId&version=eq.$version"))
        if (arr.length() == 0) {
            val latest = getBlock(blockId)
                ?: throw ApiException("删除失败：没有权限删除该内容块，或它已被删除")
            return BlockSaveResult.Conflict(latest)
        }
        softHistory(before.roomId, before.entryId, blockId, "delete_block", before.content, null, name)
        touchEntry(before.entryId, name)
        return BlockSaveResult.Saved(block = before)
    }

    // ---------------- 修改历史 ----------------

    suspend fun listHistory(roomId: Long, entryId: Long): List<HistoryItem> {
        val json = api.select("/history?select=*&room_id=eq.$roomId&entry_id=eq.$entryId&order=created_at.desc,id.desc&limit=100")
        val arr = JSONArray(json)
        return (0 until arr.length()).map { parseHistory(arr.getJSONObject(it)) }
    }

    // ---------------- 批注 / emoji / 荧光笔 ----------------

    suspend fun roomNoticeEvents(roomId: Long): List<Annotation> {
        val events = mutableListOf<Annotation>()
        var after = 0L
        do {
            val rows = JSONArray(api.select("/annotations?select=id,entry_id,block_id,kind,actor_id,actor_name,created_at&room_id=eq.$roomId&block_id=gte.0&id=gt.$after&order=id.asc&limit=500"))
            for (i in 0 until rows.length()) events.add(parseAnnotation(rows.getJSONObject(i)))
            if (rows.length() < 500) break
            after = events.last().id
        } while (true)
        return events
    }

    suspend fun listAnnotations(entryId: Long): List<Annotation> {
        val json = api.select("/annotations?select=*&entry_id=eq.$entryId&order=created_at.asc&limit=500")
        val arr = JSONArray(json)
        return (0 until arr.length()).map { parseAnnotation(arr.getJSONObject(it)) }
    }

    suspend fun addAnnotation(
        entryId: Long,
        blockId: Long,
        roomId: Long,
        start: Int,
        end: Int,
        quote: String,
        kind: String,
        content: String?,
        color: String?,
        actorName: String
    ): Annotation {
        val token = newClientToken()
        val body = JSONObject()
            .put("room_id", roomId)
            .put("entry_id", entryId)
            .put("block_id", blockId)
            .put("start_offset", start)
            .put("end_offset", end)
            .put("quote", quote)
            .put("kind", kind)
            .put("content", content ?: JSONObject.NULL)
            .put("color", color ?: JSONObject.NULL)
            .put("actor_name", actorName.ifBlank { "未署名成员" })
            .put("client_token", token)
        return try {
            val arr = JSONArray(api.insert("annotations", body.toString()))
            if (arr.length() == 0) throw ApiException("添加标记失败：没有权限在这篇日记上批注")
            parseAnnotation(arr.getJSONObject(0))
        } catch (e: ApiException) {
            if ((e.message ?: "").contains("已存在")) {
                val json = api.select("/annotations?select=*&client_token=eq.${enc(token)}&limit=1")
                val arr = JSONArray(json)
                if (arr.length() > 0) parseAnnotation(arr.getJSONObject(0)) else throw e
            } else throw e
        }
    }

    suspend fun deleteAnnotation(id: Long) {
        api.delete("/annotations?id=eq.$id")
    }

    /**
     * 二级回复：复用 annotations 表，约定 block_id = -rootId、quote = 被回复人昵称。
     * root 可以是一级评论（block_id=0）或一级批注（block_id>0），也可以是一条二级回复
     * （此时传它的一级 root id）；不存在三级，回复的回复仍挂在同一个 root 下。
     */
    suspend fun addReply(
        entryId: Long,
        roomId: Long,
        rootId: Long,
        replyToName: String,
        content: String,
        actorName: String
    ): Annotation {
        return addAnnotation(
            entryId = entryId,
            blockId = -rootId,
            roomId = roomId,
            start = 0,
            end = 1,
            quote = replyToName.ifBlank { "成员" },
            kind = "comment",
            content = content,
            color = null,
            actorName = actorName
        )
    }

    // ---------------- 提醒 ----------------

    suspend fun getReminder(): ReminderSetting? {
        val id = session.uid
        if (id.isEmpty()) return null
        val json = api.select("/reminders?select=*&owner_id=eq.${enc(id)}&limit=1")
        val arr = JSONArray(json)
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return ReminderSetting(
            remindTime = o.str("remind_time").take(5).ifEmpty { "21:00" },
            enabled = o.optBoolean("enabled", false)
        )
    }

    suspend fun saveReminder(remindTime: String, enabled: Boolean): ReminderSetting {
        val id = session.uid
        if (id.isEmpty()) throw ApiException("登录已失效，请重新登录", 401)
        val body = JSONObject()
            .put("owner_id", id)
            .put("remind_time", remindTime)
            .put("enabled", enabled)
            .toString()
        // upsert：主键是 owner_id，冲突时覆盖
        val json = api.restUpsert("/reminders?on_conflict=owner_id", body)
        val arr = JSONArray(json)
        if (arr.length() == 0) throw ApiException("保存提醒设置失败：服务未返回数据")
        val o = arr.getJSONObject(0)
        return ReminderSetting(
            remindTime = o.str("remind_time").take(5).ifEmpty { remindTime },
            enabled = o.optBoolean("enabled", enabled)
        )
    }

    // ---------------- 写操作需要的工具 ----------------

    companion object {
        /** 网页版「补写」提示里的实际写作时间：created_at 格式化。 */
        fun writtenAt(createdAt: String): String {
            if (createdAt.isEmpty()) return ""
            return runCatching {
                val cleaned = createdAt.replace(" ", "T").substringBefore(".")
                val parser = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                val d = parser.parse(cleaned) ?: return ""
                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(d)
            }.getOrDefault("")
        }

        /** 今天（4 点制）的日期键。 */
        fun logicalToday(): String = LogicalDate.of()

        /** 往日日期键（补写最多只能选到昨天）。 */
        fun yesterdayKey(): String {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -1)
            return LogicalDate.of(cal.time)
        }
    }
}
