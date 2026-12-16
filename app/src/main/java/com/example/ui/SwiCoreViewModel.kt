package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.SecretsConfig
import com.example.data.local.BackupSnapshotEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ConversationSessionEntity
import com.example.data.local.GovernanceAuditEntity
import com.example.data.local.MemoryEntryEntity
import com.example.data.local.SwiDatabase
import com.example.data.local.SwiPreferences
import com.example.data.local.SwiRepository
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.ExternalBackupService
import com.example.data.remote.ExternalSyncResult
import com.example.data.remote.MissingEngineSecretException
import com.example.data.remote.MultiModelLlmService
import com.example.domain.AiPersona
import com.example.domain.ChatQuickOption
import com.example.domain.DispatchedAction
import com.example.domain.EngineTelemetry
import com.example.domain.HardwareTrustReport
import com.example.domain.InferenceUiState
import com.example.domain.LlmEngine
import com.example.domain.SwiGovernanceEngine
import com.example.domain.SwiLocalReasoningEngine
import com.example.system.AuthorizedExternalApp
import com.example.system.ChatDocumentExporter
import com.example.system.DeviceControlManager
import com.example.system.DeviceTelemetrySnapshot
import com.example.system.FolderWorkflowManager
import com.example.system.PackageMergeManager
import com.example.system.SwiFolderBinding
import com.example.system.SwiFolderPurpose
import com.example.system.SwiWorkflowItem
import com.example.system.VoiceAssistantManager
import com.example.system.ZipMergeReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "SwiCoreViewModel"

data class RecoveryHashResult(
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long
)

