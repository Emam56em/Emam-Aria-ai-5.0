package com.example.core.ai

import android.util.Log
import com.example.core.model.ChatMessage
import com.example.core.model.LanguageMode
import com.example.core.model.MessageRole
import com.example.core.model.MessageStatus
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface AriaBrain {
    fun streamReply(
        history: List<ChatMessage>,
        userPrompt: String,
        languageMode: LanguageMode
    ): Flow<String>
}

class GeminiAriaBrain : AriaBrain {

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(PRIMARY_MODEL_NAME)
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(FALLBACK_MODEL_NAME)
    }

    override fun streamReply(
        history: List<ChatMessage>,
        userPrompt: String,
        languageMode: LanguageMode
    ): Flow<String> = flow {
        val sanitizedHistory = sanitizeChatHistory(history, currentPrompt = userPrompt)
        val chatHistory = buildList<Content> {
            val modePrimer = buildLanguagePrimer(languageMode)
            if (sanitizedHistory.isEmpty() && modePrimer != null) {
                add(content("user") { text(modePrimer.first) })
                add(content("model") { text(modePrimer.second) })
            }
            sanitizedHistory.forEach { msg ->
                val role = if (msg.resolvedRole == MessageRole.USER) "user" else "model"
                add(content(role) { text(msg.content) })
            }
        }

        val effectivePrompt = if (sanitizedHistory.isNotEmpty() && languageMode == LanguageMode.BENGALI) {
            "$userPrompt\n\n(অনুগ্রহ করে বাংলায় উত্তর দাও।)"
        } else {
            userPrompt
        }

        var emittedAnyChunk = false
        try {
            emittedAnyChunk = streamFromModel(
                model = primaryModel,
                chatHistory = chatHistory,
                prompt = effectivePrompt,
                onAccumulated = { emit(it) }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Primary model ($PRIMARY_MODEL_NAME) failed: ${e.message}", e)
            if (!emittedAnyChunk && shouldRetryWithFallback(e)) {
                Log.w(TAG, "Retrying with fallback model ($FALLBACK_MODEL_NAME)")
                streamFromModel(
                    model = fallbackModel,
                    chatHistory = chatHistory,
                    prompt = effectivePrompt,
                    onAccumulated = { emit(it) }
                )
            } else {
                throw e
            }
        }
    }

    private suspend fun streamFromModel(
        model: GenerativeModel,
        chatHistory: List<Content>,
        prompt: String,
        onAccumulated: suspend (String) -> Unit
    ): Boolean {
        val accumulated = StringBuilder()
        var emitted = false
        val stream = if (chatHistory.isEmpty()) {
            model.generateContentStream(prompt)
        } else {
            model.startChat(history = chatHistory).sendMessageStream(prompt)
        }

        stream.collect { chunk ->
            val chunkText = chunk.text.orEmpty()
            if (chunkText.isNotEmpty()) {
                accumulated.append(chunkText)
                emitted = true
                onAccumulated(accumulated.toString())
            }
        }

        if (accumulated.isBlank()) {
            throw IllegalStateException("Aria could not generate a response. Please try again.")
        }
        return emitted
    }

    private fun buildLanguagePrimer(languageMode: LanguageMode): Pair<String, String>? {
        return when (languageMode) {
            LanguageMode.AUTO -> null
            LanguageMode.BENGALI ->
                "Please reply in clear, natural Bengali (বাংলা) unless code is requested." to
                    "অবশ্যই, আমি স্পষ্ট ও সাবলীল বাংলায় উত্তর দেব।"
            LanguageMode.ENGLISH ->
                "Please reply in clear, concise English." to
                    "Understood, I will respond in clear and concise English."
            LanguageMode.MULTILINGUAL ->
                "Please support clear multilingual explanations in Bengali and English where helpful." to
                    "Sure, I can explain clearly in both Bengali and English."
        }
    }

    private fun shouldRetryWithFallback(error: Throwable): Boolean {
        if (error !is FirebaseAIException) return false
        val fullMsg = buildString {
            append(error.message.orEmpty())
            error.cause?.message?.let { append(" ").append(it) }
        }.lowercase()
        val isAuthOrNetworkError =
            fullMsg.contains("403") ||
                fullMsg.contains("app check") ||
                fullMsg.contains("attestation") ||
                fullMsg.contains("permission_denied") ||
                fullMsg.contains("permission denied") ||
                fullMsg.contains("unable to resolve host") ||
                fullMsg.contains("failed to connect")
        return !isAuthOrNetworkError
    }

    companion object {
        private const val TAG = "GeminiAriaBrain"
        private const val PRIMARY_MODEL_NAME = "gemini-3.8-flash"
        private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
        private const val MAX_HISTORY_TURNS = 24

        fun sanitizeChatHistory(
            history: List<ChatMessage>,
            currentPrompt: String
        ): List<ChatMessage> {
            val valid = history
                .filter { it.resolvedStatus == MessageStatus.COMPLETED && it.content.isNotBlank() }
                .takeLast(MAX_HISTORY_TURNS)

            val trimmed = if (
                valid.lastOrNull()?.resolvedRole == MessageRole.USER &&
                valid.lastOrNull()?.content?.trim() == currentPrompt.trim()
            ) {
                valid.dropLast(1)
            } else {
                valid
            }

            val alternating = mutableListOf<ChatMessage>()
            for (msg in trimmed) {
                val role = msg.resolvedRole
                if (alternating.isEmpty()) {
                    if (role == MessageRole.USER) {
                        alternating.add(msg)
                    }
                } else {
                    val lastRole = alternating.last().resolvedRole
                    if (role != lastRole) {
                        alternating.add(msg)
                    } else {
                        alternating[alternating.lastIndex] = msg
                    }
                }
            }

            if (alternating.lastOrNull()?.resolvedRole == MessageRole.USER) {
                alternating.removeAt(alternating.lastIndex)
            }
            return alternating
        }
    }
}
