package com.example.system.files

import java.util.UUID

enum class FileOperationType {
    READ,
    CREATE,
    EDIT,
    REPLACE,
    DELETE,
    RENAME,
    LIST
}

enum class FileAuthorizationState {
    REQUESTED,
    AUTHENTICATED,
    SCOPE_DECLARED,
    PLATFORM_GRANT_VERIFIED,
    SWI_AUTHORIZED,
    EXECUTING,
    VERIFIED,
    COMPLETED,
    REFUSED,
    EXPIRED,
    REVOKED,
    UNKNOWN
}

enum class AndroidGrantState {
    GRANTED_RW,
    GRANTED_READ_ONLY,
    GRANTED_APP_PRIVATE,
    MISSING,
    REVOKED,
    UNKNOWN
}

enum class IntegrityState {
    UNCHECKED,
    VERIFIED,
    MODIFIED_EXTERNALLY,
    CORRUPTED_OR_MISMATCH,
    FAILED_WRITE,
    RECOVERY_PRESERVED,
    UNKNOWN
}

enum class BiometricAuthStatus {
    SUCCESS,
    CANCELLED,
    LOCKOUT,
    HARDWARE_UNAVAILABLE,
    NONE_ENROLLED,
    ERROR,
    FALLBACK_USED
}

enum class ConflictResolutionChoice {
    RELOAD_LATEST,
    OVERWRITE_AFTER_REAUTH,
    SAVE_AS_COPY,
    ABORT
}

data class HumanAuthorityRecord(
    val authorityId: String,
    val authMethod: String, // "BIOMETRIC_STRONG" | "DEVICE_CREDENTIAL" | "NONE"
    val authenticatedAtMs: Long,
    val hardwareBacked: Boolean,
    val status: BiometricAuthStatus,
    val detail: String = ""
)

data class FileOperationRequest(
    val requestId: String = UUID.randomUUID().toString(),
    val authorityId: String = "",
    val operation: FileOperationType,
    val resourceUriString: String,
    val resourceDisplayName: String,
    val scope: String, // tree URI string or "APP_PRIVATE" or single document URI
    val purpose: String,
    val expiryMs: Long = System.currentTimeMillis() + 5 * 60 * 1000L,
    val nonce: String = UUID.randomUUID().toString(),
    val expectedPreviousSha256: String? = null,
    val isAppPrivate: Boolean = false,
    val proposedNewName: String? = null,
    val proposedMimeType: String = "text/plain",
    val proposedContentBytes: ByteArray? = null,
    val explicitHumanConfirmed: Boolean = false
)

data class SafCapabilityFlags(
    val canRead: Boolean,
    val canWrite: Boolean,
    val supportsCreate: Boolean,
    val supportsDelete: Boolean,
    val supportsRename: Boolean,
    val supportsWrite: Boolean,
    val isDirectory: Boolean,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long
)

data class WorkspaceEntry(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val isDirectory: Boolean,
    val isAppPrivate: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val canWrite: Boolean,
    val canDelete: Boolean,
    val canRename: Boolean
)

data class OpenedDocumentContent(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val isAppPrivate: Boolean,
    val isEditableText: Boolean,
    val refusalReason: String? = null,
    val textContent: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val capabilities: SafCapabilityFlags
)

data class GovernanceDecision(
    val allowed: Boolean,
    val authorizationState: FileAuthorizationState,
    val androidGrantState: AndroidGrantState,
    val integrityState: IntegrityState,
    val reason: String,
    val errorCode: String = ""
)

data class LocalFileOperationResult(
    val success: Boolean,
    val requestId: String,
    val operation: FileOperationType,
    val resourceUriString: String,
    val authorizationState: FileAuthorizationState,
    val androidGrantState: AndroidGrantState,
    val integrityState: IntegrityState,
    val resultSha256: String = "",
    val backupCopyPath: String? = null,
    val conflictDetected: Boolean = false,
    val message: String,
    val errorCode: String = ""
)

data class FireflyStatusEvent(
    val severity: String, // "INFO" | "WARNING" | "ERROR" | "SUCCESS"
    val title: String,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object SupportedTextFormats {
    val editableExtensions: Set<String> = setOf(
        "kt", "java", "xml", "json", "yaml", "yml",
        "md", "txt", "py", "js", "ts", "gradle", "kts",
        "properties", "csv", "cp", "log", "html", "css"
    )

    private val binaryExtensions: Set<String> = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "pdf",
        "zip", "jar", "apk", "dex", "so", "gguf", "bin",
        "exe", "mp3", "mp4", "mkv", "wav", "o", "class"
    )

    fun evaluateTextEditability(displayName: String, mimeType: String, sampleBytes: ByteArray): Pair<Boolean, String?> {
        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (ext in binaryExtensions) {
            return false to "Unsupported binary format (.$ext) — editing as text is blocked to avoid file corruption."
        }
        if (sampleBytes.any { it == 0.toByte() }) {
            return false to "Binary NUL bytes detected in '$displayName'. Refusing silent binary-to-text conversion."
        }
        val knownText = ext in editableExtensions ||
            mimeType.startsWith("text/") ||
            mimeType == "application/json" ||
            mimeType == "application/xml" ||
            mimeType == "application/javascript" ||
            mimeType == "application/x-yaml"
        if (!knownText && ext.isNotEmpty() && sampleBytes.isNotEmpty()) {
            val nonPrintable = sampleBytes.count { byte ->
                val unsigned = byte.toInt() and 0xFF
                unsigned < 0x09 || (unsigned in 0x0E..0x1F)
            }
            if (nonPrintable > (sampleBytes.size / 10).coerceAtLeast(1)) {
                return false to "File '$displayName' appears non-textual or binary; refusing silent conversion."
            }
        }
        return true to null
    }
}
