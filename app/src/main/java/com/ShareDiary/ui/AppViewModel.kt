package com.ShareDiary.ui

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ShareDiary.data.Annotation
import com.ShareDiary.data.ApiException
import com.ShareDiary.data.AuthSession
import com.ShareDiary.data.Block
import com.ShareDiary.data.BlockSaveResult
import com.ShareDiary.data.ClaimCandidate
import com.ShareDiary.data.ClaimPreview
import com.ShareDiary.data.CloudApi
import com.ShareDiary.data.CommentReply
import com.ShareDiary.data.ENTRY_COMMENT_BLOCK_ID
import com.ShareDiary.data.Entry
import com.ShareDiary.data.EntryComment
import com.ShareDiary.data.HistoryItem
import com.ShareDiary.data.LogicalDate
import com.ShareDiary.data.Mark
import com.ShareDiary.data.Member
import com.ShareDiary.data.ReminderSetting
import com.ShareDiary.data.Repo
import com.ShareDiary.data.Room
import com.ShareDiary.data.SessionStore
import com.ShareDiary.data.toCommentReply
import com.ShareDiary.data.toEntryComment
import com.ShareDiary.notify.NotificationHelper
import com.ShareDiary.notify.ReminderPrefs
import com.ShareDiary.notify.ReminderScheduler
import com.ShareDiary.notify.ReminderWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 外观模式：跟随系统 / 强制浅色 / 强制深色。 */
enum class ThemeMode { System, Light, Dark }

sealed interface Screen {
    data object Login : Screen
    data object Lobby : Screen
    data class Diary(val room: Room) : Screen
    data class Settings(val from: Room?) : Screen
}

/** 冲突时保留我方的编辑，等用户在弹窗里决定用哪一版。 */
data class PendingEdit(val blockId: Long, val content: String, val marks: List<Mark>)

/** 认领流程：邮箱预览确认 → 用户拒绝后转手动认领。 */
data class ClaimUiState(
    val autoPrompt: ClaimPreview? = null,
    val autoBusy: Boolean = false,
    val autoError: String? = null,
    val manualOpen: Boolean = false,
    val manualCode: String = "",
    val manualNickname: String = "",
    val manualBusy: Boolean = false,
    val manualError: String? = null,
    val candidates: List<ClaimCandidate> = emptyList(),
    val candidatesLoaded: Boolean = false,
    val pendingJoin: Boolean = false,
    val fromAutoDeny: Boolean = false,
    /** 登录后自动弹出的全局认领列表（不需要邀请码）。 */
    val autoOpen: Boolean = false,
    val selected: ClaimCandidate? = null,
    val confirmOpen: Boolean = false
)

