package com.example.data.remote

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.core.SecretsConfig
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MemoryEntryEntity
import com.example.domain.AiPersona
import com.example.domain.LlmEngine
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

private const val TAG = "MultiModelLlmService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class MissingEngineSecretException(val engine: LlmEngine, val secretName: String) :
    IllegalStateException("${engine.displayName} requires $secretName in the AI Studio Secrets panel. Switch to Gemini or add $secretName to Secrets.")

class MultiModelLlmService {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val localHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(com.example.localai.LocalAIConfiguration.CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(com.example.localai.LocalAIConfiguration.READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private fun buildSystemPrompt(
        persona: AiPersona,
        memories: List<MemoryEntryEntity>,
        extraDirective: String,
        foldersWorkflowContext: String = "",
        authorizedAppsContext: String = ""
    ): String {
        val memoryBlock = if (memories.isEmpty()) {
            "No local memory entries recorded yet."
        } else {
            memories.joinToString("\n") { "- [${it.category}] ${it.fact}" }
        }
        val customBlock = if (extraDirective.isNotBlank()) {
            "\n\nControl Package / Custom Directives:\n$extraDirective"
        } else {
            ""
        }
        val foldersBlock = if (foldersWorkflowContext.isNotBlank()) {
            "\n\nLinked SWI Memory & Workflow Folders:\n$foldersWorkflowContext"
        } else {
            ""
        }
        val appsBlock = if (authorizedAppsContext.isNotBlank()) {
            "\n\nAuthorized External Apps (User-Granted in Settings):\n$authorizedAppsContext"
        } else {
            "\n\nAuthorized External Apps: None added in Settings yet."
        }
        return """
            ${persona.systemDirective}$customBlock$foldersBlock$appsBlock

            Local Sovereign Memory Context:
            $memoryBlock
        """.trimIndent()
    }

    private fun createGeminiModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content { text(systemPrompt) }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runGeminiWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model timed out; failing over to gemini-3.5-flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary Gemini model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamCompletion(
        engine: LlmEngine,
        persona: AiPersona,
        prompt: String,
        history: List<ChatMessageEntity>,
        memories: List<MemoryEntryEntity>,
        attachedBitmap: Bitmap? = null,
        modelIdOverride: String? = null,
        extraSystemDirective: String = "",
        localEndpointUrl: String = "http://127.0.0.1:11434/v1/chat/completions",
        foldersWorkflowContext: String = "",
        authorizedAppsContext: String = "",
        onChunk: (accumulatedText: String) -> Unit
    ): String {
        val systemPrompt = buildSystemPrompt(
            persona = persona,
            memories = memories,
            extraDirective = extraSystemDirective,
            foldersWorkflowContext = foldersWorkflowContext,
            authorizedAppsContext = authorizedAppsContext
        )
        val activeModelId = modelIdOverride?.takeIf { it.isNotBlank() } ?: engine.modelId
        return when (engine) {
            LlmEngine.GEMINI -> streamGemini(activeModelId, systemPrompt, prompt, history, attachedBitmap, onChunk)
            LlmEngine.OPENAI -> {
                val key = SecretsConfig.openAiApiKey
                if (key.isEmpty()) throw MissingEngineSecretException(engine, "OPENAI_API_KEY")
                streamOpenAiCompatible(
                    url = "https://api.openai.com/v1/chat/completions",
                    apiKey = key,
                    model = activeModelId,
                    systemPrompt = systemPrompt,
                    prompt = prompt,
                    history = history,
                    bitmap = attachedBitmap,
                    onChunk = onChunk
                )
            }
            LlmEngine.GROK -> {
                val key = SecretsConfig.xAiApiKey
                if (key.isEmpty()) throw MissingEngineSecretException(engine, "XAI_API_KEY")
                streamOpenAiCompatible(
                    url = "https://api.x.ai/v1/chat/completions",
                    apiKey = key,
                    model = activeModelId,
                    systemPrompt = systemPrompt,
                    prompt = prompt,
                    history = history,
                    bitmap = null,
                    onChunk = onChunk
                )
            }
            LlmEngine.CLAUDE -> {
                val key = SecretsConfig.anthropicApiKey
                if (key.isEmpty()) throw MissingEngineSecretException(engine, "ANTHROPIC_API_KEY")
                streamClaude(
                    apiKey = key,
                    model = activeModelId,
                    systemPrompt = systemPrompt,
                    prompt = prompt,
                    history = history,
                    bitmap = attachedBitmap,
                    onChunk = onChunk
                )
            }
            LlmEngine.LOCAL_LLAMA -> {
                val rawEndpoint = localEndpointUrl.trim().ifBlank {
                    com.example.localai.LocalAIConfiguration.DEFAULT_LOCALHOST_URL
                }
                val validated = com.example.localai.LocalAIConfiguration.validateEndpoint(rawEndpoint)
                require(validated.valid) { validated.message }
                streamOpenAiCompatible(
                    url = validated.normalizedChatUrl,
                    apiKey = "",
                    model = activeModelId,
                    systemPrompt = systemPrompt,
                    prompt = prompt,
                    history = history,
                    bitmap = null,
                    client = localHttpClient,
                    onChunk = onChunk
                )
            }
            LlmEngine.SWI_LOCAL -> {
                error("SWI_LOCAL must be dispatched to SwiLocalReasoningEngine.")
            }
        }
    }

    private fun sanitizeGeminiHistory(history: List<ChatMessageEntity>): List<Content> {
        val paired = mutableListOf<ChatMessageEntity>()
        var expectUser = true
        for (msg in history.takeLast(16)) {
            if (msg.content.isBlank()) continue
            val isUser = msg.role == "user"
            if (expectUser && isUser) {
                paired += msg
                expectUser = false
            } else if (!expectUser && !isUser) {
                paired += msg
                expectUser = true
            } else if (!expectUser && isUser) {
                // Replace orphan previous user turn so strict user->model alternation never breaks
                if (paired.isNotEmpty()) paired[paired.lastIndex] = msg
            }
        }
        // startChat history must end on a "model" turn (not an unanswered "user" turn)
        if (paired.isNotEmpty() && paired.last().role == "user") {
            paired.removeAt(paired.lastIndex)
        }
        return paired.map { msg ->
            val role = if (msg.role == "user") "user" else "model"
            content(role) { text(msg.content) }
        }
    }

    private suspend fun streamGemini(
        primaryModelId: String,
        systemPrompt: String,
        prompt: String,
        history: List<ChatMessageEntity>,
        bitmap: Bitmap?,
        onChunk: (String) -> Unit
    ): String {
        val primaryLevel = if (primaryModelId.contains("lite", ignoreCase = true)) {
            ThinkingLevel.MINIMAL
        } else {
            ThinkingLevel.LOW
        }
        val primary by lazy {
            createGeminiModel(primaryModelId, primaryLevel, systemPrompt)
        }
        val fallback by lazy {
            createGeminiModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, systemPrompt)
        }

        val chatHistory: List<Content> = sanitizeGeminiHistory(history)

        val userContent = content("user") {
            if (bitmap != null) {
                image(scaleBitmapForInline(bitmap))
            }
            text(prompt)
        }

        return runGeminiWithFallback(primary, fallback) { model ->
            val accumulated = StringBuilder()
            if (bitmap == null && chatHistory.isNotEmpty()) {
                val chat = model.startChat(history = chatHistory)
                chat.sendMessageStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onChunk(accumulated.toString())
                    }
                }
            } else {
                val payload = if (chatHistory.isEmpty()) {
                    listOf(userContent)
                } else {
                    chatHistory + userContent
                }
                model.generateContentStream(payload).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onChunk(accumulated.toString())
                    }
                }
            }
            accumulated.toString()
        }
    }

    private suspend fun streamOpenAiCompatible(
        url: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        prompt: String,
        history: List<ChatMessageEntity>,
        bitmap: Bitmap?,
        client: OkHttpClient = httpClient,
        onChunk: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            history.takeLast(12).forEach { msg ->
                val role = if (msg.role == "user") "user" else "assistant"
                put(JSONObject().put("role", role).put("content", msg.content))
            }
            if (bitmap != null) {
                val base64 = bitmapToBase64Jpeg(bitmap)
                val parts = JSONArray().apply {
                    put(JSONObject().put("type", "text").put("text", prompt))
                    put(
                        JSONObject().put("type", "image_url").put(
                            "image_url",
                            JSONObject().put("url", "data:image/jpeg;base64,$base64")
                        )
                    )
                }
                put(JSONObject().put("role", "user").put("content", parts))
            } else {
                put(JSONObject().put("role", "user").put("content", prompt))
            }
        }

        val bodyJson = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", true)
            .toString()

        val requestBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody("application/json".toMediaType()))
        if (apiKey.isNotEmpty()) {
            requestBuilder.header("Authorization", "Bearer $apiKey")
        }
        val request = requestBuilder.build()

        val accumulated = StringBuilder()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string().orEmpty()
                throw IllegalStateException("HTTP ${response.code}: ${errBody.take(240)}")
            }
            val source = response.body?.source() ?: throw IllegalStateException("Empty response stream")
            val rawLines = StringBuilder()
            while (!source.exhausted()) {
                currentCoroutineContext().ensureActive()
                val line = source.readUtf8Line() ?: break
                rawLines.appendLine(line)
                if (line.startsWith("data:")) {
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    if (data.isNotEmpty()) {
                        val json = JSONObject(data)
                        val choices = json.optJSONArray("choices") ?: continue
                        if (choices.length() > 0) {
                            val delta = choices.getJSONObject(0).optJSONObject("delta")
                            val content = delta?.optString("content").orEmpty()
                            if (content.isNotEmpty()) {
                                accumulated.append(content)
                                withContext(Dispatchers.Main) {
                                    onChunk(accumulated.toString())
                                }
                            }
                        }
                    }
                }
            }
            // Handle non-streaming OpenAI-compatible JSON replies cleanly (e.g. local Ollama/Llama nodes)
            if (accumulated.isEmpty()) {
                val bodyText = rawLines.toString().trim()
                if (bodyText.startsWith("{")) {
                    val obj = JSONObject(bodyText)
                    val choices = obj.optJSONArray("choices")
                    val msgContent = choices?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                        ?: obj.optString("response")
                    if (!msgContent.isNullOrBlank()) {
                        accumulated.append(msgContent)
                        withContext(Dispatchers.Main) {
                            onChunk(accumulated.toString())
                        }
                    }
                }
            }
        }
        accumulated.toString()
    }

    private suspend fun streamClaude(
        apiKey: String,
        model: String,
        systemPrompt: String,
        prompt: String,
        history: List<ChatMessageEntity>,
        bitmap: Bitmap?,
        onChunk: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val messages = JSONArray().apply {
            history.takeLast(12).forEach { msg ->
                val role = if (msg.role == "user") "user" else "assistant"
                put(JSONObject().put("role", role).put("content", msg.content))
            }
            if (bitmap != null) {
                val base64 = bitmapToBase64Jpeg(bitmap)
                val parts = JSONArray().apply {
                    put(
                        JSONObject().put("type", "image").put(
                            "source",
                            JSONObject()
                                .put("type", "base64")
                                .put("media_type", "image/jpeg")
                                .put("data", base64)
                        )
                    )
                    put(JSONObject().put("type", "text").put("text", prompt))
                }
                put(JSONObject().put("role", "user").put("content", parts))
            } else {
                put(JSONObject().put("role", "user").put("content", prompt))
            }
        }

        val bodyJson = JSONObject()
            .put("model", model)
            .put("max_tokens", 2048)
            .put("system", systemPrompt)
            .put("messages", messages)
            .put("stream", true)
            .toString()

        val request = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody("application/json".toMediaType()))
            .build()

        val accumulated = StringBuilder()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string().orEmpty()
                throw IllegalStateException("Anthropic HTTP ${response.code}: ${errBody.take(240)}")
            }
            val source = response.body?.source() ?: throw IllegalStateException("Empty Claude stream")
            while (!source.exhausted()) {
                currentCoroutineContext().ensureActive()
                val line = source.readUtf8Line() ?: break
                if (line.startsWith("data:")) {
                    val data = line.removePrefix("data:").trim()
                    if (data.isNotEmpty()) {
                        val json = JSONObject(data)
                        if (json.optString("type") == "content_block_delta") {
                            val text = json.optJSONObject("delta")?.optString("text").orEmpty()
                            if (text.isNotEmpty()) {
                                accumulated.append(text)
                                withContext(Dispatchers.Main) {
                                    onChunk(accumulated.toString())
                                }
                            }
                        }
                    }
                }
            }
        }
        accumulated.toString()
    }

    private fun scaleBitmapForInline(bitmap: Bitmap): Bitmap {
        val maxDim = 1024
        if (bitmap.width <= maxDim && bitmap.height <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height)
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun bitmapToBase64Jpeg(bitmap: Bitmap): String {
        val scaled = scaleBitmapForInline(bitmap)
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, stream)
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }
}
