package com.example.feature.chat

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.ai.AriaBrain
import com.example.core.data.ChatHistoryRepository
import com.example.core.model.ChatMessage
import com.example.core.model.ChatSession
import com.example.core.model.LanguageMode
import com.example.core.model.MessageRole
import com.example.core.model.MessageStatus
import com.example.core.model.OrbState
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.InvalidAPIKeyException
import com.google.firebase.ai.type.InvalidStateException
import com.google.firebase.ai.type.PromptBlockedException
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.SerializationException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ServiceDisabledException
import com.google.firebase.ai.type.UnsupportedUserLocationException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface AiStreamUiState {
    data object Idle : AiStreamUiState
    data object Loading : AiStreamUiState
    data class Streaming(val text: String) : AiStreamUiState
    data class Success(val text: String) : AiStreamUiState
    data class Error(val message: String) : AiStreamUiState
}

data class ChatErrorState(
    val message: String,
    val retryPrompt: String? = null,
    val userMessageAlreadySaved: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val brain: AriaBrain,
    private val repository: ChatHistoryRepository
) : ViewModel() {

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _orbState = MutableStateFlow(OrbState.IDLE)
    val orbState: StateFlow<OrbState> = _orbState.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _streamEnergy = MutableStateFlow(0f)
    val streamEnergy: StateFlow<Float> = _streamEnergy.asStateFlow()

    private val _selectedLanguageMode = MutableStateFlow(LanguageMode.AUTO)
    val selectedLanguageMode: StateFlow<LanguageMode> = _selectedLanguageMode.asStateFlow()

    private val _errorState = MutableStateFlow<ChatErrorState?>(null)
    val errorState: StateFlow<ChatErrorState?> = _errorState.asStateFlow()

    private val _streamUiState = MutableStateFlow<AiStreamUiState>(AiStreamUiState.Idle)
    val streamUiState: StateFlow<AiStreamUiState> = _streamUiState.asStateFlow()

    private var generationJob: Job? = null

    @Volatile
    private var userStoppedManually = false

    val sessionsState: StateFlow<UiState<List<ChatSession>>> =
        repository.observeSessions()
            .map<List<ChatSession>, UiState<List<ChatSession>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Error observing chat sessions", error)
                emit(UiState.Error(error.localizedMessage ?: "Failed to load chat history."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        _activeSessionId
            .flatMapLatest { sessionId ->
                if (sessionId.isNullOrBlank()) {
                    flowOf<UiState<List<ChatMessage>>>(UiState.Success(emptyList()))
                } else {
                    repository.observeMessages(sessionId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            if (error is CancellationException) throw error
                            Log.w(TAG, "Error observing messages", error)
                            emit(UiState.Error(error.localizedMessage ?: "Failed to load messages."))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(emptyList())
            )

    fun startNewChat() {
        cancelActiveGeneration(savePartial = false)
        _activeSessionId.value = null
        _streamingReply.value = null
        _errorState.value = null
        _streamUiState.value = AiStreamUiState.Idle
        _orbState.value = OrbState.IDLE
    }

    fun selectSession(session: ChatSession) {
        if (session.id.isBlank()) return
        cancelActiveGeneration(savePartial = false)
        _activeSessionId.value = session.id
        _selectedLanguageMode.value = session.resolvedLanguageMode
        _streamingReply.value = null
        _errorState.value = null
        _streamUiState.value = AiStreamUiState.Idle
        _orbState.value = OrbState.IDLE
    }

    fun setLanguageMode(mode: LanguageMode) {
        _selectedLanguageMode.value = mode
        val sessionId = _activeSessionId.value
        if (!sessionId.isNullOrBlank()) {
            viewModelScope.launch {
                val result = repository.updateLanguageMode(sessionId, mode)
                result.onFailure { error ->
                    _errorState.value = ChatErrorState(
                        message = formatReadableError(error)
                    )
                }
            }
        }
    }

    fun deleteSession(sessionId: String) {
        if (sessionId.isBlank()) return
        if (_activeSessionId.value == sessionId) {
            startNewChat()
        }
        viewModelScope.launch {
            val result = repository.deleteSession(sessionId)
            result.onFailure { error ->
                _errorState.value = ChatErrorState(
                    message = formatReadableError(error)
                )
            }
        }
    }

    fun dismissError() {
        _errorState.value = null
        if (_orbState.value == OrbState.ERROR) {
            _orbState.value = OrbState.IDLE
        }
        if (_streamUiState.value is AiStreamUiState.Error) {
            _streamUiState.value = AiStreamUiState.Idle
        }
    }

    fun stopGeneration() {
        cancelActiveGeneration(savePartial = true)
    }

    fun retryLastFailed() {
        val error = _errorState.value ?: return
        val prompt = error.retryPrompt ?: return
        val alreadySaved = error.userMessageAlreadySaved
        _errorState.value = null
        launchGeneration(prompt = prompt, skipSavingUserMessage = alreadySaved)
    }

    fun sendMessage(rawPrompt: String) {
        val trimmed = rawPrompt.trim()
        if (trimmed.isEmpty()) return
        _errorState.value = null
        launchGeneration(prompt = trimmed, skipSavingUserMessage = false)
    }

    private fun launchGeneration(prompt: String, skipSavingUserMessage: Boolean) {
        val previousJob = generationJob
        val languageMode = _selectedLanguageMode.value
        val existingMessages = (messagesState.value as? UiState.Success)?.data.orEmpty()

        generationJob = viewModelScope.launch {
            previousJob?.cancelAndJoin()
            userStoppedManually = false
            _orbState.value = OrbState.THINKING
            _streamUiState.value = AiStreamUiState.Loading
            _streamingReply.value = null
            _streamEnergy.value = 0.2f

            var resolvedSessionId = _activeSessionId.value
            var userSaved = skipSavingUserMessage

            if (!skipSavingUserMessage) {
                if (resolvedSessionId.isNullOrBlank()) {
                    val createResult = repository.createSessionWithFirstMessage(
                        firstMessageContent = prompt,
                        languageMode = languageMode
                    )
                    if (createResult.isFailure) {
                        val err = createResult.exceptionOrNull()
                        val readable = formatReadableError(err)
                        _orbState.value = OrbState.ERROR
                        _streamUiState.value = AiStreamUiState.Error(readable)
                        _errorState.value = ChatErrorState(
                            message = readable,
                            retryPrompt = prompt,
                            userMessageAlreadySaved = false
                        )
                        return@launch
                    }
                    resolvedSessionId = createResult.getOrNull()
                    _activeSessionId.value = resolvedSessionId
                    userSaved = true
                } else {
                    val appendUserResult = repository.appendMessage(
                        sessionId = resolvedSessionId,
                        role = MessageRole.USER,
                        content = prompt
                    )
                    if (appendUserResult.isFailure) {
                        val err = appendUserResult.exceptionOrNull()
                        val readable = formatReadableError(err)
                        _orbState.value = OrbState.ERROR
                        _streamUiState.value = AiStreamUiState.Error(readable)
                        _errorState.value = ChatErrorState(
                            message = readable,
                            retryPrompt = prompt,
                            userMessageAlreadySaved = false
                        )
                        return@launch
                    }
                    userSaved = true
                }
            }

            val sessionId = resolvedSessionId ?: run {
                _orbState.value = OrbState.ERROR
                _streamUiState.value = AiStreamUiState.Error("Session ID missing.")
                _errorState.value = ChatErrorState(
                    message = "Session ID missing.",
                    retryPrompt = prompt,
                    userMessageAlreadySaved = false
                )
                return@launch
            }

            var latestAccumulated = ""
            try {
                withTimeout(INFERENCE_TIMEOUT_MS) {
                    brain.streamReply(
                        history = existingMessages,
                        userPrompt = prompt,
                        languageMode = languageMode
                    ).collect { accumulated ->
                        latestAccumulated = accumulated
                        _orbState.value = OrbState.SPEAKING
                        _streamingReply.value = accumulated
                        _streamUiState.value = AiStreamUiState.Streaming(accumulated)
                        _streamEnergy.value = ((accumulated.length % 12) / 12f).coerceIn(0.35f, 1.0f)
                    }
                }

                if (latestAccumulated.isNotBlank()) {
                    _streamUiState.value = AiStreamUiState.Success(latestAccumulated)
                    val saveReplyResult = repository.appendMessage(
                        sessionId = sessionId,
                        role = MessageRole.ASSISTANT,
                        content = latestAccumulated,
                        status = MessageStatus.COMPLETED
                    )
                    saveReplyResult.onFailure { saveError ->
                        _errorState.value = ChatErrorState(
                            message = formatReadableError(saveError)
                        )
                    }
                }
                _streamingReply.value = null
                _streamEnergy.value = 0f
                _orbState.value = OrbState.IDLE
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                publishStreamError(
                    message = "সময়সীমা শেষ হয়েছে (৬০ সেকেন্ড)। ইন্টারনেট সংযোগ পরীক্ষা করে আবার চেষ্টা করুন।",
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: CancellationException) {
                if (!userStoppedManually) {
                    throw e
                }
            } catch (e: QuotaExceededException) {
                Log.e(TAG, "Gemini quota exceeded", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: ServiceDisabledException) {
                Log.e(TAG, "Firebase AI Logic service disabled", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: InvalidAPIKeyException) {
                Log.e(TAG, "Invalid Firebase API key configuration", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: UnsupportedUserLocationException) {
                Log.e(TAG, "Unsupported user location for Gemini", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: PromptBlockedException) {
                Log.e(TAG, "Prompt blocked by safety settings", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: ResponseStoppedException) {
                Log.e(TAG, "Response stopped unexpectedly", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: RequestTimeoutException) {
                Log.e(TAG, "Firebase AI request timed out", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: ServerException) {
                Log.e(TAG, "Firebase AI server error", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: SerializationException) {
                Log.e(TAG, "Firebase AI response serialization error", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: InvalidStateException) {
                Log.e(TAG, "Invalid chat session state", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: FirebaseAIException) {
                Log.e(TAG, "Firebase AI SDK error", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: IOException) {
                Log.e(TAG, "Network IO error during Gemini streaming", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected AI generation error", e)
                publishStreamError(
                    message = formatReadableError(e),
                    retryPrompt = prompt,
                    userSaved = userSaved
                )
            }
        }
    }

    private fun publishStreamError(
        message: String,
        retryPrompt: String?,
        userSaved: Boolean
    ) {
        _streamingReply.value = null
        _streamEnergy.value = 0f
        _orbState.value = OrbState.ERROR
        _streamUiState.value = AiStreamUiState.Error(message)
        _errorState.value = ChatErrorState(
            message = message,
            retryPrompt = retryPrompt,
            userMessageAlreadySaved = userSaved
        )
    }

    internal fun formatReadableError(error: Throwable?): String {
        val primary = error?.localizedMessage ?: error?.message
        val causeMsg = error?.cause?.localizedMessage ?: error?.cause?.message
        val raw = when {
            !primary.isNullOrBlank() && !causeMsg.isNullOrBlank() && !primary.contains(causeMsg) ->
                "$primary ($causeMsg)"
            !primary.isNullOrBlank() -> primary
            !causeMsg.isNullOrBlank() -> causeMsg
            else -> return "একটি অপ্রত্যাশিত ত্রুটি হয়েছে। আবার চেষ্টা করুন।"
        }
        val lower = raw.lowercase()
        return when (error) {
            is QuotaExceededException ->
                "API কোটা বা অনুরোধের সীমা অতিক্রম করেছে। কিছুক্ষণ পর আবার চেষ্টা করুন। ($raw)"
            is ServiceDisabledException ->
                "Firebase AI Logic সার্ভিস বা অনুমতি এই প্রজেক্টে সক্রিয় নেই। ($raw)"
            is InvalidAPIKeyException ->
                "Firebase প্রজেক্ট কনফিগারেশন বা অনুমোদনে সমস্যা হয়েছে। ($raw)"
            is UnsupportedUserLocationException ->
                "আপনার বর্তমান অঞ্চলে এই Gemini সার্ভিসটি সমর্থিত নয়। ($raw)"
            is PromptBlockedException ->
                "নিরাপত্তা নীতির কারণে প্রশ্নটি ব্লক করা হয়েছে। অনুগ্রহ করে প্রশ্নটি পরিবর্তন করে চেষ্টা করুন। ($raw)"
            is ResponseStoppedException ->
                "নিরাপত্তা বা নীতিগত কারণে উত্তর তৈরি মাঝপথে থেমে গেছে। ($raw)"
            is RequestTimeoutException ->
                "সার্ভার থেকে উত্তর আসতে বেশি সময় লাগছে। ইন্টারনেট পরীক্ষা করে আবার চেষ্টা করুন। ($raw)"
            is ServerException ->
                "Gemini সার্ভারে সাময়িক সমস্যা হয়েছে। কিছুক্ষণ পর আবার চেষ্টা করুন। ($raw)"
            is SerializationException ->
                "সার্ভারের উত্তর প্রক্রিয়াকরণে ত্রুটি হয়েছে। আবার চেষ্টা করুন। ($raw)"
            is InvalidStateException ->
                "চ্যাট সেশনের অবস্থায় ত্রুটি হয়েছে। নতুন চ্যাট শুরু করে আবার চেষ্টা করুন। ($raw)"
            is IOException ->
                "ইন্টারনেট সংযোগ পাওয়া যাচ্ছে না। সংযোগ পরীক্ষা করে পুনরায় চেষ্টা করুন। ($raw)"
            else -> when {
                lower.contains("unable to resolve host") ||
                    lower.contains("failed to connect") ||
                    lower.contains("network") ->
                    "ইন্টারনেট সংযোগ পাওয়া যাচ্ছে না। সংযোগ পরীক্ষা করে পুনরায় চেষ্টা করুন। ($raw)"
                lower.contains("403") ||
                    lower.contains("app check") ||
                    lower.contains("attestation") ||
                    lower.contains("permission_denied") ||
                    lower.contains("permission denied") ->
                    "অনুমতি বা App Check যাচাইকরণ ব্যর্থ হয়েছে (Permission/App Check): $raw"
                lower.contains("quota") || lower.contains("429") ->
                    "অনুরোধের সীমা অতিক্রম করেছে। কিছুক্ষণ পর আবার চেষ্টা করুন। ($raw)"
                else -> raw
            }
        }
    }

    private fun cancelActiveGeneration(savePartial: Boolean) {
        val partialText = _streamingReply.value
        val sessionId = _activeSessionId.value
        userStoppedManually = true
        generationJob?.cancel()
        generationJob = null
        _streamingReply.value = null
        _streamEnergy.value = 0f
        _orbState.value = OrbState.IDLE
        _streamUiState.value = if (savePartial && !partialText.isNullOrBlank()) {
            AiStreamUiState.Success(partialText)
        } else {
            AiStreamUiState.Idle
        }

        if (savePartial && !partialText.isNullOrBlank() && !sessionId.isNullOrBlank()) {
            viewModelScope.launch {
                repository.appendMessage(
                    sessionId = sessionId,
                    role = MessageRole.ASSISTANT,
                    content = partialText,
                    status = MessageStatus.COMPLETED
                )
            }
        }
    }

    private companion object {
        const val TAG = "ChatViewModel"
        const val STOP_TIMEOUT_MS = 5000L
        const val INFERENCE_TIMEOUT_MS = 60_000L
    }
}
