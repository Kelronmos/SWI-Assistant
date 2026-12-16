package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.fragment.app.FragmentActivity
import com.example.data.local.LocalAiModelEntity
import com.example.data.local.LocalFileAuditEntity
import com.example.data.local.LocalFileGrantEntity
import com.example.data.local.SwiRepository
import com.example.localai.EndpointDiagnosticReport
import com.example.localai.LocalAIConfiguration
import com.example.localai.LocalInferenceSession
import com.example.localai.LocalModelLoader
import com.example.localai.LocalModelManager
import com.example.localai.LocalModelRegistry
import com.example.localai.MemoryPreflightResult
import com.example.system.files.BoundOperationPermit
import com.example.system.files.FileAuthorizationState
import com.example.system.files.FileOperationRequest
import com.example.system.files.FileOperationType
import com.example.system.files.FireflyStatusEvent
import com.example.system.files.FireflyStatusReporter
import com.example.system.files.HumanAuthorityRecord
import com.example.system.files.LocalFileAuditLogger
import com.example.system.files.LocalFileAuthorizationManager
import com.example.system.files.LocalFileGrantManager
import com.example.system.files.LocalFileIntegrityManager
import com.example.system.files.LocalFileOperationManager
import com.example.system.files.LocalFileOperationResult
import com.example.system.files.LocalFilePermissionRepository
import com.example.system.files.LocalFilePolicyEngine
import com.example.system.files.OpenedDocumentContent
import com.example.system.files.SafDocumentRepository
import com.example.system.files.WorkspaceEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ConflictDialogState(
    val uriString: String,
    val displayName: String,
    val isAppPrivate: Boolean,
    val scope: String,
    val pendingBytes: ByteArray
)

