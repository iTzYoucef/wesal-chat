package com.wesal.chat.data.model

import com.google.gson.annotations.SerializedName

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class ConnectionState {
    CONNECTED,
    CONNECTING,
    DISCONNECTED
}

data class User(
    val id: String = "",
    val name: String = "",
    val username: String = "",
    val email: String = "",
    val bio: String = "",
    val avatarColor: String = "#0F766E",
    val avatarUrl: String? = null,
    val online: Boolean = false,
    val lastSeen: Long = 0L
)

data class ChatMessage(
    val id: String = "",
    val clientTempId: String? = null,
    val conversationId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderAvatarColor: String = "#0F766E",
    val senderAvatarUrl: String? = null,
    val type: String = "text", // text, image, file, system
    val text: String = "",
    val fileUrl: String? = null,
    val fileName: String? = null,
    val fileMime: String? = null,
    val fileSize: Long? = null,
    val createdAt: Long = 0L,
    val status: String = "sent", // sending, sent, delivered, read, failed
    val readBy: List<String> = emptyList(),
    val deliveredTo: List<String> = emptyList()
)

data class Conversation(
    val id: String = "",
    val isGroup: Boolean = false,
    val title: String = "",
    val description: String = "",
    val avatarColor: String = "#0F766E",
    val avatarUrl: String? = null,
    val online: Boolean = false,
    val lastSeen: Long? = null,
    val otherUserId: String? = null,
    val members: List<User> = emptyList(),
    val adminIds: List<String> = emptyList(),
    val lastMessage: ChatMessage? = null,
    val unreadCount: Int = 0,
    val updatedAt: Long = 0L
)

data class AuthResponse(
    val token: String = "",
    val user: User = User()
)

data class UserResponse(
    val user: User = User()
)

data class UsersResponse(
    val users: List<User> = emptyList()
)

data class ConversationsResponse(
    val conversations: List<Conversation> = emptyList()
)

data class ConversationResponse(
    val conversation: Conversation = Conversation()
)

data class MessagesResponse(
    val conversation: Conversation = Conversation(),
    val messages: List<ChatMessage> = emptyList()
)

data class UploadResponse(
    val url: String = "",
    val filename: String = "",
    val originalName: String = "",
    val mimeType: String = "",
    val size: Long = 0L,
    val isImage: Boolean = false
)

data class ErrorResponse(
    val error: String = ""
)

data class PresenceEvent(
    val userId: String = "",
    val online: Boolean = false,
    val lastSeen: Long = 0L
)

data class TypingEvent(
    val conversationId: String = "",
    val userId: String = "",
    val userName: String = "",
    val isTyping: Boolean = false
)

data class MessageStatusEvent(
    val conversationId: String = "",
    @SerializedName("messageIds") val messageIds: List<String> = emptyList(),
    val status: String = "delivered",
    val userId: String = ""
)
