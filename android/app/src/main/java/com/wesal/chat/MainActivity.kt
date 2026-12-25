package com.wesal.chat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.wesal.chat.ui.screens.AuthScreen
import com.wesal.chat.ui.screens.ChatRoomScreen
import com.wesal.chat.ui.screens.ChatsListScreen
import com.wesal.chat.ui.screens.CreateGroupScreen
import com.wesal.chat.ui.screens.NewChatScreen
import com.wesal.chat.ui.screens.SettingsScreen
import com.wesal.chat.ui.theme.WesalTheme
import com.wesal.chat.viewmodel.ChatViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WesalRootApp()
        }
    }
}

@Composable
private fun WesalRootApp(viewModel: ChatViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.errorMessage, uiState.infoMessage) {
        val msg = uiState.infoMessage ?: uiState.errorMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    WesalTheme(themeMode = uiState.themeMode) {
        Scaffold(
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { _ ->
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    uiState.isInitializing -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    uiState.token.isNullOrBlank() || uiState.currentUser == null -> {
                        AuthScreen(
                            uiState = uiState,
                            onLogin = viewModel::login,
                            onRegister = viewModel::register,
                            onUpdateServerUrl = { viewModel.updateServerUrl(it, reconnectIfLoggedIn = false) },
                            onTestServer = viewModel::testServerConnection
                        )
                    }

                    else -> {
                        val navController = rememberNavController()
                        NavHost(
                            navController = navController,
                            startDestination = "chats"
                        ) {
                            composable("chats") {
                                ChatsListScreen(
                                    uiState = uiState,
                                    onOpenConversation = { id -> navController.navigate("chat/$id") },
                                    onNewChat = { navController.navigate("new_chat") },
                                    onCreateGroup = { navController.navigate("create_group") },
                                    onOpenSettings = { navController.navigate("settings") },
                                    onRefresh = viewModel::refreshConversations,
                                    onToggleTheme = viewModel::setThemeMode,
                                    resolveMediaUrl = viewModel::resolveMediaUrl
                                )
                            }

                            composable(
                                route = "chat/{conversationId}",
                                arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
                            ) { backStackEntry ->
                                val convId = backStackEntry.arguments?.getString("conversationId").orEmpty()
                                ChatRoomScreen(
                                    conversationId = convId,
                                    uiState = uiState,
                                    onOpen = viewModel::openConversation,
                                    onClose = viewModel::closeActiveConversation,
                                    onBack = { navController.popBackStack() },
                                    onSendText = { text -> viewModel.sendTextMessage(convId, text) },
                                    onSendAttachment = { uri, caption -> viewModel.sendAttachment(convId, uri, caption) },
                                    onTypingChanged = { hasText -> viewModel.onTypingChanged(convId, hasText) },
                                    resolveMediaUrl = viewModel::resolveMediaUrl
                                )
                            }

                            composable("new_chat") {
                                NewChatScreen(
                                    users = uiState.users,
                                    onBack = { navController.popBackStack() },
                                    onSearch = viewModel::refreshUsers,
                                    onSelectUser = { user ->
                                        viewModel.startDirectChat(user.id) { convId ->
                                            navController.navigate("chat/$convId") {
                                                popUpTo("new_chat") { inclusive = true }
                                            }
                                        }
                                    },
                                    onCreateGroup = { navController.navigate("create_group") },
                                    resolveMediaUrl = viewModel::resolveMediaUrl
                                )
                            }

                            composable("create_group") {
                                CreateGroupScreen(
                                    users = uiState.users,
                                    isLoading = uiState.isLoading,
                                    onBack = { navController.popBackStack() },
                                    onLoadUsers = { viewModel.refreshUsers("") },
                                    onCreate = { name, desc, memberIds ->
                                        viewModel.createGroupChat(name, desc, memberIds) { convId ->
                                            navController.navigate("chat/$convId") {
                                                popUpTo("chats")
                                            }
                                        }
                                    },
                                    resolveMediaUrl = viewModel::resolveMediaUrl
                                )
                            }

                            composable("settings") {
                                SettingsScreen(
                                    uiState = uiState,
                                    onBack = { navController.popBackStack() },
                                    onUpdateProfile = viewModel::updateProfile,
                                    onThemeChanged = viewModel::setThemeMode,
                                    onToggleServerMode = viewModel::setUseServerMode,
                                    onUpdateServerUrl = { viewModel.updateServerUrl(it, reconnectIfLoggedIn = true) },
                                    onTestServer = viewModel::testServerConnection,
                                    onExportBackup = viewModel::exportBackupToUri,
                                    onImportBackup = viewModel::importBackupFromUri,
                                    onLogout = viewModel::logout
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
