package com.example

import com.example.core.ai.GeminiAriaBrain
import com.example.core.data.RoomChatHistoryRepository
import com.example.core.model.ChatMessage
import com.example.core.model.LanguageMode
import com.example.core.model.MessageRole
import com.example.core.model.MessageStatus
import com.example.feature.chat.MarkdownBlock
import com.example.feature.chat.parseMarkdownBlocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AriaUnitTest {

    @Test
    fun `parseMarkdownBlocks handles headings, bullets, paragraphs, and code fences`() {
        val input = """
            # Aria 5.0
            বাংলায় স্বাগতম।
            - প্রথম পয়েন্ট
            - দ্বিতীয় পয়েন্ট
            ```kotlin
            val x = 42
            ```
        """.trimIndent()

        val blocks = parseMarkdownBlocks(input)
        assertEquals(5, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertTrue(blocks[1] is MarkdownBlock.Paragraph)
        assertTrue(blocks[2] is MarkdownBlock.BulletItem)
        assertTrue(blocks[3] is MarkdownBlock.BulletItem)
        val codeBlock = blocks[4] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", codeBlock.language)
        assertEquals("val x = 42", codeBlock.code)
    }

    @Test
    fun `enum safe deserialization falls back gracefully on unknown values`() {
        assertEquals(LanguageMode.AUTO, LanguageMode.fromRaw("UNKNOWN_LANG"))
        assertEquals(LanguageMode.BENGALI, LanguageMode.fromRaw("BENGALI"))
        assertEquals(MessageRole.USER, MessageRole.fromRaw("UNKNOWN_ROLE"))
        assertEquals(MessageStatus.COMPLETED, MessageStatus.fromRaw("UNKNOWN_STATUS"))
    }

    @Test
    fun `buildSessionTitle normalizes whitespace and truncates long prompts`() {
        val shortTitle = RoomChatHistoryRepository.buildSessionTitle("  Hello   Aria  ")
        assertEquals("Hello Aria", shortTitle)

        val longPrompt = "A".repeat(80)
        val truncated = RoomChatHistoryRepository.buildSessionTitle(longPrompt)
        assertTrue(truncated.length <= 44)
        assertTrue(truncated.endsWith("…"))
    }

    @Test
    fun `sanitizeChatHistory prevents consecutive user turns and drops trailing failed user prompt`() {
        val messages = listOf(
            ChatMessage(id = "0", role = MessageRole.ASSISTANT.name, content = "Orphan assistant"),
            ChatMessage(id = "1", role = MessageRole.USER.name, content = "First question"),
            ChatMessage(id = "2", role = MessageRole.ASSISTANT.name, content = "First answer"),
            ChatMessage(id = "3", role = MessageRole.USER.name, content = "Failed question without reply"),
            ChatMessage(id = "4", role = MessageRole.USER.name, content = "Current question")
        )

        val sanitized = GeminiAriaBrain.sanitizeChatHistory(messages, currentPrompt = "Current question")
        assertEquals(2, sanitized.size)
        assertEquals(MessageRole.USER, sanitized[0].resolvedRole)
        assertEquals("First question", sanitized[0].content)
        assertEquals(MessageRole.ASSISTANT, sanitized[1].resolvedRole)
        assertEquals("First answer", sanitized[1].content)
    }
}
