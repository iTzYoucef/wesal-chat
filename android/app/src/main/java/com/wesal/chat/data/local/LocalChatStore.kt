package com.wesal.chat.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.wesal.chat.data.model.ChatMessage
import com.wesal.chat.data.model.Conversation
import com.wesal.chat.data.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class LocalAccount(
    val user: User,
    val passwordHash: String
)

data class LocalConversationRecord(
    val id: String,
    val isGroup: Boolean,
    val name: String? = null,
    val description: String? = null,
    val avatarColor: String = "#0F766E",
    val memberIds: List<String> = emptyList(),
    val adminIds: List<String> = emptyList(),
    val createdBy: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class LocalMessageRecord(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val type: String = "text", // text, image, file, system
    val text: String = "",
    val fileUrl: String? = null, // local file:// path or remote URL
    val fileName: String? = null,
    val fileMime: String? = null,
    val fileSize: Long? = null,
    val createdAt: Long = 0L,
    val readBy: List<String> = emptyList()
)

data class LocalDatabase(
    val version: Int = 1,
    val accounts: MutableList<LocalAccount> = mutableListOf(),
    val conversations: MutableList<LocalConversationRecord> = mutableListOf(),
    val messages: MutableList<LocalMessageRecord> = mutableListOf(),
    val updatedAt: Long = System.currentTimeMillis()
)

class LocalChatStore(private val context: Context) {
    private val gson = Gson()
    private val dbFile = File(context.filesDir, "wesal_local_db.json")
    private val mediaDir = File(context.filesDir, "media").apply { mkdirs() }
    private val lock = Any()

    private var db: LocalDatabase = loadOrSeed()

    private val avatarPalette = listOf(
        "#0F766E", "#0284C7", "#7C3AED", "#DB2777",
        "#D97706", "#059669", "#4F46E5", "#DC2626"
    )

    private fun simpleHash(input: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest("wesal:$input".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun loadOrSeed(): LocalDatabase {
        if (dbFile.exists()) {
            val loaded = runCatching {
                gson.fromJson(dbFile.readText(Charsets.UTF_8), LocalDatabase::class.java)
            }.getOrNull()
            if (loaded != null && loaded.accounts.isNotEmpty()) {
                return loaded
            }
        }
        return createSeedDatabase().also { saveDatabaseLocked(it) }
    }

    private fun createSeedDatabase(): LocalDatabase {
        val now = System.currentTimeMillis()
        val passHash = simpleHash("123456")

        val ahmed = User(
            id = "u-ahmed",
            name = "أحمد المنصور",
            username = "ahmed",
            email = "ahmed@wesal.app",
            bio = "مطور تطبيقات أندرويد • متاح للدردشة",
            avatarColor = "#0F766E",
            online = true,
            lastSeen = now
        )
        val sara = User(
            id = "u-sara",
            name = "سارة العلي",
            username = "sara",
            email = "sara@wesal.app",
            bio = "مصممة واجهات وتجربة مستخدم",
            avatarColor = "#7C3AED",
            online = true,
            lastSeen = now - 60_000L * 4
        )
        val omar = User(
            id = "u-omar",
            name = "عمر خالد",
            username = "omar",
            email = "omar@wesal.app",
            bio = "مهندس برمجيات خلفية",
            avatarColor = "#D97706",
            online = false,
            lastSeen = now - 60_000L * 18
        )

        val directConv = LocalConversationRecord(
            id = "c-ahmed-sara",
            isGroup = false,
            avatarColor = sara.avatarColor,
            memberIds = listOf(ahmed.id, sara.id),
            adminIds = listOf(ahmed.id, sara.id),
            createdBy = ahmed.id,
            createdAt = now - 60_000L * 60,
            updatedAt = now - 60_000L * 10
        )

        val welcomeGroup = LocalConversationRecord(
            id = "c-welcome-group",
            isGroup = true,
            name = "مجموعة الترحيب — وصال",
            description = "مجموعة تجريبية تعمل مباشرة بدون خادم مع حفظ احتياطي على Google Drive",
            avatarColor = "#0284C7",
            memberIds = listOf(ahmed.id, sara.id, omar.id),
            adminIds = listOf(ahmed.id),
            createdBy = ahmed.id,
            createdAt = now - 60_000L * 120,
            updatedAt = now - 60_000L * 5
        )

        val messages = mutableListOf(
            LocalMessageRecord(
                id = UUID.randomUUID().toString(),
                conversationId = directConv.id,
                senderId = sara.id,
                text = "أهلاً أحمد! التطبيق الآن يعمل مباشرة بدون خادم 🎉",
                createdAt = now - 60_000L * 25,
                readBy = listOf(sara.id, ahmed.id)
            ),
            LocalMessageRecord(
                id = UUID.randomUUID().toString(),
                conversationId = directConv.id,
                senderId = ahmed.id,
                text = "ممتاز! ويمكنك حفظ واستعادة كل الرسائل عبر Google Drive من الإعدادات.",
                createdAt = now - 60_000L * 18,
                readBy = listOf(ahmed.id, sara.id)
            ),
            LocalMessageRecord(
                id = UUID.randomUUID().toString(),
                conversationId = directConv.id,
                senderId = sara.id,
                text = "جرّب إرسال صورة أو ملف أو إنشاء مجموعة جديدة الآن!",
                createdAt = now - 60_000L * 10,
                readBy = listOf(sara.id)
            ),
            LocalMessageRecord(
                id = UUID.randomUUID().toString(),
                conversationId = welcomeGroup.id,
                senderId = ahmed.id,
                text = "مرحباً بكم في وصال! جميع رسائلك محفوظة على هاتفك وتقدر تنسخها إلى Google Drive.",
                createdAt = now - 60_000L * 50,
                readBy = listOf(ahmed.id, sara.id, omar.id)
            ),
            LocalMessageRecord(
                id = UUID.randomUUID().toString(),
                conversationId = welcomeGroup.id,
                senderId = omar.id,
                text = "واجهة سريعة وسلسة وتدعم الوضع الليلي والفاتح ✅",
                createdAt = now - 60_000L * 5,
                readBy = listOf(omar.id, sara.id)
            )
        )

        return LocalDatabase(
            version = 1,
            accounts = mutableListOf(
                LocalAccount(ahmed, passHash),
                LocalAccount(sara, passHash),
                LocalAccount(omar, passHash)
            ),
            conversations = mutableListOf(directConv, welcomeGroup),
            messages = messages,
            updatedAt = now
        )
    }

    private fun saveDatabaseLocked(data: LocalDatabase = db) {
        val updated = data.copy(updatedAt = System.currentTimeMillis())
        val tmp = File(context.filesDir, "wesal_local_db.tmp")
        tmp.writeText(gson.toJson(updated), Charsets.UTF_8)
        tmp.renameTo(dbFile)
        db = updated
    }

    private fun findUserLocked(userId: String): User? =
        db.accounts.firstOrNull { it.user.id == userId }?.user

    fun login(identifier: String, password: String): Result<Pair<String, User>> = synchronized(lock) {
        val clean = identifier.trim().lowercase()
        val pass = password
        if (clean.isEmpty() || pass.isEmpty()) {
            return Result.failure(IllegalArgumentException("أدخل البريد الإلكتروني وكلمة المرور"))
        }
        val account = db.accounts.firstOrNull {
            it.user.email.lowercase() == clean || it.user.username.lowercase() == clean
        } ?: return Result.failure(IllegalArgumentException("الحساب غير موجود، أنشئ حساباً جديداً أو اختر حساباً تجريبياً"))

        if (account.passwordHash != simpleHash(pass)) {
            return Result.failure(IllegalArgumentException("كلمة المرور غير صحيحة"))
        }

        val updatedUser = account.user.copy(online = true, lastSeen = System.currentTimeMillis())
        val idx = db.accounts.indexOfFirst { it.user.id == updatedUser.id }
        if (idx >= 0) db.accounts[idx] = account.copy(user = updatedUser)
        saveDatabaseLocked()
        return Result.success("local-${updatedUser.id}" to updatedUser)
    }

    fun register(
        name: String,
        username: String,
        email: String,
        password: String
    ): Result<Pair<String, User>> = synchronized(lock) {
        val cleanName = name.trim()
        val cleanEmail = email.trim().lowercase()
        val cleanUser = username.trim().lowercase().replace(Regex("\\s+"), "")
            .ifBlank { cleanEmail.substringBefore("@").replace(Regex("[^a-z0-9._-]"), "") }
            .ifBlank { "user${System.currentTimeMillis() % 10000}" }

        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("الاسم يجب أن يتكون من حرفين على الأقل"))
        }
        if (!cleanEmail.contains("@")) {
            return Result.failure(IllegalArgumentException("يرجى إدخال بريد إلكتروني صحيح"))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("كلمة المرور يجب أن تكون 6 أحرف على الأقل"))
        }
        if (db.accounts.any { it.user.email.lowercase() == cleanEmail }) {
            return Result.failure(IllegalArgumentException("البريد الإلكتروني مستخدم بالفعل"))
        }
        if (db.accounts.any { it.user.username.lowercase() == cleanUser }) {
            return Result.failure(IllegalArgumentException("اسم المستخدم محجوز، اختر اسماً آخر"))
        }

        val user = User(
            id = "u-${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            username = cleanUser,
            email = cleanEmail,
            bio = "مستخدم جديد في وصال",
            avatarColor = avatarPalette[db.accounts.size % avatarPalette.size],
            online = true,
            lastSeen = System.currentTimeMillis()
        )
        db.accounts.add(LocalAccount(user, simpleHash(password)))

        // Auto-add to welcome group
        val grpIdx = db.conversations.indexOfFirst { it.id == "c-welcome-group" }
        if (grpIdx >= 0) {
            val grp = db.conversations[grpIdx]
            if (user.id !in grp.memberIds) {
                db.conversations[grpIdx] = grp.copy(memberIds = grp.memberIds + user.id)
            }
        }
        saveDatabaseLocked()
        return Result.success("local-${user.id}" to user)
    }

    fun updateProfile(userId: String, name: String, bio: String): Result<User> = synchronized(lock) {
        val cleanName = name.trim()
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("الاسم قصير جداً"))
        }
        val idx = db.accounts.indexOfFirst { it.user.id == userId }
        if (idx < 0) return Result.failure(IllegalArgumentException("المستخدم غير موجود"))
        val updated = db.accounts[idx].user.copy(name = cleanName, bio = bio.trim())
        db.accounts[idx] = db.accounts[idx].copy(user = updated)
        saveDatabaseLocked()
        return Result.success(updated)
    }

    fun searchUsers(currentUserId: String, query: String): List<User> = synchronized(lock) {
        val q = query.trim().lowercase()
        db.accounts
            .map { it.user }
            .filter { it.id != currentUserId }
            .filter {
                q.isEmpty() ||
                    it.name.lowercase().contains(q) ||
                    it.username.lowercase().contains(q) ||
                    it.email.lowercase().contains(q)
            }
            .sortedWith(compareByDescending<User> { it.online }.thenBy { it.name })
    }

    fun getConversations(currentUserId: String): List<Conversation> = synchronized(lock) {
        db.conversations
            .filter { currentUserId in it.memberIds }
            .map { formatConversationLocked(it, currentUserId) }
            .sortedByDescending { it.updatedAt }
    }

    fun createOrGetDirectChat(currentUserId: String, targetUserId: String): Conversation = synchronized(lock) {
        val existing = db.conversations.firstOrNull {
            !it.isGroup && it.memberIds.size == 2 &&
                currentUserId in it.memberIds && targetUserId in it.memberIds
        }
        if (existing != null) {
            return formatConversationLocked(existing, currentUserId)
        }
        val target = findUserLocked(targetUserId)
        val now = System.currentTimeMillis()
        val created = LocalConversationRecord(
            id = "c-${UUID.randomUUID().toString().take(8)}",
            isGroup = false,
            avatarColor = target?.avatarColor ?: avatarPalette.first(),
            memberIds = listOf(currentUserId, targetUserId),
            adminIds = listOf(currentUserId, targetUserId),
            createdBy = currentUserId,
            createdAt = now,
            updatedAt = now
        )
        db.conversations.add(created)
        saveDatabaseLocked()
        formatConversationLocked(created, currentUserId)
    }

    fun createGroupChat(
        currentUserId: String,
        name: String,
        description: String,
        memberIds: List<String>
    ): Result<Conversation> = synchronized(lock) {
        val cleanName = name.trim()
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("أدخل اسماً مناسباً للمجموعة"))
        }
        val members = (memberIds + currentUserId).distinct()
            .filter { id -> db.accounts.any { it.user.id == id } }
        if (members.size < 2) {
            return Result.failure(IllegalArgumentException("اختر عضواً واحداً على الأقل"))
        }
        val now = System.currentTimeMillis()
        val conv = LocalConversationRecord(
            id = "g-${UUID.randomUUID().toString().take(8)}",
            isGroup = true,
            name = cleanName,
            description = description.trim(),
            avatarColor = avatarPalette[db.conversations.size % avatarPalette.size],
            memberIds = members,
            adminIds = listOf(currentUserId),
            createdBy = currentUserId,
            createdAt = now,
            updatedAt = now
        )
        db.conversations.add(conv)
        db.messages.add(
            LocalMessageRecord(
                id = UUID.randomUUID().toString(),
                conversationId = conv.id,
                senderId = currentUserId,
                type = "system",
                text = "تم إنشاء المجموعة \"$cleanName\"",
                createdAt = now,
                readBy = members
            )
        )
        saveDatabaseLocked()
        Result.success(formatConversationLocked(conv, currentUserId))
    }

    fun getMessages(conversationId: String, currentUserId: String): Pair<Conversation?, List<ChatMessage>> =
        synchronized(lock) {
            val conv = db.conversations.firstOrNull { it.id == conversationId } ?: return null to emptyList()
            val msgs = db.messages
                .filter { it.conversationId == conversationId }
                .sortedBy { it.createdAt }
                .map { formatMessageLocked(it, conv) }
            formatConversationLocked(conv, currentUserId) to msgs
        }

    fun markRead(conversationId: String, currentUserId: String) = synchronized(lock) {
        var changed = false
        for (i in db.messages.indices) {
            val m = db.messages[i]
            if (m.conversationId == conversationId && m.senderId != currentUserId && currentUserId !in m.readBy) {
                db.messages[i] = m.copy(readBy = m.readBy + currentUserId)
                changed = true
            }
        }
        if (changed) saveDatabaseLocked()
    }

    fun sendMessage(
        conversationId: String,
        senderId: String,
        type: String,
        text: String,
        fileUrl: String? = null,
        fileName: String? = null,
        fileMime: String? = null,
        fileSize: Long? = null
    ): Result<Pair<Conversation, ChatMessage>> = synchronized(lock) {
        val convIdx = db.conversations.indexOfFirst { it.id == conversationId }
        if (convIdx < 0) return Result.failure(IllegalArgumentException("المحادثة غير موجودة"))
        val conv = db.conversations[convIdx]
        val now = System.currentTimeMillis()
        val msg = LocalMessageRecord(
            id = UUID.randomUUID().toString(),
            conversationId = conversationId,
            senderId = senderId,
            type = type,
            text = text.trim(),
            fileUrl = fileUrl,
            fileName = fileName,
            fileMime = fileMime,
            fileSize = fileSize,
            createdAt = now,
            readBy = listOf(senderId)
        )
        db.messages.add(msg)
        val updatedConv = conv.copy(updatedAt = now)
        db.conversations[convIdx] = updatedConv
        saveDatabaseLocked()
        Result.success(formatConversationLocked(updatedConv, senderId) to formatMessageLocked(msg, updatedConv))
    }

    suspend fun copyMediaToLocalStorage(uri: Uri): Result<Triple<String, String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val mime = resolver.getType(uri) ?: "application/octet-stream"
                var displayName = "file-${System.currentTimeMillis()}"
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = c.getString(idx) ?: displayName
                    }
                }
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val dest = File(mediaDir, "${System.currentTimeMillis()}-$safeName")
                resolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                } ?: error("تعذر قراءة الملف المختار")
                Triple("file://${dest.absolutePath}", mime, dest.length())
            }
        }

    fun getDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx) ?: "ملف مرفق"
            }
        }
        return "ملف مرفق"
    }

    fun getStats(): Pair<Int, Int> = synchronized(lock) {
        db.conversations.size to db.messages.size
    }

    fun exportBackupJson(): String = synchronized(lock) {
        gson.toJson(db)
    }

    fun importBackupJson(json: String): Result<Pair<Int, Int>> = synchronized(lock) {
        runCatching {
            val parsed = gson.fromJson(json, LocalDatabase::class.java)
                ?: error("ملف النسخة الاحتياطية غير صالح")
            if (parsed.accounts.isEmpty()) error("النسخة الاحتياطية لا تحتوي على حسابات صالحة")
            saveDatabaseLocked(parsed)
            parsed.conversations.size to parsed.messages.size
        }
    }

    private fun formatMessageLocked(msg: LocalMessageRecord, conv: LocalConversationRecord): ChatMessage {
        val sender = findUserLocked(msg.senderId)
        val others = conv.memberIds.filter { it != msg.senderId }
        val status = when {
            others.isEmpty() -> "read"
            others.all { it in msg.readBy } -> "read"
            else -> "delivered"
        }
        return ChatMessage(
            id = msg.id,
            conversationId = msg.conversationId,
            senderId = msg.senderId,
            senderName = sender?.name ?: "مستخدم",
            senderAvatarColor = sender?.avatarColor ?: "#0F766E",
            senderAvatarUrl = sender?.avatarUrl,
            type = msg.type,
            text = msg.text,
            fileUrl = msg.fileUrl,
            fileName = msg.fileName,
            fileMime = msg.fileMime,
            fileSize = msg.fileSize,
            createdAt = msg.createdAt,
            status = status,
            readBy = msg.readBy
        )
    }

    private fun formatConversationLocked(
        conv: LocalConversationRecord,
        currentUserId: String
    ): Conversation {
        val members = conv.memberIds.mapNotNull { findUserLocked(it) }
        val msgs = db.messages.filter { it.conversationId == conv.id }.sortedBy { it.createdAt }
        val lastMsg = msgs.lastOrNull()?.let { formatMessageLocked(it, conv) }
        val unread = msgs.count { it.senderId != currentUserId && currentUserId !in it.readBy }
        val other = if (!conv.isGroup) members.firstOrNull { it.id != currentUserId } ?: members.firstOrNull() else null

        return Conversation(
            id = conv.id,
            isGroup = conv.isGroup,
            title = if (conv.isGroup) conv.name ?: "مجموعة جديدة" else other?.name ?: "محادثة",
            description = conv.description ?: "",
            avatarColor = if (conv.isGroup) conv.avatarColor else other?.avatarColor ?: "#0F766E",
            avatarUrl = other?.avatarUrl,
            online = if (conv.isGroup) false else other?.online == true,
            lastSeen = other?.lastSeen,
            otherUserId = other?.id,
            members = members,
            adminIds = conv.adminIds,
            lastMessage = lastMsg,
            unreadCount = unread,
            updatedAt = lastMsg?.createdAt ?: conv.updatedAt
        )
    }
}
