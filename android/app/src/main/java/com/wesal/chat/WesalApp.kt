package com.wesal.chat

import android.app.Application
import com.wesal.chat.data.local.LocalChatStore
import com.wesal.chat.data.local.PreferencesManager
import com.wesal.chat.data.remote.ApiService
import com.wesal.chat.data.remote.SocketManager

class WesalApp : Application() {
    lateinit var preferences: PreferencesManager
        private set
    lateinit var localStore: LocalChatStore
        private set
    lateinit var apiService: ApiService
        private set
    lateinit var socketManager: SocketManager
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = PreferencesManager(this)
        localStore = LocalChatStore(this)
        apiService = ApiService()
        socketManager = SocketManager()
    }
}
