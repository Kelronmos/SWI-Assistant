package com.example.localai

import android.content.Context
import android.graphics.Bitmap
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MemoryEntryEntity
import com.example.data.remote.MultiModelLlmService
import com.example.domain.AiPersona
import com.example.domain.HardwareTrustReport
import com.example.domain.LlmEngine
import com.example.domain.SwiLocalReasoningEngine
import com.example.system.AuthorizedExternalApp
import com.example.system.SwiFolderBinding
import com.example.system.SwiWorkflowItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalInferenceRequest(
    val prompt: String,
    val persona: AiPersona,
    val preferredEngine: LlmEngine,
    val history: List<ChatMessageEntity>,
    val memories: List<MemoryEntryEntity>,
    val attachedBitmap: Bitmap? = null,
    val localEndpointUrl: String = LocalAIConfiguration.DEFAULT_LOCALHOST_URL,
    val localModelId: String = "llama3.2",
    val cloudModelIdOverride: String? = null,
    val extraSystemDirective: String = "",
    val foldersWorkflowContext: String = "",
    val authorizedAppsContext: String = "",
    val swiFolders: List<SwiFolderBinding> = emptyList(),
    val swiWorkflows: List<SwiWorkflowItem> = emptyList(),
    val authorizedApps: List<AuthorizedExternalApp> = emptyList(),
    val fullCrossAppAccessEnabled: Boolean = false,
    val deviceOffline: Boolean = false,
    val hardwareTrust: HardwareTrustReport
)

data class LocalInferenceOutcome(
    val success: Boolean,
    val text: String,
    val usedEngine: LlmEngine,
    val executionPath: String,
    val healthState: LocalAiHealthState,
    val isOfflineExecution: Boolean,
    val fallbackNote: String? = null,
    val errorMessage: String? = null
) {
    /**
     * Governance Boundary Invariant Check:
     *   MODEL_OUTPUT != EVIDENCE
     *   MODEL_OUTPUT != AUTHORIZATION
     *   MODEL_OUTPUT != EXECUTION_PERMIT
     *   LOCAL != TRUSTED
     */
    val canGrantFileAuthorization: Boolean get() = false
    val canBypassHumanPermit: Boolean get() = false
}

interface LocalInferenceEngine {
    val engineKind: String
    fun isOfflineCapable(): Boolean
    suspend fun generate(
        request: LocalInferenceRequest,
        onPartialText: (String) -> Unit
    ): LocalInferenceOutcome
}

class EmbeddedGgufInferenceEngine(
    private val modelManager: LocalModelManager
) : LocalInferenceEngine {
    override val engineKind: String = "EMBEDDED_GGUF"
    override fun isOfflineCapable(): Boolean = true

    override suspend fun generate(
        request: LocalInferenceRequest,
        onPartialText: (String) -> Unit
    ): LocalInferenceOutcome = withContext(Dispatchers.Default) {
        val session = modelManager.activeSession.value
        if (session == null || !session.isActive) {
            return@withContext LocalInferenceOutcome(
                success = false,
                text = "",
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "Embedded GGUF Runtime",
                healthState = LocalAiHealthState.LOCAL_MODEL_MISSING,
                isOfflineExecution = true,
                errorMessage = "No GGUF model currently loaded."
            )
        }
        val res = session.generate(request.prompt)
        if (res.isSuccess) {
            val out = res.getOrThrow()
            onPartialText(out)
            LocalInferenceOutcome(
                success = true,
                text = out,
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "Embedded GGUF (${session.modelId})",
                healthState = LocalAiHealthState.MODEL_READY,
                isOfflineExecution = true
            )
        } else {
            LocalInferenceOutcome(
                success = false,
                text = "",
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "Embedded GGUF Runtime",
                healthState = LocalAiHealthState.INFERENCE_FAILED,
                isOfflineExecution = true,
                errorMessage = res.exceptionOrNull()?.localizedMessage ?: "GGUF inference failed"
            )
        }
    }
}