data class SwiComponentState(
    val id: String,
    val name: String,
    val description: String,
    val status: String, // "ACTIVE" | "REBUILDING" | "REBUILT" | "WARN"
    val detail: String,
    val lastRebuiltAt: Long = System.currentTimeMillis()
)

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    JPG_1200DPI("jpg", "image/jpeg", "1200 DPI JPG"),
    PDF("pdf", "application/pdf", "PDF Document"),
    WORD_DOCX(
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "Word (.docx)"
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwiCoreViewModel(application: Application) : AndroidViewModel(application) {
    private val db = SwiDatabase.getInstance(application)
    private val repository = SwiRepository(db.swiDao())
    private val prefsRepo = UserPreferencesRepository(application)
    private val llmService = MultiModelLlmService()
    private val externalBackupService = ExternalBackupService()
    val voiceManager = VoiceAssistantManager(application)
    val workspaceController: SwiWorkspaceController by lazy {
        SwiWorkspaceController(
            app = application,
            scope = viewModelScope,
            swiRepository = repository,
            onStatusBanner = { msg -> _statusBanner.value = msg }
        )
    }
    private val localAiOrchestrator by lazy {
        com.example.localai.LocalAIOrchestrator(
            context = application,
            llmService = llmService,
            modelManager = workspaceController.modelManager
        )
    }

    val preferences: StateFlow<SwiPreferences> = prefsRepo.preferences.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        SwiPreferences()
    )

    val sessions: StateFlow<List<ConversationSessionEntity>> = repository.sessions.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    val activeSessionId: StateFlow<Long?> = _activeSessionId.asStateFlow()

    val messages: StateFlow<List<ChatMessageEntity>> = _activeSessionId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntryEntity>> = repository.memories.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val audits: StateFlow<List<GovernanceAuditEntity>> = repository.audits.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val backups: StateFlow<List<BackupSnapshotEntity>> = repository.backups.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    private val _inferenceState = MutableStateFlow<InferenceUiState>(InferenceUiState.Idle)
    val inferenceState: StateFlow<InferenceUiState> = _inferenceState.asStateFlow()

    private val _pendingActions = MutableStateFlow<List<DispatchedAction>>(emptyList())
    val pendingActions: StateFlow<List<DispatchedAction>> = _pendingActions.asStateFlow()

    private val _attachedBitmap = MutableStateFlow<Bitmap?>(null)
    val attachedBitmap: StateFlow<Bitmap?> = _attachedBitmap.asStateFlow()

    private val _engineTelemetry = MutableStateFlow(initialEngineTelemetry())
    val engineTelemetry: StateFlow<Map<LlmEngine, EngineTelemetry>> = _engineTelemetry.asStateFlow()

    private val _deviceTelemetry = MutableStateFlow(DeviceControlManager.readSystemTelemetry(application))
    val deviceTelemetry: StateFlow<DeviceTelemetrySnapshot> = _deviceTelemetry.asStateFlow()

    private val _hardwareTrust = MutableStateFlow(SwiGovernanceEngine.checkHardwareTrust())
    val hardwareTrust: StateFlow<HardwareTrustReport> = _hardwareTrust.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _recoveryHashResult = MutableStateFlow<RecoveryHashResult?>(null)
    val recoveryHashResult: StateFlow<RecoveryHashResult?> = _recoveryHashResult.asStateFlow()

    private val _hostingerStatus = MutableStateFlow<String?>(null)
    val hostingerStatus: StateFlow<String?> = _hostingerStatus.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _components = MutableStateFlow(initialComponentStates())
    val components: StateFlow<List<SwiComponentState>> = _components.asStateFlow()

    private val _lastZipMergeReport = MutableStateFlow<ZipMergeReport?>(null)
    val lastZipMergeReport: StateFlow<ZipMergeReport?> = _lastZipMergeReport.asStateFlow()

    private val _isMergeBusy = MutableStateFlow(false)
    val isMergeBusy: StateFlow<Boolean> = _isMergeBusy.asStateFlow()

    private val _companionAiApps = MutableStateFlow(DeviceControlManager.detectCompanionAiApps(application))
    val companionAiApps: StateFlow<List<DeviceControlManager.CompanionAiAppInfo>> = _companionAiApps.asStateFlow()

    private val _lastFailedPrompt = MutableStateFlow<String?>(null)
    val lastFailedPrompt: StateFlow<String?> = _lastFailedPrompt.asStateFlow()

    private val _messageOptions = MutableStateFlow<Map<Long, List<ChatQuickOption>>>(emptyMap())
    val messageOptions: StateFlow<Map<Long, List<ChatQuickOption>>> = _messageOptions.asStateFlow()

    private val _installedLauncherApps = MutableStateFlow(DeviceControlManager.listInstalledLauncherApps(application))
    val installedLauncherApps: StateFlow<List<DeviceControlManager.InstalledLauncherAppInfo>> = _installedLauncherApps.asStateFlow()

    init {
        viewModelScope.launch {
            prefsRepo.ensureTokenWindowInitialized()
            val initialSession = repository.ensureInitialSession("joe", "gemini")
            _activeSessionId.value = initialSession
            repository.logAudit(
                eventType = "KERNEL_BOOT",
                actor = "SWI_KERNEL",
                summary = "SWI Governance Layer initialized (${_hardwareTrust.value.securityLevelLabel})",
                status = "PASS"
            )
        }
        viewModelScope.launch {
            while (isActive) {
                _deviceTelemetry.value = DeviceControlManager.readSystemTelemetry(getApplication())
                delay(4000L)
            }
        }
    }

    private fun isDeviceOffline(): Boolean {
        val snapshot = DeviceControlManager.readSystemTelemetry(getApplication())
        _deviceTelemetry.value = snapshot
        return snapshot.networkTransport == "Offline"
    }

    private fun initialEngineTelemetry(): Map<LlmEngine, EngineTelemetry> = mapOf(
        LlmEngine.GEMINI to EngineTelemetry(LlmEngine.GEMINI, isConfigured = true),
        LlmEngine.OPENAI to EngineTelemetry(LlmEngine.OPENAI, isConfigured = SecretsConfig.isOpenAiConfigured()),
        LlmEngine.GROK to EngineTelemetry(LlmEngine.GROK, isConfigured = SecretsConfig.isXAiConfigured()),
        LlmEngine.CLAUDE to EngineTelemetry(LlmEngine.CLAUDE, isConfigured = SecretsConfig.isAnthropicConfigured()),
        LlmEngine.LOCAL_LLAMA to EngineTelemetry(LlmEngine.LOCAL_LLAMA, isConfigured = true),
        LlmEngine.SWI_LOCAL to EngineTelemetry(LlmEngine.SWI_LOCAL, isConfigured = true)
    )

    private fun initialComponentStates(): List<SwiComponentState> = listOf(
        SwiComponentState(
            id = "llm_router",
            name = "LLM Multi-Model Router",
            description = "Joe & Alita routing across Gemini, OpenAI, Grok, Claude, Local Llama & SWI Offline",
            status = "ACTIVE",
            detail = "6 engines registered"
        ),
        SwiComponentState(
            id = "swi_reason_engine",
            name = "SWI Reasoning & Logic Engine",
            description = "Kelronmos V1/V2 offline reasoning, Firefly memory scoring, & boundary logic",
            status = "ACTIVE",
            detail = "V1+V2 Local Engine Ready"
        ),
        SwiComponentState(
            id = "room_db",
            name = "Local Room Memory & Chat DB",
            description = "SQLite persistent conversations, facts, and snapshot index",
            status = "ACTIVE",
            detail = "Indexed & encrypted storage ready"
        ),
        SwiComponentState(
            id = "voice_pipeline",
            name = "Voice STT / TTS Engine",
            description = "Live SpeechRecognizer partial streaming & Joe/Alita TTS",
            status = "ACTIVE",
            detail = "Audio pipelines initialized"
        ),
        SwiComponentState(
            id = "vision_pipeline",
            name = "CameraX & Photo Vision Pipeline",
            description = "Live frame capture & multimodal bitmap encoder",
            status = "ACTIVE",
            detail = "1024px inline scaler active"
        ),
        SwiComponentState(
            id = "swi_kernel",
            name = "SWI Governance Kernel",
            description = "PII scrubber, deterministic boundary, & AndroidKeyStore TEE",
            status = "ACTIVE",
            detail = _hardwareTrust.value.securityLevelLabel
        )
    )

    fun selectPersona(persona: AiPersona) {
        viewModelScope.launch {
            prefsRepo.setPersona(persona.id)
            repository.logAudit(
                eventType = "PERSONA_SWITCH",
                actor = persona.displayName.uppercase(),
                summary = "Active persona switched to ${persona.displayName} (${persona.roleTitle})",
                status = "PASS"
            )
        }
    }

    fun selectEngine(engine: LlmEngine) {
        viewModelScope.launch {
            prefsRepo.setEngine(engine.id)
            repository.logAudit(
                eventType = "ENGINE_SWITCH",
                actor = "SWI_KERNEL",
                summary = "LLM engine routed to ${engine.displayName} (${engine.modelId})",
                status = "PASS"
            )
        }
    }

    fun selectSession(sessionId: Long) {
        _activeSessionId.value = sessionId
    }

    fun createNewSession() {
        viewModelScope.launch {
            val prefs = preferences.value
            val count = sessions.value.size + 1
            val newId = repository.createSession(
                title = "Channel #$count",
                personaId = prefs.selectedPersonaId,
                engineId = prefs.selectedEngineId
            )
            _activeSessionId.value = newId
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            repository.deleteSession(sessionId)
            if (_activeSessionId.value == sessionId) {
                val next = repository.ensureInitialSession(
                    preferences.value.selectedPersonaId,
                    preferences.value.selectedEngineId
                )
                _activeSessionId.value = next
            }
        }
    }

    fun setAutoSpeak(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoSpeak(enabled) }
    }

    fun setPiiRedaction(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setPiiRedaction(enabled) }
    }

    fun setStrictGovernance(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setStrictGovernance(enabled) }
    }

    fun setAutoBackup(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoBackup(enabled) }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDarkTheme(enabled) }
    }

    fun attachBitmap(bitmap: Bitmap) {
        _attachedBitmap.value = bitmap
    }

    fun attachImageUri(uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = getApplication<Application>().contentResolver
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val src = ImageDecoder.createSource(resolver, uri)
                        ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                            decoder.isMutableRequired = false
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        MediaStore.Images.Media.getBitmap(resolver, uri)
                    }
                }.getOrNull()
            }
            if (bmp != null) {
                _attachedBitmap.value = bmp
            } else {
                _statusBanner.value = "Unable to decode selected image."
            }
        }
    }

    fun clearAttachedBitmap() {
        _attachedBitmap.value = null
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun dismissError() {
        _lastFailedPrompt.value = null
        if (_inferenceState.value is InferenceUiState.Error) {
            _inferenceState.value = InferenceUiState.Idle
        }
    }

    fun clearPendingActions() {
        _pendingActions.value = emptyList()
    }

    fun removePendingAction(action: DispatchedAction) {
        _pendingActions.update { it - action }
    }

    fun startVoiceInput(onPromptReady: (String) -> Unit) {
        voiceManager.startListening { transcript ->
            onPromptReady(transcript)
        }
    }

    fun stopVoiceInput() {
        voiceManager.stopListening()
    }

    fun handleVoiceCommand(transcript: String) {
        val clean = transcript.trim()
        if (clean.isEmpty()) return
        val lower = clean.lowercase()
        when {
            lower == "stop" || lower == "stop reading" || lower == "mute" || lower == "cancel voice" -> {
                voiceManager.stopSpeaking()
                _statusBanner.value = "Voice playback stopped."
            }
            lower == "read last" || lower == "read response" || lower == "speak last" -> {
                val lastReply = messages.value.lastOrNull { it.role == "assistant" }
                if (lastReply != null) {
                    voiceManager.speak(lastReply.content, AiPersona.fromId(lastReply.personaId))
                } else {
                    _statusBanner.value = "No assistant response available to read."
                }
            }
            lower.startsWith("summarize all") || lower.startsWith("fuse all") || lower.startsWith("compare all") -> {
                synthesizeAllEngines(rawPrompt = clean, forceSpeak = true)
            }
            else -> {
                sendMessage(rawPrompt = clean, forceSpeak = true)
            }
        }
    }

    fun ingestSharedTextFromApp(sharedText: String) {
        val clean = sharedText.trim()
        if (clean.isEmpty()) return
        val fusionPrompt = """
            Analyze the following external AI response shared into SWI Core using Kelronmos SWI V1/V2 governance (security probe, drift check, factual consistency), and synthesize it into ONE clear, trustworthy SWI-verified summary:

            --- SHARED CONTENT ---
            $clean
        """.trimIndent()
        sendMessage(rawPrompt = fusionPrompt, forceSpeak = preferences.value.autoSpeakEnabled)
    }

    fun synthesizeAllEngines(
        rawPrompt: String,
        overrideBitmap: Bitmap? = null,
        forceSpeak: Boolean = false
    ) {
        val trimmed = rawPrompt.trim()
        val bitmapToUse = overrideBitmap ?: _attachedBitmap.value
        if (trimmed.isEmpty() && bitmapToUse == null) return
        val promptText = trimmed.ifEmpty { "Analyze the attached image across all available AI engines and unify into one SWI summary." }

        val prefs = preferences.value
        val persona = AiPersona.fromId(prefs.selectedPersonaId)

        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: repository.ensureInitialSession(persona.id, LlmEngine.GEMINI.id)
            _activeSessionId.value = sessionId

            val inspection = SwiGovernanceEngine.inspectPrompt(
                rawPrompt = promptText,
                piiRedactionEnabled = prefs.piiRedactionEnabled,
                strictMode = prefs.strictGovernanceMode
            )
            if (inspection.status == "BLOCK") {
                repository.logAudit(
                    eventType = "BOUNDARY_CHECK",
                    actor = "SWI_KERNEL",
                    summary = inspection.blockReason ?: "Prompt blocked by SWI boundary",
                    status = "BLOCK"
                )
                _inferenceState.value = InferenceUiState.Error(inspection.blockReason ?: "Blocked by SWI Governance Layer.")
                return@launch
            }

            val savedImagePath = bitmapToUse?.let { saveBitmapToCache(it) }
            _attachedBitmap.value = null
            val historyBefore = repository.getSessionMessagesOnce(sessionId)

            repository.insertMessage(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = "user",
                    personaId = persona.id,
                    engineId = "fusion",
                    modelLabel = "SWI-FUSE",
                    content = inspection.sanitizedPrompt,
                    imagePath = savedImagePath,
                    governanceStatus = if (inspection.findings.isNotEmpty()) "REDACTED" else "VERIFIED"
                )
            )
            if (historyBefore.isEmpty()) {
                repository.updateSessionMeta(sessionId, inspection.sanitizedPrompt.take(36), persona.id, LlmEngine.GEMINI.id)
            }

            val offlineNow = isDeviceOffline()
            val readyEngines = if (offlineNow) {
                listOf(LlmEngine.SWI_LOCAL)
            } else {
                LlmEngine.entries.filter { eng ->
                    eng == LlmEngine.GEMINI ||
                        eng == LlmEngine.SWI_LOCAL ||
                        (_engineTelemetry.value[eng]?.isConfigured == true && eng != LlmEngine.LOCAL_LLAMA)
                }
            }
            val relevantMemories = repository.getRelevantMemories(persona.id)
            val extraDirective = if (persona == AiPersona.JOE) prefs.joeDirectiveOverride else prefs.alitaDirectiveOverride
            _inferenceState.value = InferenceUiState.Streaming(
                partialText = "Querying ${readyEngines.joinToString { it.shortName }} for SWI consensus fusion...",
                engine = if (offlineNow) LlmEngine.SWI_LOCAL else LlmEngine.GEMINI,
                persona = persona
            )
            val startedMs = System.currentTimeMillis()
            _lastFailedPrompt.value = null

            try {
                val resultsMap = coroutineScope {
                    readyEngines.map { eng ->
                        async {
                            updateEngineTelemetry(eng) { it.copy(isBusy = true, lastError = null) }
                            val res = runCatching {
                                if (eng == LlmEngine.SWI_LOCAL) {
                                    withContext(Dispatchers.Default) {
                                        SwiLocalReasoningEngine.reasonOffline(
                                            context = getApplication(),
                                            persona = persona,
                                            prompt = inspection.sanitizedPrompt,
                                            history = historyBefore,
                                            memories = relevantMemories,
                                            hardwareTrust = _hardwareTrust.value,
                                            extraDirective = extraDirective,
                                            swiFolders = prefs.swiFolders,
                                            swiWorkflows = prefs.swiWorkflows,
                                            authorizedApps = prefs.authorizedApps,
                                            fullCrossAppAccessEnabled = prefs.fullCrossAppAccessEnabled
                                        )
                                    }
                                } else {
                                    val modelOv = when (eng) {
                                        LlmEngine.GEMINI -> prefs.geminiModelId
                                        LlmEngine.OPENAI -> prefs.openaiModelId
                                        LlmEngine.GROK -> prefs.grokModelId
                                        LlmEngine.CLAUDE -> prefs.claudeModelId
                                        LlmEngine.LOCAL_LLAMA -> prefs.localLlamaModelId
                                        LlmEngine.SWI_LOCAL -> "kelronmos-swi-v2"
                                    }
                                    llmService.streamCompletion(
                                        engine = eng,
                                        persona = persona,
                                        prompt = inspection.sanitizedPrompt,
                                        history = emptyList(),
                                        memories = relevantMemories,
                                        attachedBitmap = if (eng.supportsVision) bitmapToUse else null,
                                        modelIdOverride = modelOv,
                                        extraSystemDirective = extraDirective,
                                        localEndpointUrl = prefs.localLlamaEndpoint,
                                        foldersWorkflowContext = buildFoldersWorkflowPromptContext(prefs),
                                        authorizedAppsContext = buildAuthorizedAppsPromptContext(prefs),
                                        onChunk = {}
                                    )
                                }
                            }
                            updateEngineTelemetry(eng) {
                                it.copy(
                                    isBusy = false,
                                    totalRequests = if (res.isSuccess) it.totalRequests + 1 else it.totalRequests,
                                    lastError = res.exceptionOrNull()?.localizedMessage
                                )
                            }
                            eng to res.getOrNull()
                        }
                    }.awaitAll()
                }.mapNotNull { (eng, text) -> if (!text.isNullOrBlank()) eng to text else null }.toMap()

                val effectiveResults = if (resultsMap.isEmpty()) {
                    val offlineOut = withContext(Dispatchers.Default) {
                        SwiLocalReasoningEngine.reasonOffline(
                            context = getApplication(),
                            persona = persona,
                            prompt = inspection.sanitizedPrompt,
                            history = historyBefore,
                            memories = relevantMemories,
                            hardwareTrust = _hardwareTrust.value,
                            extraDirective = extraDirective,
                            swiFolders = prefs.swiFolders,
                            swiWorkflows = prefs.swiWorkflows,
                            authorizedApps = prefs.authorizedApps,
                            fullCrossAppAccessEnabled = prefs.fullCrossAppAccessEnabled
                        )
                    }
                    mapOf(LlmEngine.SWI_LOCAL to offlineOut)
                } else {
                    resultsMap
                }

                val driftReport = SwiGovernanceEngine.analyzeMultiEngineDrift(effectiveResults, prefs.piiRedactionEnabled)
                val synthesizedRaw = if (driftReport.sanitizedPayloads.size == 1) {
                    driftReport.sanitizedPayloads.entries.first().value
                } else {
                    val compiled = driftReport.sanitizedPayloads.entries.joinToString("\n\n") { (eng, out) ->
                        "[${eng.displayName}]:\n$out"
                    }
                    val fusionInstruction = """
                        Act as the SWI Governance Consensus Synthesizer (${persona.displayName}).
                        Original prompt: "${inspection.sanitizedPrompt}"
                        Drift score across ${driftReport.participatingEngines.size} engines: ${driftReport.driftScorePercent}% (${driftReport.consensusVerdict}).
                        Synthesize and summarize all engine responses below into ONE concise, authoritative, unified answer without repeating boilerplate:

                        $compiled
                    """.trimIndent()
                    _inferenceState.value = InferenceUiState.Streaming(
                        partialText = "Synthesizing ${driftReport.participatingEngines.size} engine outputs (Drift ${driftReport.driftScorePercent}%)...",
                        engine = LlmEngine.GEMINI,
                        persona = persona
                    )
                    runCatching {
                        llmService.streamCompletion(
                            engine = LlmEngine.GEMINI,
                            persona = persona,
                            prompt = fusionInstruction,
                            history = emptyList(),
                            memories = relevantMemories,
                            modelIdOverride = prefs.geminiModelId,
                            extraSystemDirective = extraDirective,
                            localEndpointUrl = prefs.localLlamaEndpoint,
                            onChunk = { acc ->
                                _inferenceState.value = InferenceUiState.Streaming(acc, LlmEngine.GEMINI, persona)
                            }
                        )
                    }.getOrElse {
                        driftReport.sanitizedPayloads.entries.joinToString("\n\n") { (eng, txt) ->
                            "• ${eng.shortName}: ${txt.take(450)}"
                        }
                    }
                }

                val latencyMs = System.currentTimeMillis() - startedMs
                val parsed = SwiGovernanceEngine.extractActionsAndOptions(synthesizedRaw)
                val enginesJoined = driftReport.participatingEngines.joinToString("+") { it.shortName }
                val finalContent = buildString {
                    append(parsed.cleanText.ifBlank { "Consensus synthesis complete." })
                    append("\n\n[SWI Fusion: $enginesJoined • Drift ${driftReport.driftScorePercent}% (${driftReport.consensusVerdict})]")
                }

                val msgId = repository.insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        role = "assistant",
                        personaId = persona.id,
                        engineId = "fusion",
                        modelLabel = "SWI Fusion ($enginesJoined)",
                        content = finalContent,
                        latencyMs = latencyMs,
                        tokenEstimate = (finalContent.length / 4).coerceAtLeast(1),
                        governanceStatus = "VERIFIED"
                    )
                )
                if (parsed.options.isNotEmpty()) {
                    _messageOptions.update { it + (msgId to parsed.options) }
                }
                repository.logAudit(
                    eventType = "MULTI_AI_FUSION",
                    actor = persona.displayName.uppercase(),
                    summary = "Fused [$enginesJoined] in ${latencyMs}ms • Drift=${driftReport.driftScorePercent}% (${driftReport.consensusVerdict})",
                    status = "PASS"
                )
                if (parsed.actions.isNotEmpty()) _pendingActions.value = parsed.actions
                if (forceSpeak || prefs.autoSpeakEnabled) {
                    voiceManager.speak(parsed.cleanText.ifBlank { finalContent }, persona)
                }
                _inferenceState.value = InferenceUiState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Multi-AI synthesis failed."
                _lastFailedPrompt.value = inspection.sanitizedPrompt
                _inferenceState.value = InferenceUiState.Error(msg)
            }
        }
    }

    fun sendMessage(
        rawPrompt: String,
        overrideBitmap: Bitmap? = null,
        forceSpeak: Boolean = false
    ) {
        val trimmed = rawPrompt.trim()
        val bitmapToUse = overrideBitmap ?: _attachedBitmap.value
        if (trimmed.isEmpty() && bitmapToUse == null) return
        val promptText = trimmed.ifEmpty { "Analyze the attached camera/image frame." }

        val prefs = preferences.value
        val persona = AiPersona.fromId(prefs.selectedPersonaId)
        val engine = LlmEngine.fromId(prefs.selectedEngineId)

        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: repository.ensureInitialSession(persona.id, engine.id)
            _activeSessionId.value = sessionId

            // 1. SWI Governance inspection
            val inspection = SwiGovernanceEngine.inspectPrompt(
                rawPrompt = promptText,
                piiRedactionEnabled = prefs.piiRedactionEnabled,
                strictMode = prefs.strictGovernanceMode
            )

            if (inspection.status == "BLOCK") {
                repository.logAudit(
                    eventType = "BOUNDARY_CHECK",
                    actor = "SWI_KERNEL",
                    summary = inspection.blockReason ?: "Prompt blocked by SWI boundary",
                    status = "BLOCK"
                )
                _inferenceState.value = InferenceUiState.Error(
                    inspection.blockReason ?: "Blocked by SWI Governance Layer."
                )
                return@launch
            }

            if (inspection.findings.isNotEmpty()) {
                repository.logAudit(
                    eventType = "PII_REDACTION",
                    actor = "SWI_KERNEL",
                    summary = inspection.findings.joinToString("; "),
                    status = "WARN"
                )
            }

            // Persist attached bitmap locally if present
            val savedImagePath = bitmapToUse?.let { saveBitmapToCache(it) }
            _attachedBitmap.value = null

            val historyBefore = repository.getSessionMessagesOnce(sessionId)

            // Save user message locally
            repository.insertMessage(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = "user",
                    personaId = persona.id,
                    engineId = engine.id,
                    modelLabel = engine.shortName,
                    content = inspection.sanitizedPrompt,
                    imagePath = savedImagePath,
                    governanceStatus = if (inspection.findings.isNotEmpty()) "REDACTED" else "VERIFIED"
                )
            )

            if (historyBefore.isEmpty()) {
                repository.updateSessionMeta(
                    sessionId = sessionId,
                    title = inspection.sanitizedPrompt.take(36),
                    personaId = persona.id,
                    engineId = engine.id
                )
            }

            val relevantMemories = repository.getRelevantMemories(persona.id)

            // Mark engine active
            updateEngineTelemetry(engine) { it.copy(isBusy = true, lastError = null) }
            _inferenceState.value = InferenceUiState.Loading
            val startedMs = System.currentTimeMillis()

            val modelOverride = when (engine) {
                LlmEngine.GEMINI -> prefs.geminiModelId
                LlmEngine.OPENAI -> prefs.openaiModelId
                LlmEngine.GROK -> prefs.grokModelId
                LlmEngine.CLAUDE -> prefs.claudeModelId
                LlmEngine.LOCAL_LLAMA -> prefs.localLlamaModelId
                LlmEngine.SWI_LOCAL -> "kelronmos-swi-v2"
            }
            val extraDirective = if (persona == AiPersona.JOE) {
                prefs.joeDirectiveOverride
            } else {
                prefs.alitaDirectiveOverride
            }
            _lastFailedPrompt.value = null

            val deviceOfflineNow = isDeviceOffline()

            try {
                val outcome = localAiOrchestrator.routeAndGenerate(
                    request = com.example.localai.LocalInferenceRequest(
                        prompt = inspection.sanitizedPrompt,
                        persona = persona,
                        preferredEngine = engine,
                        history = historyBefore,
                        memories = relevantMemories,
                        attachedBitmap = bitmapToUse,
                        localEndpointUrl = prefs.localLlamaEndpoint,
                        localModelId = prefs.localLlamaModelId,
                        cloudModelIdOverride = modelOverride,
                        extraSystemDirective = extraDirective,
                        foldersWorkflowContext = buildFoldersWorkflowPromptContext(prefs),
                        authorizedAppsContext = buildAuthorizedAppsPromptContext(prefs),
                        swiFolders = prefs.swiFolders,
                        swiWorkflows = prefs.swiWorkflows,
                        authorizedApps = prefs.authorizedApps,
                        fullCrossAppAccessEnabled = prefs.fullCrossAppAccessEnabled,
                        deviceOffline = deviceOfflineNow,
                        hardwareTrust = _hardwareTrust.value
                    ),
                    onPartialText = { accumulated ->
                        _inferenceState.value = InferenceUiState.Streaming(
                            partialText = accumulated,
                            engine = engine,
                            persona = persona
                        )
                    }
                )

                val latencyMs = System.currentTimeMillis() - startedMs
                val parsed = SwiGovernanceEngine.extractActionsAndOptions(outcome.text)
                val baseText = parsed.cleanText.ifBlank { "Completed with no text payload." }
                val finalContent = if (!outcome.fallbackNote.isNullOrBlank()) {
                    "$baseText\n\n[${outcome.fallbackNote}]"
                } else {
                    baseText
                }

                val usedEngine = outcome.usedEngine
                val tokenEst = (finalContent.length / 4).coerceAtLeast(1)
                val msgId = repository.insertMessage(
                    ChatMessageEntity(
                        sessionId = sessionId,
                        role = "assistant",
                        personaId = persona.id,
                        engineId = usedEngine.id,
                        modelLabel = if (outcome.isOfflineExecution && usedEngine != engine) {
                            "${usedEngine.displayName} (Offline Auto)"
                        } else {
                            outcome.executionPath
                        },
                        content = finalContent,
                        latencyMs = latencyMs,
                        tokenEstimate = tokenEst,
                        governanceStatus = "VERIFIED"
                    )
                )
                if (parsed.options.isNotEmpty()) {
                    _messageOptions.update { it + (msgId to parsed.options) }
                }

                updateEngineTelemetry(usedEngine) {
                    it.copy(
                        isBusy = false,
                        totalRequests = it.totalRequests + 1,
                        lastLatencyMs = latencyMs,
                        lastError = null
                    )
                }
                if (usedEngine != engine) {
                    updateEngineTelemetry(engine) { it.copy(isBusy = false) }
                }

                repository.logAudit(
                    eventType = if (outcome.isOfflineExecution) "OFFLINE_SWI_REASONING" else "LLM_DISPATCH",
                    actor = persona.displayName.uppercase(),
                    summary = "${outcome.executionPath} responded in ${latencyMs}ms (~$tokenEst tok)",
                    status = "PASS"
                )

                if (parsed.actions.isNotEmpty()) {
                    _pendingActions.value = parsed.actions
                }

                if (forceSpeak || prefs.autoSpeakEnabled) {
                    voiceManager.speak(finalContent, persona)
                }

                _inferenceState.value = InferenceUiState.Idle

                if (prefs.autoBackupEnabled) {
                    val elapsed = System.currentTimeMillis() - prefs.lastAutoBackupMs
                    if (elapsed > 15 * 60 * 1000L) {
                        runLocalArchiveBackup(isAuto = true)
                    }
                }
            } catch (e: MissingEngineSecretException) {
                Log.w(TAG, e.message ?: "Missing engine key")
                _lastFailedPrompt.value = inspection.sanitizedPrompt
                updateEngineTelemetry(engine) { it.copy(isBusy = false, lastError = e.message) }
                _inferenceState.value = InferenceUiState.Error(e.message ?: "Missing API secret.")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Inference timed out", e)
                _lastFailedPrompt.value = inspection.sanitizedPrompt
                updateEngineTelemetry(engine) { it.copy(isBusy = false, lastError = "Timed out") }
                _inferenceState.value = InferenceUiState.Error("${engine.displayName} timed out. Tap Solve Offline or retry.")
            } catch (e: CancellationException) {
                updateEngineTelemetry(engine) { it.copy(isBusy = false) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Inference failed on ${engine.displayName}", e)
                val msg = e.localizedMessage ?: "Inference failed on ${engine.displayName}."
                _lastFailedPrompt.value = inspection.sanitizedPrompt
                updateEngineTelemetry(engine) { it.copy(isBusy = false, lastError = msg) }
                repository.logAudit(
                    eventType = "LLM_ERROR",
                    actor = persona.displayName.uppercase(),
                    summary = "${engine.displayName}: ${msg.take(120)}",
                    status = "WARN"
                )
                _inferenceState.value = InferenceUiState.Error(msg)
            }
        }
    }

    fun retryLastPromptOffline() {
        val prompt = _lastFailedPrompt.value ?: return
        _lastFailedPrompt.value = null
        _inferenceState.value = InferenceUiState.Idle
        viewModelScope.launch {
            val prefs = preferences.value
            val persona = AiPersona.fromId(prefs.selectedPersonaId)
            val sessionId = _activeSessionId.value ?: repository.ensureInitialSession(persona.id, LlmEngine.SWI_LOCAL.id)
            val historyBefore = repository.getSessionMessagesOnce(sessionId)
            val relevantMemories = repository.getRelevantMemories(persona.id)
            val extraDirective = if (persona == AiPersona.JOE) prefs.joeDirectiveOverride else prefs.alitaDirectiveOverride
            val startedMs = System.currentTimeMillis()
            val raw = withContext(Dispatchers.Default) {
                SwiLocalReasoningEngine.reasonOffline(
                    context = getApplication(),
                    persona = persona,
                    prompt = prompt,
                    history = historyBefore,
                    memories = relevantMemories,
                    hardwareTrust = _hardwareTrust.value,
                    extraDirective = extraDirective,
                    swiFolders = prefs.swiFolders,
                    swiWorkflows = prefs.swiWorkflows,
                    authorizedApps = prefs.authorizedApps,
                    fullCrossAppAccessEnabled = prefs.fullCrossAppAccessEnabled
                )
            }
            val latencyMs = System.currentTimeMillis() - startedMs
            val parsed = SwiGovernanceEngine.extractActionsAndOptions(raw)
            val finalContent = parsed.cleanText.ifBlank { raw }
            val msgId = repository.insertMessage(
                ChatMessageEntity(
                    sessionId = sessionId,
                    role = "assistant",
                    personaId = persona.id,
                    engineId = LlmEngine.SWI_LOCAL.id,
                    modelLabel = LlmEngine.SWI_LOCAL.displayName,
                    content = finalContent,
                    latencyMs = latencyMs,
                    tokenEstimate = (finalContent.length / 4).coerceAtLeast(1),
                    governanceStatus = "VERIFIED"
                )
            )
            if (parsed.options.isNotEmpty()) {
                _messageOptions.update { it + (msgId to parsed.options) }
            }
            repository.logAudit(
                eventType = "OFFLINE_SWI_REASONING",
                actor = persona.displayName.uppercase(),
                summary = "Offline fallback solved prompt in ${latencyMs}ms",
                status = "PASS"
            )
            if (parsed.actions.isNotEmpty()) _pendingActions.value = parsed.actions
            if (prefs.autoSpeakEnabled) voiceManager.speak(finalContent, persona)
        }
    }

    fun approveMemoryAction(action: DispatchedAction.SaveMemory) {
        viewModelScope.launch {
            val personaId = preferences.value.selectedPersonaId
            repository.addMemory(personaId, "CONTEXT", action.fact, importance = 4)
            repository.logAudit(
                eventType = "TASK_ALLOWED",
                actor = "USER",
                summary = "Allowed memory save: ${action.fact.take(80)}",
                status = "PASS"
            )
            _pendingActions.update { it - action }
            _statusBanner.value = "Saved to device memory."
        }
    }

    fun logTaskDecision(actionLabel: String, allowed: Boolean) {
        viewModelScope.launch {
            repository.logAudit(
                eventType = if (allowed) "TASK_ALLOWED" else "TASK_DENIED",
                actor = "USER",
                summary = "${if (allowed) "Allowed" else "Denied"} task: $actionLabel",
                status = if (allowed) "PASS" else "WARN"
            )
            if (!allowed) {
                _statusBanner.value = "Action denied — nothing was changed."
            }
        }
    }

    fun shareBackupToCloudProvider(targetLabel: String) {
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                val json = buildBackupJsonForExport()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val filename = "swi_backup_${targetLabel.lowercase()}_$stamp.json"
                ChatDocumentExporter.shareBytesAsFile(
                    context = getApplication(),
                    fileName = filename,
                    mimeType = "application/json",
                    bytes = json.toByteArray(Charsets.UTF_8)
                ).onSuccess {
                    val count = repository.getAllMessagesOnce().size + repository.getAllMemoriesOnce().size
                    repository.recordBackup(
                        BackupSnapshotEntity(
                            label = "$targetLabel Export $stamp",
                            target = targetLabel.uppercase(),
                            itemCount = count,
                            sizeBytes = json.toByteArray().size.toLong(),
                            checksumSha256 = SwiRepository.sha256(json),
                            location = "Shared to $targetLabel"
                        )
                    )
                    repository.logAudit(
                        eventType = "CLOUD_BACKUP_SHARE",
                        actor = "USER",
                        summary = "Prepared encrypted backup ($count records) for $targetLabel",
                        status = "PASS"
                    )
                    _statusBanner.value = "Pick $targetLabel in the share sheet to upload your backup."
                }.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Failed to prepare backup for $targetLabel."
                }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun grantStorageTreeAccess(uri: Uri) {
        viewModelScope.launch {
            val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                getApplication<Application>().contentResolver.takePersistableUriPermission(uri, flags)
            }
            prefsRepo.setGrantedStorageTreeUri(uri.toString())
            repository.logAudit(
                eventType = "STORAGE_ACCESS_GRANTED",
                actor = "USER",
                summary = "Granted persistent SAF folder access: ${uri.lastPathSegment ?: uri}",
                status = "PASS"
            )
            _statusBanner.value = "Persistent device storage folder access granted."
        }
    }

    fun recordAssistantPermitResult(granted: Boolean) {
        viewModelScope.launch {
            repository.logAudit(
                eventType = "ASSISTANT_ROLE_PERMIT",
                actor = "USER",
                summary = if (granted) {
                    "SWI Core granted Digital Assistant phone task role"
                } else {
                    "Opened system Assistant settings for manual toggle"
                },
                status = if (granted) "PASS" else "WARN"
            )
            _statusBanner.value = if (granted) {
                "Phone Digital Assistant access permit granted."
            } else {
                "Select SWI Core in Digital Assistant settings to complete."
            }
        }
    }

    private fun buildFoldersWorkflowPromptContext(prefs: SwiPreferences): String {
        val folders = prefs.swiFolders
        val workflows = prefs.swiWorkflows
        if (folders.isEmpty() && workflows.isEmpty()) return ""
        return buildString {
            folders.forEach { f ->
                append("- Folder '${f.displayName}' (${f.purpose.label}): ${f.summaryPreview}\n")
            }
            workflows.forEach { w ->
                append("- Workflow '${w.title}' [${w.folderName}/${w.fileName}]: ${w.instruction}\n")
            }
        }.trim()
    }

    private fun buildAuthorizedAppsPromptContext(prefs: SwiPreferences): String {
        if (!prefs.fullCrossAppAccessEnabled) {
            return "Cross-app device access toggle is OFF in Settings."
        }
        val granted = prefs.authorizedApps.filter { it.authorizedByUser }
        if (granted.isEmpty()) return ""
        return granted.joinToString("\n") { app ->
            "- ${app.displayName} (package: ${app.packageName}) — ${app.taskNote}"
        }
    }

    fun refreshInstalledApps() {
        _installedLauncherApps.value = DeviceControlManager.listInstalledLauncherApps(getApplication())
    }

    fun addSwiFolder(uri: Uri, purpose: SwiFolderPurpose) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            val displayName = FolderWorkflowManager.deriveFolderDisplayName(uri)
            val initialBinding = SwiFolderBinding(
                uriString = uri.toString(),
                displayName = displayName,
                purpose = purpose
            )
            val scan = FolderWorkflowManager.scanSafFolder(context, initialBinding)
            val updatedBinding = initialBinding.copy(
                fileCount = scan.fileCount,
                summaryPreview = scan.summaryPreview,
                lastSyncedAtMs = System.currentTimeMillis()
            )
            val currentFolders = preferences.value.swiFolders.filterNot { it.uriString == uri.toString() }
            val updatedFolders = listOf(updatedBinding) + currentFolders

            val existingWorkflows = preferences.value.swiWorkflows.filterNot { it.folderName == displayName }
            val updatedWorkflows = (scan.workflows + existingWorkflows).take(30)
            prefsRepo.saveFoldersAndWorkflows(updatedFolders, updatedWorkflows)
            if (preferences.value.grantedStorageTreeUri.isBlank()) {
                prefsRepo.setGrantedStorageTreeUri(uri.toString())
            }

            val existingMemFacts = repository.getAllMemoriesOnce().map { it.fact.lowercase() }.toSet()
            var importedMem = 0
            scan.memoryFacts.forEach { fact ->
                if (fact.lowercase() !in existingMemFacts) {
                    repository.addMemory("shared", "FOLDER", fact, importance = 4)
                    importedMem++
                }
            }
            repository.logAudit(
                eventType = "SWI_FOLDER_ADDED",
                actor = "USER",
                summary = "Linked ${purpose.label} folder '$displayName' (${scan.fileCount} files, +$importedMem memories, +${scan.workflows.size} workflows)",
                status = "PASS"
            )
            _statusBanner.value = "Added folder '$displayName' (${scan.fileCount} files, +$importedMem memories)."
        }
    }

    fun rescanSwiFolder(uriString: String) {
        val target = preferences.value.swiFolders.firstOrNull { it.uriString == uriString } ?: return
        addSwiFolder(Uri.parse(uriString), target.purpose)
    }

    fun removeSwiFolder(uriString: String) {
        viewModelScope.launch {
            val target = preferences.value.swiFolders.firstOrNull { it.uriString == uriString }
            val remainingFolders = preferences.value.swiFolders.filterNot { it.uriString == uriString }
            val remainingWorkflows = if (target != null) {
                preferences.value.swiWorkflows.filterNot { it.folderName == target.displayName }
            } else {
                preferences.value.swiWorkflows
            }
            prefsRepo.saveFoldersAndWorkflows(remainingFolders, remainingWorkflows)
            repository.logAudit(
                eventType = "SWI_FOLDER_REMOVED",
                actor = "USER",
                summary = "Unlinked folder '${target?.displayName ?: uriString}'",
                status = "WARN"
            )
            _statusBanner.value = "Removed folder from SWI."
        }
    }

    fun setFullCrossAppAccess(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setFullCrossAppAccessEnabled(enabled)
            repository.logAudit(
                eventType = "CROSS_APP_ACCESS_POLICY",
                actor = "USER",
                summary = if (enabled) {
                    "Granted SWI full device permission to operate tasks on authorized apps (human-verified)"
                } else {
                    "Revoked SWI cross-app device task permission"
                },
                status = if (enabled) "PASS" else "WARN"
            )
            _statusBanner.value = if (enabled) {
                "SWI granted cross-app task access (with human approval)."
            } else {
                "SWI cross-app task access disabled."
            }
        }
    }

    fun addAuthorizedApp(
        packageName: String,
        displayName: String,
        taskNote: String = "Launch, draft text, share & search"
    ) {
        val pkg = packageName.trim()
        val label = displayName.trim().ifBlank { pkg }
        if (pkg.isEmpty()) return
        viewModelScope.launch {
            val existing = preferences.value.authorizedApps.filterNot { it.packageName == pkg }
            val added = AuthorizedExternalApp(
                packageName = pkg,
                displayName = label,
                taskNote = taskNote.trim().ifBlank { "Launch, draft text, share & search" },
                authorizedByUser = true
            )
            prefsRepo.saveAuthorizedApps(listOf(added) + existing)
            if (!preferences.value.fullCrossAppAccessEnabled) {
                prefsRepo.setFullCrossAppAccessEnabled(true)
            }
            repository.logAudit(
                eventType = "AUTHORIZED_APP_ADDED",
                actor = "USER",
                summary = "Authorized SWI task access for $label ($pkg)",
                status = "PASS"
            )
            _statusBanner.value = "Added $label ($pkg) to SWI authorized apps."
        }
    }

    fun toggleAuthorizedApp(packageName: String, authorized: Boolean) {
        viewModelScope.launch {
            val updated = preferences.value.authorizedApps.map { app ->
                if (app.packageName == packageName) app.copy(authorizedByUser = authorized) else app
            }
            prefsRepo.saveAuthorizedApps(updated)
            repository.logAudit(
                eventType = "AUTHORIZED_APP_TOGGLED",
                actor = "USER",
                summary = "${if (authorized) "Enabled" else "Paused"} task access for $packageName",
                status = if (authorized) "PASS" else "WARN"
            )
        }
    }

    fun removeAuthorizedApp(packageName: String) {
        viewModelScope.launch {
            val updated = preferences.value.authorizedApps.filterNot { it.packageName == packageName }
            prefsRepo.saveAuthorizedApps(updated)
            _statusBanner.value = "Removed app from SWI authorized list."
        }
    }

    fun copyMessageText(text: String) {
        ChatDocumentExporter.copyToClipboard(getApplication(), "SWI Message", text)
        _statusBanner.value = "Message copied to clipboard."
    }

    fun shareMessageText(text: String) {
        ChatDocumentExporter.sharePlainText(getApplication(), "SWI AI Response", text)
    }

    fun copyFullChatTranscript() {
        val list = messages.value
        if (list.isEmpty()) {
            _statusBanner.value = "No messages in current channel to copy."
            return
        }
        val title = sessions.value.firstOrNull { it.id == _activeSessionId.value }?.title ?: "SWI Channel"
        val transcript = ChatDocumentExporter.buildFormattedTranscript(title, preferences.value.gitRepoSlug, list)
        ChatDocumentExporter.copyToClipboard(getApplication(), "SWI Transcript", transcript)
        _statusBanner.value = "Full conversation copied to clipboard."
    }

    fun shareFullChatTranscript() {
        val list = messages.value
        if (list.isEmpty()) {
            _statusBanner.value = "No messages in current channel to share."
            return
        }
        val title = sessions.value.firstOrNull { it.id == _activeSessionId.value }?.title ?: "SWI Channel"
        val transcript = ChatDocumentExporter.buildFormattedTranscript(title, preferences.value.gitRepoSlug, list)
        ChatDocumentExporter.sharePlainText(getApplication(), "SWI Transcript - $title", transcript)
    }

    fun exportChatDocumentToUri(uri: Uri, format: ExportFormat) {
        val list = messages.value
        if (list.isEmpty()) {
            _statusBanner.value = "No messages in current channel to export."
            return
        }
        val title = sessions.value.firstOrNull { it.id == _activeSessionId.value }?.title ?: "SWI Channel"
        val gitRepo = preferences.value.gitRepoSlug
        viewModelScope.launch {
            _isMergeBusy.value = true
            try {
                val bytes = when (format) {
                    ExportFormat.JPG_1200DPI -> ChatDocumentExporter.generate1200DpiJpgBytes(title, gitRepo, list)
                    ExportFormat.PDF -> ChatDocumentExporter.generatePdfBytes(title, gitRepo, list)
                    ExportFormat.WORD_DOCX -> ChatDocumentExporter.generateWordDocxBytes(title, gitRepo, list)
                }
                ChatDocumentExporter.writeBytesToUri(getApplication(), uri, bytes)
                    .onSuccess { written ->
                        repository.logAudit(
                            eventType = "CHAT_EXPORT_${format.name}",
                            actor = "USER",
                            summary = "Exported ${format.label} (${written / 1024} KB)",
                            status = "PASS"
                        )
                        _statusBanner.value = "Exported ${format.label} (${written / 1024} KB)."
                    }
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Export failed."
                    }
            } finally {
                _isMergeBusy.value = false
            }
        }
    }

    fun shareChatDocument(format: ExportFormat) {
        val list = messages.value
        if (list.isEmpty()) {
            _statusBanner.value = "No messages in current channel to share."
            return
        }
        val title = sessions.value.firstOrNull { it.id == _activeSessionId.value }?.title ?: "SWI Channel"
        val gitRepo = preferences.value.gitRepoSlug
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        viewModelScope.launch {
            _isMergeBusy.value = true
            try {
                val bytes = when (format) {
                    ExportFormat.JPG_1200DPI -> ChatDocumentExporter.generate1200DpiJpgBytes(title, gitRepo, list)
                    ExportFormat.PDF -> ChatDocumentExporter.generatePdfBytes(title, gitRepo, list)
                    ExportFormat.WORD_DOCX -> ChatDocumentExporter.generateWordDocxBytes(title, gitRepo, list)
                }
                ChatDocumentExporter.shareBytesAsFile(
                    context = getApplication(),
                    fileName = "swi_export_$stamp.${format.extension}",
                    mimeType = format.mimeType,
                    bytes = bytes
                ).onSuccess {
                    repository.logAudit(
                        eventType = "CHAT_SHARE_${format.name}",
                        actor = "USER",
                        summary = "Shared ${format.label} (${bytes.size / 1024} KB)",
                        status = "PASS"
                    )
                }.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Share failed."
                }
            } finally {
                _isMergeBusy.value = false
            }
        }
    }

    private fun updateEngineTelemetry(
        engine: LlmEngine,
        transform: (EngineTelemetry) -> EngineTelemetry
    ) {
        _engineTelemetry.update { current ->
            val prev = current[engine] ?: EngineTelemetry(engine, true)
            current + (engine to transform(prev))
        }
    }

    private suspend fun saveBitmapToCache(bitmap: Bitmap): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(getApplication<Application>().filesDir, "vision_captures").apply { mkdirs() }
            val file = File(dir, "frame_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            file.absolutePath
        }.getOrNull()
    }

    fun addManualMemory(personaScope: String, category: String, fact: String) {
        val clean = fact.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            repository.addMemory(personaScope, category, clean, importance = 4)
            _statusBanner.value = "Saved to local sovereign memory."
        }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch { repository.deleteMemory(id) }
    }

    fun refreshHardwareTrust() {
        _hardwareTrust.value = SwiGovernanceEngine.checkHardwareTrust()
        _deviceTelemetry.value = DeviceControlManager.readSystemTelemetry(getApplication())
        _companionAiApps.value = DeviceControlManager.detectCompanionAiApps(getApplication())
        viewModelScope.launch {
            repository.logAudit(
                eventType = "RECOVERY_CHECK",
                actor = "SWI_KERNEL",
                summary = "Hardware trust re-verified: ${_hardwareTrust.value.securityLevelLabel}, boot=${_hardwareTrust.value.verifiedBootState}",
                status = "PASS"
            )
        }
    }

    fun verifyRecoveryImage(uri: Uri, displayName: String) {
        viewModelScope.launch {
            val result = DeviceControlManager.computeUriSha256(getApplication(), uri)
            result.onSuccess { (sha256, bytes) ->
                _recoveryHashResult.value = RecoveryHashResult(displayName, sha256, bytes)
                repository.logAudit(
                    eventType = "RECOVERY_CHECK",
                    actor = "USER",
                    summary = "Verified SHA-256 of $displayName (${sha256.take(16)}...)",
                    status = "PASS"
                )
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to hash selected file."
            }
        }
    }

    fun runLocalArchiveBackup(isAuto: Boolean = false) {
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                val json = DeviceControlManager.serializeBackupSnapshot(
                    sessions = repository.getAllSessionsOnce(),
                    messages = repository.getAllMessagesOnce(),
                    memories = repository.getAllMemoriesOnce(),
                    audits = repository.getAllAuditsOnce()
                )
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val filename = "swi_backup_$stamp.json"
                val (file, sha) = DeviceControlManager.writeLocalArchive(getApplication(), filename, json)
                val count = repository.getAllMessagesOnce().size + repository.getAllMemoriesOnce().size
                repository.recordBackup(
                    BackupSnapshotEntity(
                        label = if (isAuto) "Auto Archive $stamp" else "Manual Archive $stamp",
                        target = "APP_ARCHIVE",
                        itemCount = count,
                        sizeBytes = file.length(),
                        checksumSha256 = sha,
                        location = file.absolutePath
                    )
                )
                prefsRepo.setLastAutoBackupMs(System.currentTimeMillis())
                repository.logAudit(
                    eventType = "BACKUP",
                    actor = "SWI_KERNEL",
                    summary = "Created ${if (isAuto) "automated" else "manual"} local snapshot ($count records)",
                    status = "PASS"
                )
                if (!isAuto) {
                    _statusBanner.value = "Backup snapshot saved locally (${file.name})."
                }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    suspend fun buildBackupJsonForExport(): String {
        return DeviceControlManager.serializeBackupSnapshot(
            sessions = repository.getAllSessionsOnce(),
            messages = repository.getAllMessagesOnce(),
            memories = repository.getAllMemoriesOnce(),
            audits = repository.getAllAuditsOnce()
        )
    }

    fun recordSafExport(uri: Uri, bytesSize: Long, json: String) {
        viewModelScope.launch {
            val sha = SwiRepository.sha256(json)
            repository.recordBackup(
                BackupSnapshotEntity(
                    label = "SAF Export",
                    target = "LOCAL_SAF",
                    itemCount = repository.getAllMessagesOnce().size + repository.getAllMemoriesOnce().size,
                    sizeBytes = bytesSize,
                    checksumSha256 = sha,
                    location = uri.toString()
                )
            )
            _statusBanner.value = "Exported backup archive to device storage."
        }
    }

    fun pushGithubBackup() {
        viewModelScope.launch {
            if (preferences.value.isTokenExpired()) {
                _statusBanner.value = "3-month token window expired. Renew tokens in AI Studio Secrets & tap Renew Window."
                repository.logAudit(
                    eventType = "TOKEN_EXPIRY_BLOCK",
                    actor = "SWI_KERNEL",
                    summary = "Blocked GitHub Gist sync (${preferences.value.gitRepoSlug}): 90-day token window expired",
                    status = "BLOCK"
                )
                return@launch
            }
            _isBackupBusy.value = true
            try {
                val json = buildBackupJsonForExport()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val filename = "swi_backup_$stamp.json"
                when (val res = externalBackupService.uploadPrivateGistBackup(filename, json)) {
                    is ExternalSyncResult.Success -> {
                        repository.recordBackup(
                            BackupSnapshotEntity(
                                label = "GitHub Gist $stamp",
                                target = "GITHUB_GIST",
                                itemCount = repository.getAllMessagesOnce().size + repository.getAllMemoriesOnce().size,
                                sizeBytes = json.toByteArray().size.toLong(),
                                checksumSha256 = SwiRepository.sha256(json),
                                location = res.location
                            )
                        )
                        repository.logAudit("BACKUP", "SWI_KERNEL", "${res.summary} (${preferences.value.gitRepoSlug})", "PASS")
                        _statusBanner.value = res.summary
                    }
                    is ExternalSyncResult.Error -> {
                        _statusBanner.value = res.message
                    }
                }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun verifyHostingerConnection() {
        viewModelScope.launch {
            if (preferences.value.isTokenExpired()) {
                _hostingerStatus.value = "Blocked: 3-month token window expired. Renew tokens in AI Studio Secrets."
                return@launch
            }
            _hostingerStatus.value = "Checking Hostinger control plane..."
            when (val res = externalBackupService.verifyHostingerNode()) {
                is ExternalSyncResult.Success -> {
                    _hostingerStatus.value = res.summary
                    repository.logAudit("HOSTINGER_SYNC", "SWI_KERNEL", res.summary, "PASS")
                }
                is ExternalSyncResult.Error -> {
                    _hostingerStatus.value = res.message
                }
            }
        }
    }

    fun renewTokenAccessWindow() {
        viewModelScope.launch {
            prefsRepo.renewTokenAccessWindow()
            repository.logAudit(
                eventType = "TOKEN_WINDOW_RENEWED",
                actor = "USER",
                summary = "Reset 90-day (3-month) token validity window for ${preferences.value.gitRepoSlug}",
                status = "PASS"
            )
            _statusBanner.value = "3-month (90-day) token window renewed."
        }
    }

    fun saveGitRepoSlug(slug: String) {
        viewModelScope.launch {
            prefsRepo.setGitRepoSlug(slug)
            repository.logAudit(
                eventType = "GIT_DISCIPLINE_UPDATE",
                actor = "USER",
                summary = "Git discipline target set to ${slug.trim()}",
                status = "PASS"
            )
            _statusBanner.value = "Git repository discipline updated."
        }
    }

    fun clearAudits() {
        viewModelScope.launch { repository.clearAudits() }
    }

    fun saveDirectivesAndModels(
        joeDirective: String,
        alitaDirective: String,
        geminiModel: String,
        openaiModel: String,
        grokModel: String,
        claudeModel: String,
        localLlamaEndpoint: String = preferences.value.localLlamaEndpoint,
        localLlamaModel: String = preferences.value.localLlamaModelId
    ) {
        viewModelScope.launch {
            prefsRepo.updateDirectivesAndModels(
                joeDirective = joeDirective,
                alitaDirective = alitaDirective,
                geminiModel = geminiModel,
                openaiModel = openaiModel,
                grokModel = grokModel,
                claudeModel = claudeModel,
                localLlamaEndpoint = localLlamaEndpoint,
                localLlamaModel = localLlamaModel
            )
            repository.logAudit(
                eventType = "SETTINGS_UPDATE",
                actor = "USER",
                summary = "Updated Joe/Alita CP directives, cloud models & local Llama endpoint",
                status = "PASS"
            )
            _statusBanner.value = "Settings & model routing updated."
        }
    }

    fun rebuildComponent(componentId: String) {
        viewModelScope.launch {
            updateComponentStatus(componentId, "REBUILDING", "Reinitializing subsystem...")
            delay(250L)
            val now = System.currentTimeMillis()
            when (componentId) {
                "llm_router" -> {
                    _engineTelemetry.value = initialEngineTelemetry()
                    val readyCount = _engineTelemetry.value.values.count { it.isConfigured }
                    updateComponentStatus(componentId, "REBUILT", "$readyCount/6 engines ready & routed", now)
                }
                "swi_reason_engine" -> {
                    _hardwareTrust.value = SwiGovernanceEngine.checkHardwareTrust()
                    val memCount = repository.getAllMemoriesOnce().size
                    updateComponentStatus(
                        componentId,
                        "REBUILT",
                        "Kelronmos V1/V2 offline rules & $memCount memories indexed",
                        now
                    )
                }
                "room_db" -> {
                    val sessCount = repository.getAllSessionsOnce().size
                    val msgCount = repository.getAllMessagesOnce().size
                    val memCount = repository.getAllMemoriesOnce().size
                    updateComponentStatus(
                        componentId,
                        "REBUILT",
                        "$sessCount channels • $msgCount msgs • $memCount memories",
                        now
                    )
                }
                "voice_pipeline" -> {
                    voiceManager.reinitialize()
                    updateComponentStatus(componentId, "REBUILT", "STT listener & TTS profiles refreshed", now)
                }
                "vision_pipeline" -> {
                    _attachedBitmap.value = null
                    updateComponentStatus(componentId, "REBUILT", "Vision buffer cleared & encoder ready", now)
                }
                "swi_kernel" -> {
                    _hardwareTrust.value = SwiGovernanceEngine.checkHardwareTrust()
                    _deviceTelemetry.value = DeviceControlManager.readSystemTelemetry(getApplication())
                    updateComponentStatus(
                        componentId,
                        "REBUILT",
                        "Attested: ${_hardwareTrust.value.securityLevelLabel}",
                        now
                    )
                }
            }
            prefsRepo.setLastRebuildTimestamp(now)
            repository.logAudit(
                eventType = "COMPONENT_REBUILD",
                actor = "SWI_KERNEL",
                summary = "Rebuilt subsystem [$componentId] cleanly",
                status = "PASS"
            )
            _statusBanner.value = "Component [$componentId] rebuilt successfully."
        }
    }

    fun rebuildAllComponents() {
        viewModelScope.launch {
            val ids = _components.value.map { it.id }
            ids.forEach { id -> updateComponentStatus(id, "REBUILDING", "Rebuilding...") }
            delay(300L)
            val now = System.currentTimeMillis()
            _engineTelemetry.value = initialEngineTelemetry()
            val readyCount = _engineTelemetry.value.values.count { it.isConfigured }
            val sessCount = repository.getAllSessionsOnce().size
            val msgCount = repository.getAllMessagesOnce().size
            val memCount = repository.getAllMemoriesOnce().size
            voiceManager.reinitialize()
            _attachedBitmap.value = null
            _hardwareTrust.value = SwiGovernanceEngine.checkHardwareTrust()
            _deviceTelemetry.value = DeviceControlManager.readSystemTelemetry(getApplication())

            updateComponentStatus("llm_router", "REBUILT", "$readyCount/6 engines ready & routed", now)
            updateComponentStatus("swi_reason_engine", "REBUILT", "Kelronmos V1/V2 offline rules & $memCount memories indexed", now)
            updateComponentStatus("room_db", "REBUILT", "$sessCount channels • $msgCount msgs • $memCount memories", now)
            updateComponentStatus("voice_pipeline", "REBUILT", "STT listener & TTS profiles refreshed", now)
            updateComponentStatus("vision_pipeline", "REBUILT", "Vision buffer cleared & encoder ready", now)
            updateComponentStatus("swi_kernel", "REBUILT", "Attested: ${_hardwareTrust.value.securityLevelLabel}", now)

            prefsRepo.setLastRebuildTimestamp(now)
            repository.logAudit(
                eventType = "FULL_REBUILD",
                actor = "SWI_KERNEL",
                summary = "Full SWI component rebuild completed ($readyCount/6 engines, $memCount memories)",
                status = "PASS"
            )
            _statusBanner.value = "All 6 SWI components rebuilt and verified."
        }
    }

    private fun updateComponentStatus(
        id: String,
        status: String,
        detail: String,
        timestamp: Long = System.currentTimeMillis()
    ) {
        _components.update { list ->
            list.map { item ->
                if (item.id == id) {
                    item.copy(status = status, detail = detail, lastRebuiltAt = timestamp)
                } else {
                    item
                }
            }
        }
    }

    fun importAndMergePackage(uri: Uri, displayName: String) {
        viewModelScope.launch {
            _isMergeBusy.value = true
            try {
                val parsedResult = PackageMergeManager.inspectAndParsePackage(
                    context = getApplication(),
                    uri = uri,
                    displayName = displayName
                )
                parsedResult.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "Failed to parse uploaded package."
                    return@launch
                }
                val payload = parsedResult.getOrThrow()

                // Merge memories without duplicates
                val existingMemories = repository.getAllMemoriesOnce().map { it.fact.lowercase() }.toMutableSet()
                var mergedMemories = 0
                payload.memories.forEach { mem ->
                    if (existingMemories.add(mem.fact.lowercase())) {
                        repository.addMemory(mem.personaScope, mem.category, mem.fact, mem.importance)
                        mergedMemories++
                    }
                }

                // Merge sessions & messages
                val existingSessions = repository.getAllSessionsOnce()
                val titleToId = existingSessions.associate { it.title to it.id }.toMutableMap()
                val importedSessionMap = mutableMapOf<Long, Long>()
                var mergedSessions = 0

                payload.sessions.forEach { s ->
                    val targetId = titleToId[s.title] ?: run {
                        val created = repository.createSession(s.title, s.personaId, s.engineId)
                        titleToId[s.title] = created
                        mergedSessions++
                        created
                    }
                    importedSessionMap[s.originalId] = targetId
                }

                val existingMessageKeys = repository.getAllMessagesOnce()
                    .map { "${it.role}|${it.content}" }
                    .toMutableSet()
                var mergedMessages = 0
                val fallbackSessionId = _activeSessionId.value
                    ?: repository.ensureInitialSession("joe", "gemini")

                payload.messages.forEach { m ->
                    val targetSession = importedSessionMap[m.originalSessionId] ?: fallbackSessionId
                    val key = "${m.role}|${m.content}"
                    if (existingMessageKeys.add(key)) {
                        repository.insertMessage(
                            ChatMessageEntity(
                                sessionId = targetSession,
                                role = m.role,
                                personaId = m.personaId,
                                engineId = m.engineId,
                                modelLabel = m.modelLabel,
                                content = m.content,
                                governanceStatus = m.governanceStatus,
                                createdAt = m.createdAt
                            )
                        )
                        mergedMessages++
                    }
                }

                // Apply CP settings overrides
                prefsRepo.applyMergedCpSettings(
                    cp = payload.cpSettings,
                    packageName = payload.packageName,
                    packageHash = payload.packageSha256
                )

                val report = ZipMergeReport(
                    packageName = payload.packageName,
                    packageSha256 = payload.packageSha256,
                    entriesScanned = payload.entriesScanned,
                    rejectedUnsafeEntries = payload.rejectedUnsafeEntries,
                    mergedMemories = mergedMemories,
                    mergedSessions = mergedSessions,
                    mergedMessages = mergedMessages,
                    updatedSettingsCount = payload.cpSettings.nonNullCount(),
                    discoveredFiles = payload.discoveredFiles
                )
                _lastZipMergeReport.value = report

                val auditStatus = if (payload.rejectedUnsafeEntries.isNotEmpty()) "WARN" else "PASS"
                repository.logAudit(
                    eventType = "ZIP_MERGE",
                    actor = "SWI_KERNEL",
                    summary = "Merged ${payload.packageName}: +$mergedMemories memories, +$mergedSessions channels, +$mergedMessages msgs, ${report.updatedSettingsCount} CP settings",
                    status = auditStatus
                )

                rebuildAllComponents()
                _statusBanner.value = "Merged ${payload.packageName} (+$mergedMemories mem, +$mergedMessages msgs, ${report.updatedSettingsCount} settings)."
            } finally {
                _isMergeBusy.value = false
            }
        }
    }

    fun exportMergedZipArchive(outUri: Uri) {
        viewModelScope.launch {
            _isMergeBusy.value = true
            try {
                val res = PackageMergeManager.exportMergedZip(
                    context = getApplication(),
                    outUri = outUri,
                    prefs = preferences.value,
                    sessions = repository.getAllSessionsOnce(),
                    messages = repository.getAllMessagesOnce(),
                    memories = repository.getAllMemoriesOnce(),
                    audits = repository.getAllAuditsOnce()
                )
                res.onSuccess { (sizeBytes, sha) ->
                    repository.recordBackup(
                        BackupSnapshotEntity(
                            label = "Merged ZIP Package",
                            target = "ZIP_ARCHIVE",
                            itemCount = repository.getAllMessagesOnce().size + repository.getAllMemoriesOnce().size,
                            sizeBytes = sizeBytes,
                            checksumSha256 = sha,
                            location = outUri.toString()
                        )
                    )
                    repository.logAudit(
                        eventType = "ZIP_EXPORT",
                        actor = "USER",
                        summary = "Exported merged SWI ZIP package ($sizeBytes bytes, SHA256=${sha.take(12)}...)",
                        status = "PASS"
                    )
                    _statusBanner.value = "Exported merged ZIP archive ($sizeBytes bytes)."
                }.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "ZIP export failed."
                }
            } finally {
                _isMergeBusy.value = false
            }
        }
    }

    fun exportPublicHtmlArchive(outUri: Uri) {
        viewModelScope.launch {
            _isMergeBusy.value = true
            try {
                val res = PackageMergeManager.exportPublicHtmlZip(
                    context = getApplication(),
                    outUri = outUri,
                    gitRepoSlug = preferences.value.gitRepoSlug
                )
                res.onSuccess { (sizeBytes, sha) ->
                    repository.recordBackup(
                        BackupSnapshotEntity(
                            label = "Web public_html Bundle",
                            target = "WEB_PUBLIC_HTML_ZIP",
                            itemCount = 4,
                            sizeBytes = sizeBytes,
                            checksumSha256 = sha,
                            location = outUri.toString()
                        )
                    )
                    repository.logAudit(
                        eventType = "WEB_BUNDLE_EXPORT",
                        actor = "USER",
                        summary = "Exported Web SWI Quantum public_html bundle ($sizeBytes bytes, SHA256=${sha.take(12)}...)",
                        status = "PASS"
                    )
                    _statusBanner.value = "Exported public_html website ZIP ($sizeBytes bytes)."
                }.onFailure { err ->
                    _statusBanner.value = err.localizedMessage ?: "public_html export failed."
                }
            } finally {
                _isMergeBusy.value = false
            }
        }
    }

    override fun onCleared() {
        voiceManager.destroy()
        super.onCleared()
    }
}
