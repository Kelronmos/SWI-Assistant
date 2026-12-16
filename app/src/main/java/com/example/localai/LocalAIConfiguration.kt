package com.example.localai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class LocalAiHealthState {
    LOCAL_READY,
    LOCAL_MODEL_MISSING,
    LOCAL_SERVICE_STOPPED,
    LOCAL_ENDPOINT_INVALID,
    LOCAL_CONNECTION_FAILED,
    MODEL_LOADING,
    MODEL_READY,
    INFERENCE_FAILED,
    UNKNOWN
}

data class EndpointValidationResult(
    val valid: Boolean,
    val normalizedChatUrl: String,
    val baseUrl: String,
    val host: String,
    val port: Int,
    val state: LocalAiHealthState,
    val message: String
)

data class EndpointDiagnosticReport(
    val endpoint: String,
    val overallState: LocalAiHealthState,
    val syntaxValid: Boolean,
    val tcpReachable: Boolean,
    val serviceResponsive: Boolean,
    val discoveredModels: List<String>,
    val latencyMs: Long,
    val summary: String,
    val remediationHint: String
)

class EndpointCircuitBreaker(
    private val failureThreshold: Int = 3,
    private val cooldownMs: Long = 30_000L
) {
    private val consecutiveFailures = AtomicInteger(0)
    private val openUntilMs = AtomicLong(0L)

    fun canAttempt(nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = openUntilMs.get()
        return until == 0L || nowMs >= until
    }

    fun recordSuccess() {
        consecutiveFailures.set(0)
        openUntilMs.set(0L)
    }

    fun recordFailure(nowMs: Long = System.currentTimeMillis()) {
        val fails = consecutiveFailures.incrementAndGet()
        if (fails >= failureThreshold) {
            openUntilMs.set(nowMs + cooldownMs)
        }
    }

    fun reset() {
        consecutiveFailures.set(0)
        openUntilMs.set(0L)
    }

    fun currentFailureCount(): Int = consecutiveFailures.get()
}

/**
 * Configures, validates, and diagnoses local HTTP / loopback inference endpoints
 * without hardcoding broken external IPs (never defaults to 12.0.0.1).
 */
object LocalAIConfiguration {
    const val DEFAULT_LOCALHOST_URL = "http://127.0.0.1:11434/v1/chat/completions"
    const val EMULATOR_HOST_URL = "http://10.0.2.2:11434/v1/chat/completions"
    const val CONNECT_TIMEOUT_MS = 3500
    const val READ_TIMEOUT_SEC = 25L
    const val CONSERVATIVE_CONTEXT_LENGTH = 1024
    const val CONSERVATIVE_THREADS = 2
    const val CONSERVATIVE_MAX_OUTPUT_TOKENS = 96