class LoopbackServerInferenceEngine(
    private val llmService: MultiModelLlmService,
    private val circuitBreaker: EndpointCircuitBreaker
) : LocalInferenceEngine {
    override val engineKind: String = "LOOPBACK_HTTP"
    override fun isOfflineCapable(): Boolean = true

    override suspend fun generate(
        request: LocalInferenceRequest,
        onPartialText: (String) -> Unit
    ): LocalInferenceOutcome {
        val validation = LocalAIConfiguration.validateEndpoint(request.localEndpointUrl)
        if (!validation.valid) {
            return LocalInferenceOutcome(
                success = false,
                text = "",
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "Local HTTP Server",
                healthState = validation.state,
                isOfflineExecution = true,
                errorMessage = validation.message
            )
        }
        if (!circuitBreaker.canAttempt()) {
            return LocalInferenceOutcome(
                success = false,
                text = "",
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "Local HTTP Server (${validation.baseUrl})",
                healthState = LocalAiHealthState.LOCAL_CONNECTION_FAILED,
                isOfflineExecution = true,
                errorMessage = "Local endpoint circuit breaker open after repeated connection failures."
            )
        }
        val isLoopbackHost = validation.host == "127.0.0.1" ||
            validation.host == "localhost" ||
            validation.host == "10.0.2.2"
        if (request.deviceOffline && !isLoopbackHost) {
            return LocalInferenceOutcome(
                success = false,
                text = "",
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "LAN HTTP Server (${validation.baseUrl})",
                healthState = LocalAiHealthState.LOCAL_CONNECTION_FAILED,
                isOfflineExecution = false,
                errorMessage = "Device is offline; skipping non-loopback endpoint ${validation.baseUrl}."
            )
        }

        return try {
            val reply = llmService.streamCompletion(
                engine = LlmEngine.LOCAL_LLAMA,
                persona = request.persona,
                prompt = request.prompt,
                history = request.history,
                memories = request.memories,
                attachedBitmap = null,
                modelIdOverride = request.localModelId,
                extraSystemDirective = request.extraSystemDirective,
                localEndpointUrl = validation.normalizedChatUrl,
                foldersWorkflowContext = request.foldersWorkflowContext,
                authorizedAppsContext = request.authorizedAppsContext,
                onChunk = onPartialText
            )
            circuitBreaker.recordSuccess()
            LocalInferenceOutcome(
                success = true,
                text = reply,
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "Local HTTP Server (${validation.baseUrl})",
                healthState = LocalAiHealthState.LOCAL_READY,
                isOfflineExecution = isLoopbackHost
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            circuitBreaker.recordFailure()
            LocalInferenceOutcome(
                success = false,
                text = "",
                usedEngine = LlmEngine.LOCAL_LLAMA,
                executionPath = "Local HTTP Server (${validation.baseUrl})",
                healthState = LocalAiHealthState.LOCAL_SERVICE_STOPPED,
                isOfflineExecution = isLoopbackHost,
                errorMessage = e.localizedMessage ?: "Failed to connect to ${validation.baseUrl}"
            )
        }
    }
}

class SwiOfflineReasoningEngineAdapter(
    private val context: Context
) : LocalInferenceEngine {
    override val engineKind: String = "SWI_OFFLINE_REASONING"
    override fun isOfflineCapable(): Boolean = true

    override suspend fun generate(
        request: LocalInferenceRequest,
        onPartialText: (String) -> Unit
    ): LocalInferenceOutcome = withContext(Dispatchers.Default) {
        val effectivePrompt = if (request.attachedBitmap != null) {
            "${request.prompt} [Attached frame: ${request.attachedBitmap.width}x${request.attachedBitmap.height}px]"
        } else {
            request.prompt
        }
        val response = SwiLocalReasoningEngine.reasonOffline(
            context = context,
            persona = request.persona,
            prompt = effectivePrompt,
            history = request.history,
            memories = request.memories,
            hardwareTrust = request.hardwareTrust,
            extraDirective = request.extraSystemDirective,
            swiFolders = request.swiFolders,
            swiWorkflows = request.swiWorkflows,
            authorizedApps = request.authorizedApps,
            fullCrossAppAccessEnabled = request.fullCrossAppAccessEnabled
        )
        onPartialText(response)
        LocalInferenceOutcome(
            success = true,
            text = response,
            usedEngine = LlmEngine.SWI_LOCAL,
            executionPath = "SWI Offline Reasoning Engine",
            healthState = LocalAiHealthState.LOCAL_READY,
            isOfflineExecution = true
        )
    }
}

class CloudRemoteInferenceEngine(
    private val llmService: MultiModelLlmService
) : LocalInferenceEngine {
    override val engineKind: String = "REMOTE_CLOUD"
    override fun isOfflineCapable(): Boolean = false

    override suspend fun generate(
        request: LocalInferenceRequest,
        onPartialText: (String) -> Unit
    ): LocalInferenceOutcome {
        val reply = llmService.streamCompletion(
            engine = request.preferredEngine,
            persona = request.persona,
            prompt = request.prompt,
            history = request.history,
            memories = request.memories,
            attachedBitmap = request.attachedBitmap,
            modelIdOverride = request.cloudModelIdOverride,
            extraSystemDirective = request.extraSystemDirective,
            localEndpointUrl = request.localEndpointUrl,
            foldersWorkflowContext = request.foldersWorkflowContext,
            authorizedAppsContext = request.authorizedAppsContext,
            onChunk = onPartialText
        )
        return LocalInferenceOutcome(
            success = true,
            text = reply,
            usedEngine = request.preferredEngine,
            executionPath = "Cloud (${request.preferredEngine.displayName})",
            healthState = LocalAiHealthState.LOCAL_READY,
            isOfflineExecution = false
        )
    }
}

/**
 * Offline-First Local AI Orchestrator.
 * Routing Priority:
 *  1. When user selects SWI_LOCAL or device is offline (and not targeting an active loopback server):
 *     Embedded GGUF (if loaded + native bundled) -> Reachable localhost:11434 (if LOCAL_LLAMA) -> SWI Offline Reasoning Engine.
 *  2. When user selects LOCAL_LLAMA:
 *     Embedded GGUF (if loaded + native bundled) -> Validated localhost/LAN OpenAI/Ollama HTTP (bounded timeout + circuit breaker)
 *     -> Safe fallback to SWI Offline Reasoning Engine with transparent notice (never crashes on 12.0.0.1!).
 *  3. Remote Cloud Engines ONLY when online and selected; never blocks local persistence, SAF files, governance, or memory.
 */
class LocalAIOrchestrator(
    context: Context,
    private val llmService: MultiModelLlmService,
    private val modelManager: LocalModelManager
) {
    val circuitBreaker = EndpointCircuitBreaker()
    private val embeddedEngine = EmbeddedGgufInferenceEngine(modelManager)
    private val loopbackEngine = LoopbackServerInferenceEngine(llmService, circuitBreaker)
    private val swiOfflineEngine = SwiOfflineReasoningEngineAdapter(context)
    private val cloudEngine = CloudRemoteInferenceEngine(llmService)

    suspend fun routeAndGenerate(
        request: LocalInferenceRequest,
        onPartialText: (String) -> Unit
    ): LocalInferenceOutcome {
        // Explicit SWI Offline Engine
        if (request.preferredEngine == LlmEngine.SWI_LOCAL) {
            return swiOfflineEngine.generate(request, onPartialText)
        }

        // Local Llama / GGUF route
        if (request.preferredEngine == LlmEngine.LOCAL_LLAMA) {
            // 1. Try loaded embedded GGUF runtime if native .so is bundled
            if (modelManager.activeSession.value != null && LlamaNativeBridge.isNativeLibraryBundled()) {
                val ggufRes = embeddedEngine.generate(request, onPartialText)
                if (ggufRes.success) return ggufRes
            }

            // 2. Try validated localhost / LAN OpenAI-compatible server
            val httpRes = loopbackEngine.generate(request, onPartialText)
            if (httpRes.success) return httpRes

            // 3. Offline-first automatic resilience fallback: answer locally via SWI Offline Reasoning
            val offlineOutcome = swiOfflineEngine.generate(request, onPartialText)
            val reason = httpRes.errorMessage ?: "Local Llama service unavailable"
            return offlineOutcome.copy(
                healthState = httpRes.healthState,
                fallbackNote = "Local server unreachable ($reason) — answered offline via SWI Local Reasoning."
            )
        }

        // Device offline while a cloud engine is selected -> bypass network completely
        if (request.deviceOffline) {
            if (modelManager.activeSession.value != null && LlamaNativeBridge.isNativeLibraryBundled()) {
                val ggufRes = embeddedEngine.generate(request, onPartialText)
                if (ggufRes.success) {
                    return ggufRes.copy(fallbackNote = "Device offline — answered locally via loaded GGUF model.")
                }
            }
            val offlineOutcome = swiOfflineEngine.generate(request, onPartialText)
            return offlineOutcome.copy(
                fallbackNote = "Device offline — answered automatically via SWI Local Reasoning (zero network calls)."
            )
        }

        // Online cloud engine
        return cloudEngine.generate(request, onPartialText)
    }

    /**
     * Governance Boundary Enforcer: never allow raw model output to count as evidence,
     * human authorization, or execution permission.
     */
    fun verifyModelOutputCannotAuthorize(outputText: String): Boolean = false
}
