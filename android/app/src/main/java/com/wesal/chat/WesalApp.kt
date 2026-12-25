package com.wesal.chat

import android.app.Application
import com.wesal.chat.data.local.PreferencesManager
import com.wesal.chat.data.remote.ApiService
import com.wesal.chat.data.remote.SocketManager

class WesalApp : Application() {
    lateinit var preferences: PreferencesManager
        private set
    lateinit var apiService: ApiService
        private set
    lateinit var socketManager: SocketManager
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = PreferencesManager(this)
        apiService = ApiService()
        socketManager = SocketManager()
    }
}
