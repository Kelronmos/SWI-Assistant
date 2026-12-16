package com.example.domain

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

data class GovernanceInspectionResult(
    val sanitizedPrompt: String,
    val status: String, // "PASS" | "REDACTED" | "BLOCK"
    val findings: List<String>,
    val blockReason: String? = null
)

data class HardwareTrustReport(
    val keystoreAvailable: Boolean,
    val insideSecureHardware: Boolean,
    val securityLevelLabel: String,
    val verifiedBootState: String,
    val bootloaderProp: String,
    val flashLockedProp: String,
    val securityPatch: String,
    val buildTags: String
)

object SwiGovernanceEngine {
    private val emailRegex = Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}")
    private val ssnRegex = Regex("\\b\\d{3}-\\d{2}-\\d{4}\\b")
    private val apiTokenRegex = Regex("\\b(?:sk-|ghp_|github_pat_|xai-|AIza)[A-Za-z0-9_\\-]{12,}\\b")
    private val cardRegex = Regex("\\b(?:\\d[ -]*?){13,16}\\b")

    private val strictBlockedPatterns = listOf(
        Regex("(?i)\\b(rm\\s+-rf\\s+/|dd\\s+if=/dev/zero|format\\s+userdata|wipe\\s+efs)\\b") to
            "Destructive raw partition/filesystem wipe command blocked by SWI deterministic boundary."
    )

    fun inspectPrompt(
        rawPrompt: String,
        piiRedactionEnabled: Boolean,
        strictMode: Boolean
    ): GovernanceInspectionResult {
        if (strictMode) {
            for ((regex, reason) in strictBlockedPatterns) {
                if (regex.containsMatchIn(rawPrompt)) {
                    return GovernanceInspectionResult(
                        sanitizedPrompt = rawPrompt,
                        status = "BLOCK",
                        findings = listOf(reason),
                        blockReason = reason
                    )
                }
            }
        }

        var sanitized = rawPrompt
        val findings = mutableListOf<String>()

        if (piiRedactionEnabled) {
            if (apiTokenRegex.containsMatchIn(sanitized)) {
                sanitized = apiTokenRegex.replace(sanitized, "[REDACTED_CREDENTIAL]")
                findings += "Credential/API token redacted"
            }
            if (ssnRegex.containsMatchIn(sanitized)) {
                sanitized = ssnRegex.replace(sanitized, "[REDACTED_ID]")
                findings += "Government ID pattern redacted"
            }
            if (emailRegex.containsMatchIn(sanitized)) {
                sanitized = emailRegex.replace(sanitized, "[REDACTED_EMAIL]")
                findings += "Email address redacted"
            }
            if (cardRegex.containsMatchIn(sanitized)) {
                sanitized = cardRegex.replace(sanitized, "[REDACTED_CARD]")
                findings += "Payment number pattern redacted"
            }
        }

        val status = if (findings.isNotEmpty()) "REDACTED" else "PASS"
        return GovernanceInspectionResult(
            sanitizedPrompt = sanitized,
            status = status,
            findings = findings
        )
    }

    data class ParsedReplyPayload(
        val cleanText: String,
        val actions: List<DispatchedAction>,
        val options: List<ChatQuickOption>
    )

    fun extractActions(rawResponse: String): Pair<String, List<DispatchedAction>> {
        val parsed = extractActionsAndOptions(rawResponse)
        return parsed.cleanText to parsed.actions
    }

    fun extractActionsAndOptions(rawResponse: String): ParsedReplyPayload {
        val actions = mutableListOf<DispatchedAction>()
        val actionRegex = Regex("\\[ACTION:(CALL|SMS|MEMORY|ALARM|SETTINGS|BACKUP|APP_TASK)\\|([^\\]]+)]")
        for (match in actionRegex.findAll(rawResponse)) {
            val type = match.groupValues[1]
            val payload = match.groupValues[2]
            when (type) {
                "CALL" -> actions += DispatchedAction.Call(payload.trim())
                "SMS" -> {
                    val parts = payload.split("|", limit = 2)
                    val number = parts.getOrNull(0)?.trim().orEmpty()
                    val msg = parts.getOrNull(1)?.trim().orEmpty()
                    if (number.isNotEmpty()) actions += DispatchedAction.Sms(number, msg)
                }
                "MEMORY" -> {
                    val fact = payload.trim()
                    if (fact.isNotEmpty()) actions += DispatchedAction.SaveMemory(fact)
                }
                "ALARM" -> {
                    val parts = payload.split("|", limit = 3)
                    val hh = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 7
                    val mm = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
                    val label = parts.getOrNull(2)?.trim().orEmpty()
                    actions += DispatchedAction.SetAlarm(hh, mm, label)
                }
                "SETTINGS" -> {
                    val section = payload.trim().ifBlank { "GENERAL" }
                    actions += DispatchedAction.OpenSettings(section)
                }
                "BACKUP" -> {
                    val target = payload.trim().uppercase().ifBlank { "DRIVE" }
                    actions += DispatchedAction.Backup(target)
                }
                "APP_TASK" -> {
                    val parts = payload.split("|", limit = 4)
                    val pkg = parts.getOrNull(0)?.trim().orEmpty()
                    val appName = parts.getOrNull(1)?.trim().orEmpty().ifBlank { pkg }
                    val taskDesc = parts.getOrNull(2)?.trim().orEmpty().ifBlank { "Open $appName" }
                    val extraPayload = parts.getOrNull(3)?.trim().orEmpty()
                    if (pkg.isNotEmpty()) {
                        actions += DispatchedAction.LaunchAppTask(
                            packageName = pkg,
                            appName = appName,
                            taskDescription = taskDesc,
                            payloadText = extraPayload
                        )
                    }
                }
            }
        }

        val options = mutableListOf<ChatQuickOption>()
        val optionRegex = Regex("\\[OPTION:([^|\\]]+)\\|([^\\]]+)]")
        for (match in optionRegex.findAll(rawResponse)) {
            val label = match.groupValues[1].trim()
            val prompt = match.groupValues[2].trim()
            if (label.isNotEmpty() && prompt.isNotEmpty()) {
                options += ChatQuickOption(label = label, prompt = prompt)
            }
        }

        val cleanText = optionRegex.replace(actionRegex.replace(rawResponse, ""), "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return ParsedReplyPayload(cleanText = cleanText, actions = actions, options = options)
    }

    data class SwiDriftReport(
        val participatingEngines: List<LlmEngine>,
        val driftScorePercent: Int,
        val consensusVerdict: String,
        val sanitizedPayloads: Map<LlmEngine, String>
    )

    fun analyzeMultiEngineDrift(
        rawOutputs: Map<LlmEngine, String>,
        piiRedactionEnabled: Boolean
    ): SwiDriftReport {
        val sanitized = rawOutputs.mapValues { (_, text) ->
            if (piiRedactionEnabled) inspectPrompt(text, true, strictMode = false).sanitizedPrompt else text
        }
        val tokenSets = sanitized.values.map { text ->
            text.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length > 3 }
                .toSet()
        }
        val avgJaccard = if (tokenSets.size <= 1) {
            1.0
        } else {
            var pairs = 0
            var totalSim = 0.0
            for (i in tokenSets.indices) {
                for (j in i + 1 until tokenSets.size) {
                    val unionSize = (tokenSets[i] union tokenSets[j]).size
                    val interSize = (tokenSets[i] intersect tokenSets[j]).size
                    totalSim += if (unionSize == 0) 1.0 else interSize.toDouble() / unionSize.toDouble()
                    pairs++
                }
            }
            if (pairs == 0) 1.0 else totalSim / pairs
        }
        val driftPct = ((1.0 - avgJaccard) * 100.0).toInt().coerceIn(0, 100)
        val verdict = when {
            sanitized.size <= 1 -> "SINGLE_ENGINE_VERIFIED"
            driftPct <= 45 -> "HIGH_CONSENSUS"
            driftPct <= 75 -> "MODERATE_DRIFT"
            else -> "HIGH_DRIFT_REVIEW"
        }
        return SwiDriftReport(
            participatingEngines = sanitized.keys.toList(),
            driftScorePercent = driftPct,
            consensusVerdict = verdict,
            sanitizedPayloads = sanitized
        )
    }

    fun checkHardwareTrust(): HardwareTrustReport {
        var keystoreAvailable = false
        var insideSecureHardware = false
        var securityLevel = "Software-backed"

        try {
            val alias = "swi_governance_attest_key"
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!keyStore.containsAlias(alias)) {
                val keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    "AndroidKeyStore"
                )
                val spec = KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            }
            val secretKey = keyStore.getKey(alias, null) as? SecretKey
            if (secretKey != null) {
                keystoreAvailable = true
                val factory = SecretKeyFactory.getInstance(secretKey.algorithm, "AndroidKeyStore")
                val keyInfo = factory.getKeySpec(secretKey, KeyInfo::class.java) as KeyInfo
                @Suppress("DEPRECATION")
                insideSecureHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                        keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
                } else {
                    keyInfo.isInsideSecureHardware
                }
                securityLevel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    when (keyInfo.securityLevel) {
                        KeyProperties.SECURITY_LEVEL_STRONGBOX -> "StrongBox HSM"
                        KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "TEE Hardware-Backed"
                        else -> "Software KeyStore"
                    }
                } else if (insideSecureHardware) {
                    "TEE Hardware-Backed"
                } else {
                    "Software KeyStore"
                }
            }
        } catch (_: Exception) {
            keystoreAvailable = false
        }

        val verifiedBoot = readSystemProp("ro.boot.verifiedbootstate").ifBlank { "unknown" }
        val flashLocked = readSystemProp("ro.boot.flash.locked").ifBlank { "unknown" }

        return HardwareTrustReport(
            keystoreAvailable = keystoreAvailable,
            insideSecureHardware = insideSecureHardware,
            securityLevelLabel = securityLevel,
            verifiedBootState = verifiedBoot,
            bootloaderProp = Build.BOOTLOADER.ifBlank { "unknown" },
            flashLockedProp = flashLocked,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            buildTags = Build.TAGS.ifBlank { "release-keys" }
        )
    }

    private fun readSystemProp(key: String): String {
        return try {
            val propClass = Class.forName("android.os.SystemProperties")
            val getMethod = propClass.getMethod("get", String::class.java)
            (getMethod.invoke(null, key) as? String).orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
