package com.citigen.reader.data.translation

import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.AiRoutingConfig
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiRotationSandboxTest {

    @Before
    @After
    fun resetRouter() {
        AiProviderRouter.testEngineInvoker = null
        ActiveAiEngine.entries.forEach { AiProviderRouter.clearCooldowns(it) }
    }

    @Test
    fun test50PageRotationSandbox(): Unit = runBlocking {
        val config = AiRoutingConfig(
            geminiApiKey = "k1",
            groqApiKey = "k2",
            openRouterApiKey = "k3",
            preferredEngine = null,
        )

        val usedEngines = mutableSetOf<ActiveAiEngine>()

        AiProviderRouter.testEngineInvoker = { engine, _, userMessage ->
            usedEngines += engine
            val pageNum = userMessage.substringAfter("Page ").toIntOrNull() ?: 1

            if (engine == ActiveAiEngine.GEMINI && pageNum >= 5) {
                throw ChatCompletionHttpException(429, 60.0, "rate limit")
            }
            if (engine == ActiveAiEngine.OPENROUTER && pageNum >= 20) {
                throw IllegalStateException("HTTP 503 timeout")
            }
            "Translated Page $pageNum"
        }

        for (page in 1..50) {
            val result = AiProviderRouter.generateCompletion(
                config = config,
                systemPrompt = "Translate to Romanian",
                userMessage = "Page $page",
            )
            assertTrue("Page $page should succeed, got: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals("Translated Page $page", result.getOrNull())
        }

        assertTrue("Gemini should have been used, used: $usedEngines", usedEngines.contains(ActiveAiEngine.GEMINI))
        assertTrue("OpenRouter should have been used, used: $usedEngines", usedEngines.contains(ActiveAiEngine.OPENROUTER))
        assertTrue("Groq should have been used, used: $usedEngines", usedEngines.contains(ActiveAiEngine.GROQ))
    }
}
