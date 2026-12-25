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
    fun testAllKeyedProvidersAndModels200PageSandbox(): Unit = runBlocking {
        val config = AiRoutingConfig(
            geminiApiKey = "k1",
            nvidiaApiKey = "k2",
            openRouterApiKey = "k3",
            groqApiKey = "k4",
            cloudflareAccountId = "0123456789abcdef0123456789abcdef",
            cloudflareApiToken = "k5",
            localModelPath = "",
            preferredEngine = null,
        )

        val successCounts = LinkedHashMap<Pair<ActiveAiEngine, String>, Int>()
        val usedEngines = mutableSetOf<ActiveAiEngine>()

        val lastCfModel = AiProviderRouter.CLOUDFLARE_FREE_MODELS.last()

        AiProviderRouter.testEngineInvoker = { engine, model, _, userMessage ->
            usedEngines += engine
            val pageNum = userMessage.substringAfter("Page ").toIntOrNull() ?: 1

            if (!(engine == ActiveAiEngine.CLOUDFLARE && model == lastCfModel)) {
                if ((successCounts[engine to model] ?: 0) >= 5) {
                    throw ChatCompletionHttpException(429, 300.0, "rate limit on $engine/$model")
                }
            }
            successCounts[engine to model] = (successCounts[engine to model] ?: 0) + 1
            "Translated Page $pageNum"
        }

        for (page in 1..200) {
            val result = AiProviderRouter.generateCompletion(
                config = config,
                systemPrompt = "Translate to Romanian",
                userMessage = "Page $page",
            )
            assertTrue("Page $page should succeed, got: ${result.exceptionOrNull()}", result.isSuccess)
            assertEquals("Translated Page $page", result.getOrNull())
        }

        assertTrue("GEMINI should be used", usedEngines.contains(ActiveAiEngine.GEMINI))
        assertTrue("NVIDIA_NIM should be used", usedEngines.contains(ActiveAiEngine.NVIDIA_NIM))
        assertTrue("OPENROUTER should be used", usedEngines.contains(ActiveAiEngine.OPENROUTER))
        assertTrue("GROQ should be used", usedEngines.contains(ActiveAiEngine.GROQ))
        assertTrue("CLOUDFLARE should be used", usedEngines.contains(ActiveAiEngine.CLOUDFLARE))

        assertTrue("TINY_MODEL should NOT be used", !usedEngines.contains(ActiveAiEngine.TINY_MODEL))
        assertTrue("KILO_FREE should NOT be used", !usedEngines.contains(ActiveAiEngine.KILO_FREE))

        val allModels = mutableListOf<Pair<ActiveAiEngine, String>>()
        AiProviderRouter.GEMINI_FREE_MODELS.forEach { allModels += ActiveAiEngine.GEMINI to it }
        AiProviderRouter.NVIDIA_FREE_MODELS.forEach { allModels += ActiveAiEngine.NVIDIA_NIM to it }
        AiProviderRouter.OPENROUTER_FREE_MODELS.forEach { allModels += ActiveAiEngine.OPENROUTER to it }
        AiProviderRouter.GROQ_FREE_MODELS.forEach { allModels += ActiveAiEngine.GROQ to it }
        AiProviderRouter.CLOUDFLARE_FREE_MODELS.forEach { allModels += ActiveAiEngine.CLOUDFLARE to it }

        for (pair in allModels) {
            assertTrue("Model $pair should have been used at least once. Counts: $successCounts", (successCounts[pair] ?: 0) > 0)
        }
    }
}
