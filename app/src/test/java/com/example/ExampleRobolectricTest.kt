package com.example

import android.content.Context
import android.content.Intent
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.ai.AriaBrain
import com.example.core.appcheck.persistDebugToken
import com.example.core.data.RoomChatHistoryRepository
import com.example.core.data.local.AriaDatabase
import com.example.core.model.ChatMessage
import com.example.core.model.LanguageMode
import com.example.core.model.MessageRole
import com.example.core.model.OrbState
import com.example.feature.chat.AiStreamUiState
import com.example.feature.chat.ChatViewModel
import com.example.feature.chat.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Aria AI", context.getString(R.string.app_name))
    }

    @Test
    fun `room chat history repository persists sessions and messages`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AriaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomChatHistoryRepository(db.chatDao())
            val sessionId = repo.createSessionWithFirstMessage(
                firstMessageContent = "হ্যালো Aria",
                languageMode = LanguageMode.BENGALI
            ).getOrThrow()

            repo.appendMessage(
                sessionId = sessionId,
                role = MessageRole.ASSISTANT,
                content = "হ্যালো! আমি কীভাবে সাহায্য করতে পারি?"
            ).getOrThrow()

            val sessions = repo.observeSessions().first()
            assertEquals(1, sessions.size)
            assertEquals(2L, sessions[0].messageCount)

            val messages = repo.observeMessages(sessionId).first()
            assertEquals(2, messages.size)
            assertTrue(messages[1].content.contains("সাহায্য"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `chat viewmodel streams reply, handles errors, and retries without duplicating user prompt`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(context, AriaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        try {
            val repo = RoomChatHistoryRepository(db.chatDao())
            var shouldFail = true
            val fakeBrain = object : AriaBrain {
                override fun streamReply(
                    history: List<ChatMessage>,
                    userPrompt: String,
                    languageMode: LanguageMode
                ): Flow<String> = flow {
                    if (shouldFail) {
                        throw IllegalStateException("Temporary connection issue")
                    }
                    emit("হ্যালো")
                    emit("হ্যালো, আমি Aria!")
                }
            }

            val viewModel = ChatViewModel(brain = fakeBrain, repository = repo)
            viewModel.sendMessage("কেমন আছো?")
            advanceUntilIdle()

            assertEquals(OrbState.ERROR, viewModel.orbState.value)
            assertTrue(viewModel.streamUiState.value is AiStreamUiState.Error)
            assertEquals("কেমন আছো?", viewModel.errorState.value?.retryPrompt)

            shouldFail = false
            viewModel.retryLastFailed()
            advanceUntilIdle()

            assertEquals(OrbState.IDLE, viewModel.orbState.value)
            assertNull(viewModel.errorState.value)
            assertEquals(AiStreamUiState.Success("হ্যালো, আমি Aria!"), viewModel.streamUiState.value)

            val sessionId = viewModel.activeSessionId.value!!
            val savedMessages = repo.observeMessages(sessionId).first()
            assertEquals(2, savedMessages.size)
            assertEquals(MessageRole.USER, savedMessages[0].resolvedRole)
            assertEquals(MessageRole.ASSISTANT, savedMessages[1].resolvedRole)
            assertEquals("হ্যালো, আমি Aria!", savedMessages[1].content)
        } finally {
            Dispatchers.resetMain()
            db.close()
        }
    }

    @Test
    fun `configureAppCheck persists debug token synchronously when provided in intent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId("1:20416351266:android:ad961882273c9d27130e7b")
                    .setApiKey("AIzaSyDummyTestKeyForRobolectric1234567890")
                    .setProjectId("methodical-mark-458215-v4")
                    .build()
            )
        }
        val testToken = "test-debug-token-12345"
        val persistenceKey = "robolectric-test-app"
        val intent = Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", testToken)
        assertTrue(persistDebugToken(context, persistenceKey, intent))
        val prefs = context.getSharedPreferences(
            "com.google.firebase.appcheck.debug.store.$persistenceKey",
            Context.MODE_PRIVATE
        )
        assertEquals(
            testToken,
            prefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
        )
    }

    @Test
    fun `chat viewmodel classifies permission, quota, and network streaming errors`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(context, AriaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        try {
            val repo = RoomChatHistoryRepository(db.chatDao())
            var nextError: Throwable = java.io.IOException("Failed to connect")
            val fakeBrain = object : AriaBrain {
                override fun streamReply(
                    history: List<ChatMessage>,
                    userPrompt: String,
                    languageMode: LanguageMode
                ): Flow<String> = flow { throw nextError }
            }

            val viewModel = ChatViewModel(brain = fakeBrain, repository = repo)

            viewModel.sendMessage("test network")
            advanceUntilIdle()
            assertTrue(viewModel.errorState.value?.message.orEmpty().contains("ইন্টারনেট সংযোগ"))
            assertTrue(viewModel.streamUiState.value is AiStreamUiState.Error)

            nextError = RuntimeException("403 PERMISSION_DENIED: App Check token invalid")
            viewModel.sendMessage("test permission")
            advanceUntilIdle()
            assertTrue(viewModel.errorState.value?.message.orEmpty().contains("App Check"))

            nextError = RuntimeException("429 Resource quota exceeded")
            viewModel.sendMessage("test quota")
            advanceUntilIdle()
            assertTrue(viewModel.errorState.value?.message.orEmpty().contains("সীমা অতিক্রম"))
        } finally {
            Dispatchers.resetMain()
            db.close()
        }
    }
}


