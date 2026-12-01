package com.example.core.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AriaChatDao {

    @Query("SELECT * FROM chat_sessions ORDER BY updatedAtMillis DESC")
    fun observeSessions(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAtMillis ASC")
    fun observeMessages(sessionId: String): Flow<List<ChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ChatSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity)

    @Query(
        "UPDATE chat_sessions SET preview = :preview, messageCount = messageCount + 1, updatedAtMillis = :updatedAtMillis WHERE id = :sessionId"
    )
    suspend fun incrementSessionSummary(
        sessionId: String,
        preview: String,
        updatedAtMillis: Long
    )

    @Query(
        "UPDATE chat_sessions SET languageMode = :languageMode, updatedAtMillis = :updatedAtMillis WHERE id = :sessionId"
    )
    suspend fun updateSessionLanguage(
        sessionId: String,
        languageMode: String,
        updatedAtMillis: Long
    )

    @Query("DELETE FROM chat_sessions WHERE id = :sessionId")
    suspend fun deleteSessionById(sessionId: String)

    @Transaction
    suspend fun createSessionWithMessage(
        session: ChatSessionEntity,
        message: ChatMessageEntity
    ) {
        insertSession(session)
        insertMessage(message)
    }

    @Transaction
    suspend fun appendMessageAndUpdateSession(
        message: ChatMessageEntity,
        preview: String,
        updatedAtMillis: Long
    ) {
        insertMessage(message)
        incrementSessionSummary(
            sessionId = message.sessionId,
            preview = preview,
            updatedAtMillis = updatedAtMillis
        )
    }
}
