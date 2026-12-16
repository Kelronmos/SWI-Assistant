package com.example.system

import android.content.Context
import android.net.Uri
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ConversationSessionEntity
import com.example.data.local.GovernanceAuditEntity
import com.example.data.local.MemoryEntryEntity
import com.example.data.local.SwiPreferences
import com.example.data.local.SwiRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ParsedCpSettings(
    val preferredPersonaId: String? = null,
    val preferredEngineId: String? = null,
    val autoSpeakEnabled: Boolean? = null,
    val piiRedactionEnabled: Boolean? = null,
    val strictGovernanceMode: Boolean? = null,
    val autoBackupEnabled: Boolean? = null,
    val joeDirectiveAppend: String? = null,
    val alitaDirectiveAppend: String? = null,
    val geminiModelId: String? = null,
    val openaiModelId: String? = null,
    val grokModelId: String? = null,
    val claudeModelId: String? = null
) {
    fun nonNullCount(): Int = listOf(
        preferredPersonaId, preferredEngineId, autoSpeakEnabled, piiRedactionEnabled,
        strictGovernanceMode, autoBackupEnabled, joeDirectiveAppend, alitaDirectiveAppend,
        geminiModelId, openaiModelId, grokModelId, claudeModelId
    ).count { it != null }
}

data class ParsedImportSession(
    val originalId: Long,
    val title: String,
    val personaId: String,
    val engineId: String,
    val updatedAt: Long
)

data class ParsedImportMessage(
    val originalSessionId: Long,
    val role: String,
    val personaId: String,
    val engineId: String,
    val modelLabel: String,
    val content: String,
    val governanceStatus: String,
    val createdAt: Long
)

data class ParsedImportMemory(
    val personaScope: String,
    val category: String,
    val fact: String,
    val importance: Int
)

data class ParsedMergePayload(
    val packageName: String,
    val packageSha256: String,
    val entriesScanned: Int,
    val rejectedUnsafeEntries: List<String>,
    val cpSettings: ParsedCpSettings,
    val sessions: List<ParsedImportSession>,
    val messages: List<ParsedImportMessage>,
    val memories: List<ParsedImportMemory>,
    val discoveredFiles: List<String>
)

data class ZipMergeReport(
    val packageName: String,
    val packageSha256: String,
    val entriesScanned: Int,
    val rejectedUnsafeEntries: List<String>,
    val mergedMemories: Int,
    val mergedSessions: Int,
    val mergedMessages: Int,
    val updatedSettingsCount: Int,
    val discoveredFiles: List<String>,
    val timestamp: Long = System.currentTimeMillis()
)

object PackageMergeManager {
    private const val MAX_ENTRY_BYTES = 5 * 1024 * 1024 // 5 MB safety cap per entry
    private val blockedExtensions = setOf("dex", "jar", "apk", "so", "exe", "elf", "sh", "bat")

    suspend fun inspectAndParsePackage(
        context: Context,
        uri: Uri,
        displayName: String
    ): Result<ParsedMergePayload> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Unable to open selected package stream.")
            if (rawBytes.isEmpty()) error("Selected package file is empty.")

            val sha256 = sha256Bytes(rawBytes)
            val isZip = rawBytes.size >= 4 &&
                rawBytes[0] == 0x50.toByte() &&
                rawBytes[1] == 0x4B.toByte()

            var entriesScanned = 0
            val rejectedUnsafe = mutableListOf<String>()
            val discoveredFiles = mutableListOf<String>()
            val memories = mutableListOf<ParsedImportMemory>()
            val sessions = mutableListOf<ParsedImportSession>()
            val messages = mutableListOf<ParsedImportMessage>()
            var cpSettings = ParsedCpSettings()

