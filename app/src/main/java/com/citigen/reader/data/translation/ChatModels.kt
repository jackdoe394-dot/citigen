package com.citigen.reader.data.translation

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Shared OpenAI-compatible chat models.
 *
 * Groq and Cloudflare Workers AI both accept the same `/v1/chat/completions`
 * request shape, so the translation providers only swap the endpoint, bearer
 * token and model id.
 */
data class ChatMessage(
    val role: String,
    val content: String,
)

data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double = 0.1,
    val maxTokens: Int? = 2048,
    /** Low/medium/high for reasoning models; null leaves the provider default. */
    val reasoningEffort: String? = null,
    /**
     * Workers AI reasoning models (GLM-4.7-Flash, Kimi, QwQ) can spend the
     * whole output budget on hidden reasoning and return `content: null`.
     * false asks the chat template for a visible answer only.
     */
    val enableThinking: Boolean? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("model", model)
        put(
            "messages",
            JSONArray().apply {
                messages.forEach { message ->
                    put(
                        JSONObject()
                            .put("role", message.role)
                            .put("content", message.content),
                    )
                }
            },
        )
        put("temperature", temperature)
        maxTokens?.takeIf { it > 0 }?.let { put("max_tokens", it) }
        reasoningEffort?.let { put("reasoning_effort", it) }
        enableThinking?.let { enabled ->
            put("chat_template_kwargs", JSONObject().put("enable_thinking", enabled))
        }
    }
}

data class ChatCompletionResponse(
    val choices: List<Choice> = emptyList(),
    /** True when the provider returned reasoning text but no visible answer. */
    val reasoningOnly: Boolean = false,
    val finishReason: String? = null,
) {
    data class Choice(
        val message: ChatMessage?,
    )

    val text: String?
        get() = choices.firstOrNull()?.message?.content
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "null" }

    companion object {
        fun fromJson(raw: String): ChatCompletionResponse {
            val json = runCatching { JSONObject(raw) }.getOrNull()
                ?: return ChatCompletionResponse()

            // Older Workers AI responses nest the text under result.response.
            val legacy = json.optJSONObject("result")?.opt("response").textOrNull()
            if (!legacy.isNullOrEmpty()) {
                return ChatCompletionResponse(
                    listOf(Choice(ChatMessage("assistant", legacy))),
                )
            }

            val choices = json.optJSONArray("choices") ?: return ChatCompletionResponse()
            var reasoningOnly = false
            var finishReason: String? = null
            val parsed = buildList {
                for (index in 0 until choices.length()) {
                    val choice = choices.optJSONObject(index) ?: continue
                    finishReason = choice.optString("finish_reason")
                        .takeIf { it.isNotBlank() && it != "null" }
                    val message = choice.optJSONObject("message")
                    val content = message?.opt("content").textOrNull()
                    val reasoning = message?.opt("reasoning_content").textOrNull()
                        ?: message?.opt("reasoning").textOrNull()
                    if (content.isNullOrBlank() && !reasoning.isNullOrBlank()) {
                        reasoningOnly = true
                    }
                    add(
                        Choice(
                            message?.let {
                                ChatMessage(
                                    role = it.optString("role", "assistant")
                                        .takeIf { role -> role.isNotBlank() } ?: "assistant",
                                    content = content.orEmpty(),
                                )
                            },
                        ),
                    )
                }
            }
            return ChatCompletionResponse(parsed, reasoningOnly, finishReason)
        }

        /**
         * Content may be a plain string or an array of parts, and a JSON null
         * must read as empty instead of the literal text "null".
         */
        private fun Any?.textOrNull(): String? = when (this) {
            null, JSONObject.NULL -> null
            is String -> trim().takeIf { it.isNotEmpty() && it != "null" }
            is JSONArray -> buildString {
                for (index in 0 until length()) {
                    val part = optJSONObject(index)
                    val text = part?.opt("text")?.textOrNull()
                    if (!text.isNullOrBlank()) append(text)
                }
            }.trim().takeIf { it.isNotEmpty() }
            is JSONObject -> opt("text").textOrNull()
            else -> toString().trim().takeIf { it.isNotEmpty() && it != "null" }
        }
    }
}

/** HTTP failure with the status code and Groq's optional retry-after window. */
class ChatCompletionHttpException(
    val code: Int,
    val retryAfterSeconds: Double?,
    message: String,
) : IOException(message)

/** Minimal blocking client for OpenAI-compatible chat completion endpoints. */
object OpenAiChatClient {
    fun complete(
        endpoint: String,
        bearerToken: String,
        request: ChatCompletionRequest,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 120_000,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String {
        val headers = buildMap {
            if (bearerToken.isNotBlank()) put("Authorization", "Bearer ${bearerToken.trim()}")
            putAll(extraHeaders)
        }
        val raw = postJson(
            endpoint = endpoint,
            body = request.toJson().toString(),
            headers = headers,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
        )
        val parsed = ChatCompletionResponse.fromJson(raw)
        return parsed.text ?: throw IllegalStateException(
            when {
                parsed.reasoningOnly ->
                    "The model spent its whole output budget on hidden reasoning and " +
                        "returned no visible answer. Turn thinking off, raise max tokens, " +
                        "or choose a different model."
                parsed.finishReason == "length" ->
                    "The model reached its output limit before writing an answer. " +
                        "Raise max tokens or translate a shorter passage."
                else -> "The provider returned an empty response."
            },
        )
    }

    fun postJson(
        endpoint: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 120_000,
    ): String {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Accept", "application/json")
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank()) {
                connection.setRequestProperty(key, value)
            }
        }
        connection.doOutput = true
        try {
            connection.outputStream.use { stream ->
                stream.write(body.toByteArray(Charsets.UTF_8))
            }
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            if (code !in 200..299) {
                throw ChatCompletionHttpException(
                    code = code,
                    retryAfterSeconds = parseRetryAfterSeconds(connection),
                    message = errorMessage(raw, code),
                )
            }
            return raw
        } finally {
            connection.disconnect()
        }
    }

    private fun parseRetryAfterSeconds(connection: HttpURLConnection): Double? {
        val raw = connection.getHeaderField("retry-after")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toDoubleOrNull()?.takeIf { it >= 0.0 }?.let { return it }
        val dateMs = connection.getHeaderFieldDate("retry-after", 0L)
        return if (dateMs > 0L) ((dateMs - System.currentTimeMillis()) / 1000.0).coerceAtLeast(0.0) else null
    }

    private fun errorMessage(raw: String, code: Int): String {
        val json = runCatching { JSONObject(raw) }.getOrNull()
        val message = json?.optJSONObject("error")?.optString("message")
            ?.takeIf { it.isNotBlank() }
            ?: json?.optString("message")?.takeIf { it.isNotBlank() }
            ?: json?.optJSONArray("errors")?.optJSONObject(0)?.optString("message")
                ?.takeIf { it.isNotBlank() }
        return "HTTP $code${if (message != null) ": $message" else ""}"
    }
}
