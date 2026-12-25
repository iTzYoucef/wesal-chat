package com.wesal.chat.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wesal.chat.WesalApp
import com.wesal.chat.data.model.ChatMessage
import com.wesal.chat.data.model.ConnectionState
import com.wesal.chat.data.model.Conversation
import com.wesal.chat.data.model.ThemeMode
import com.wesal.chat.data.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class MainUiState(
    val isInitializing: Boolean = true,
    val isLoading: Boolean = false,
    val isUploading: Boolean = false,
    val useServerMode: Boolean = false, // Default: works directly without any server!
    val token: String? = null,
    val currentUser: User? = null,
    val serverUrl: String = "http://10.0.2.2:3000",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val connectionState: ConnectionState = ConnectionState.CONNECTED,
    val conversations: List<Conversation> = emptyList(),
    val users: List<User> = emptyList(),
    val activeConversationId: String? = null,
    val messagesByConversation: Map<String, List<ChatMessage>> = emptyMap(),
    val typingByConversation: Map<String, Map<String, String>> = emptyMap(),
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val serverHealthOk: Boolean? = null,
    val lastBackupAt: Long = 0L,
    val storedConversationsCount: Int = 0,
    val storedMessagesCount: Int = 0
) {
    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeConversationId }

    val activeMessages: List<ChatMessage>
        get() = activeConversationId?.let { messagesByConversation[it] }.orEmpty()

    val activeTypingNames: List<String>
        get() = activeConversationId?.let { typingByConversation[it]?.values?.toList() }.orEmpty()
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WesalApp
    private val prefs = app.preferences
    private val local = app.localStore
    private val api = app.apiService
    private val socket = app.socketManager

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val typingStopJobs = mutableMapOf<String, Job>()
    private var outgoingTypingJob: Job? = null

    init {
        observeSocketEvents()
        restoreSession()
    }

    private fun restoreSession() {
        viewModelScope.launch {
            val savedUrl = prefs.getServerUrl()
            val savedTheme = prefs.themeModeFlow.first()
            val savedToken = prefs.getToken()
            val savedUser = prefs.userFlow.first()
            val useServer = prefs.getUseServerMode()
            val lastBackup = prefs.getLastBackupAt()
            val (convCount, msgCount) = local.getStats()

            _uiState.update {
                it.copy(
                    useServerMode = useServer,
                    serverUrl = savedUrl,
                    themeMode = savedTheme,
                    token = savedToken,
                    currentUser = savedUser,
                    lastBackupAt = lastBackup,
                    storedConversationsCount = convCount,
                    storedMessagesCount = msgCount,
                    connectionState = if (useServer) ConnectionState.DISCONNECTED else ConnectionState.CONNECTED,
                    isInitializing = false
                )
            }

            if (!savedToken.isNullOrBlank() && savedUser != null) {
                if (useServer) {
                    connectAndSyncServer(savedUrl, savedToken)
                } else {
                    syncLocalData(savedUser.id)
                }
            }
        }
    }

    private fun syncLocalData(userId: String) {
        val convs = local.getConversations(userId)
        val users = local.searchUsers(userId, "")
        val (convCount, msgCount) = local.getStats()
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.CONNECTED,
                conversations = convs,
                users = users,
                storedConversationsCount = convCount,
                storedMessagesCount = msgCount
            )
        }
    }

    private fun connectAndSyncServer(url: String, token: String) {
        socket.connect(url, token)
        viewModelScope.launch {
            refreshProfileServer(url, token)
            refreshConversations()
            refreshUsers("")
        }
    }

    private suspend fun refreshProfileServer(url: String, token: String) {
        runCatching { api.getMe(url, token) }
            .onSuccess { user ->
                prefs.updateUser(user)
                _uiState.update { it.copy(currentUser = user) }
            }
    }

    private fun observeSocketEvents() {
        viewModelScope.launch {
            socket.connectionState.collect { state ->
                if (_uiState.value.useServerMode) {
                    _uiState.update { it.copy(connectionState = state) }
                    if (state == ConnectionState.CONNECTED) {
                        val activeId = _uiState.value.activeConversationId
                        if (activeId != null) {
                            socket.joinConversation(activeId)
                            socket.markRead(activeId)
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            socket.incomingMessages.collect { msg ->
                if (!_uiState.value.useServerMode) return@collect
                _uiState.update { state ->
                    val existingList = state.messagesByConversation[msg.conversationId].orEmpty()
                    val merged = mutableListOf<ChatMessage>()
                    var replaced = false
                    for (item in existingList) {
                        if (item.id == msg.id || (msg.clientTempId != null && item.clientTempId == msg.clientTempId)) {
                            merged.add(msg)
                            replaced = true
                        } else {
                            merged.add(item)
                        }
                    }
                    if (!replaced) merged.add(msg)
                    merged.sortBy { it.createdAt }
                    state.copy(
                        messagesByConversation = state.messagesByConversation + (msg.conversationId to merged)
                    )
                }
                val state = _uiState.value
                if (state.activeConversationId == msg.conversationId && msg.senderId != state.currentUser?.id) {
                    socket.markRead(msg.conversationId)
                }
            }
        }

        viewModelScope.launch {
            socket.conversationUpdates.collect { updatedConv ->
                if (!_uiState.value.useServerMode) return@collect
                _uiState.update { state ->
                    val list = state.conversations.toMutableList()
                    val idx = list.indexOfFirst { it.id == updatedConv.id }
                    if (idx >= 0) list[idx] = updatedConv else list.add(updatedConv)
                    list.sortByDescending { it.updatedAt }
                    state.copy(conversations = list)
                }
            }
        }

        viewModelScope.launch {
            socket.presenceEvents.collect { event ->
                if (!_uiState.value.useServerMode) return@collect
                _uiState.update { state ->
                    val updatedUsers = state.users.map { user ->
                        if (user.id == event.userId) user.copy(online = event.online, lastSeen = event.lastSeen) else user
                    }
                    val updatedConvs = state.conversations.map { conv ->
                        val updatedMembers = conv.members.map { m ->
                            if (m.id == event.userId) m.copy(online = event.online, lastSeen = event.lastSeen) else m
                        }
                        if (!conv.isGroup && conv.otherUserId == event.userId) {
                            conv.copy(online = event.online, lastSeen = event.lastSeen, members = updatedMembers)
                        } else {
                            conv.copy(members = updatedMembers)
                        }
                    }
                    state.copy(users = updatedUsers, conversations = updatedConvs)
                }
            }
        }

        viewModelScope.launch {
            socket.typingEvents.collect { event ->
                if (!_uiState.value.useServerMode) return@collect
                val key = "${event.conversationId}:${event.userId}"
                typingStopJobs.remove(key)?.cancel()

                _uiState.update { state ->
                    val convMap = state.typingByConversation[event.conversationId].orEmpty().toMutableMap()
                    if (event.isTyping) convMap[event.userId] = event.userName else convMap.remove(event.userId)
                    state.copy(
                        typingByConversation = state.typingByConversation + (event.conversationId to convMap)
                    )
                }

                if (event.isTyping) {
                    typingStopJobs[key] = viewModelScope.launch {
                        delay(4000)
                        _uiState.update { state ->
                            val convMap = state.typingByConversation[event.conversationId].orEmpty().toMutableMap()
                            convMap.remove(event.userId)
                            state.copy(
                                typingByConversation = state.typingByConversation + (event.conversationId to convMap)
                            )
                        }
                    }
                }
            }
        }

        viewModelScope.launch {
            socket.statusEvents.collect { event ->
                if (!_uiState.value.useServerMode) return@collect
                val idSet = event.messageIds.toSet()
                _uiState.update { state ->
                    val currentMsgs = state.messagesByConversation[event.conversationId].orEmpty()
                    val updatedMsgs = currentMsgs.map { msg ->
                        if (msg.id in idSet) {
                            val newStatus = if (event.status == "read" || msg.status == "read") "read" else "delivered"
                            msg.copy(status = newStatus)
                        } else msg
                    }
                    val updatedConvs = state.conversations.map { conv ->
                        val last = conv.lastMessage
                        if (conv.id == event.conversationId && last != null && last.id in idSet) {
                            val newStatus = if (event.status == "read" || last.status == "read") "read" else "delivered"
                            conv.copy(lastMessage = last.copy(status = newStatus))
                        } else conv
                    }
                    state.copy(
                        messagesByConversation = state.messagesByConversation + (event.conversationId to updatedMsgs),
                        conversations = updatedConvs
                    )
                }
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            prefs.saveThemeMode(mode)
            _uiState.update { it.copy(themeMode = mode) }
        }
    }

    fun setUseServerMode(enabled: Boolean) {
        viewModelScope.launch {
            prefs.saveUseServerMode(enabled)
            socket.disconnect()
            prefs.clearSession()
            val (convCount, msgCount) = local.getStats()
            _uiState.update {
                MainUiState(
                    isInitializing = false,
                    useServerMode = enabled,
                    serverUrl = it.serverUrl,
                    themeMode = it.themeMode,
                    lastBackupAt = it.lastBackupAt,
                    storedConversationsCount = convCount,
                    storedMessagesCount = msgCount,
                    connectionState = if (enabled) ConnectionState.DISCONNECTED else ConnectionState.CONNECTED,
                    infoMessage = if (enabled) "تم التبديل إلى وضع الخادم الخارجي" else "تم التبديل إلى وضع بدون خادم (تخزين محلي + Google Drive)"
                )
            }
        }
    }

    fun updateServerUrl(newUrl: String, reconnectIfLoggedIn: Boolean = true) {
        val normalized = prefs.normalizeServerUrl(newUrl)
        viewModelScope.launch {
            prefs.saveServerUrl(normalized)
            _uiState.update { it.copy(serverUrl = normalized, serverHealthOk = null) }
            val token = _uiState.value.token
            if (_uiState.value.useServerMode && reconnectIfLoggedIn && !token.isNullOrBlank()) {
                connectAndSyncServer(normalized, token)
            }
        }
    }

    fun testServerConnection(url: String) {
        val normalized = prefs.normalizeServerUrl(url)
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, serverHealthOk = null) }
            val ok = api.checkHealth(normalized)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    serverHealthOk = ok,
                    infoMessage = if (ok) "تم الاتصال بالخادم بنجاح ✅" else null,
                    errorMessage = if (!ok) "تعذر الوصول إلى الخادم على $normalized" else null
                )
            }
        }
    }

    fun login(email: String, password: String) {
        val state = _uiState.value
        if (!state.useServerMode) {
            viewModelScope.launch {
                local.login(email, password)
                    .onSuccess { (token, user) ->
                        prefs.saveSession(token, user)
                        _uiState.update { it.copy(token = token, currentUser = user, errorMessage = null) }
                        syncLocalData(user.id)
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(errorMessage = err.message ?: "فشل تسجيل الدخول") }
                    }
            }
            return
        }

        val url = state.serverUrl
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { api.login(url, email.trim(), password) }
                .onSuccess { res ->
                    prefs.saveSession(res.token, res.user)
                    _uiState.update {
                        it.copy(isLoading = false, token = res.token, currentUser = res.user, errorMessage = null)
                    }
                    connectAndSyncServer(url, res.token)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "فشل تسجيل الدخول")
                    }
                }
        }
    }

    fun register(name: String, username: String, email: String, password: String) {
        val state = _uiState.value
        if (!state.useServerMode) {
            viewModelScope.launch {
                local.register(name, username, email, password)
                    .onSuccess { (token, user) ->
                        prefs.saveSession(token, user)
                        _uiState.update { it.copy(token = token, currentUser = user, errorMessage = null) }
                        syncLocalData(user.id)
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(errorMessage = err.message ?: "فشل إنشاء الحساب") }
                    }
            }
            return
        }

        val url = state.serverUrl
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { api.register(url, name.trim(), username.trim(), email.trim(), password) }
                .onSuccess { res ->
                    prefs.saveSession(res.token, res.user)
                    _uiState.update {
                        it.copy(isLoading = false, token = res.token, currentUser = res.user, errorMessage = null)
                    }
                    connectAndSyncServer(url, res.token)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = err.message ?: "فشل إنشاء الحساب")
                    }
                }
        }
    }

    fun updateProfile(name: String, bio: String) {
        val state = _uiState.value
        val userId = state.currentUser?.id ?: return
        if (!state.useServerMode) {
            viewModelScope.launch {
                local.updateProfile(userId, name, bio)
                    .onSuccess { updated ->
                        prefs.updateUser(updated)
                        _uiState.update { it.copy(currentUser = updated, infoMessage = "تم تحديث الملف الشخصي ✅") }
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(errorMessage = err.message) }
                    }
            }
            return
        }

        val token = state.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching { api.updateProfile(state.serverUrl, token, name.trim(), bio.trim()) }
                .onSuccess { user ->
                    prefs.updateUser(user)
                    _uiState.update {
                        it.copy(isLoading = false, currentUser = user, infoMessage = "تم تحديث الملف الشخصي")
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun logout() {
        socket.disconnect()
        viewModelScope.launch {
            prefs.clearSession()
            val (convCount, msgCount) = local.getStats()
            _uiState.update {
                MainUiState(
                    isInitializing = false,
                    useServerMode = it.useServerMode,
                    serverUrl = it.serverUrl,
                    themeMode = it.themeMode,
                    lastBackupAt = it.lastBackupAt,
                    storedConversationsCount = convCount,
                    storedMessagesCount = msgCount,
                    connectionState = if (it.useServerMode) ConnectionState.DISCONNECTED else ConnectionState.CONNECTED
                )
            }
        }
    }

    fun refreshConversations() {
        val state = _uiState.value
        if (!state.useServerMode) {
            val uid = state.currentUser?.id ?: return
            syncLocalData(uid)
            return
        }
        val token = state.token ?: return
        viewModelScope.launch {
            runCatching { api.getConversations(state.serverUrl, token) }
                .onSuccess { list -> _uiState.update { it.copy(conversations = list) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun refreshUsers(query: String = "") {
        val state = _uiState.value
        if (!state.useServerMode) {
            val uid = state.currentUser?.id ?: return
            _uiState.update { it.copy(users = local.searchUsers(uid, query)) }
            return
        }
        val token = state.token ?: return
        viewModelScope.launch {
            runCatching { api.searchUsers(state.serverUrl, token, query) }
                .onSuccess { list -> _uiState.update { it.copy(users = list) } }
        }
    }

    fun startDirectChat(targetUserId: String, onReady: (String) -> Unit) {
        val state = _uiState.value
        if (!state.useServerMode) {
            val uid = state.currentUser?.id ?: return
            val conv = local.createOrGetDirectChat(uid, targetUserId)
            syncLocalData(uid)
            onReady(conv.id)
            return
        }
        val token = state.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching { api.createOrGetDirectChat(state.serverUrl, token, targetUserId) }
                .onSuccess { conv ->
                    _uiState.update { cur ->
                        val updated = cur.conversations.filterNot { it.id == conv.id } + conv
                        cur.copy(isLoading = false, conversations = updated.sortedByDescending { it.updatedAt })
                    }
                    onReady(conv.id)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun createGroupChat(name: String, description: String, memberIds: List<String>, onReady: (String) -> Unit) {
        val state = _uiState.value
        if (!state.useServerMode) {
            val uid = state.currentUser?.id ?: return
            local.createGroupChat(uid, name, description, memberIds)
                .onSuccess { conv ->
                    syncLocalData(uid)
                    onReady(conv.id)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message) }
                }
            return
        }
        val token = state.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            runCatching { api.createGroupChat(state.serverUrl, token, name, description, memberIds) }
                .onSuccess { conv ->
                    _uiState.update { cur ->
                        val updated = cur.conversations.filterNot { it.id == conv.id } + conv
                        cur.copy(isLoading = false, conversations = updated.sortedByDescending { it.updatedAt })
                    }
                    onReady(conv.id)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = err.message) }
                }
        }
    }

    fun openConversation(conversationId: String) {
        _uiState.update { it.copy(activeConversationId = conversationId) }
        val state = _uiState.value
        if (!state.useServerMode) {
            val uid = state.currentUser?.id ?: return
            local.markRead(conversationId, uid)
            val (conv, msgs) = local.getMessages(conversationId, uid)
            _uiState.update { cur ->
                val list = cur.conversations.toMutableList()
                if (conv != null) {
                    val idx = list.indexOfFirst { it.id == conv.id }
                    if (idx >= 0) list[idx] = conv else list.add(conv)
                    list.sortByDescending { it.updatedAt }
                }
                cur.copy(
                    conversations = list,
                    messagesByConversation = cur.messagesByConversation + (conversationId to msgs)
                )
            }
            return
        }

        socket.joinConversation(conversationId)
        socket.markRead(conversationId)
        val token = state.token ?: return
        viewModelScope.launch {
            runCatching { api.getMessages(state.serverUrl, token, conversationId) }
                .onSuccess { res ->
                    _uiState.update { cur ->
                        val updatedConvs = cur.conversations.toMutableList()
                        val idx = updatedConvs.indexOfFirst { it.id == res.conversation.id }
                        if (idx >= 0) updatedConvs[idx] = res.conversation.copy(unreadCount = 0)
                        else updatedConvs.add(res.conversation.copy(unreadCount = 0))
                        updatedConvs.sortByDescending { it.updatedAt }
                        cur.copy(
                            conversations = updatedConvs,
                            messagesByConversation = cur.messagesByConversation + (conversationId to res.messages)
                        )
                    }
                    socket.markRead(conversationId)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message) }
                }
        }
    }

    fun closeActiveConversation() {
        if (_uiState.value.useServerMode) {
            _uiState.value.activeConversationId?.let { socket.stopTyping(it) }
        }
        _uiState.update { it.copy(activeConversationId = null) }
    }

    fun onTypingChanged(conversationId: String, hasText: Boolean) {
        if (!_uiState.value.useServerMode) return
        outgoingTypingJob?.cancel()
        if (!hasText) {
            socket.stopTyping(conversationId)
            return
        }
        socket.startTyping(conversationId)
        outgoingTypingJob = viewModelScope.launch {
            delay(2500)
            socket.stopTyping(conversationId)
        }
    }

    fun sendTextMessage(conversationId: String, rawText: String) {
        val text = rawText.trim()
        val me = _uiState.value.currentUser ?: return
        if (text.isEmpty()) return

        if (!_uiState.value.useServerMode) {
            local.sendMessage(conversationId = conversationId, senderId = me.id, type = "text", text = text)
                .onSuccess { (updatedConv, msg) ->
                    val (convCount, msgCount) = local.getStats()
                    _uiState.update { cur ->
                        val msgs = cur.messagesByConversation[conversationId].orEmpty() + msg
                        val convs = (cur.conversations.filterNot { it.id == updatedConv.id } + updatedConv)
                            .sortedByDescending { it.updatedAt }
                        cur.copy(
                            conversations = convs,
                            messagesByConversation = cur.messagesByConversation + (conversationId to msgs),
                            storedConversationsCount = convCount,
                            storedMessagesCount = msgCount
                        )
                    }
                }
            return
        }

        socket.stopTyping(conversationId)
        val tempId = "tmp-${UUID.randomUUID()}"
        appendOptimisticMessage(
            ChatMessage(
                id = tempId,
                clientTempId = tempId,
                conversationId = conversationId,
                senderId = me.id,
                senderName = me.name,
                senderAvatarColor = me.avatarColor,
                type = "text",
                text = text,
                createdAt = System.currentTimeMillis(),
                status = "sending"
            )
        )

        socket.sendMessage(conversationId, tempId, "text", text) { ok, serverMsg, err ->
            handleSendResult(conversationId, tempId, ok, serverMsg, err)
        }
    }

    fun sendAttachment(conversationId: String, uri: Uri, caption: String = "") {
        val state = _uiState.value
        val me = state.currentUser ?: return

        if (!state.useServerMode) {
            viewModelScope.launch {
                _uiState.update { it.copy(isUploading = true, errorMessage = null) }
                val displayName = local.getDisplayName(uri)
                local.copyMediaToLocalStorage(uri)
                    .onSuccess { (localUrl, mime, size) ->
                        val isImage = mime.startsWith("image/")
                        val msgType = if (isImage) "image" else "file"
                        local.sendMessage(
                            conversationId = conversationId,
                            senderId = me.id,
                            type = msgType,
                            text = caption.trim(),
                            fileUrl = localUrl,
                            fileName = displayName,
                            fileMime = mime,
                            fileSize = size
                        ).onSuccess { (updatedConv, msg) ->
                            val (convCount, msgCount) = local.getStats()
                            _uiState.update { cur ->
                                val msgs = cur.messagesByConversation[conversationId].orEmpty() + msg
                                val convs = (cur.conversations.filterNot { it.id == updatedConv.id } + updatedConv)
                                    .sortedByDescending { it.updatedAt }
                                cur.copy(
                                    isUploading = false,
                                    conversations = convs,
                                    messagesByConversation = cur.messagesByConversation + (conversationId to msgs),
                                    storedConversationsCount = convCount,
                                    storedMessagesCount = msgCount
                                )
                            }
                        }.onFailure { err ->
                            _uiState.update { it.copy(isUploading = false, errorMessage = err.message) }
                        }
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(isUploading = false, errorMessage = err.message ?: "تعذر حفظ الملف") }
                    }
            }
            return
        }

        val token = state.token ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isUploading = true, errorMessage = null) }
            runCatching { api.uploadFile(getApplication(), state.serverUrl, token, uri) }
                .onSuccess { uploaded ->
                    _uiState.update { it.copy(isUploading = false) }
                    val msgType = if (uploaded.isImage) "image" else "file"
                    val tempId = "tmp-${UUID.randomUUID()}"
                    appendOptimisticMessage(
                        ChatMessage(
                            id = tempId,
                            clientTempId = tempId,
                            conversationId = conversationId,
                            senderId = me.id,
                            senderName = me.name,
                            senderAvatarColor = me.avatarColor,
                            type = msgType,
                            text = caption.trim(),
                            fileUrl = uploaded.url,
                            fileName = uploaded.originalName,
                            fileMime = uploaded.mimeType,
                            fileSize = uploaded.size,
                            createdAt = System.currentTimeMillis(),
                            status = "sending"
                        )
                    )
                    socket.sendMessage(
                        conversationId = conversationId,
                        clientTempId = tempId,
                        type = msgType,
                        text = caption.trim(),
                        fileUrl = uploaded.url,
                        fileName = uploaded.originalName,
                        fileMime = uploaded.mimeType,
                        fileSize = uploaded.size
                    ) { ok, serverMsg, err ->
                        handleSendResult(conversationId, tempId, ok, serverMsg, err)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isUploading = false, errorMessage = err.message ?: "فشل رفع الملف") }
                }
        }
    }

    /**
     * Save JSON backup to a user-selected document URI (works directly with Google Drive on Android via SAF!).
     */
    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = local.exportBackupJson()
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("تعذر فتح ملف الحفظ")
                }
            }
            result.onSuccess {
                val now = System.currentTimeMillis()
                prefs.saveLastBackupAt(now)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        lastBackupAt = now,
                        infoMessage = "تم حفظ النسخة الاحتياطية بنجاح على Google Drive / الجهاز ✅"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "تعذر حفظ النسخة الاحتياطية: ${err.message}")
                }
            }
        }
    }

    /**
     * Restore JSON backup from a user-selected document URI (Google Drive / Device).
     */
    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val jsonResult = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("تعذر قراءة الملف المختار")
                }
            }
            jsonResult.onSuccess { json ->
                local.importBackupJson(json)
                    .onSuccess { (convCount, msgCount) ->
                        val uid = _uiState.value.currentUser?.id
                        if (uid != null) syncLocalData(uid)
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                storedConversationsCount = convCount,
                                storedMessagesCount = msgCount,
                                infoMessage = "تمت استعادة $convCount محادثة و $msgCount رسالة بنجاح ✅"
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update { it.copy(isLoading = false, errorMessage = err.message ?: "ملف النسخة الاحتياطية غير صالح") }
                    }
            }.onFailure { err ->
                _uiState.update { it.copy(isLoading = false, errorMessage = "تعذر فتح الملف: ${err.message}") }
            }
        }
    }

    private fun appendOptimisticMessage(msg: ChatMessage) {
        _uiState.update { state ->
            val list = state.messagesByConversation[msg.conversationId].orEmpty() + msg
            state.copy(
                messagesByConversation = state.messagesByConversation + (msg.conversationId to list)
            )
        }
    }

    private fun handleSendResult(
        conversationId: String,
        tempId: String,
        ok: Boolean,
        serverMsg: ChatMessage?,
        error: String?
    ) {
        _uiState.update { state ->
            val list = state.messagesByConversation[conversationId].orEmpty().map { item ->
                if (item.clientTempId == tempId || item.id == tempId) {
                    if (ok && serverMsg != null) serverMsg else item.copy(status = "failed")
                } else item
            }
            state.copy(
                messagesByConversation = state.messagesByConversation + (conversationId to list),
                errorMessage = if (!ok) error else state.errorMessage
            )
        }
    }

    fun resolveMediaUrl(relativeOrFull: String?): String? {
        if (relativeOrFull.isNullOrBlank()) return null
        return if (
            relativeOrFull.startsWith("http://") ||
            relativeOrFull.startsWith("https://") ||
            relativeOrFull.startsWith("file://") ||
            relativeOrFull.startsWith("content://")
        ) {
            relativeOrFull
        } else {
            "${_uiState.value.serverUrl.trimEnd('/')}/${relativeOrFull.trimStart('/')}"
        }
    }

    override fun onCleared() {
        super.onCleared()
        socket.disconnect()
    }
}