            if (isZip) {
                ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) {
                            zis.closeEntry()
                            continue
                        }
                        entriesScanned++
                        val name = entry.name
                        if (name.contains("..") || name.startsWith("/")) {
                            rejectedUnsafe += "$name (unsafe path)"
                            zis.closeEntry()
                            continue
                        }
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext in blockedExtensions) {
                            rejectedUnsafe += "$name (executable binary blocked by SWI integrity policy)"
                            zis.closeEntry()
                            continue
                        }

                        val entryBytes = readLimited(zis, MAX_ENTRY_BYTES)
                        discoveredFiles += name
                        if (ext == "json" || ext == "cp" || ext == "txt" || ext == "cfg") {
                            val text = entryBytes.toString(Charsets.UTF_8).trim()
                            if (text.startsWith("{")) {
                                val parsed = parseJsonObjectPayload(
                                    json = JSONObject(text),
                                    existingSettings = cpSettings,
                                    sessionsOut = sessions,
                                    messagesOut = messages,
                                    memoriesOut = memories
                                )
                                cpSettings = parsed
                            } else if (text.startsWith("[")) {
                                parseJsonArrayMemories(JSONArray(text), memories)
                            }
                        }
                        zis.closeEntry()
                    }
                }
            } else {
                entriesScanned = 1
                discoveredFiles += displayName
                val text = rawBytes.toString(Charsets.UTF_8).trim()
                when {
                    text.startsWith("{") -> {
                        cpSettings = parseJsonObjectPayload(
                            json = JSONObject(text),
                            existingSettings = cpSettings,
                            sessionsOut = sessions,
                            messagesOut = messages,
                            memoriesOut = memories
                        )
                    }
                    text.startsWith("[") -> {
                        parseJsonArrayMemories(JSONArray(text), memories)
                    }
                    text.isNotEmpty() -> {
                        // Treat plain-text CP config lines (key=value) or notes gracefully
                        cpSettings = parseKeyValueCpText(text, cpSettings, memories)
                    }
                }
            }

            ParsedMergePayload(
                packageName = displayName,
                packageSha256 = sha256,
                entriesScanned = entriesScanned,
                rejectedUnsafeEntries = rejectedUnsafe,
                cpSettings = cpSettings,
                sessions = sessions,
                messages = messages,
                memories = memories,
                discoveredFiles = discoveredFiles
            )
        }
    }

    suspend fun exportMergedZip(
        context: Context,
        outUri: Uri,
        prefs: SwiPreferences,
        sessions: List<ConversationSessionEntity>,
        messages: List<ChatMessageEntity>,
        memories: List<MemoryEntryEntity>,
        audits: List<GovernanceAuditEntity>
    ): Result<Pair<Long, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cpSettingsJson = JSONObject()
                .put("preferredPersonaId", prefs.selectedPersonaId)
                .put("preferredEngineId", prefs.selectedEngineId)
                .put("autoSpeakEnabled", prefs.autoSpeakEnabled)
                .put("piiRedactionEnabled", prefs.piiRedactionEnabled)
                .put("strictGovernanceMode", prefs.strictGovernanceMode)
                .put("autoBackupEnabled", prefs.autoBackupEnabled)
                .put("joeDirectiveAppend", prefs.joeDirectiveOverride)
                .put("alitaDirectiveAppend", prefs.alitaDirectiveOverride)
                .put("geminiModelId", prefs.geminiModelId)
                .put("openaiModelId", prefs.openaiModelId)
                .put("grokModelId", prefs.grokModelId)
                .put("claudeModelId", prefs.claudeModelId)
                .toString(2)

            val fullBackupJson = DeviceControlManager.serializeBackupSnapshot(
                sessions = sessions,
                messages = messages,
                memories = memories,
                audits = audits
            )

            val manifestJson = JSONObject()
                .put("package", "SWI-Core-Merged-Archive")
                .put("version", 1)
                .put("exportedAt", System.currentTimeMillis())
                .put("sessionsCount", sessions.size)
                .put("messagesCount", messages.size)
                .put("memoriesCount", memories.size)
                .put("auditsCount", audits.size)
                .toString(2)

            val files = linkedMapOf(
                "manifest.json" to manifestJson,
                "cp_settings.json" to cpSettingsJson,
                "swi_snapshot.json" to fullBackupJson
            )

            val sums = files.entries.joinToString("\n") { (name, content) ->
                "${SwiRepository.sha256(content)}  $name"
            }
            files["SHA256SUMS.txt"] = sums

            val byteOut = ByteArrayOutputStream()
            ZipOutputStream(byteOut).use { zos ->
                files.forEach { (name, content) ->
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(content.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }
            val zipBytes = byteOut.toByteArray()
            context.contentResolver.openOutputStream(outUri)?.use { out ->
                out.write(zipBytes)
            } ?: error("Unable to open destination file for ZIP export.")

            zipBytes.size.toLong() to sha256Bytes(zipBytes)
        }
    }

    suspend fun exportPublicHtmlZip(
        context: Context,
        outUri: Uri,
        gitRepoSlug: String
    ): Result<Pair<Long, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val assetDir = "public_html"
            val assetNames = context.assets.list(assetDir)?.toList().orEmpty()
            if (assetNames.isEmpty()) error("Bundled public_html web assets were not found.")

            val fileBytesMap = linkedMapOf<String, ByteArray>()
            assetNames.forEach { fileName ->
                val bytes = context.assets.open("$assetDir/$fileName").use { it.readBytes() }
                fileBytesMap["public_html/$fileName"] = bytes
            }

            val deployManifest = JSONObject()
                .put("package", "SWI-Web-Quantum-PublicHtml")
                .put("gitDiscipline", gitRepoSlug)
                .put("cryptoSuite", "ECDH-P384 + HKDF-SHA512 -> AES-256-GCM + SHA-512 Merkle")
                .put("exportedAt", System.currentTimeMillis())
                .toString(2)
            fileBytesMap["public_html/swi-manifest.json"] = deployManifest.toByteArray(Charsets.UTF_8)

            val sums = fileBytesMap.entries.joinToString("\n") { (path, bytes) ->
                "${sha256Bytes(bytes)}  $path"
            }
            fileBytesMap["public_html/SHA256SUMS.txt"] = sums.toByteArray(Charsets.UTF_8)

            val byteOut = ByteArrayOutputStream()
            ZipOutputStream(byteOut).use { zos ->
                fileBytesMap.forEach { (path, bytes) ->
                    zos.putNextEntry(ZipEntry(path))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
            val zipBytes = byteOut.toByteArray()
            context.contentResolver.openOutputStream(outUri)?.use { out ->
                out.write(zipBytes)
            } ?: error("Unable to open destination file for public_html ZIP export.")

            zipBytes.size.toLong() to sha256Bytes(zipBytes)
        }
    }

    private fun parseJsonObjectPayload(
        json: JSONObject,
        existingSettings: ParsedCpSettings,
        sessionsOut: MutableList<ParsedImportSession>,
        messagesOut: MutableList<ParsedImportMessage>,
        memoriesOut: MutableList<ParsedImportMemory>
    ): ParsedCpSettings {
        val settingsObj = json.optJSONObject("cp_settings")
            ?: json.optJSONObject("settings")
            ?: json

        val mergedSettings = existingSettings.copy(
            preferredPersonaId = optStringOrNull(settingsObj, "preferredPersonaId", "selectedPersonaId", "persona")
                ?: existingSettings.preferredPersonaId,
            preferredEngineId = optStringOrNull(settingsObj, "preferredEngineId", "selectedEngineId", "engine")
                ?: existingSettings.preferredEngineId,
            autoSpeakEnabled = optBoolOrNull(settingsObj, "autoSpeakEnabled", "autoSpeak")
                ?: existingSettings.autoSpeakEnabled,
            piiRedactionEnabled = optBoolOrNull(settingsObj, "piiRedactionEnabled", "piiRedaction")
                ?: existingSettings.piiRedactionEnabled,
            strictGovernanceMode = optBoolOrNull(settingsObj, "strictGovernanceMode", "strictGovernance")
                ?: existingSettings.strictGovernanceMode,
            autoBackupEnabled = optBoolOrNull(settingsObj, "autoBackupEnabled", "autoBackup")
                ?: existingSettings.autoBackupEnabled,
            joeDirectiveAppend = optStringOrNull(settingsObj, "joeDirectiveAppend", "joeDirective", "joePrompt")
                ?: existingSettings.joeDirectiveAppend,
            alitaDirectiveAppend = optStringOrNull(settingsObj, "alitaDirectiveAppend", "alitaDirective", "alitaPrompt")
                ?: existingSettings.alitaDirectiveAppend,
            geminiModelId = optStringOrNull(settingsObj, "geminiModelId", "geminiModel")
                ?: existingSettings.geminiModelId,
            openaiModelId = optStringOrNull(settingsObj, "openaiModelId", "openaiModel")
                ?: existingSettings.openaiModelId,
            grokModelId = optStringOrNull(settingsObj, "grokModelId", "grokModel")
                ?: existingSettings.grokModelId,
            claudeModelId = optStringOrNull(settingsObj, "claudeModelId", "claudeModel")
                ?: existingSettings.claudeModelId
        )

        json.optJSONArray("memories")?.let { parseJsonArrayMemories(it, memoriesOut) }

        json.optJSONArray("sessions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                if (title.isNotEmpty()) {
                    sessionsOut += ParsedImportSession(
                        originalId = obj.optLong("id", i.toLong() + 1L),
                        title = title,
                        personaId = obj.optString("personaId", "joe"),
                        engineId = obj.optString("engineId", "gemini"),
                        updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                    )
                }
            }
        }

        json.optJSONArray("messages")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val content = obj.optString("content").trim()
                if (content.isNotEmpty()) {
                    messagesOut += ParsedImportMessage(
                        originalSessionId = obj.optLong("sessionId", 1L),
                        role = obj.optString("role", "user"),
                        personaId = obj.optString("personaId", "joe"),
                        engineId = obj.optString("engineId", "gemini"),
                        modelLabel = obj.optString("modelLabel", "Imported"),
                        content = content,
                        governanceStatus = obj.optString("governanceStatus", "VERIFIED"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                }
            }
        }

        return mergedSettings
    }

    private fun parseJsonArrayMemories(arr: JSONArray, out: MutableList<ParsedImportMemory>) {
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is JSONObject -> {
                    val fact = item.optString("fact").ifBlank { item.optString("text") }.trim()
                    if (fact.isNotEmpty()) {
                        out += ParsedImportMemory(
                            personaScope = item.optString("personaScope", "shared"),
                            category = item.optString("category", "SYSTEM"),
                            fact = fact,
                            importance = item.optInt("importance", 3).coerceIn(1, 5)
                        )
                    }
                }
                is String -> {
                    val fact = item.trim()
                    if (fact.isNotEmpty()) {
                        out += ParsedImportMemory("shared", "SYSTEM", fact, 3)
                    }
                }
            }
        }
    }

    private fun parseKeyValueCpText(
        text: String,
        existing: ParsedCpSettings,
        memoriesOut: MutableList<ParsedImportMemory>
    ): ParsedCpSettings {
        var current = existing
        text.lines().forEach { line ->
            val clean = line.trim()
            if (clean.isEmpty() || clean.startsWith("#")) return@forEach
            val idx = clean.indexOf('=')
            if (idx > 0) {
                val k = clean.substring(0, idx).trim()
                val v = clean.substring(idx + 1).trim()
                when (k.lowercase()) {
                    "persona", "selected_persona" -> current = current.copy(preferredPersonaId = v)
                    "engine", "selected_engine" -> current = current.copy(preferredEngineId = v)
                    "joe_directive" -> current = current.copy(joeDirectiveAppend = v)
                    "alita_directive" -> current = current.copy(alitaDirectiveAppend = v)
                    "gemini_model" -> current = current.copy(geminiModelId = v)
                    "openai_model" -> current = current.copy(openaiModelId = v)
                    "grok_model" -> current = current.copy(grokModelId = v)
                    "claude_model" -> current = current.copy(claudeModelId = v)
                    "pii_redaction" -> current = current.copy(piiRedactionEnabled = v.toBooleanStrictOrNull())
                    "strict_governance" -> current = current.copy(strictGovernanceMode = v.toBooleanStrictOrNull())
                    "auto_speak" -> current = current.copy(autoSpeakEnabled = v.toBooleanStrictOrNull())
                    "memory" -> if (v.isNotEmpty()) memoriesOut += ParsedImportMemory("shared", "SYSTEM", v, 3)
                }
            }
        }
        return current
    }

    private fun optStringOrNull(obj: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val v = obj.optString(k).trim()
                if (v.isNotEmpty()) return v
            }
        }
        return null
    }

    private fun optBoolOrNull(obj: JSONObject, vararg keys: String): Boolean? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                return obj.optBoolean(k)
            }
        }
        return null
    }

    private fun readLimited(zis: ZipInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zis.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) error("ZIP entry exceeded safety size limit ($maxBytes bytes).")
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private fun sha256Bytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
