package com.wesal.chat.ui.components

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.wesal.chat.ui.theme.WesalOnlineGreen
import com.wesal.chat.ui.theme.WesalReadBlue
import com.wesal.chat.ui.theme.WesalReadBlueDark
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun parseHexColor(hex: String?, fallback: Color = Color(0xFF0F766E)): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching { Color(AndroidColor.parseColor(hex)) }.getOrDefault(fallback)
}

fun getInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> "؟"
        parts.size == 1 -> parts[0].take(1)
        else -> "${parts[0].take(1)}${parts[1].take(1)}"
    }
}

fun formatTimeShort(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val fmt = SimpleDateFormat("HH:mm", Locale.ENGLISH)
    return fmt.format(Date(timestamp))
}

fun formatChatTimestamp(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    return when {
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> {
            SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(timestamp))
        }
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR) == 1 -> {
            "أمس"
        }
        else -> {
            SimpleDateFormat("dd/MM", Locale.ENGLISH).format(Date(timestamp))
        }
    }
}

fun formatDateSeparator(timestamp: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    return when {
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR) -> "اليوم"
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR) == 1 -> "أمس"
        else -> SimpleDateFormat("d MMMM yyyy", Locale("ar")).format(Date(timestamp))
    }
}

fun formatLastSeen(lastSeen: Long?): String {
    if (lastSeen == null || lastSeen <= 0L) return "غير متصل"
    val diffMinutes = ((System.currentTimeMillis() - lastSeen) / 60000L).coerceAtLeast(0L)
    return when {
        diffMinutes < 1 -> "آخر ظهور قبل لحظات"
        diffMinutes < 60 -> "آخر ظهور منذ $diffMinutes د"
        diffMinutes < 60 * 24 -> "آخر ظهور الساعة ${formatTimeShort(lastSeen)}"
        else -> "آخر ظهور ${formatChatTimestamp(lastSeen)}"
    }
}

fun formatFileSize(bytes: Long?): String {
    if (bytes == null || bytes <= 0L) return ""
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.ENGLISH, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.ENGLISH, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

@Composable
fun UserAvatar(
    name: String,
    colorHex: String?,
    imageUrl: String? = null,
    isGroup: Boolean = false,
    online: Boolean = false,
    showOnlineBadge: Boolean = false,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier
) {
    val bgColor = parseHexColor(colorHex)
    Box(modifier = modifier.size(size)) {
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(bgColor)
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(bgColor)
            ) {
                if (isGroup) {
                    Icon(
                        imageVector = Icons.Rounded.Group,
                        contentDescription = name,
                        tint = Color.White,
                        modifier = Modifier.size(size * 0.52f)
                    )
                } else {
                    Text(
                        text = getInitials(name),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = (size.value * 0.34f).sp
                    )
                }
            }
        }

        if (showOnlineBadge && online && !isGroup) {
            val dotSize = (size * 0.28f).coerceAtLeast(10.dp)
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(WesalOnlineGreen)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

@Composable
fun ReadReceiptIcon(
    status: String,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val readColor = if (isDark) WesalReadBlueDark else WesalReadBlue

    when (status) {
        "sending" -> Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = "جاري الإرسال",
            tint = mutedColor,
            modifier = modifier.size(size - 2.dp)
        )
        "sent" -> Icon(
            imageVector = Icons.Rounded.Done,
            contentDescription = "تم الإرسال",
            tint = mutedColor,
            modifier = modifier.size(size)
        )
        "delivered" -> Icon(
            imageVector = Icons.Rounded.DoneAll,
            contentDescription = "تم التسليم",
            tint = mutedColor,
            modifier = modifier.size(size)
        )
        "read" -> Icon(
            imageVector = Icons.Rounded.DoneAll,
            contentDescription = "تمت القراءة",
            tint = readColor,
            modifier = modifier.size(size)
        )
        "failed" -> Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = "فشل الإرسال",
            tint = MaterialTheme.colorScheme.error,
            modifier = modifier.size(size)
        )
        else -> Icon(
            imageVector = Icons.Rounded.Done,
            contentDescription = "تم الإرسال",
            tint = mutedColor,
            modifier = modifier.size(size)
        )
    }
}
