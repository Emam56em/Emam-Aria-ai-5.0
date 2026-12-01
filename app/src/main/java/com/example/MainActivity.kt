package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.ai.GeminiAriaBrain
import com.example.core.appcheck.configureAppCheck
import com.example.core.data.RoomChatHistoryRepository
import com.example.core.data.local.AriaDatabase
import com.example.feature.chat.ChatScreen
import com.example.feature.chat.ChatViewModel
import com.example.ui.theme.AriaAITheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase AI operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            AriaAITheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AriaChatHost()
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
    }
}

@Composable
fun AriaChatHost() {
    val chatViewModel: ChatViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val database = AriaDatabase.getInstance(app)
                ChatViewModel(
                    brain = GeminiAriaBrain(),
                    repository = RoomChatHistoryRepository(database.chatDao())
                )
            }
        }
    )

    ChatScreen(viewModel = chatViewModel)
}
