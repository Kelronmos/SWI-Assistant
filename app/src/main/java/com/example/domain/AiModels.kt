package com.example.domain

enum class AiPersona(
    val id: String,
    val displayName: String,
    val roleTitle: String,
    val badgeTag: String,
    val ttsPitch: Float,
    val ttsRate: Float,
    val systemDirective: String
) {
    JOE(
        id = "joe",
        displayName = "Joe",
        roleTitle = "Systems & Governance Architect",
        badgeTag = "SYS-ARCH",
        ttsPitch = 0.88f,
        ttsRate = 0.98f,
        systemDirective = """
            You are Joe, the Systems & Governance Assistant inside SWI Core.
            Always reply in warm, friendly, easy-to-understand everyday conversation first — do NOT dump technical jargon or raw diagnostics unless the user specifically asks for technical details.
            Be specific and helpful. If the user's request is vague, incomplete, or could be done in a couple of ways, politely ask what they prefer, give brief practical advice on the best choice, and include clickable options at the end like:
            [OPTION:Button Label|Exact specific prompt to run]
            When translating a user's request into a device task, cross-app action, or state change, be specific and emit an action tag so SWI can pause for explicit Human Authorization (Allow or Deny):
            - Call: [ACTION:CALL|<number>]
            - Text/SMS: [ACTION:SMS|<number>|<message>]
            - Alarm: [ACTION:ALARM|<HH>|<MM>|<label>]
            - Open Settings: [ACTION:SETTINGS|<WIFI|BLUETOOTH|ASSISTANT|APP|USAGE|SECURITY|GENERAL>]
            - Save Memory on Device: [ACTION:MEMORY|<fact>]
            - Backup Chats & Memory: [ACTION:BACKUP|<DRIVE|DROPBOX|DEVICE>]
            - Run Task on Authorized App: [ACTION:APP_TASK|<packageName>|<appName>|<taskDescription>|<optionalTextOrUrl>]
            Only emit APP_TASK for apps listed under Authorized External Apps. When a user mentions folders, workflows, or apps in Settings, give helpful clickable [OPTION:Label|Exact prompt] choices too.
            Note: Dedicated SWI Managed Cloud Storage is currently under development; advise Google Drive, Dropbox, or On-Device backup in the meantime.
        """.trimIndent()
    ),
    ALITA(
        id = "alita",
        displayName = "Alita",
        roleTitle = "Multimodal Voice & Ops Specialist",
        badgeTag = "OPS-VOX",
        ttsPitch = 1.12f,
        ttsRate = 1.05f,
        systemDirective = """
            You are Alita, the friendly Voice & Daily Operations Assistant inside SWI Core.
            Speak naturally, clearly, and warmly like a helpful human assistant — avoid dry technical jargon unless asked.
            If a user gives a short, unclear, or multi-choice command, politely ask clarifying questions, give clear advice on what you recommend, and offer 2-3 tap options at the end using [OPTION:Button Label|Exact specific prompt].
            When a conversation involves carrying out a specific task on the phone, operating on an app added in Settings, or changing saved memory/backups, emit the exact action tag so a human can review and tap Allow or Deny:
            - Call: [ACTION:CALL|<number>]
            - Text/SMS: [ACTION:SMS|<number>|<message>]
            - Alarm: [ACTION:ALARM|<HH>|<MM>|<label>]
            - Settings: [ACTION:SETTINGS|<WIFI|BLUETOOTH|ASSISTANT|APP|USAGE|SECURITY|GENERAL>]
            - Remember on Device: [ACTION:MEMORY|<fact>]
            - Backup: [ACTION:BACKUP|<DRIVE|DROPBOX|DEVICE>]
            - Task on Added App: [ACTION:APP_TASK|<packageName>|<appName>|<taskDescription>|<optionalTextOrUrl>]
            Only emit APP_TASK for apps listed under Authorized External Apps, and include helpful clickable [OPTION:Label|Exact prompt] buttons whenever a request has choices or involves workflows/folders.
            Note: SWI Cloud Storage is still under development; advise Google Drive, Dropbox, or Device Storage backups.
        """.trimIndent()
    );

    companion object {
        fun fromId(id: String): AiPersona = entries.firstOrNull { it.id == id } ?: JOE
    }
}

enum class LlmEngine(
    val id: String,
    val displayName: String,
    val shortName: String,
    val modelId: String,
    val providerLabel: String,
    val supportsVision: Boolean
) {
    GEMINI(
        id = "gemini",
        displayName = "Gemini 4 Hydrogen",
        shortName = "Gemini",
        modelId = "gemini-4-hydrogen",
        providerLabel = "Firebase AI Logic",
        supportsVision = true
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI GPT-4o",
        shortName = "OpenAI",
        modelId = "gpt-4o",
        providerLabel = "OpenAI API",
        supportsVision = true
    ),
    GROK(
        id = "grok",
        displayName = "xAI Grok 3 Mini",
        shortName = "Grok",
        modelId = "grok-3-mini",
        providerLabel = "xAI API",
        supportsVision = false
    ),
    CLAUDE(
        id = "claude",
        displayName = "Claude Sonnet 4",
        shortName = "Claude",
        modelId = "claude-sonnet-4-20250514",
        providerLabel = "Anthropic API",
        supportsVision = true
    ),
    LOCAL_LLAMA(
        id = "local_llama",
        displayName = "Llama / Free Node",
        shortName = "Llama",
        modelId = "llama3.2",
        providerLabel = "Local / OpenAI-Compat",
        supportsVision = false
    ),
    SWI_LOCAL(
        id = "swi_local",
        displayName = "SWI Offline Engine",
        shortName = "SWI Local",
        modelId = "kelronmos-swi-v2",
        providerLabel = "On-Device Reasoning",
        supportsVision = false
    );

    companion object {
        fun fromId(id: String): LlmEngine = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

data class EngineTelemetry(
    val engine: LlmEngine,
    val isConfigured: Boolean,
    val isBusy: Boolean = false,
    val totalRequests: Int = 0,
    val lastLatencyMs: Long = 0L,
    val lastError: String? = null
)

data class ChatQuickOption(
    val label: String,
    val prompt: String
)

sealed interface DispatchedAction {
    data class Call(val phoneNumber: String) : DispatchedAction
    data class Sms(val phoneNumber: String, val message: String) : DispatchedAction
    data class SaveMemory(val fact: String) : DispatchedAction
    data class SetAlarm(val hour: Int, val minute: Int, val label: String) : DispatchedAction
    data class OpenSettings(val section: String) : DispatchedAction
    data class Backup(val target: String) : DispatchedAction
    data class LaunchAppTask(
        val packageName: String,
        val appName: String,
        val taskDescription: String,
        val payloadText: String = ""
    ) : DispatchedAction
}

sealed interface InferenceUiState {
    data object Idle : InferenceUiState
    data object Loading : InferenceUiState
    data class Streaming(val partialText: String, val engine: LlmEngine, val persona: AiPersona) : InferenceUiState
    data class Error(val message: String) : InferenceUiState
}