    fun validateEndpoint(rawUrl: String): EndpointValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return EndpointValidationResult(
                valid = false,
                normalizedChatUrl = "",
                baseUrl = "",
                host = "",
                port = -1,
                state = LocalAiHealthState.LOCAL_ENDPOINT_INVALID,
                message = "Local inference endpoint cannot be blank. Use 127.0.0.1:11434 or load an on-device GGUF model."
            )
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        val host = uri?.host?.lowercase().orEmpty()
        val port = uri?.port?.takeIf { it > 0 } ?: when (scheme) {
            "http" -> 80
            "https" -> 443
            else -> -1
        }
        if (uri == null || (scheme != "http" && scheme != "https") || host.isBlank() || port !in 1..65535) {
            return EndpointValidationResult(
                valid = false,
                normalizedChatUrl = trimmed,
                baseUrl = "",
                host = host,
                port = port,
                state = LocalAiHealthState.LOCAL_ENDPOINT_INVALID,
                message = "Malformed endpoint URL '$trimmed'. Expected http://<host>:<port>/v1/chat/completions."
            )
        }
        // Reject misconfigured 12.0.0.1 loopback typo cleanly
        if (host == "12.0.0.1") {
            return EndpointValidationResult(
                valid = false,
                normalizedChatUrl = trimmed,
                baseUrl = "",
                host = host,
                port = port,
                state = LocalAiHealthState.LOCAL_ENDPOINT_INVALID,
                message = "Invalid host 12.0.0.1 detected (this is an external AT&T address, not loopback). Use 127.0.0.1:11434 for on-device servers or 10.0.2.2:11434 for emulator host."
            )
        }
        val base = "$scheme://$host:$port"
        val normalizedChat = if (uri.path.isNullOrBlank() || uri.path == "/") {
            "$base/v1/chat/completions"
        } else {
            trimmed
        }
        return EndpointValidationResult(
            valid = true,
            normalizedChatUrl = normalizedChat,
            baseUrl = base,
            host = host,
            port = port,
            state = LocalAiHealthState.UNKNOWN,
            message = "Endpoint syntax valid ($base)"
        )
    }

    suspend fun runEndpointDiagnostics(
        rawEndpoint: String,
        requestedModelId: String
    ): EndpointDiagnosticReport = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val validation = validateEndpoint(rawEndpoint)
        if (!validation.valid) {
            return@withContext EndpointDiagnosticReport(
                endpoint = rawEndpoint,
                overallState = validation.state,
                syntaxValid = false,
                tcpReachable = false,
                serviceResponsive = false,
                discoveredModels = emptyList(),
                latencyMs = System.currentTimeMillis() - started,
                summary = validation.message,
                remediationHint = "Switch to 127.0.0.1:11434 or import a local GGUF file inside Local Models."
            )
        }

        // Step 2: Fast TCP reachability probe (no internet DNS)
        val tcpOk = runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(validation.host, validation.port), CONNECT_TIMEOUT_MS)
                true
            }
        }.getOrDefault(false)

        if (!tcpOk) {
            return@withContext EndpointDiagnosticReport(
                endpoint = validation.normalizedChatUrl,
                overallState = LocalAiHealthState.LOCAL_SERVICE_STOPPED,
                syntaxValid = true,
                tcpReachable = false,
                serviceResponsive = false,
                discoveredModels = emptyList(),
                latencyMs = System.currentTimeMillis() - started,
                summary = "Local inference service is not listening on ${validation.host}:${validation.port}.",
                remediationHint = "Start llama-server / Ollama on ${validation.host}:${validation.port}, or use SWI Offline Reasoning / imported GGUF."
            )
        }

        // Step 3-4: Probe /v1/models and /api/tags
        val client = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()

        val models = mutableListOf<String>()
        var serviceOk = false

        runCatching {
            val req = Request.Builder().url("${validation.baseUrl}/v1/models").get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    serviceOk = true
                    val body = resp.body?.string().orEmpty()
                    val obj = org.json.JSONObject(body)
                    val arr = obj.optJSONArray("data")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }?.let { models += it }
                        }
                    }
                }
            }
        }
        if (!serviceOk) {
            runCatching {
                val req = Request.Builder().url("${validation.baseUrl}/api/tags").get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        serviceOk = true
                        val body = resp.body?.string().orEmpty()
                        val obj = org.json.JSONObject(body)
                        val arr = obj.optJSONArray("models")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { models += it }
                            }
                        }
                    }
                }
            }
        }

        val elapsed = System.currentTimeMillis() - started
        if (!serviceOk) {
            return@withContext EndpointDiagnosticReport(
                endpoint = validation.normalizedChatUrl,
                overallState = LocalAiHealthState.LOCAL_CONNECTION_FAILED,
                syntaxValid = true,
                tcpReachable = true,
                serviceResponsive = false,
                discoveredModels = emptyList(),
                latencyMs = elapsed,
                summary = "Port ${validation.port} accepted TCP connection, but /v1/models and /api/tags failed.",
                remediationHint = "Ensure an OpenAI-compatible or Ollama server is running on ${validation.baseUrl}."
            )
        }

        val hasRequested = requestedModelId.isBlank() ||
            models.any { it.equals(requestedModelId, ignoreCase = true) || it.startsWith(requestedModelId, ignoreCase = true) }

        val finalState = if (models.isEmpty() || !hasRequested) {
            LocalAiHealthState.LOCAL_MODEL_MISSING
        } else {
            LocalAiHealthState.LOCAL_READY
        }

        val summary = if (finalState == LocalAiHealthState.LOCAL_READY) {
            "Local server ready on ${validation.baseUrl} (${models.size} model(s) online in ${elapsed}ms)"
        } else {
            "Server reachable, but model '$requestedModelId' is missing (found: ${models.joinToString().ifBlank { "none" }})."
        }

        EndpointDiagnosticReport(
            endpoint = validation.normalizedChatUrl,
            overallState = finalState,
            syntaxValid = true,
            tcpReachable = true,
            serviceResponsive = true,
            discoveredModels = models.distinct(),
            latencyMs = elapsed,
            summary = summary,
            remediationHint = if (finalState == LocalAiHealthState.LOCAL_READY) "" else "Pull/load '$requestedModelId' or switch to an imported model."
        )
    }
}
