package com.example.core.model

enum class OrbState {
    IDLE,
    THINKING,
    SPEAKING,
    ERROR
}

enum class LanguageMode(val labelBn: String, val labelEn: String) {
    AUTO("অটো", "Auto"),
    BENGALI("বাংলা", "বাংলা"),
    ENGLISH("English", "English"),
    MULTILINGUAL("বহুভাষিক", "Multilingual");

    companion object {
        fun fromRaw(raw: String?): LanguageMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class MessageRole {
    USER,
    ASSISTANT;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name == raw } ?: USER
    }
}

enum class MessageStatus {
    COMPLETED,
    ERROR;

    companion object {
        fun fromRaw(raw: String?): MessageStatus =
            entries.firstOrNull { it.name == raw } ?: COMPLETED
    }
}

data class ChatSession(
    val id: String = "",
    val title: String = "",
    val preview: String = "",
    val languageMode: String = LanguageMode.AUTO.name,
    val messageCount: Long = 0L,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    val resolvedLanguageMode: LanguageMode
        get() = LanguageMode.fromRaw(languageMode)
}

data class ChatMessage(
    val id: String = "",
    val sessionId: String = "",
    val role: String = MessageRole.USER.name,
    val content: String = "",
    val status: String = MessageStatus.COMPLETED.name,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    val resolvedRole: MessageRole
        get() = MessageRole.fromRaw(role)

    val resolvedStatus: MessageStatus
        get() = MessageStatus.fromRaw(status)
}
