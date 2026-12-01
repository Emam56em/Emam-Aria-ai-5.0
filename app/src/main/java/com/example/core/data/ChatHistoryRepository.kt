package com.example.core.data

import com.example.core.data.local.AriaChatDao
import com.example.core.data.local.ChatMessageEntity
import com.example.core.data.local.ChatSessionEntity
import com.example.core.model.ChatMessage
import com.example.core.model.ChatSession
import com.example.core.model.LanguageMode
import com.example.core.model.MessageRole
import com.example.core.model.MessageStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

interface ChatHistoryRepository {
    fun observeSessions(): Flow<List<ChatSession>>
    fun observeMessages(sessionId: String): Flow<List<ChatMessage>>
    suspend fun createSessionWithFirstMessage(
        firstMessageContent: String,
        languageMode: LanguageMode
    ): Result<String>
    suspend fun appendMessage(
        sessionId: String,
        role: MessageRole,
        content: String,
        status: MessageStatus = MessageStatus.COMPLETED
    ): Result<String>
    suspend fun updateLanguageMode(
        sessionId: String,
        languageMode: LanguageMode
    ): Result<Unit>
    suspend fun deleteSession(sessionId: String): Result<Unit>
}

class RoomChatHistoryRepository(
    private val dao: AriaChatDao
) : ChatHistoryRepository {

    override fun observeSessions(): Flow<List<ChatSession>> =
        dao.observeSessions().map { list -> list.map { it.toDomain() } }

    override fun observeMessages(sessionId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(sessionId).map { list -> list.map { it.toDomain() } }

    override suspend fun createSessionWithFirstMessage(
        firstMessageContent: String,
        languageMode: LanguageMode
    ): Result<String> {
        return try {
            val boundedContent = firstMessageContent.trim().take(MAX_MESSAGE_LENGTH)
            require(boundedContent.isNotEmpty()) { "Message content must not be empty." }

            val now = System.currentTimeMillis()
            val sessionId = UUID.randomUUID().toString()
            val messageId = UUID.randomUUID().toString()

            val session = ChatSessionEntity(
                id = sessionId,
                title = buildSessionTitle(boundedContent),
                preview = boundedContent.replace('\n', ' ').take(MAX_PREVIEW_LENGTH),
                languageMode = languageMode.name,
                messageCount = 1L,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            val message = ChatMessageEntity(
                id = messageId,
                sessionId = sessionId,
                role = MessageRole.USER.name,
                content = boundedContent,
                status = MessageStatus.COMPLETED.name,
                createdAtMillis = now,
                updatedAtMillis = now
            )

            dao.createSessionWithMessage(session, message)
            Result.success(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun appendMessage(
        sessionId: String,
        role: MessageRole,
        content: String,
        status: MessageStatus
    ): Result<String> {
        return try {
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            val boundedContent = content.trim().take(MAX_MESSAGE_LENGTH)
            require(boundedContent.isNotEmpty()) { "Message content must not be empty." }

            val now = System.currentTimeMillis()
            val messageId = UUID.randomUUID().toString()
            val preview = boundedContent.replace('\n', ' ').take(MAX_PREVIEW_LENGTH)

            val message = ChatMessageEntity(
                id = messageId,
                sessionId = sessionId,
                role = role.name,
                content = boundedContent,
                status = status.name,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            dao.appendMessageAndUpdateSession(
                message = message,
                preview = preview,
                updatedAtMillis = now
            )
            Result.success(messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateLanguageMode(
        sessionId: String,
        languageMode: LanguageMode
    ): Result<Unit> {
        return try {
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            dao.updateSessionLanguage(
                sessionId = sessionId,
                languageMode = languageMode.name,
                updatedAtMillis = System.currentTimeMillis()
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteSession(sessionId: String): Result<Unit> {
        return try {
            require(sessionId.isNotBlank()) { "Session ID must not be blank." }
            dao.deleteSessionById(sessionId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        const val MAX_PREVIEW_LENGTH = 300
        const val MAX_MESSAGE_LENGTH = 32000

        fun buildSessionTitle(prompt: String): String {
            val singleLine = prompt.replace(Regex("\\s+"), " ").trim()
            if (singleLine.isEmpty()) return "New Chat"
            return if (singleLine.length <= 44) singleLine else singleLine.take(41).trimEnd() + "…"
        }
    }
}
