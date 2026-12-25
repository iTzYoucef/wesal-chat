package com.wesal.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wesal.chat.data.model.ConnectionState
import com.wesal.chat.data.model.Conversation
import com.wesal.chat.data.model.ThemeMode
import com.wesal.chat.ui.components.ReadReceiptIcon
import com.wesal.chat.ui.components.UserAvatar
import com.wesal.chat.ui.components.formatChatTimestamp
import com.wesal.chat.viewmodel.MainUiState

private enum class ChatFilter { ALL, UNREAD, GROUPS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsListScreen(
    uiState: MainUiState,
    onOpenConversation: (String) -> Unit,
    onNewChat: () -> Unit,
    onCreateGroup: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefresh: () -> Unit,
    onToggleTheme: (ThemeMode) -> Unit,
    resolveMediaUrl: (String?) -> String?
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ChatFilter.ALL) }
    val systemDark = isSystemInDarkTheme()
    val effectiveDark = when (uiState.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }

    val filteredConversations = remember(uiState.conversations, searchQuery, filter) {
        uiState.conversations
            .filter { conv ->
                when (filter) {
                    ChatFilter.ALL -> true
                    ChatFilter.UNREAD -> conv.unreadCount > 0
                    ChatFilter.GROUPS -> conv.isGroup
                }
            }
            .filter { conv ->
                val q = searchQuery.trim()
                if (q.isEmpty()) true
                else conv.title.contains(q, ignoreCase = true) ||
                    (conv.lastMessage?.text?.contains(q, ignoreCase = true) == true)
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "وصال",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        val subtitle = if (!uiState.useServerMode) {
                            "بدون خادم • تخزين محلي + Drive"
                        } else when (uiState.connectionState) {
                            ConnectionState.CONNECTED -> "متصل بالخادم الفوري"
                            ConnectionState.CONNECTING -> "جاري الاتصال..."
                            ConnectionState.DISCONNECTED -> "غير متصل - تحقق من الخادم"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (!uiState.useServerMode || uiState.connectionState == ConnectionState.CONNECTED) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        onToggleTheme(if (effectiveDark) ThemeMode.LIGHT else ThemeMode.DARK)
                    }) {
                        Icon(
                            imageVector = if (effectiveDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "تبديل المظهر"
                        )
                    }
                    IconButton(onClick = onCreateGroup) {
                        Icon(Icons.Rounded.GroupAdd, contentDescription = "مجموعة جديدة")
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "تحديث")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "الإعدادات")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNewChat,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp)
            ) {
                Icon(Icons.Rounded.AddComment, contentDescription = "محادثة جديدة")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
        ) {
            if (uiState.useServerMode && uiState.connectionState != ConnectionState.CONNECTED) {
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (uiState.connectionState == ConnectionState.CONNECTING) {
                            "جاري إعادة الاتصال بخادم الدردشة..."
                        } else {
                            "انقطع الاتصال بالخادم (${uiState.serverUrl})"
                        },
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            }

            // Search box
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("ابحث في المحادثات أو الرسائل...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "مسح")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // Filter chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
            ) {
                FilterChip(
                    selected = filter == ChatFilter.ALL,
                    onClick = { filter = ChatFilter.ALL },
                    label = { Text("الكل (${uiState.conversations.size})") }
                )
                FilterChip(
                    selected = filter == ChatFilter.UNREAD,
                    onClick = { filter = ChatFilter.UNREAD },
                    label = { Text("غير مقروءة") }
                )
                FilterChip(
                    selected = filter == ChatFilter.GROUPS,
                    onClick = { filter = ChatFilter.GROUPS },
                    label = { Text("المجموعات") }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (filteredConversations.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "لا توجد محادثات مطابقة",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "اضغط على زر المحادثة الجديدة لبدء التواصل",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(filteredConversations, key = { it.id }) { conv ->
                        val typingNames = uiState.typingByConversation[conv.id]?.values?.toList().orEmpty()
                        ConversationRow(
                            conversation = conv,
                            currentUserId = uiState.currentUser?.id.orEmpty(),
                            typingText = if (typingNames.isNotEmpty()) {
                                if (conv.isGroup) "${typingNames.first()} يكتب..." else "يكتب الآن..."
                            } else null,
                            avatarUrl = resolveMediaUrl(conv.avatarUrl),
                            onClick = { onOpenConversation(conv.id) }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 80.dp, end = 16.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: Conversation,
    currentUserId: String,
    typingText: String?,
    avatarUrl: String?,
    onClick: () -> Unit
) {
    val lastMsg = conversation.lastMessage
    val isMine = lastMsg?.senderId == currentUserId

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UserAvatar(
            name = conversation.title,
            colorHex = conversation.avatarColor,
            imageUrl = avatarUrl,
            isGroup = conversation.isGroup,
            online = conversation.online,
            showOnlineBadge = !conversation.isGroup,
            size = 52.dp
        )

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = conversation.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (conversation.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatChatTimestamp(lastMsg?.createdAt ?: conversation.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (conversation.unreadCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (typingText != null) {
                    Text(
                        text = typingText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    if (isMine && lastMsg != null && lastMsg.type != "system") {
                        ReadReceiptIcon(status = lastMsg.status, size = 16.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    if (lastMsg?.type == "image") {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    } else if (lastMsg?.type == "file") {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    val previewText = when {
                        lastMsg == null -> "ابدأ المحادثة الآن..."
                        lastMsg.type == "image" -> lastMsg.text.ifBlank { "صورة" }
                        lastMsg.type == "file" -> lastMsg.fileName ?: "ملف مرفق"
                        else -> if (conversation.isGroup && !isMine && lastMsg.type != "system") {
                            "${lastMsg.senderName}: ${lastMsg.text}"
                        } else {
                            lastMsg.text
                        }
                    }

                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (conversation.unreadCount > 0) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (conversation.unreadCount > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (conversation.unreadCount > 99) "99+" else conversation.unreadCount.toString(),
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
