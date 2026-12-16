package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.system.AuthorizedExternalApp
import com.example.system.FolderWorkflowManager
import com.example.system.ParsedCpSettings
import com.example.system.SwiFolderBinding
import com.example.system.SwiWorkflowItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.swiDataStore: DataStore<Preferences> by preferencesDataStore(name = "swi_core_prefs")

data class SwiPreferences(
    val selectedPersonaId: String = "joe",
    val selectedEngineId: String = "gemini",
    val autoSpeakEnabled: Boolean = false,
    val piiRedactionEnabled: Boolean = true,
    val strictGovernanceMode: Boolean = true,
    val autoBackupEnabled: Boolean = true,
    val lastAutoBackupMs: Long = 0L,
    val darkThemeEnabled: Boolean = true,
    val joeDirectiveOverride: String = "",
    val alitaDirectiveOverride: String = "",
    val geminiModelId: String = "gemini-4-hydrogen",
    val openaiModelId: String = "gpt-4o",
    val grokModelId: String = "grok-3-mini",
    val claudeModelId: String = "claude-sonnet-4-20250514",
    val lastCpPackageName: String = "",
    val lastCpPackageHash: String = "",
    val lastRebuildTimestamp: Long = 0L,
    val tokenIssuedAtMs: Long = 0L,
    val gitRepoSlug: String = "Kelronmos/SWI-V1-Module-1-10",
    val localLlamaEndpoint: String = "http://127.0.0.1:11434/v1/chat/completions",
    val localLlamaModelId: String = "llama3.2",
    val grantedStorageTreeUri: String = "",
    val swiFoldersJson: String = "",
    val swiWorkflowsJson: String = "",
    val authorizedAppsJson: String = "",
    val fullCrossAppAccessEnabled: Boolean = false
) {
    val swiFolders: List<SwiFolderBinding>
        get() = FolderWorkflowManager.parseFoldersJson(swiFoldersJson)
    val swiWorkflows: List<SwiWorkflowItem>
        get() = FolderWorkflowManager.parseWorkflowsJson(swiWorkflowsJson)
    val authorizedApps: List<AuthorizedExternalApp>
        get() = FolderWorkflowManager.parseAuthorizedAppsJson(authorizedAppsJson)
    val tokenValidityDays: Int get() = 90
    val tokenExpiresAtMs: Long
        get() = if (tokenIssuedAtMs > 0L) tokenIssuedAtMs + (90L * 24L * 60L * 60L * 1000L) else 0L

    fun daysRemaining(nowMs: Long = System.currentTimeMillis()): Int {
        if (tokenIssuedAtMs <= 0L) return 90
        val remainingMs = tokenExpiresAtMs - nowMs
        if (remainingMs <= 0L) return 0
        return ((remainingMs + (24L * 60L * 60L * 1000L - 1)) / (24L * 60L * 60L * 1000L)).toInt()
    }

    fun isTokenExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (tokenIssuedAtMs <= 0L) return false
        return nowMs >= tokenExpiresAtMs
    }
}

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val PERSONA = stringPreferencesKey("selected_persona")
        val ENGINE = stringPreferencesKey("selected_engine")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val PII_REDACTION = booleanPreferencesKey("pii_redaction")
        val STRICT_GOVERNANCE = booleanPreferencesKey("strict_governance")
        val AUTO_BACKUP = booleanPreferencesKey("auto_backup")
        val LAST_AUTO_BACKUP = longPreferencesKey("last_auto_backup_ms")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val JOE_DIRECTIVE = stringPreferencesKey("joe_directive_override")
        val ALITA_DIRECTIVE = stringPreferencesKey("alita_directive_override")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model_id")
        val OPENAI_MODEL = stringPreferencesKey("openai_model_id")
        val GROK_MODEL = stringPreferencesKey("grok_model_id")
        val CLAUDE_MODEL = stringPreferencesKey("claude_model_id")
        val LAST_CP_NAME = stringPreferencesKey("last_cp_package_name")
        val LAST_CP_HASH = stringPreferencesKey("last_cp_package_hash")
        val LAST_REBUILD = longPreferencesKey("last_rebuild_timestamp")
        val TOKEN_ISSUED_AT = longPreferencesKey("token_issued_at_ms")
        val GIT_REPO_SLUG = stringPreferencesKey("git_repo_slug")
        val LOCAL_LLAMA_ENDPOINT = stringPreferencesKey("local_llama_endpoint")
        val LOCAL_LLAMA_MODEL = stringPreferencesKey("local_llama_model_id")
        val GRANTED_STORAGE_TREE_URI = stringPreferencesKey("granted_storage_tree_uri")
        val SWI_FOLDERS_JSON = stringPreferencesKey("swi_folders_json")
        val SWI_WORKFLOWS_JSON = stringPreferencesKey("swi_workflows_json")
        val AUTHORIZED_APPS_JSON = stringPreferencesKey("authorized_apps_json")
        val FULL_CROSS_APP_ACCESS = booleanPreferencesKey("full_cross_app_access")
    }

    val preferences: Flow<SwiPreferences> = context.swiDataStore.data.map { prefs ->
        SwiPreferences(
            selectedPersonaId = prefs[Keys.PERSONA] ?: "joe",
            selectedEngineId = prefs[Keys.ENGINE] ?: "gemini",
            autoSpeakEnabled = prefs[Keys.AUTO_SPEAK] ?: false,
            piiRedactionEnabled = prefs[Keys.PII_REDACTION] ?: true,
            strictGovernanceMode = prefs[Keys.STRICT_GOVERNANCE] ?: true,
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP] ?: true,
            lastAutoBackupMs = prefs[Keys.LAST_AUTO_BACKUP] ?: 0L,
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            joeDirectiveOverride = prefs[Keys.JOE_DIRECTIVE] ?: "",
            alitaDirectiveOverride = prefs[Keys.ALITA_DIRECTIVE] ?: "",
            geminiModelId = prefs[Keys.GEMINI_MODEL] ?: "gemini-4-hydrogen",
            openaiModelId = prefs[Keys.OPENAI_MODEL] ?: "gpt-4o",
            grokModelId = prefs[Keys.GROK_MODEL] ?: "grok-3-mini",
            claudeModelId = prefs[Keys.CLAUDE_MODEL] ?: "claude-sonnet-4-20250514",
            lastCpPackageName = prefs[Keys.LAST_CP_NAME] ?: "",
            lastCpPackageHash = prefs[Keys.LAST_CP_HASH] ?: "",
            lastRebuildTimestamp = prefs[Keys.LAST_REBUILD] ?: 0L,
            tokenIssuedAtMs = prefs[Keys.TOKEN_ISSUED_AT] ?: 0L,
            gitRepoSlug = prefs[Keys.GIT_REPO_SLUG] ?: "Kelronmos/SWI-V1-Module-1-10",
            localLlamaEndpoint = prefs[Keys.LOCAL_LLAMA_ENDPOINT] ?: "http://127.0.0.1:11434/v1/chat/completions",
            localLlamaModelId = prefs[Keys.LOCAL_LLAMA_MODEL] ?: "llama3.2",
            grantedStorageTreeUri = prefs[Keys.GRANTED_STORAGE_TREE_URI] ?: "",
            swiFoldersJson = prefs[Keys.SWI_FOLDERS_JSON] ?: "",
            swiWorkflowsJson = prefs[Keys.SWI_WORKFLOWS_JSON] ?: "",
            authorizedAppsJson = prefs[Keys.AUTHORIZED_APPS_JSON] ?: "",
            fullCrossAppAccessEnabled = prefs[Keys.FULL_CROSS_APP_ACCESS] ?: false
        )
    }

    suspend fun ensureTokenWindowInitialized() {
        context.swiDataStore.edit { prefs ->
            if ((prefs[Keys.TOKEN_ISSUED_AT] ?: 0L) == 0L) {
                prefs[Keys.TOKEN_ISSUED_AT] = System.currentTimeMillis()
            }
        }
    }

    suspend fun renewTokenAccessWindow() {
        context.swiDataStore.edit { prefs ->
            prefs[Keys.TOKEN_ISSUED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setGitRepoSlug(slug: String) {
        val clean = slug.trim()
        if (clean.isNotEmpty()) {
            context.swiDataStore.edit { it[Keys.GIT_REPO_SLUG] = clean }
        }
    }

    suspend fun setPersona(personaId: String) {
        context.swiDataStore.edit { it[Keys.PERSONA] = personaId }
    }

    suspend fun setEngine(engineId: String) {
        context.swiDataStore.edit { it[Keys.ENGINE] = engineId }
    }

    suspend fun setAutoSpeak(enabled: Boolean) {
        context.swiDataStore.edit { it[Keys.AUTO_SPEAK] = enabled }
    }

    suspend fun setPiiRedaction(enabled: Boolean) {
        context.swiDataStore.edit { it[Keys.PII_REDACTION] = enabled }
    }

    suspend fun setStrictGovernance(enabled: Boolean) {
        context.swiDataStore.edit { it[Keys.STRICT_GOVERNANCE] = enabled }
    }

    suspend fun setAutoBackup(enabled: Boolean) {
        context.swiDataStore.edit { it[Keys.AUTO_BACKUP] = enabled }
    }

    suspend fun setLastAutoBackupMs(timestamp: Long) {
        context.swiDataStore.edit { it[Keys.LAST_AUTO_BACKUP] = timestamp }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.swiDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun updateDirectivesAndModels(
        joeDirective: String,
        alitaDirective: String,
        geminiModel: String,
        openaiModel: String,
        grokModel: String,
        claudeModel: String,
        localLlamaEndpoint: String = "http://127.0.0.1:11434/v1/chat/completions",
        localLlamaModel: String = "llama3.2"
    ) {
        context.swiDataStore.edit {
            it[Keys.JOE_DIRECTIVE] = joeDirective.trim()
            it[Keys.ALITA_DIRECTIVE] = alitaDirective.trim()
            if (geminiModel.isNotBlank()) it[Keys.GEMINI_MODEL] = geminiModel.trim()
            if (openaiModel.isNotBlank()) it[Keys.OPENAI_MODEL] = openaiModel.trim()
            if (grokModel.isNotBlank()) it[Keys.GROK_MODEL] = grokModel.trim()
            if (claudeModel.isNotBlank()) it[Keys.CLAUDE_MODEL] = claudeModel.trim()
            if (localLlamaEndpoint.isNotBlank()) it[Keys.LOCAL_LLAMA_ENDPOINT] = localLlamaEndpoint.trim()
            if (localLlamaModel.isNotBlank()) it[Keys.LOCAL_LLAMA_MODEL] = localLlamaModel.trim()
        }
    }

    suspend fun applyMergedCpSettings(
        cp: ParsedCpSettings,
        packageName: String,
        packageHash: String
    ) {
        context.swiDataStore.edit { prefs ->
            cp.preferredPersonaId?.takeIf { it == "joe" || it == "alita" }?.let { prefs[Keys.PERSONA] = it }
            cp.preferredEngineId?.takeIf {
                it in setOf("gemini", "openai", "grok", "claude", "local_llama", "swi_local")
            }?.let {
                prefs[Keys.ENGINE] = it
            }
            cp.autoSpeakEnabled?.let { prefs[Keys.AUTO_SPEAK] = it }
            cp.piiRedactionEnabled?.let { prefs[Keys.PII_REDACTION] = it }
            cp.strictGovernanceMode?.let { prefs[Keys.STRICT_GOVERNANCE] = it }
            cp.autoBackupEnabled?.let { prefs[Keys.AUTO_BACKUP] = it }
            cp.joeDirectiveAppend?.let { prefs[Keys.JOE_DIRECTIVE] = it }
            cp.alitaDirectiveAppend?.let { prefs[Keys.ALITA_DIRECTIVE] = it }
            cp.geminiModelId?.let { prefs[Keys.GEMINI_MODEL] = it }
            cp.openaiModelId?.let { prefs[Keys.OPENAI_MODEL] = it }
            cp.grokModelId?.let { prefs[Keys.GROK_MODEL] = it }
            cp.claudeModelId?.let { prefs[Keys.CLAUDE_MODEL] = it }
            prefs[Keys.LAST_CP_NAME] = packageName
            prefs[Keys.LAST_CP_HASH] = packageHash
        }
    }

    suspend fun setLastRebuildTimestamp(timestamp: Long) {
        context.swiDataStore.edit { it[Keys.LAST_REBUILD] = timestamp }
    }

    suspend fun setGrantedStorageTreeUri(uriString: String) {
        context.swiDataStore.edit { it[Keys.GRANTED_STORAGE_TREE_URI] = uriString }
    }

    suspend fun saveFoldersAndWorkflows(
        folders: List<SwiFolderBinding>,
        workflows: List<SwiWorkflowItem>
    ) {
        context.swiDataStore.edit {
            it[Keys.SWI_FOLDERS_JSON] = FolderWorkflowManager.serializeFoldersJson(folders)
            it[Keys.SWI_WORKFLOWS_JSON] = FolderWorkflowManager.serializeWorkflowsJson(workflows)
        }
    }

    suspend fun saveAuthorizedApps(apps: List<AuthorizedExternalApp>) {
        context.swiDataStore.edit {
            it[Keys.AUTHORIZED_APPS_JSON] = FolderWorkflowManager.serializeAuthorizedAppsJson(apps)
        }
    }

    suspend fun setFullCrossAppAccessEnabled(enabled: Boolean) {
        context.swiDataStore.edit { it[Keys.FULL_CROSS_APP_ACCESS] = enabled }
    }
}