class SwiWorkspaceController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val swiRepository: SwiRepository,
    private val onStatusBanner: (String) -> Unit
) {
    val permissionRepository = LocalFilePermissionRepository(swiRepository)
    val grantManager = LocalFileGrantManager(app, permissionRepository)
    val safRepository = SafDocumentRepository(app)
    val integrityManager = LocalFileIntegrityManager(app)
    val authorizationManager = LocalFileAuthorizationManager(app)
    val policyEngine = LocalFilePolicyEngine(authorizationManager)
    val auditLogger = LocalFileAuditLogger(permissionRepository)
    val firefly = FireflyStatusReporter()
    val operationManager = LocalFileOperationManager(
        grantManager = grantManager,
        safRepository = safRepository,
        integrityManager = integrityManager,
        authorizationManager = authorizationManager,
        policyEngine = policyEngine,
        auditLogger = auditLogger,
        firefly = firefly
    )

    val modelRegistry = LocalModelRegistry(swiRepository)
    val modelLoader = LocalModelLoader(app)
    val modelManager = LocalModelManager(app, modelRegistry, modelLoader)

    val grants: StateFlow<List<LocalFileGrantEntity>> = permissionRepository.allGrants
        .stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fileAudits: StateFlow<List<LocalFileAuditEntity>> = permissionRepository.allFileAudits
        .stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localModels: StateFlow<List<LocalAiModelEntity>> = modelManager.models
        .stateIn(scope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeModelSession: StateFlow<LocalInferenceSession?> = modelManager.activeSession
    val selectedModelId: StateFlow<String?> = modelManager.selectedModelId
    val fireflyEvents: StateFlow<List<FireflyStatusEvent>> = firefly.events
    val fireflyBanner: StateFlow<FireflyStatusEvent?> = firefly.latestBanner

    private val _isAppPrivateScope = MutableStateFlow(true)
    val isAppPrivateScope: StateFlow<Boolean> = _isAppPrivateScope.asStateFlow()

    private val _activeScopeUri = MutableStateFlow(Uri.fromFile(safRepository.appPrivateWorkspaceDir).toString())
    val activeScopeUri: StateFlow<String> = _activeScopeUri.asStateFlow()

    private val _activeScopeLabel = MutableStateFlow("SWI App-Private Workspace")
    val activeScopeLabel: StateFlow<String> = _activeScopeLabel.asStateFlow()

    private val _workspaceEntries = MutableStateFlow<List<WorkspaceEntry>>(emptyList())
    val workspaceEntries: StateFlow<List<WorkspaceEntry>> = _workspaceEntries.asStateFlow()

    private val _openedDocument = MutableStateFlow<OpenedDocumentContent?>(null)
    val openedDocument: StateFlow<OpenedDocumentContent?> = _openedDocument.asStateFlow()

    private val _editorText = MutableStateFlow("")
    val editorText: StateFlow<String> = _editorText.asStateFlow()

    private val _hasUnsavedChanges = MutableStateFlow(false)
    val hasUnsavedChanges: StateFlow<Boolean> = _hasUnsavedChanges.asStateFlow()

    private val _lastOperationResult = MutableStateFlow<LocalFileOperationResult?>(null)
    val lastOperationResult: StateFlow<LocalFileOperationResult?> = _lastOperationResult.asStateFlow()

    private val _conflictDialog = MutableStateFlow<ConflictDialogState?>(null)
    val conflictDialog: StateFlow<ConflictDialogState?> = _conflictDialog.asStateFlow()

    private val _allowDeviceCredentialFallback = MutableStateFlow(true)
    val allowDeviceCredentialFallback: StateFlow<Boolean> = _allowDeviceCredentialFallback.asStateFlow()

    private val _biometricInfo = MutableStateFlow(authorizationManager.checkBiometricAvailability(true))
    val biometricInfo: StateFlow<LocalFileAuthorizationManager.BiometricAvailability> = _biometricInfo.asStateFlow()

    private val _endpointDiagnostic = MutableStateFlow<EndpointDiagnosticReport?>(null)
    val endpointDiagnostic: StateFlow<EndpointDiagnosticReport?> = _endpointDiagnostic.asStateFlow()

    private val _memoryPreflight = MutableStateFlow<MemoryPreflightResult>(modelLoader.runMemoryPreflight(0L))
    val memoryPreflight: StateFlow<MemoryPreflightResult> = _memoryPreflight.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    init {
        scope.launch {
            grantManager.syncPersistedGrantsWithPlatform()
            _workspaceEntries.value = safRepository.listAppPrivateEntries()
        }
    }

    fun setAllowDeviceCredentialFallback(enabled: Boolean) {
        _allowDeviceCredentialFallback.value = enabled
        _biometricInfo.value = authorizationManager.checkBiometricAvailability(enabled)
    }

    fun refreshPermissionsAndWorkspace() {
        scope.launch {
            grantManager.syncPersistedGrantsWithPlatform()
            _biometricInfo.value = authorizationManager.checkBiometricAvailability(_allowDeviceCredentialFallback.value)
            _memoryPreflight.value = modelLoader.runMemoryPreflight(0L)
            if (_isAppPrivateScope.value) {
                _workspaceEntries.value = safRepository.listAppPrivateEntries()
            } else {
                val res = safRepository.listTreeChildren(Uri.parse(_activeScopeUri.value))
                if (res.isSuccess) {
                    _workspaceEntries.value = res.getOrThrow()
                } else {
                    firefly.reportWarning("Folder Refresh Failed", res.exceptionOrNull()?.localizedMessage ?: "Permission missing or revoked")
                }
            }
        }
    }

    fun registerSafFolderGrant(
        uri: Uri,
        activity: FragmentActivity,
        returnedFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
    ) {
        val displayName = grantManager.deriveDisplayName(uri)
        val request = FileOperationRequest(
            operation = FileOperationType.LIST,
            resourceUriString = uri.toString(),
            resourceDisplayName = displayName,
            scope = uri.toString(),
            purpose = "Authorize persistent folder access for $displayName",
            isAppPrivate = false,
            explicitHumanConfirmed = true
        )
        authorizationManager.authenticateWithBiometricPrompt(
            activity = activity,
            request = request,
            allowDeviceCredentialFallback = _allowDeviceCredentialFallback.value
        ) { authority ->
            scope.launch {
                val permit = authorizationManager.bindAuthorityToRequest(authority, request)
                if (permit == null) {
                    auditLogger.recordEvent(
                        requestId = request.requestId,
                        authorityId = "",
                        resourceIdentifier = uri.toString(),
                        operation = FileOperationType.LIST,
                        scope = uri.toString(),
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = com.example.system.files.AndroidGrantState.MISSING,
                        integrityState = com.example.system.files.IntegrityState.UNCHECKED,
                        executionResult = "AUTH_REFUSED",
                        errorCode = "ERR_BIOMETRIC_${authority.status.name}",
                        detail = authority.detail
                    )
                    firefly.reportWarning("Folder Grant Refused", authority.detail)
                    onStatusBanner(authority.detail)
                    return@launch
                }
                val grant = grantManager.registerSafGrant(
                    uri = uri,
                    isTree = true,
                    displayName = displayName,
                    authorityId = authority.authorityId,
                    approvedScope = uri.toString(),
                    approvedOperations = setOf(
                        FileOperationType.LIST,
                        FileOperationType.READ,
                        FileOperationType.CREATE,
                        FileOperationType.EDIT,
                        FileOperationType.REPLACE,
                        FileOperationType.DELETE,
                        FileOperationType.RENAME
                    ),
                    returnedIntentFlags = returnedFlags
                )
                switchToSafTreeScope(grant.uriString, grant.displayName)
                auditLogger.recordEvent(
                    requestId = request.requestId,
                    authorityId = authority.authorityId,
                    resourceIdentifier = grant.uriString,
                    operation = FileOperationType.LIST,
                    scope = grant.approvedScope,
                    authorizationState = FileAuthorizationState.COMPLETED,
                    androidGrantState = com.example.system.files.AndroidGrantState.GRANTED_RW,
                    integrityState = com.example.system.files.IntegrityState.VERIFIED,
                    executionResult = "GRANT_REGISTERED",
                    detail = "Registered folder '${grant.displayName}' (flags=${grant.grantFlags})"
                )
                firefly.reportSuccess("Folder Authorized", "${grant.displayName} ready for governed file operations")
                onStatusBanner("Authorized SAF folder: ${grant.displayName}")
            }
        }
    }

    fun registerSafSingleFileGrantAndOpen(
        uri: Uri,
        displayName: String,
        activity: FragmentActivity,
        returnedFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
    ) {
        val request = FileOperationRequest(
            operation = FileOperationType.READ,
            resourceUriString = uri.toString(),
            resourceDisplayName = displayName,
            scope = uri.toString(),
            purpose = "Authenticate & open user-selected file '$displayName'",
            isAppPrivate = false,
            explicitHumanConfirmed = true
        )
        authorizationManager.authenticateWithBiometricPrompt(
            activity = activity,
            request = request,
            allowDeviceCredentialFallback = _allowDeviceCredentialFallback.value
        ) { authority ->
            scope.launch {
                val permit = authorizationManager.bindAuthorityToRequest(authority, request)
                if (permit == null) {
                    firefly.reportWarning("Authentication Required", authority.detail)
                    onStatusBanner(authority.detail)
                    return@launch
                }
                grantManager.registerSafGrant(
                    uri = uri,
                    isTree = false,
                    displayName = displayName,
                    authorityId = authority.authorityId,
                    approvedScope = uri.toString(),
                    approvedOperations = setOf(
                        FileOperationType.READ,
                        FileOperationType.EDIT,
                        FileOperationType.REPLACE,
                        FileOperationType.DELETE,
                        FileOperationType.RENAME
                    ),
                    returnedIntentFlags = returnedFlags
                )
                val (res, doc) = operationManager.readDocumentAuthorized(
                    request.copy(authorityId = authority.authorityId),
                    authority,
                    permit
                )
                _lastOperationResult.value = res
                if (doc != null) {
                    _openedDocument.value = doc
                    _editorText.value = doc.textContent
                    _hasUnsavedChanges.value = false
                }
                onStatusBanner(res.message)
            }
        }
    }

    fun registerAndWriteCreatedSafDocument(
        uri: Uri,
        displayName: String,
        content: String,
        activity: FragmentActivity
    ) {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val request = FileOperationRequest(
            operation = FileOperationType.EDIT,
            resourceUriString = uri.toString(),
            resourceDisplayName = displayName,
            scope = uri.toString(),
            purpose = "Write newly created SAF document '$displayName'",
            isAppPrivate = false,
            proposedContentBytes = bytes,
            explicitHumanConfirmed = true
        )
        authorizationManager.authenticateWithBiometricPrompt(
            activity = activity,
            request = request,
            allowDeviceCredentialFallback = _allowDeviceCredentialFallback.value
        ) { authority ->
            scope.launch {
                val permit = authorizationManager.bindAuthorityToRequest(authority, request)
                if (permit == null) {
                    firefly.reportWarning("Create Write Refused", authority.detail)
                    onStatusBanner(authority.detail)
                    return@launch
                }
                grantManager.registerSafGrant(
                    uri = uri,
                    isTree = false,
                    displayName = displayName,
                    authorityId = authority.authorityId,
                    approvedScope = uri.toString(),
                    approvedOperations = setOf(FileOperationType.READ, FileOperationType.EDIT, FileOperationType.REPLACE)
                )
                val res = operationManager.executeAuthorizedMutation(
                    request.copy(authorityId = authority.authorityId),
                    authority,
                    permit
                )
                _lastOperationResult.value = res
                if (res.success) {
                    val caps = safRepository.inspectCapabilities(uri, false)
                    _openedDocument.value = OpenedDocumentContent(
                        uriString = uri.toString(),
                        displayName = displayName,
                        mimeType = caps.mimeType,
                        isAppPrivate = false,
                        isEditableText = true,
                        textContent = content,
                        sha256 = res.resultSha256,
                        sizeBytes = bytes.size.toLong(),
                        capabilities = caps
                    )
                    _editorText.value = content
                    _hasUnsavedChanges.value = false
                }
                onStatusBanner(res.message)
            }
        }
    }

    fun switchToAppPrivateScope() {
        _isAppPrivateScope.value = true
        _activeScopeUri.value = Uri.fromFile(safRepository.appPrivateWorkspaceDir).toString()
        _activeScopeLabel.value = "SWI App-Private Workspace"
        refreshPermissionsAndWorkspace()
    }

    fun switchToSafTreeScope(uriString: String, displayName: String) {
        _isAppPrivateScope.value = false
        _activeScopeUri.value = uriString
        _activeScopeLabel.value = displayName
        refreshPermissionsAndWorkspace()
    }

    fun revokeGrant(uriString: String) {
        scope.launch {
            grantManager.revokeGrant(uriString)
            auditLogger.recordEvent(
                requestId = "REVOKE-${System.currentTimeMillis()}",
                authorityId = "HUMAN_OWNER",
                resourceIdentifier = uriString,
                operation = FileOperationType.DELETE,
                scope = uriString,
                authorizationState = FileAuthorizationState.REVOKED,
                androidGrantState = com.example.system.files.AndroidGrantState.REVOKED,
                integrityState = com.example.system.files.IntegrityState.UNCHECKED,
                executionResult = "GRANT_REVOKED",
                detail = "Human revoked persisted SAF URI grant"
            )
            if (!_isAppPrivateScope.value && _activeScopeUri.value == uriString) {
                switchToAppPrivateScope()
            } else {
                refreshPermissionsAndWorkspace()
            }
            firefly.reportWarning("Grant Revoked", "Revoked persistent access to $uriString")
            onStatusBanner("SAF folder/file grant revoked.")
        }
    }

    fun openWorkspaceEntry(entry: WorkspaceEntry, activity: FragmentActivity) {
        if (entry.isDirectory) {
            onStatusBanner("Folder browsing inside subfolders: select root tree to list.")
            return
        }
        val scopeStr = if (entry.isAppPrivate) "APP_PRIVATE" else _activeScopeUri.value
        val request = FileOperationRequest(
            operation = FileOperationType.READ,
            resourceUriString = entry.uriString,
            resourceDisplayName = entry.displayName,
            scope = scopeStr,
            purpose = "Read & verify '${entry.displayName}'",
            isAppPrivate = entry.isAppPrivate,
            explicitHumanConfirmed = true
        )
        runBiometricAndExecute(activity, request) { req, auth, permit ->
            val (res, doc) = operationManager.readDocumentAuthorized(req, auth, permit)
            _lastOperationResult.value = res
            if (doc != null) {
                _openedDocument.value = doc
                _editorText.value = doc.textContent
                _hasUnsavedChanges.value = false
            }
            onStatusBanner(res.message)
        }
    }

    fun updateEditorText(newText: String) {
        _editorText.value = newText
        val original = _openedDocument.value?.textContent ?: ""
        _hasUnsavedChanges.value = newText != original
    }

    fun saveOpenedDocument(activity: FragmentActivity, replaceMode: Boolean = false, ignoreConflict: Boolean = false) {
        val doc = _openedDocument.value ?: return
        val bytes = _editorText.value.toByteArray(Charsets.UTF_8)
        val scopeStr = if (doc.isAppPrivate) "APP_PRIVATE" else _activeScopeUri.value
        val op = if (replaceMode) FileOperationType.REPLACE else FileOperationType.EDIT
        val request = FileOperationRequest(
            operation = op,
            resourceUriString = doc.uriString,
            resourceDisplayName = doc.displayName,
            scope = scopeStr,
            purpose = "${op.name} '${doc.displayName}' via SWI Editor",
            expectedPreviousSha256 = if (ignoreConflict) null else doc.sha256,
            isAppPrivate = doc.isAppPrivate,
            proposedContentBytes = bytes,
            explicitHumanConfirmed = true
        )
        runBiometricAndExecute(activity, request) { req, auth, permit ->
            val res = operationManager.executeAuthorizedMutation(req, auth, permit)
            _lastOperationResult.value = res
            if (res.conflictDetected) {
                _conflictDialog.value = ConflictDialogState(
                    uriString = doc.uriString,
                    displayName = doc.displayName,
                    isAppPrivate = doc.isAppPrivate,
                    scope = scopeStr,
                    pendingBytes = bytes
                )
            } else if (res.success) {
                _openedDocument.value = doc.copy(
                    textContent = _editorText.value,
                    sha256 = res.resultSha256,
                    sizeBytes = bytes.size.toLong()
                )
                _hasUnsavedChanges.value = false
                refreshPermissionsAndWorkspace()
            }
            onStatusBanner(res.message)
        }
    }

    fun dismissConflictDialog() {
        _conflictDialog.value = null
    }

    fun reloadConflictedDocument(activity: FragmentActivity) {
        val conflict = _conflictDialog.value ?: return
        _conflictDialog.value = null
        val request = FileOperationRequest(
            operation = FileOperationType.READ,
            resourceUriString = conflict.uriString,
            resourceDisplayName = conflict.displayName,
            scope = conflict.scope,
            purpose = "Reload latest content after concurrent modification",
            isAppPrivate = conflict.isAppPrivate,
            explicitHumanConfirmed = true
        )
        runBiometricAndExecute(activity, request) { req, auth, permit ->
            val (res, doc) = operationManager.readDocumentAuthorized(req, auth, permit)
            _lastOperationResult.value = res
            if (doc != null) {
                _openedDocument.value = doc
                _editorText.value = doc.textContent
                _hasUnsavedChanges.value = false
            }
            onStatusBanner(res.message)
        }
    }

    fun createFileInActiveScope(activity: FragmentActivity, fileName: String, content: String) {
        val cleanName = fileName.trim()
        if (cleanName.isEmpty()) return
        val bytes = content.toByteArray(Charsets.UTF_8)
        val scopeStr = if (_isAppPrivateScope.value) "APP_PRIVATE" else _activeScopeUri.value
        val request = FileOperationRequest(
            operation = FileOperationType.CREATE,
            resourceUriString = _activeScopeUri.value,
            resourceDisplayName = cleanName,
            scope = scopeStr,
            purpose = "Create '$cleanName' in ${_activeScopeLabel.value}",
            isAppPrivate = _isAppPrivateScope.value,
            proposedNewName = cleanName,
            proposedMimeType = safRepository.guessMimeFromName(cleanName, false),
            proposedContentBytes = bytes,
            explicitHumanConfirmed = true
        )
        runBiometricAndExecute(activity, request) { req, auth, permit ->
            val res = operationManager.executeAuthorizedMutation(req, auth, permit)
            _lastOperationResult.value = res
            refreshPermissionsAndWorkspace()
            onStatusBanner(res.message)
        }
    }

    fun deleteEntry(activity: FragmentActivity, entry: WorkspaceEntry) {
        val scopeStr = if (entry.isAppPrivate) "APP_PRIVATE" else _activeScopeUri.value
        val request = FileOperationRequest(
            operation = FileOperationType.DELETE,
            resourceUriString = entry.uriString,
            resourceDisplayName = entry.displayName,
            scope = scopeStr,
            purpose = "Delete '${entry.displayName}'",
            isAppPrivate = entry.isAppPrivate,
            explicitHumanConfirmed = true
        )
        runBiometricAndExecute(activity, request) { req, auth, permit ->
            val res = operationManager.executeAuthorizedMutation(req, auth, permit)
            _lastOperationResult.value = res
            if (res.success && _openedDocument.value?.uriString == entry.uriString) {
                _openedDocument.value = null
                _editorText.value = ""
                _hasUnsavedChanges.value = false
            }
            refreshPermissionsAndWorkspace()
            onStatusBanner(res.message)
        }
    }

    fun renameEntry(activity: FragmentActivity, entry: WorkspaceEntry, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val scopeStr = if (entry.isAppPrivate) "APP_PRIVATE" else _activeScopeUri.value
        val request = FileOperationRequest(
            operation = FileOperationType.RENAME,
            resourceUriString = entry.uriString,
            resourceDisplayName = entry.displayName,
            scope = scopeStr,
            purpose = "Rename '${entry.displayName}' to '$clean'",
            isAppPrivate = entry.isAppPrivate,
            proposedNewName = clean,
            explicitHumanConfirmed = true
        )
        runBiometricAndExecute(activity, request) { req, auth, permit ->
            val res = operationManager.executeAuthorizedMutation(req, auth, permit)
            _lastOperationResult.value = res
            refreshPermissionsAndWorkspace()
            onStatusBanner(res.message)
        }
    }

    private fun runBiometricAndExecute(
        activity: FragmentActivity,
        request: FileOperationRequest,
        block: suspend (FileOperationRequest, HumanAuthorityRecord, BoundOperationPermit) -> Unit
    ) {
        authorizationManager.authenticateWithBiometricPrompt(
            activity = activity,
            request = request,
            allowDeviceCredentialFallback = _allowDeviceCredentialFallback.value
        ) { authority ->
            scope.launch {
                val permit = authorizationManager.bindAuthorityToRequest(authority, request)
                if (permit == null) {
                    auditLogger.recordEvent(
                        requestId = request.requestId,
                        authorityId = "",
                        resourceIdentifier = request.resourceUriString,
                        operation = request.operation,
                        scope = request.scope,
                        authorizationState = FileAuthorizationState.REFUSED,
                        androidGrantState = com.example.system.files.AndroidGrantState.UNKNOWN,
                        integrityState = com.example.system.files.IntegrityState.UNCHECKED,
                        executionResult = "AUTH_REFUSED",
                        errorCode = "ERR_BIOMETRIC_${authority.status.name}",
                        detail = authority.detail
                    )
                    firefly.reportWarning("Human Authority Denied", authority.detail)
                    onStatusBanner(authority.detail)
                    return@launch
                }
                block(request.copy(authorityId = authority.authorityId), authority, permit)
            }
        }
    }

    // ---- Local GGUF Model & Diagnostic Controls ----

    fun importGgufModel(uri: Uri, displayName: String) {
        scope.launch {
            _isBusy.value = true
            try {
                val res = modelManager.importModelFromUri(uri, displayName)
                res.onSuccess { entity ->
                    _memoryPreflight.value = modelLoader.runMemoryPreflight(entity.sizeBytes)
                    onStatusBanner("Imported & verified GGUF '${entity.modelName}' (${entity.quantization})")
                }.onFailure { err ->
                    onStatusBanner(err.localizedMessage ?: "Failed to import GGUF model")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun selectModel(modelId: String) {
        modelManager.selectModel(modelId)
    }

    fun verifyModel(modelId: String) {
        scope.launch {
            _isBusy.value = true
            try {
                val res = modelManager.verifyModel(modelId)
                res.onSuccess { entity ->
                    onStatusBanner("Verified ${entity.modelName} SHA-256 ${entity.sha256Hash.take(12)} OK")
                }.onFailure { err ->
                    onStatusBanner(err.localizedMessage ?: "Model verification failed")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun loadModel(modelId: String) {
        scope.launch {
            _isBusy.value = true
            try {
                val res = modelManager.loadModel(modelId)
                res.onSuccess { session ->
                    val suffix = if (com.example.localai.LlamaNativeBridge.isNativeLibraryBundled()) {
                        "Native runtime READY"
                    } else {
                        "Verified & staged (APK lacks native llama_swi .so; NDK required for GGUF weights)"
                    }
                    onStatusBanner("Model ${session.modelId}: $suffix")
                }.onFailure { err ->
                    onStatusBanner(err.localizedMessage ?: "Model load refused")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun unloadModel() {
        scope.launch {
            modelManager.unloadActiveModel()
            onStatusBanner("Local model unloaded cleanly.")
        }
    }

    fun deleteModel(modelId: String) {
        scope.launch {
            modelManager.deleteModel(modelId)
            onStatusBanner("Local GGUF model deleted from device.")
        }
    }

    fun runLocalEndpointDiagnostics(endpoint: String, modelId: String) {
        scope.launch {
            _isBusy.value = true
            try {
                val report = LocalAIConfiguration.runEndpointDiagnostics(endpoint, modelId)
                _endpointDiagnostic.value = report
                onStatusBanner(report.summary)
            } finally {
                _isBusy.value = false
            }
        }
    }
}
