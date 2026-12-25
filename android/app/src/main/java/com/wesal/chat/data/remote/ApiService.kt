package com.wesal.chat.data.remote

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.gson.Gson
import com.wesal.chat.data.model.AuthResponse
import com.wesal.chat.data.model.Conversation
import com.wesal.chat.data.model.ConversationResponse
import com.wesal.chat.data.model.ConversationsResponse
import com.wesal.chat.data.model.ErrorResponse
import com.wesal.chat.data.model.MessagesResponse
import com.wesal.chat.data.model.UploadResponse
import com.wesal.chat.data.model.User
import com.wesal.chat.data.model.UserResponse
import com.wesal.chat.data.model.UsersResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiException(message: String, val code: Int = 0) : IOException(message)

class ApiService {
    private val gson = Gson()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun parseError(body: String, fallback: String): String {
        return runCatching {
            val err = gson.fromJson(body, ErrorResponse::class.java)
            err?.error?.takeIf { it.isNotBlank() } ?: fallback
        }.getOrDefault(fallback)
    }

    private suspend inline fun <reified T> execute(request: Request): T = withContext(Dispatchers.IO) {
        try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val message = parseError(rawBody, "خطأ في الاتصال بالخادم (${response.code})")
                    throw ApiException(message, response.code)
                }
                gson.fromJson(rawBody, T::class.java)
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("تعذر الاتصال بالخادم، تأكد من تشغيله وصحة العنوان (${e.localizedMessage ?: "خطأ شبكة"})")
        }
    }

    suspend fun checkHealth(baseUrl: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/health")
                .get()
                .build()
            client.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun login(baseUrl: String, email: String, password: String): AuthResponse {
        val payload = gson.toJson(mapOf("email" to email, "password" to password))
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/auth/login")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        return execute(request)
    }

    suspend fun register(
        baseUrl: String,
        name: String,
        username: String,
        email: String,
        password: String
    ): AuthResponse {
        val payload = gson.toJson(
            mapOf(
                "name" to name,
                "username" to username,
                "email" to email,
                "password" to password
            )
        )
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/auth/register")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        return execute(request)
    }

    suspend fun getMe(baseUrl: String, token: String): User {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/auth/me")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return execute<UserResponse>(request).user
    }

    suspend fun updateProfile(baseUrl: String, token: String, name: String, bio: String): User {
        val payload = gson.toJson(mapOf("name" to name, "bio" to bio))
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/auth/me")
            .header("Authorization", "Bearer $token")
            .put(payload.toRequestBody(jsonMedia))
            .build()
        return execute<UserResponse>(request).user
    }

    suspend fun searchUsers(baseUrl: String, token: String, query: String): List<User> {
        val encoded = withContext(Dispatchers.IO) { URLEncoder.encode(query, "UTF-8") }
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/users?q=$encoded")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return execute<UsersResponse>(request).users
    }

    suspend fun getConversations(baseUrl: String, token: String): List<Conversation> {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/conversations")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return execute<ConversationsResponse>(request).conversations
    }

    suspend fun createOrGetDirectChat(baseUrl: String, token: String, targetUserId: String): Conversation {
        val payload = gson.toJson(mapOf("targetUserId" to targetUserId))
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/conversations/direct")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        return execute<ConversationResponse>(request).conversation
    }

    suspend fun createGroupChat(
        baseUrl: String,
        token: String,
        name: String,
        description: String,
        memberIds: List<String>
    ): Conversation {
        val payload = gson.toJson(
            mapOf(
                "name" to name,
                "description" to description,
                "memberIds" to memberIds
            )
        )
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/conversations/group")
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody(jsonMedia))
            .build()
        return execute<ConversationResponse>(request).conversation
    }

    suspend fun getMessages(baseUrl: String, token: String, conversationId: String): MessagesResponse {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/conversations/$conversationId/messages?limit=150")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return execute(request)
    }

    suspend fun uploadFile(
        context: Context,
        baseUrl: String,
        token: String,
        uri: Uri
    ): UploadResponse = withContext(Dispatchers.IO) {
        val contentResolver = context.contentResolver
        val mimeType = contentResolver.getType(uri) ?: "application/octet-stream"
        var displayName = "attachment"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    displayName = cursor.getString(idx) ?: displayName
                }
            }
        }

        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw ApiException("تعذر قراءة الملف المختار")

        if (bytes.size > 15 * 1024 * 1024) {
            throw ApiException("حجم الملف يتجاوز الحد المسموح به (15 ميجابايت)")
        }

        val fileBody = bytes.toRequestBody(mimeType.toMediaTypeOrNull())
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", displayName, fileBody)
            .build()

        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/upload")
            .header("Authorization", "Bearer $token")
            .post(multipart)
            .build()

        execute(request)
    }
}