data class UiState(
    val screen: Screen = Screen.Login,
    val busy: Boolean = false,
    val refreshingMembers: Boolean = false,
    val rooms: List<Room> = emptyList(),
    val entries: List<Entry> = emptyList(),
    val blocks: List<Block> = emptyList(),
    val members: List<Member> = emptyList(),
    val annotations: List<Annotation> = emptyList(),
    val comments: List<EntryComment> = emptyList(),
    val commentReplies: Map<Long, List<CommentReply>> = emptyMap(),
    val annotationReplies: Map<Long, List<Annotation>> = emptyMap(),
    val history: List<HistoryItem> = emptyList(),
    val wordStats: Map<String, Int> = emptyMap(),
    val onlineOwners: Set<String> = emptySet(),
    val currentEntryId: Long? = null,
    val expandedDates: Set<String> = emptySet(),
    val lastError: String? = null,
    val reminder: ReminderSetting = ReminderSetting("21:00", false),
    val nickname: String = "",
    val myUid: String = "",
    val showTraces: Boolean = true,
    val tutorialSeen: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.System,
    val recentEmojis: List<String> = emptyList(),
    val conflict: Block? = null,
    val pendingEdit: PendingEdit? = null,
    val claim: ClaimUiState = ClaimUiState()
) {
    /** 正在阅读的篇目。 */
    val currentEntry: Entry? get() = entries.firstOrNull { it.id == currentEntryId }

    /** 当前日记本（大厅时为 null）。 */
    val currentRoom: Room? get() = (screen as? Screen.Diary)?.room

    val todayChars: Int get() = blocks.sumOf { it.charCount }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val session = SessionStore(app)
    private val api = CloudApi(session)
    private val repo = Repo(api, session)
    private val reminderPrefs = ReminderPrefs(app)
    private val uiPrefs = app.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    // 在线状态：App 是否在前台、presence 循环的 Job、成员抽屉是否打开
    private var appForeground = false
    private var presenceJob: Job? = null
    private var membersSheetOpen = false
    private var autoClaimChecked = false
    /** 登录后自动弹「旧身份列表」只做一次，避免每次刷新大厅都弹。 */
    private var autoListChecked = false

    init {
        _state.update {
            it.copy(
                myUid = session.uid,
                tutorialSeen = uiPrefs.getBoolean(KEY_TUTORIAL_SEEN, false) &&
                    uiPrefs.getInt(KEY_TUTORIAL_VERSION, 0) >= 2,
                themeMode = readThemeMode(),
                recentEmojis = readRecentEmojis()
            )
        }
        if (session.isLoggedIn) {
            _state.update { it.copy(screen = Screen.Lobby, busy = true) }
            viewModelScope.launch { loadLobbyAndMaybeClaim() }
        }
        loadReminderIntoState()
    }

    private fun readThemeMode(): ThemeMode {
        val raw = uiPrefs.getString(KEY_THEME_MODE, ThemeMode.System.name)
        return runCatching { ThemeMode.valueOf(raw ?: ThemeMode.System.name) }.getOrDefault(ThemeMode.System)
    }

    /** 切换外观模式并持久化；主题在 MainActivity 里根据这个状态应用。 */
    fun setThemeMode(mode: ThemeMode) {
        uiPrefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _state.update { it.copy(themeMode = mode) }
    }

    private fun readRecentEmojis(): List<String> {
        val raw = uiPrefs.getString(KEY_RECENT_EMOJIS, "").orEmpty()
        if (raw.isEmpty()) return emptyList()
        return raw.split(RECENT_EMOJI_SEP)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_RECENT_EMOJIS)
    }

    /** 记录用过的 emoji：同一个不再重复，并排到最前面，下次打开选择器直接可见。 */
    fun recordEmojiUsed(emoji: String) {
        if (emoji.isEmpty()) return
        val next = (listOf(emoji) + _state.value.recentEmojis.filter { it != emoji })
            .take(MAX_RECENT_EMOJIS)
        uiPrefs.edit().putString(KEY_RECENT_EMOJIS, next.joinToString(RECENT_EMOJI_SEP)).apply()
        _state.update { it.copy(recentEmojis = next) }
    }

    private fun toast(message: String) {
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
    }

    /** 供编辑器等界面提示用。 */
    fun toastPublic(message: String) = toast(message)

    private fun fail(e: Throwable) {
        val msg = when (e) {
            is ApiException -> e.message ?: "请求失败"
            else -> e.message ?: "操作失败"
        }
        _state.update { it.copy(busy = false, lastError = msg) }
        toast(msg.take(120))
    }

    // ---------------- 邮箱验证码登录（直接走 Supabase Auth） ----------------

    /** 发验证码；回调参数为 null 表示成功，否则是给用户看的中文原因。 */
    fun sendLoginCode(email: String, onDone: (String?) -> Unit) {
        val mail = email.trim()
        if (mail.isEmpty()) {
            onDone("请先输入邮箱")
            return
        }
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(mail).matches()) {
            onDone("邮箱格式不正确，请检查后重试")
            return
        }
        viewModelScope.launch {
            try {
                api.sendEmailOtp(mail)
                onDone(null)
            } catch (e: Throwable) {
                onDone(loginErrorMessage(e))
            }
        }
    }

    /** 用邮件里的数字验证码，或邮件里的整条登录链接，换 Supabase 会话并进入大厅。 */
    fun verifyLoginCode(email: String, input: String, onDone: (String?) -> Unit) {
        val mail = email.trim()
        val raw = input.trim()
        if (mail.isEmpty()) {
            onDone("请先输入邮箱")
            return
        }
        if (raw.isEmpty()) {
            onDone("请输入邮件里的验证码或登录链接")
            return
        }
        viewModelScope.launch {
            try {
                val auth = if (looksLikeLoginLink(raw)) {
                    val link = extractLoginLink(raw)
                        ?: throw ApiException("登录链接里没有找到有效凭据，请重新获取邮件")
                    verifyLinkWithFallback(link)
                } else {
                    api.verifyEmailCode(mail, raw)
                }
                enterWithSession(auth)
                onDone(null)
            } catch (e: Throwable) {
                onDone(loginErrorMessage(e))
            }
        }
    }

    private fun looksLikeLoginLink(raw: String): Boolean =
        raw.contains("token_hash=") ||
            raw.contains("token=") ||
            (raw.length >= 20 && !raw.contains(" ") && !raw.matches(Regex("^\\d+$")))

    private data class LoginLink(val type: String, val tokenHash: String)

    private fun extractLoginLink(raw: String): LoginLink? {
        val match = Regex("[?&#](?:token_hash|token)=([^&#]+)").find(raw)
        val tokenHash = if (match != null) {
            runCatching {
                java.net.URLDecoder.decode(match.groupValues[1], "UTF-8")
            }.getOrDefault(match.groupValues[1])
        } else {
            raw.takeIf { it.length >= 20 && !it.contains(" ") && !it.matches(Regex("^\\d+$")) }
        }
        if (tokenHash.isNullOrBlank()) return null

        val typeMatch = Regex("[?&#]type=([^&#]+)").find(raw)
        val type = typeMatch?.groupValues?.get(1)?.let {
            runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        }.orEmpty().ifEmpty { "magiclink" }
        return LoginLink(type, tokenHash)
    }

    /**
     * 邮件链接有两种：新邮箱是 type=signup，老邮箱是 type=magiclink。
     * 用户只复制了 token、或链接被聊天软件截断时 type 会丢，先按 magiclink 试，
     * 失败再按 signup 试一次，避免“链接明明有效却提示过期”。
     */
    private suspend fun verifyLinkWithFallback(link: LoginLink): AuthSession {
        return try {
            api.verifyEmailLink(link.tokenHash, link.type)
        } catch (e: ApiException) {
            if (link.type == "magiclink") api.verifyEmailLink(link.tokenHash, "signup") else throw e
        }
    }

    private fun loginErrorMessage(e: Throwable): String = when (e) {
        is ApiException -> e.message ?: "登录失败，请稍后重试"
        else -> e.message ?: "网络不通，请检查网络后重试"
    }

    private fun enterWithSession(auth: AuthSession) {
        session.saveSession(auth.accessToken, auth.refreshToken, auth.expiresIn, auth.userId, auth.email)
        _state.update {
            it.copy(
                screen = Screen.Lobby,
                busy = true,
                lastError = null,
                myUid = auth.userId
            )
        }
        loadReminderIntoState()
        if (appForeground) startPresenceLoop()
        autoClaimChecked = false
        autoListChecked = false
        viewModelScope.launch { loadLobbyAndMaybeClaim() }
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }

    fun signOut() {
        presenceJob?.cancel()
        presenceJob = null
        autoClaimChecked = false
        autoListChecked = false
        viewModelScope.launch {
            runCatching { repo.markOffline() }
            api.signOut()
            clearWebSession()
            _state.update {
                it.copy(
                    screen = Screen.Login,
                    rooms = emptyList(), entries = emptyList(), blocks = emptyList(),
                    members = emptyList(), annotations = emptyList(), comments = emptyList(), commentReplies = emptyMap(), annotationReplies = emptyMap(), history = emptyList(),
                    wordStats = emptyMap(), onlineOwners = emptySet(),
                    currentEntryId = null, busy = false, lastError = null,
                    conflict = null, pendingEdit = null, myUid = "",
                    claim = ClaimUiState()
                )
            }
        }
    }

    private fun clearWebSession() {
        runCatching { WebStorage.getInstance().deleteAllData() }
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
    }

    // ---------------- 大厅 ----------------

    fun openLobby() {
        val leftRoom = _state.value.currentRoom
        _state.update { it.copy(screen = Screen.Lobby, busy = true, conflict = null, pendingEdit = null) }
        if (leftRoom != null) {
            viewModelScope.launch { repo.markOffline(leftRoom.id) }
        }
        viewModelScope.launch { loadLobby() }
    }

    private suspend fun loadLobby() {
        try {
            val rooms = repo.listMyRooms()
            _state.update { it.copy(busy = false, rooms = rooms) }
        } catch (e: Throwable) {
            if (e is ApiException && e.httpCode == 401) handleSessionExpired() else fail(e)
        }
    }

    /** 进入大厅后先按邮箱预览旧身份；没有邮箱匹配再自动列出全库旧身份。 */
    private suspend fun loadLobbyAndMaybeClaim() {
        loadLobby()
        maybePromptEmailClaim()
        maybeAutoClaimList()
    }

    /**
     * 登录后自动弹出「认领旧身份」列表：members 对登录用户可读，不需要邀请码。
     * 已认领/已忽略的账号不再自动弹；大厅的手动入口不受影响。
     */
    private suspend fun maybeAutoClaimList() {
        if (autoListChecked) return
        val claim = _state.value.claim
        if (claim.autoOpen || claim.manualOpen || claim.autoPrompt != null) return
        val uid = session.uid
        if (uid.isEmpty()) return
        autoListChecked = true
        if (uiPrefs.getBoolean("claim_done_$uid", false)) return
        if (uiPrefs.getBoolean("claim_auto_dismissed_$uid", false)) return
        val candidates = runCatching { repo.listLegacyCandidates() }.getOrNull() ?: return
        if (candidates.isEmpty()) return
        _state.update {
            it.copy(
                claim = it.claim.copy(
                    autoOpen = true,
                    selected = null,
                    confirmOpen = false,
                    candidates = candidates,
                    candidatesLoaded = true,
                    manualError = null
                )
            )
        }
    }

    private suspend fun maybePromptEmailClaim() {
        if (autoClaimChecked) return
        if (_state.value.claim.manualOpen || _state.value.claim.autoPrompt != null) return
        val email = session.email.trim().lowercase()
        if (email.isEmpty()) return
        autoClaimChecked = true
        if (uiPrefs.getString(KEY_CLAIM_DECLINED_EMAIL, "").orEmpty() == email) return

        val preview = try {
            repo.previewEmailClaim()
        } catch (e: Throwable) {
            // 预览 RPC 还没部署时不影响正常使用；手动认领入口仍在。
            null
        } ?: return
        if (!preview.matched) return
        _state.update {
            it.copy(
                claim = it.claim.copy(
                    autoPrompt = preview,
                    autoError = null,
                    fromAutoDeny = false
                )
            )
        }
    }

    /** 会话失效的统一出口：清本地凭据与残留网页数据、退回登录页，并说明原因。 */
    private fun handleSessionExpired() {
        presenceJob?.cancel()
        presenceJob = null
        autoClaimChecked = false
        autoListChecked = false
        session.clear()
        clearWebSession()
        _state.update {
            it.copy(
                screen = Screen.Login,
                busy = false,
                rooms = emptyList(), entries = emptyList(), blocks = emptyList(),
                members = emptyList(), annotations = emptyList(), comments = emptyList(), commentReplies = emptyMap(), annotationReplies = emptyMap(), history = emptyList(),
                wordStats = emptyMap(), onlineOwners = emptySet(),
                currentEntryId = null,
                lastError = "登录已过期，请重新登录",
                conflict = null, pendingEdit = null, myUid = "",
                claim = ClaimUiState()
            )
        }
    }

    fun createRoom(title: String, nickname: String, license: String, onSuccess: () -> Unit) {
        if (title.isBlank()) {
            toast("请填写日记本名称")
            return
        }
        if (nickname.isBlank()) {
            toast("请填写你的昵称")
            return
        }
        if (license.isBlank()) {
            toast("许可码需要向管理员索取")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.createRoom(title.trim(), nickname.trim(), license.trim())
                _state.update { it.copy(busy = false) }
                toast("创建成功，邀请码已生成")
                loadLobby()
                onSuccess()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun joinRoom(code: String, nickname: String, onSuccess: () -> Unit) {
        if (code.isBlank()) {
            toast("请填写邀请码")
            return
        }
        if (nickname.isBlank()) {
            toast("请填写你的昵称")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val cleanCode = code.trim()
                val cleanNickname = nickname.trim()
                // 和网页一致：先看这个房间有没有未认领的旧身份；有就转手动认领，
                // 不直接以新成员身份加入，避免同一个账号在同一本日记里出现两行。
                val candidates = runCatching { repo.listClaimable(cleanCode) }.getOrElse { emptyList() }
                if (candidates.isNotEmpty()) {
                    _state.update {
                        it.copy(
                            busy = false,
                            claim = it.claim.copy(
                                manualOpen = true,
                                manualCode = cleanCode,
                                manualNickname = cleanNickname,
                                candidates = candidates,
                                candidatesLoaded = true,
                                pendingJoin = true,
                                manualError = null,
                                fromAutoDeny = false
                            )
                        )
                    }
                    toast("发现这本旧日记里有待认领的旧身份，请先确认是不是你")
                    onSuccess()
                    return@launch
                }
                repo.joinRoom(cleanCode, cleanNickname)
                _state.update { it.copy(busy = false) }
                toast("已加入日记本")
                loadLobby()
                onSuccess()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    // ---------------- 旧身份认领 ----------------

    fun setClaimCode(value: String) {
        _state.update { it.copy(claim = it.claim.copy(manualCode = value.uppercase().take(40))) }
    }

    fun setClaimNickname(value: String) {
        _state.update { it.copy(claim = it.claim.copy(manualNickname = value.take(24))) }
    }

    /** 大厅的「认领旧身份」入口；自动匹配被否认时也会走到这里。 */
    fun openManualClaim(fromAutoDeny: Boolean = false) {
        if (_state.value.claim.autoBusy) return
        val onlyRoomCode = _state.value.rooms.singleOrNull()?.inviteCode.orEmpty()
        _state.update {
            it.copy(
                claim = it.claim.copy(
                    autoPrompt = null,
                    manualOpen = true,
                    manualCode = if (it.claim.manualCode.isBlank()) onlyRoomCode else it.claim.manualCode,
                    manualNickname = it.claim.manualNickname.ifBlank { it.nickname },
                    manualError = null,
                    candidates = emptyList(),
                    candidatesLoaded = false,
                    pendingJoin = it.claim.pendingJoin,
                    fromAutoDeny = fromAutoDeny
                )
            )
        }
    }

    fun closeManualClaim() {
        _state.update { it.copy(claim = ClaimUiState()) }
    }

    /** 用户否认邮箱匹配：记住这个邮箱，下次登录不再自动弹；仍可手动认领。 */
    fun denyEmailClaim() {
        val email = session.email.trim().lowercase()
        if (email.isNotEmpty()) {
            uiPrefs.edit().putString(KEY_CLAIM_DECLINED_EMAIL, email).apply()
        }
        _state.update {
            it.copy(
                claim = it.claim.copy(
                    autoPrompt = null,
                    autoBusy = false,
                    autoError = null,
                    manualOpen = true,
                    manualCode = "",
                    manualNickname = it.nickname,
                    candidates = emptyList(),
                    candidatesLoaded = false,
                    pendingJoin = false,
                    fromAutoDeny = true,
                    manualError = null
                )
            )
        }
    }

    fun confirmEmailClaim() {
        if (_state.value.claim.autoPrompt == null) return
        if (_state.value.claim.autoBusy) return
        _state.update { it.copy(claim = it.claim.copy(autoBusy = true, autoError = null)) }
        viewModelScope.launch {
            try {
                val result = repo.autoClaimByEmail()
                if (result.claimed) {
                    autoClaimChecked = true
                    _state.update { it.copy(claim = ClaimUiState()) }
                    toast("已认领：${result.rooms} 本日记、${result.entries} 篇、${result.blocks} 个段落")
                    loadLobby()
                } else {
                    _state.update {
                        it.copy(
                            claim = it.claim.copy(
                                autoPrompt = null,
                                autoBusy = false,
                                manualOpen = true,
                                manualCode = "",
                                manualNickname = it.nickname,
                                candidates = emptyList(),
                                candidatesLoaded = false,
                                pendingJoin = false,
                                fromAutoDeny = true,
                                manualError = "邮箱没有匹配到可自动认领的旧身份，请在下面手动选择。"
                            )
                        )
                    }
                }
            } catch (e: Throwable) {
                _state.update { it.copy(claim = it.claim.copy(autoBusy = false, autoError = e.message ?: "自动认领失败")) }
            }
        }
    }

    fun loadClaimCandidates() {
        val claim = _state.value.claim
        val code = claim.manualCode.trim()
        if (code.isBlank()) {
            _state.update { it.copy(claim = it.claim.copy(manualError = "请先填写旧日记本邀请码")) }
            return
        }
        if (claim.manualBusy) return
        _state.update {
            it.copy(
                claim = it.claim.copy(
                    manualBusy = true,
                    manualError = null,
                    candidates = emptyList(),
                    candidatesLoaded = false
                )
            )
        }
        viewModelScope.launch {
            try {
                val candidates = repo.listClaimable(code)
                _state.update {
                    it.copy(
                        claim = it.claim.copy(
                            manualBusy = false,
                            candidates = candidates,
                            candidatesLoaded = true,
                            manualError = if (candidates.isEmpty()) "没有找到可认领的旧身份：可能已经被认领，或邀请码不对。" else null
                        )
                    )
                }
            } catch (e: Throwable) {
                _state.update { it.copy(claim = it.claim.copy(manualBusy = false, manualError = e.message ?: "查找失败")) }
            }
        }
    }

    fun claimCandidate(candidate: ClaimCandidate) {
        val claim = _state.value.claim
        if (claim.manualBusy) return
        _state.update { it.copy(claim = it.claim.copy(manualBusy = true, manualError = null)) }
        viewModelScope.launch {
            try {
                val result = repo.claimIdentity(claim.manualCode, candidate.oldUid, claim.manualNickname)
                autoClaimChecked = true
                _state.update { it.copy(claim = ClaimUiState()) }
                toast("已认领《${result.roomTitle}》：${result.entries} 篇、${result.blocks} 个段落")
                loadLobby()
                _state.value.rooms.firstOrNull { it.id == result.roomId }?.let { openRoom(it) }
            } catch (e: Throwable) {
                _state.update { it.copy(claim = it.claim.copy(manualBusy = false, manualError = e.message ?: "认领失败")) }
            }
        }
    }

    /** 手动认领弹窗里的「都不是我」：如果是从加入日记本转过来的，按普通成员加入。 */
    fun joinClaimRoomAnyway() {
        val claim = _state.value.claim
        if (!claim.pendingJoin) {
            closeManualClaim()
            return
        }
        if (claim.manualBusy) return
        _state.update { it.copy(claim = it.claim.copy(manualBusy = true, manualError = null)) }
        viewModelScope.launch {
            try {
                val roomId = repo.joinRoom(claim.manualCode, claim.manualNickname.ifBlank { "未署名成员" })
                _state.update { it.copy(claim = ClaimUiState()) }
                toast("已按新成员加入日记本")
                loadLobby()
                _state.value.rooms.firstOrNull { it.id == roomId }?.let { openRoom(it) }
            } catch (e: Throwable) {
                _state.update { it.copy(claim = it.claim.copy(manualBusy = false, manualError = e.message ?: "加入失败")) }
            }
        }
    }

    // ---------------- 登录后自动认领（两级确认） ----------------

    fun selectAutoCandidate(candidate: ClaimCandidate) {
        _state.update { it.copy(claim = it.claim.copy(selected = candidate, confirmOpen = false)) }
    }

    fun requestAutoClaimConfirm() {
        if (_state.value.claim.selected == null) return
        if (_state.value.claim.manualBusy) return
        _state.update { it.copy(claim = it.claim.copy(confirmOpen = true)) }
    }

    fun cancelAutoClaimConfirm() {
        if (_state.value.claim.manualBusy) return
        _state.update { it.copy(claim = it.claim.copy(confirmOpen = false)) }
    }

    /** 大厅手动入口：重新拉一次全库候选并打开列表。 */
    fun openAutoClaimList() {
        if (_state.value.claim.manualBusy) return
        _state.update {
            it.copy(claim = it.claim.copy(autoOpen = true, confirmOpen = false, selected = null, manualError = null))
        }
        viewModelScope.launch {
            try {
                val candidates = repo.listLegacyCandidates()
                _state.update {
                    it.copy(
                        claim = it.claim.copy(
                            candidates = candidates,
                            candidatesLoaded = true,
                            manualError = if (candidates.isEmpty()) "没有找到可认领的旧身份：可能已经被认领。" else null
                        )
                    )
                }
            } catch (e: Throwable) {
                _state.update { it.copy(claim = it.claim.copy(manualError = e.message ?: "查找失败")) }
            }
        }
    }

    /** 取消自动弹窗：本账号不再自动弹，但大厅入口仍可用。 */
    fun dismissAutoClaim() {
        if (_state.value.claim.manualBusy) return
        val uid = session.uid
        if (uid.isNotEmpty()) uiPrefs.edit().putBoolean("claim_auto_dismissed_$uid", true).apply()
        _state.update { it.copy(claim = it.claim.copy(autoOpen = false, confirmOpen = false, selected = null)) }
    }

    /** 二级确认按钮：按房间 id 认领并把旧身份的内容合并到当前账号。 */
    fun confirmAutoClaim() {
        val claim = _state.value.claim
        val candidate = claim.selected ?: return
        if (claim.manualBusy) return
        _state.update { it.copy(claim = it.claim.copy(manualBusy = true, manualError = null)) }
        viewModelScope.launch {
            try {
                val result = repo.claimIdentityByRoom(candidate.roomId, candidate.oldUid, _state.value.nickname)
                val uid = session.uid
                if (uid.isNotEmpty()) uiPrefs.edit().putBoolean("claim_done_$uid", true).apply()
                autoClaimChecked = true
                _state.update { it.copy(claim = ClaimUiState()) }
                toast("已认领《${result.roomTitle}》：${result.entries} 篇、${result.blocks} 个段落")
                loadLobby()
                _state.value.rooms.firstOrNull { it.id == result.roomId }?.let { openRoom(it) }
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        claim = it.claim.copy(
                            manualBusy = false,
                            autoOpen = true,
                            confirmOpen = false,
                            manualError = e.message ?: "认领失败"
                        )
                    )
                }
            }
        }
    }

    // ---------------- 进入日记本 ----------------

    private fun noticeStore(uid: String) = getApplication<Application>()
        .getSharedPreferences("floating_diary_$uid", android.content.Context.MODE_PRIVATE)

    internal fun noticePrefs(uid: String): NoticePrefs = noticeStore(uid).let {
        NoticePrefs(it.getBoolean("own", true), it.getBoolean("followed", true),
            it.getInt("seconds", 3), it.getStringSet("people", emptySet()).orEmpty().toSet())
    }

    internal fun saveNoticePrefs(uid: String, p: NoticePrefs) {
        if (uid.isBlank() || uid != session.uid) return
        noticeStore(uid).edit().putBoolean("own", p.own).putBoolean("followed", p.followed)
            .putInt("seconds", p.seconds).putStringSet("people", p.people - uid).apply()
    }

    internal suspend fun followCandidates(uid: String): List<Member> {
        require(uid.isNotBlank() && uid == session.uid)
        return repo.listMyRooms().flatMap { repo.listMembers(it.id) }
            .filter { it.ownerId != uid }.distinctBy { it.ownerId }.sortedBy { it.nickname }
    }

    internal suspend fun fetchNotices(room: Long, uid: String): List<Notice> {
        require(uid.isNotBlank() && uid == session.uid)
        val entries = repo.listAllEntries(room)
        val events = repo.roomNoticeEvents(room)
        val members = repo.listMembers(room)
        if (session.uid != uid || _state.value.currentRoom?.id != room) return emptyList()
        return notices(room, uid, entries, members, events, noticePrefs(uid))
    }

    internal fun alreadyNotified(uid: String, key: String) = noticeStore(uid).contains("shown:$key")
    internal fun markNotified(uid: String, key: String) {
        noticeStore(uid).edit().putBoolean("shown:$key", true).apply()
    }

    fun openRoom(room: Room) {
        _state.update {
            it.copy(
                screen = Screen.Diary(room),
                busy = true,
                entries = emptyList(), blocks = emptyList(), members = emptyList(),
                annotations = emptyList(), comments = emptyList(), commentReplies = emptyMap(), annotationReplies = emptyMap(), history = emptyList(), wordStats = emptyMap(),
                currentEntryId = null, conflict = null, pendingEdit = null,
                showTraces = true, nickname = room.nickname
            )
        }
        viewModelScope.launch { runCatching { repo.heartbeat(room.id) } }
        viewModelScope.launch { loadRoom(room) }
    }

    private suspend fun loadRoom(room: Room) {
        try {
            val entries = repo.listEntries(room.id)
            val members = runCatching { repo.listMembers(room.id) }.getOrDefault(emptyList())
            val stats = runCatching { repo.roomWordStats(room.id, LogicalDate.of()) }.getOrDefault(emptyMap())
            val keep = _state.value.currentEntryId?.takeIf { id -> entries.any { it.id == id } }
            val target = keep ?: entries.firstOrNull()?.id
            _state.update {
                if (it.currentRoom?.id != room.id) return@update it
                it.copy(
                    busy = false,
                    entries = entries,
                    members = members,
                    wordStats = stats,
                    onlineOwners = onlineFrom(members),
                    currentEntryId = target,
                    expandedDates = entries.firstOrNull { e -> e.id == target }?.let { e -> setOf(e.diaryDate) }
                        ?: it.expandedDates
                )
            }
            if (target != null) loadReader(quiet = true)
        } catch (e: Throwable) {
            if (e is ApiException && e.httpCode == 401) handleSessionExpired() else fail(e)
        }
    }

    /** 手动刷新整本日记的列表、成员与今日字数。 */
    fun refreshRoom() {
        val room = _state.value.currentRoom ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                loadRoom(room)
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    /** 轮询：只刷新列表/成员/字数，不动正在读的块。 */
    fun pollRoom() {
        val room = _state.value.currentRoom ?: return
        viewModelScope.launch {
            runCatching {
                val entries = repo.listEntries(room.id)
                val members = repo.listMembers(room.id)
                val stats = repo.roomWordStats(room.id, LogicalDate.of())
                _state.update {
                    if (it.currentRoom?.id != room.id) return@update it
                    it.copy(
                        entries = entries,
                        members = members,
                        wordStats = stats,
                        onlineOwners = onlineFrom(members)
                    )
                }
            }
        }
    }

    private fun onlineFrom(members: List<Member>, now: Long = System.currentTimeMillis()): Set<String> {
        return members.filter { m ->
            val seen = parseIso(m.lastSeen)
            val age = if (seen == null) null else now - seen
            age != null && age in -10_000L..ONLINE_WINDOW_MS
        }.map { m -> m.ownerId }.toSet()
    }

    /**
     * 解析服务端返回的时间。PostgREST 返回的是带时区的 timestamptz，
     * 例如 `2026-11-13T21:50:57.949+08:00`；旧实现把 `.` 之后（包括 +08:00）
     * 直接截掉再按 UTC 解析，导致时间比真实 UTC 快 8 小时、在线判定永远是 false。
     * 这里用带 XXX 偏移量的格式解析，并兼容 Z / 无小数秒 / 无偏移的旧值。
     */
    private fun parseIso(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            var s = raw.trim().replace(" ", "T")
            if (s.endsWith("Z")) s = s.dropLast(1) + "+00:00"
            val patterns = arrayOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSS",
                "yyyy-MM-dd'T'HH:mm:ss"
            )
            patterns.firstNotNullOfOrNull { pattern ->
                runCatching {
                    val fmt = SimpleDateFormat(pattern, Locale.US)
                    fmt.isLenient = false
                    fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
                    fmt.parse(s)?.time
                }.getOrNull()
            }
        }.getOrNull()
    }

    /**
     * App 前后台切换：前台启动 presence 循环，后台立刻把自己标记为离线。
     * 在线 = 后台（服务端）还保留着最近的心跳记录；切后台/退出房间/进程被杀后不再续期，
     * 超过 [ONLINE_WINDOW_MS] 就显示离线。
     */
    fun setForeground(foreground: Boolean) {
        if (appForeground == foreground) return
        appForeground = foreground
        if (foreground) {
            startPresenceLoop()
        } else {
            presenceJob?.cancel()
            presenceJob = null
            val room = _state.value.currentRoom
            _state.update { it.copy(onlineOwners = emptySet()) }
            viewModelScope.launch { repo.markOffline(room?.id) }
        }
    }

    private fun startPresenceLoop() {
        presenceJob?.cancel()
        presenceJob = viewModelScope.launch {
            var lastHeartbeat = 0L
            var lastFetch = 0L
            while (isActive) {
                if (appForeground) {
                    val room = _state.value.currentRoom
                    if (room != null) {
                        val now = System.currentTimeMillis()
                        if (now - lastHeartbeat >= HEARTBEAT_MS) {
                            lastHeartbeat = now
                            runCatching { repo.heartbeat(room.id) }
                        }
                        if (membersSheetOpen && now - lastFetch >= PRESENCE_FETCH_MS) {
                            lastFetch = now
                            runCatching { repo.listMembers(room.id) }.getOrNull()?.let { members ->
                                _state.update {
                                    it.copy(members = members, onlineOwners = onlineFrom(members))
                                }
                            }
                        }
                        tickPresence()
                    }
                }
                delay(PRESENCE_TICK_MS)
            }
        }
    }

    private fun tickPresence() {
        val members = _state.value.members
        val online = if (members.isEmpty()) emptySet() else onlineFrom(members)
        if (online != _state.value.onlineOwners) {
            _state.update { it.copy(onlineOwners = online) }
        }
    }

    fun heartbeat() {
        val roomId = _state.value.currentRoom?.id
        viewModelScope.launch { runCatching { repo.heartbeat(roomId) } }
    }

    // ---------------- 阅读 ----------------

    internal suspend fun roomSearchText(roomId: Long) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        repo.roomSearchText(roomId)
    }

    fun openEntry(entryId: Long) {
        if (_state.value.currentEntryId == entryId && _state.value.blocks.isNotEmpty()) {
            _state.update { it.copy(history = emptyList()) }
            return
        }
        _state.update { it.copy(currentEntryId = entryId, blocks = emptyList(), annotations = emptyList(), comments = emptyList(), commentReplies = emptyMap(), annotationReplies = emptyMap(), history = emptyList()) }
        viewModelScope.launch { loadReader(quiet = true) }
    }

    private suspend fun loadReader(quiet: Boolean) {
        val entryId = _state.value.currentEntryId ?: return
        try {
            val blocks = repo.listBlocks(entryId)
            val all = runCatching { repo.listAnnotations(entryId) }.getOrDefault(emptyList())
            // block_id = 0：整篇评论；>0：按文本区间定位的批注；<0：二级回复（-block_id 是所属 root）
            val roots = all.filter { it.blockId >= ENTRY_COMMENT_BLOCK_ID }
            val replies = all.filter { it.blockId < ENTRY_COMMENT_BLOCK_ID }
            val blockAnnotations = roots.filter { it.blockId > ENTRY_COMMENT_BLOCK_ID }
            val comments = roots.filter { it.blockId == ENTRY_COMMENT_BLOCK_ID }.map { it.toEntryComment() }
            val annotationIds = blockAnnotations.map { it.id }.toSet()
            val commentIds = comments.map { it.id }.toSet()
            val annotationReplies = replies
                .filter { -it.blockId in annotationIds }
                .groupBy { -it.blockId }
            val commentReplies = replies
                .filter { -it.blockId in commentIds }
                .groupBy({ -it.blockId }, { it.toCommentReply() })
            _state.update {
                if (it.currentEntryId != entryId) return@update it
                it.copy(
                    blocks = blocks,
                    annotations = blockAnnotations,
                    comments = comments,
                    annotationReplies = annotationReplies,
                    commentReplies = commentReplies
                )
            }
        } catch (e: Throwable) {
            if (!quiet) {
                if (e is ApiException && e.httpCode == 401) handleSessionExpired() else fail(e)
            }
        }
    }

    /** 轮询：正在阅读时每 2.5 秒刷新正文、批注与评论（编辑/冲突时不调用）。 */
    fun pollReader() {
        val entryId = _state.value.currentEntryId ?: return
        viewModelScope.launch {
            runCatching {
                val blocks = repo.listBlocks(entryId)
                val all = repo.listAnnotations(entryId)
                val roots = all.filter { it.blockId >= ENTRY_COMMENT_BLOCK_ID }
                val replies = all.filter { it.blockId < ENTRY_COMMENT_BLOCK_ID }
                val blockAnnotations = roots.filter { it.blockId > ENTRY_COMMENT_BLOCK_ID }
                val comments = roots.filter { it.blockId == ENTRY_COMMENT_BLOCK_ID }.map { it.toEntryComment() }
                val annotationIds = blockAnnotations.map { it.id }.toSet()
                val commentIds = comments.map { it.id }.toSet()
                val annotationReplies = replies
                    .filter { -it.blockId in annotationIds }
                    .groupBy { -it.blockId }
                val commentReplies = replies
                    .filter { -it.blockId in commentIds }
                    .groupBy({ -it.blockId }, { it.toCommentReply() })
                _state.update { state ->
                    if (state.currentEntryId != entryId) return@update state
                    state.copy(
                        blocks = blocks,
                        annotations = blockAnnotations,
                        comments = comments,
                        annotationReplies = annotationReplies,
                        commentReplies = commentReplies
                    )
                }
            }
        }
    }

    fun toggleDate(date: String) {
        _state.update {
            val next = it.expandedDates.toMutableSet()
            if (!next.add(date)) next.remove(date)
            it.copy(expandedDates = next)
        }
    }

    fun toggleTraces() {
        _state.update { it.copy(showTraces = !it.showTraces) }
    }

    // ---------------- 写：新建 / 补写 / 改名 / 删除 ----------------

    fun createEntry(
        date: String,
        title: String,
        content: String,
        marks: List<Mark>,
        isBackfill: Boolean,
        onDone: () -> Unit
    ) {
        val room = _state.value.currentRoom ?: return
        if (title.isBlank()) {
            toast("请填写标题")
            return
        }
        if (content.isBlank()) {
            toast("正文不能为空")
            return
        }
        if (date > LogicalDate.of()) {
            toast("不能为未来日期写日记")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val entry = repo.createEntry(
                    roomId = room.id,
                    date = date,
                    title = title.trim(),
                    content = content,
                    marks = normalizeMarks(marks, content.length),
                    isBackfill = isBackfill,
                    actorName = room.nickname
                )
                _state.update { it.copy(busy = false, currentEntryId = entry.id) }
                loadRoom(room)
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun renameEntry(entryId: Long, title: String, onDone: () -> Unit) {
        if (title.isBlank()) {
            toast("标题不能为空")
            return
        }
        val room = _state.value.currentRoom ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.renameEntry(entryId, title.trim(), room.nickname)
                _state.update { it.copy(busy = false) }
                loadRoom(room)
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun deleteEntry(entryId: Long, onDone: () -> Unit) {
        val room = _state.value.currentRoom ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.deleteEntry(entryId)
                _state.update { it.copy(busy = false) }
                loadRoom(room)
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    /**
     * 删除整本日记（只有日记本创建者可以操作）。
     * 服务端没有专门的 RPC，按「先篇目、再房间」的顺序删：blocks 随 entries 级联，
     * members 随 rooms 级联；批注/历史没有外键，清不掉的孤儿行在删房间后不可见。
     */
    fun deleteRoom(onDone: () -> Unit) {
        val room = _state.value.currentRoom ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.deleteRoom(room.id)
                _state.update {
                    it.copy(
                        busy = false,
                        screen = Screen.Lobby,
                        rooms = it.rooms.filterNot { r -> r.id == room.id },
                        entries = emptyList(), blocks = emptyList(), members = emptyList(),
                        annotations = emptyList(), comments = emptyList(), commentReplies = emptyMap(), annotationReplies = emptyMap(), history = emptyList(),
                        wordStats = emptyMap(), onlineOwners = emptySet(),
                        currentEntryId = null, conflict = null, pendingEdit = null
                    )
                }
                toast("已删除日记本《${room.title}》")
                loadLobby()
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    // ---------------- 写：内容块 ----------------

    fun appendBlock(content: String, marks: List<Mark>, onDone: () -> Unit) {
        val state = _state.value
        val entry = state.currentEntry ?: return
        val room = state.currentRoom ?: return
        if (content.isBlank()) {
            toast("正文不能为空")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.appendBlock(
                    entryId = entry.id,
                    roomId = room.id,
                    content = content,
                    marks = normalizeMarks(marks, content.length),
                    actorName = room.nickname
                )
                _state.update { it.copy(busy = false) }
                loadReader(quiet = true)
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun updateBlock(
        blockId: Long,
        version: Int,
        content: String,
        marks: List<Mark>,
        onDone: () -> Unit
    ) {
        val room = _state.value.currentRoom ?: return
        if (content.isBlank()) {
            toast("正文不能为空")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val result = repo.updateBlock(
                    blockId = blockId,
                    version = version,
                    content = content,
                    marks = normalizeMarks(marks, content.length),
                    actorName = room.nickname
                )
                _state.update { it.copy(busy = false) }
                when (result) {
                    is BlockSaveResult.Saved -> {
                        loadReader(quiet = true)
                        toast("已保存")
                        onDone()
                    }
                    is BlockSaveResult.Conflict -> {
                        _state.update {
                            it.copy(
                                conflict = result.latest,
                                pendingEdit = PendingEdit(blockId, content, normalizeMarks(marks, content.length))
                            )
                        }
                        onDone()
                    }
                }
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun deleteBlock(blockId: Long, version: Int, onDone: () -> Unit) {
        val room = _state.value.currentRoom ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val result = repo.deleteBlock(blockId, version, room.nickname)
                _state.update { it.copy(busy = false) }
                when (result) {
                    is BlockSaveResult.Saved -> {
                        loadReader(quiet = true)
                        onDone()
                    }
                    is BlockSaveResult.Conflict -> {
                        _state.update { it.copy(conflict = result.latest, pendingEdit = null) }
                        onDone()
                    }
                }
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    /** 冲突选择：保留我方内容（用最新版本号强行写入）。 */
    fun resolveConflictKeepMine() {
        val pending = _state.value.pendingEdit ?: return
        val latest = _state.value.conflict ?: return
        val room = _state.value.currentRoom ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val result = repo.updateBlock(
                    blockId = pending.blockId,
                    version = latest.version,
                    content = pending.content,
                    marks = pending.marks,
                    actorName = room.nickname
                )
                _state.update { it.copy(busy = false, conflict = null, pendingEdit = null) }
                if (result is BlockSaveResult.Conflict) {
                    _state.update { it.copy(conflict = result.latest) }
                    toast("保存失败：这块又被修改了，请再试一次")
                } else {
                    loadReader(quiet = true)
                    toast("已保留你的版本")
                }
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    /** 冲突选择：采用对方最新内容。 */
    fun resolveConflictUseLatest() {
        _state.update { it.copy(conflict = null, pendingEdit = null) }
        viewModelScope.launch { loadReader(quiet = true) }
    }

    fun cancelConflict() {
        _state.update { it.copy(conflict = null, pendingEdit = null) }
    }

    // ---------------- 批注 / emoji / 荧光笔 ----------------

    fun addAnnotation(
        block: Block,
        start: Int,
        end: Int,
        kind: String,
        content: String?,
        color: String?,
        onDone: () -> Unit
    ) {
        val room = _state.value.currentRoom ?: return
        val entryId = _state.value.currentEntryId ?: return
        val from = start.coerceIn(0, block.content.length)
        val to = end.coerceIn(0, block.content.length)
        if (to <= from) {
            toast("先选中要批注的文字")
            return
        }
        val quote = block.content.substring(from, to)
        if (quote.isBlank()) {
            toast("选中的内容不能为空")
            return
        }
        if (kind != "highlight" && content.isNullOrBlank()) {
            toast("请填写批注内容")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.addAnnotation(
                    entryId = entryId,
                    blockId = block.id,
                    roomId = room.id,
                    start = from,
                    end = to,
                    quote = quote,
                    kind = kind,
                    content = content,
                    color = color,
                    actorName = room.nickname
                )
                _state.update { it.copy(busy = false) }
                loadReader(quiet = true)
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun deleteAnnotation(id: Long) {
        viewModelScope.launch {
            runCatching {
                repo.deleteAnnotation(id)
                loadReader(quiet = true)
            }.onFailure { fail(it) }
        }
    }

    /**
     * 二级回复：评论和批注共用一套存储（block_id = -rootId）。
     * rootId 永远是一级评论 / 一级批注 id；回复别人的二级回复时也传同一个 root，
     * 所以界面只会有两级，不存在三级回复。
     */
    fun addReply(rootId: Long, targetName: String, content: String, onDone: () -> Unit) {
        val room = _state.value.currentRoom ?: return
        val entryId = _state.value.currentEntryId ?: return
        if (content.isBlank()) {
            toast("回复不能为空")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.addReply(
                    entryId = entryId,
                    roomId = room.id,
                    rootId = rootId,
                    replyToName = targetName,
                    content = content.trim(),
                    actorName = room.nickname
                )
                _state.update { it.copy(busy = false) }
                loadReader(quiet = true)
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    // ---------------- 整篇评论（不选区，独立评论区） ----------------

    /**
     * 给整篇日记写一条评论。
     * 存储上复用 annotations 表的约定：block_id = ENTRY_COMMENT_BLOCK_ID、kind = comment，
     * 这样不需要先执行数据库 DDL；原生端按 block_id 把评论与按文本定位的批注完全分开渲染。
     */
    fun addEntryComment(content: String, onDone: () -> Unit) {
        val room = _state.value.currentRoom ?: return
        val entryId = _state.value.currentEntryId ?: return
        if (content.isBlank()) {
            toast("评论不能为空")
            return
        }
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                repo.addAnnotation(
                    entryId = entryId,
                    blockId = ENTRY_COMMENT_BLOCK_ID,
                    roomId = room.id,
                    start = 0,
                    end = 1,
                    quote = "（整篇评论）",
                    kind = "comment",
                    content = content.trim(),
                    color = null,
                    actorName = room.nickname
                )
                _state.update { it.copy(busy = false) }
                loadReader(quiet = true)
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun deleteEntryComment(id: Long) {
        deleteAnnotation(id)
    }

    // ---------------- 修改历史 ----------------

    fun openHistory() {
        val entryId = _state.value.currentEntryId ?: return
        val room = _state.value.currentRoom ?: return
        viewModelScope.launch {
            try {
                val rows = repo.listHistory(room.id, entryId)
                _state.update { it.copy(history = rows) }
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    /** 恢复某条历史：把该条的 before_content 写回块（与网页版口径一致，格式会被清空）。 */
    fun restoreHistory(item: HistoryItem) {
        val blockId = item.blockId
        if (blockId == null) {
            toast("篇级操作不支持恢复")
            return
        }
        val target = item.before?.takeIf { it.isNotBlank() }
        if (target == null) {
            toast("这条记录没有可恢复的旧内容")
            return
        }
        val local = _state.value.blocks.firstOrNull { it.id == blockId }
        if (local == null) {
            toast("对应的内容块已不存在，无法恢复")
            return
        }
        val room = _state.value.currentRoom ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val result = repo.updateBlock(
                    blockId = blockId,
                    version = local.version,
                    content = target,
                    marks = emptyList(),
                    actorName = room.nickname,
                    op = "restore"
                )
                _state.update { it.copy(busy = false) }
                when (result) {
                    is BlockSaveResult.Saved -> {
                        loadReader(quiet = true)
                        toast("已恢复到该版本之前的内容")
                    }
                    is BlockSaveResult.Conflict -> {
                        _state.update {
                            it.copy(
                                conflict = result.latest,
                                pendingEdit = PendingEdit(blockId, target, emptyList())
                            )
                        }
                        toast("这块已被同伴修改，请在冲突弹窗里决定如何恢复")
                    }
                }
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    // ---------------- 成员 ----------------

    /** 成员抽屉开关：打开时立刻拉一次在线状态，之后由 presence 循环每 10s 更新。 */
    fun setMembersSheetOpen(open: Boolean) {
        if (membersSheetOpen == open) return
        membersSheetOpen = open
        if (open) refreshPresence(showToast = false)
    }

    /** 成员抽屉打开时先拉一次；排行榜里的「刷新在线状态」也走这里。 */
    fun refreshMembers() = refreshPresence(showToast = false)

    /** 手动刷新在线状态：先给自己的心跳续期，再拉最新成员与今日字数。 */
    fun refreshPresence(showToast: Boolean = true) {
        val room = _state.value.currentRoom ?: return
        if (_state.value.refreshingMembers) return
        _state.update { it.copy(refreshingMembers = true) }
        viewModelScope.launch {
            try {
                runCatching { repo.heartbeat(room.id) }
                val members = repo.listMembers(room.id)
                val stats = runCatching { repo.roomWordStats(room.id, LogicalDate.of()) }.getOrDefault(emptyMap())
                _state.update { it.copy(members = members, wordStats = stats, onlineOwners = onlineFrom(members)) }
                if (showToast) toast("在线状态已刷新")
            } catch (e: Throwable) {
                fail(e)
            } finally {
                _state.update { it.copy(refreshingMembers = false) }
            }
        }
    }

    fun setNickname(nickname: String, onDone: () -> Unit) {
        val room = _state.value.currentRoom ?: return
        if (nickname.isBlank()) {
            toast("昵称不能为空")
            return
        }
        val trimmed = nickname.trim()
        viewModelScope.launch {
            try {
                repo.setNickname(room.id, trimmed)
                val updated = room.copy(nickname = trimmed)
                _state.update { st ->
                    st.copy(
                        nickname = trimmed,
                        rooms = st.rooms.map { if (it.id == room.id) updated else it },
                        screen = Screen.Diary(updated)
                    )
                }
                loadRoom(updated)
                toast("昵称已更新")
                onDone()
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    fun removeMember(member: Member) {
        viewModelScope.launch {
            try {
                repo.removeMember(member.id)
                refreshMembers()
                toast("已移除成员：" + member.nickname.ifBlank { "未署名" })
            } catch (e: Throwable) {
                fail(e)
            }
        }
    }

    // ---------------- 导出 ----------------
    // 导出已移出 App：改在独立管理端（admin.html）完成，App 不再生成文件。

    // ---------------- 教程 ----------------

    fun markTutorialSeen() {
        uiPrefs.edit()
            .putBoolean(KEY_TUTORIAL_SEEN, true)
            .putInt(KEY_TUTORIAL_VERSION, 2)
            .apply()
        _state.update { it.copy(tutorialSeen = true) }
    }

    // ---------------- 设置 ----------------

    fun openSettings(from: Room?) {
        _state.update { it.copy(screen = Screen.Settings(from)) }
    }

    fun backFromSettings() {
        val from = (_state.value.screen as? Screen.Settings)?.from
        if (from != null) openRoom(from) else openLobby()
    }

    private fun loadReminderIntoState() {
        val local = ReminderSetting(reminderPrefs.time, reminderPrefs.enabled)
        _state.update { it.copy(reminder = local) }
        if (!session.isLoggedIn) return
        viewModelScope.launch {
            runCatching { repo.getReminder() }.getOrNull()?.let { remote ->
                reminderPrefs.time = remote.remindTime
                reminderPrefs.enabled = remote.enabled
                _state.update { it.copy(reminder = remote) }
                ReminderScheduler.restore(getApplication())
            }
        }
    }

    fun saveReminder(time: String, enabled: Boolean) {
        val parsed = ReminderScheduler.parseTime(time)
        if (parsed == null) {
            toast("请选择有效的提醒时间")
            return
        }
        reminderPrefs.time = time
        reminderPrefs.enabled = enabled
        if (enabled) {
            ReminderScheduler.schedule(getApplication(), time)
            ReminderWorker.enqueue(getApplication())
        } else {
            ReminderScheduler.cancel(getApplication())
            NotificationHelper.cancelDaily(getApplication())
        }
        _state.update { it.copy(reminder = ReminderSetting(time, enabled)) }
        toast(if (enabled) "已开启，每天 $time 提醒你" else "已关闭每日提醒")

        viewModelScope.launch {
            runCatching { repo.saveReminder(time, enabled) }
                .onFailure { toast("提醒已在本机生效，但未能同步到云端：${it.message}") }
        }
    }

    fun sendTestNotification() {
        NotificationHelper.showTest(getApplication())
        toast("已发送测试通知，若没看到请检查通知权限")
    }

    fun notificationsEnabled(): Boolean = NotificationHelper.notificationsEnabled(getApplication())

    fun exactAlarmAllowed(): Boolean = ReminderScheduler.isExactAlarmAllowed(getApplication())

    fun nextTriggerLabel(): String = ReminderScheduler.label(reminderPrefs.nextTriggerAt)

    fun logicalToday(): String = LogicalDate.of()

    fun yesterday(): String = Repo.yesterdayKey()

    companion object {
        private const val KEY_TUTORIAL_SEEN = "tutorial_seen"
        private const val KEY_TUTORIAL_VERSION = "tutorial_version"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_RECENT_EMOJIS = "recent_emojis"
        private const val KEY_CLAIM_DECLINED_EMAIL = "claim_auto_declined_email"
        private const val RECENT_EMOJI_SEP = "\u001F"
        private const val MAX_RECENT_EMOJIS = 24

        // 在线状态：心跳 15s、拉取成员 10s、前端每 5s 用本地时间重算一次；
        // 35s 内没有心跳就视为离线（切后台会立刻主动标记离线）。
        private const val HEARTBEAT_MS = 15_000L
        private const val PRESENCE_FETCH_MS = 10_000L
        private const val PRESENCE_TICK_MS = 5_000L
        private const val ONLINE_WINDOW_MS = 35_000L
    }
}
