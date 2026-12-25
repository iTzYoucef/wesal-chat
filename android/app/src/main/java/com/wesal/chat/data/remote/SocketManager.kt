package com.wesal.chat.data.remote

import com.google.gson.Gson
import com.wesal.chat.data.model.ChatMessage
import com.wesal.chat.data.model.ConnectionState
import com.wesal.chat.data.model.Conversation
import com.wesal.chat.data.model.MessageStatusEvent
import com.wesal.chat.data.model.PresenceEvent
import com.wesal.chat.data.model.TypingEvent
import io.socket.client.Ack
import io.socket.client.IO
import io.socket.client.Socket
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class SocketManager {
    private val gson = Gson()
    private var socket: Socket? = null
    private var currentUrl: String? = null
    private var currentToken: String? = null

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _incomingMessages = MutableSharedFlow<ChatMessage>(extraBufferCapacity = 64)
    val incomingMessages: SharedFlow<ChatMessage> = _incomingMessages.asSharedFlow()

    private val _conversationUpdates = MutableSharedFlow<Conversation>(extraBufferCapacity = 64)
    val conversationUpdates: SharedFlow<Conversation> = _conversationUpdates.asSharedFlow()

    private val _presenceEvents = MutableSharedFlow<PresenceEvent>(extraBufferCapacity = 64)
    val presenceEvents: SharedFlow<PresenceEvent> = _presenceEvents.asSharedFlow()

    private val _typingEvents = MutableSharedFlow<TypingEvent>(extraBufferCapacity = 64)
    val typingEvents: SharedFlow<TypingEvent> = _typingEvents.asSharedFlow()

    private val _statusEvents = MutableSharedFlow<MessageStatusEvent>(extraBufferCapacity = 64)
    val statusEvents: SharedFlow<MessageStatusEvent> = _statusEvents.asSharedFlow()

    fun connect(baseUrl: String, token: String) {
        val cleanUrl = baseUrl.trimEnd('/')
        if (socket != null && currentUrl == cleanUrl && currentToken == token && socket?.connected() == true) {
            return
        }
        disconnect()
        currentUrl = cleanUrl
        currentToken = token
        _connectionState.value = ConnectionState.CONNECTING

        try {
            val options = IO.Options.builder()
                .setAuth(mapOf("token" to token))
                .setReconnection(true)
                .setReconnectionAttempts(Int.MAX_VALUE)
                .setReconnectionDelay(1500)
                .setTransports(arrayOf("websocket", "polling"))
                .build()

            val s = IO.socket(cleanUrl, options)

            s.on(Socket.EVENT_CONNECT) {
                _connectionState.value = ConnectionState.CONNECTED
            }
            s.on(Socket.EVENT_DISCONNECT) {
                _connectionState.value = ConnectionState.DISCONNECTED
            }
            s.on(Socket.EVENT_CONNECT_ERROR) {
                _connectionState.value = ConnectionState.DISCONNECTED
            }

            s.on("message:new") { args ->
                args.firstOrNull()?.toString()?.let { json ->
                    runCatching { gson.fromJson(json, ChatMessage::class.java) }
                        .getOrNull()
                        ?.let { _incomingMessages.tryEmit(it) }
                }
            }

            s.on("conversation:updated") { args ->
                args.firstOrNull()?.toString()?.let { json ->
                    runCatching { gson.fromJson(json, Conversation::class.java) }
                        .getOrNull()
                        ?.let { _conversationUpdates.tryEmit(it) }
                }
            }

            s.on("user:presence") { args ->
                args.firstOrNull()?.toString()?.let { json ->
                    runCatching { gson.fromJson(json, PresenceEvent::class.java) }
                        .getOrNull()
                        ?.let { _presenceEvents.tryEmit(it) }
                }
            }

            s.on("typing:update") { args ->
                args.firstOrNull()?.toString()?.let { json ->
                    runCatching { gson.fromJson(json, TypingEvent::class.java) }
                        .getOrNull()
                        ?.let { _typingEvents.tryEmit(it) }
                }
            }

            s.on("message:status") { args ->
                args.firstOrNull()?.toString()?.let { json ->
                    runCatching { gson.fromJson(json, MessageStatusEvent::class.java) }
                        .getOrNull()
                        ?.let { _statusEvents.tryEmit(it) }
                }
            }

            socket = s
            s.connect()
        } catch (_: Exception) {
            _connectionState.value = ConnectionState.DISCONNECTED
        }
    }

    fun joinConversation(conversationId: String) {
        val payload = JSONObject().put("conversationId", conversationId)
        socket?.emit("conversation:join", payload)
    }

    fun sendMessage(
        conversationId: String,
        clientTempId: String,
        type: String,
        text: String,
        fileUrl: String? = null,
        fileName: String? = null,
        fileMime: String? = null,
        fileSize: Long? = null,
        onResult: (Boolean, ChatMessage?, String?) -> Unit
    ) {
        val s = socket
        if (s == null || !s.connected()) {
            onResult(false, null, "غير متصل بالخادم حالياً")
            return
        }

        val payload = JSONObject().apply {
            put("conversationId", conversationId)
            put("clientTempId", clientTempId)
            put("type", type)
            put("text", text)
            if (fileUrl != null) put("fileUrl", fileUrl)
            if (fileName != null) put("fileName", fileName)
            if (fileMime != null) put("fileMime", fileMime)
            if (fileSize != null) put("fileSize", fileSize)
        }

        s.emit("message:send", payload, Ack { args ->
            val obj = args.firstOrNull() as? JSONObject
            if (obj != null && obj.optBoolean("ok", false)) {
                val msgObj = obj.optJSONObject("message")
                val parsed = msgObj?.let {
                    runCatching { gson.fromJson(it.toString(), ChatMessage::class.java) }.getOrNull()
                }
                onResult(true, parsed, null)
            } else {
                onResult(false, null, obj?.optString("error") ?: "فشل إرسال الرسالة")
            }
        })
    }

    fun markRead(conversationId: String) {
        val payload = JSONObject().put("conversationId", conversationId)
        socket?.emit("message:read", payload)
    }

    fun startTyping(conversationId: String) {
        val payload = JSONObject().put("conversationId", conversationId)
        socket?.emit("typing:start", payload)
    }

    fun stopTyping(conversationId: String) {
        val payload = JSONObject().put("conversationId", conversationId)
        socket?.emit("typing:stop", payload)
    }

    fun disconnect() {
        socket?.off()
        socket?.disconnect()
        socket = null
        currentUrl = null
        currentToken = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }
}
