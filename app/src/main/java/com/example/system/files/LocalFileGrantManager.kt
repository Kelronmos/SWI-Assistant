package com.example.system.files

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.local.LocalFileGrantEntity

/**
 * Manages Android SAF URI grants, persistable flags, startup reconciliation against
 * ContentResolver.persistedUriPermissions, scope confinement, and revocation.
 */
class LocalFileGrantManager(
    private val context: Context,
    private val permissionRepository: LocalFilePermissionRepository
) {
    companion object {
        const val DEFAULT_GRANT_LIFETIME_MS = 30L * 24L * 60L * 60L * 1000L

        fun decodeOperations(csv: String): Set<FileOperationType> =
            csv.split(',')
                .mapNotNull { token -> runCatching { FileOperationType.valueOf(token.trim()) }.getOrNull() }
                .toSet()

        fun encodeOperations(ops: Set<FileOperationType>): String =
            ops.joinToString(",") { it.name }
    }

    suspend fun registerSafGrant(
        uri: Uri,
        isTree: Boolean,
        displayName: String,
        authorityId: String,
        approvedScope: String,
        approvedOperations: Set<FileOperationType>,
        returnedIntentFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        expiryMs: Long = System.currentTimeMillis() + DEFAULT_GRANT_LIFETIME_MS
    ): LocalFileGrantEntity {
        val offeredRwMask = returnedIntentFlags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val hasPersistableFlag = (returnedIntentFlags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0
        val effectiveTakeMask = if (offeredRwMask != 0) offeredRwMask else Intent.FLAG_GRANT_READ_URI_PERMISSION

        var takenFlags = 0
        if (hasPersistableFlag || effectiveTakeMask != 0) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, effectiveTakeMask)
                takenFlags = effectiveTakeMask
            }.onFailure {
                if ((effectiveTakeMask and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0) {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                        takenFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                    }
                }
            }
        }

        val entity = LocalFileGrantEntity(
            uriString = uri.toString(),
            displayName = displayName.ifBlank { deriveDisplayName(uri) },
            grantType = if (isTree) "TREE" else "DOCUMENT",
            grantFlags = takenFlags,
            grantedTimestamp = System.currentTimeMillis(),
            authorityId = authorityId,
            approvedScope = approvedScope,
            approvedOperationsCsv = encodeOperations(approvedOperations),
            authorizationExpiryMs = expiryMs,
            revocationStatus = "ACTIVE"
        )
        permissionRepository.saveGrant(entity)
        return entity
    }

    suspend fun syncPersistedGrantsWithPlatform(nowMs: Long = System.currentTimeMillis()): List<LocalFileGrantEntity> {
        val platformPerms = runCatching { context.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        val platformByUri = platformPerms.associateBy { it.uri.toString() }
        val stored = permissionRepository.getAllGrantsOnce()
        val updated = mutableListOf<LocalFileGrantEntity>()

        for (grant in stored) {
            val platformPerm = platformByUri[grant.uriString]
            val platformHoldsRead = platformPerm?.isReadPermission == true
            val platformHoldsWrite = platformPerm?.isWritePermission == true
            val actualFlags = (if (platformHoldsRead) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                (if (platformHoldsWrite) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)

            val newStatus = when {
                grant.revocationStatus == "REVOKED" -> "REVOKED"
                !platformHoldsRead && !platformHoldsWrite -> "MISSING_PLATFORM_GRANT"
                grant.authorizationExpiryMs > 0L && nowMs >= grant.authorizationExpiryMs -> "EXPIRED"
                else -> "ACTIVE"
            }
            val synced = grant.copy(
                grantFlags = if (actualFlags != 0) actualFlags else grant.grantFlags,
                revocationStatus = newStatus
            )
            if (synced != grant) {
                permissionRepository.saveGrant(synced)
            }
            updated += synced
        }
        return updated
    }

    suspend fun verifyPlatformGrantState(
        uri: Uri,
        isAppPrivate: Boolean,
        scopeTreeUri: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<AndroidGrantState, LocalFileGrantEntity?> {
        if (isAppPrivate) {
            return AndroidGrantState.GRANTED_APP_PRIVATE to null
        }

        val uriStr = uri.toString()
        val matchingGrant = permissionRepository.getGrant(uriStr)
            ?: scopeTreeUri?.takeIf { it.isNotBlank() }?.let { permissionRepository.getGrant(it) }

        if (matchingGrant != null && matchingGrant.revocationStatus == "REVOKED") {
            return AndroidGrantState.REVOKED to matchingGrant
        }

        val platformPerms = runCatching { context.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        val checkUriStr = matchingGrant?.uriString ?: uriStr
        val held = platformPerms.firstOrNull { it.uri.toString() == checkUriStr }
        if (held != null) {
            val state = when {
                held.isReadPermission && held.isWritePermission -> AndroidGrantState.GRANTED_RW
                held.isReadPermission -> AndroidGrantState.GRANTED_READ_ONLY
                else -> AndroidGrantState.MISSING
            }
            return state to matchingGrant
        }

        val treeMatch = platformPerms.firstOrNull { perm ->
            val pUriStr = perm.uri.toString()
            isDocumentInsideTree(context.contentResolver, uri, perm.uri) ||
                (scopeTreeUri != null && pUriStr == scopeTreeUri)
        }
        if (treeMatch != null) {
            val storedTree = permissionRepository.getGrant(treeMatch.uri.toString())
            if (storedTree?.revocationStatus == "REVOKED") {
                return AndroidGrantState.REVOKED to storedTree
            }
            val state = when {
                treeMatch.isReadPermission && treeMatch.isWritePermission -> AndroidGrantState.GRANTED_RW
                treeMatch.isReadPermission -> AndroidGrantState.GRANTED_READ_ONLY
                else -> AndroidGrantState.MISSING
            }
            return state to (storedTree ?: matchingGrant)
        }

        if (matchingGrant != null && matchingGrant.revocationStatus == "ACTIVE" &&
            matchingGrant.authorizationExpiryMs > 0L && nowMs >= matchingGrant.authorizationExpiryMs
        ) {
            return AndroidGrantState.REVOKED to matchingGrant
        }
        return AndroidGrantState.MISSING to matchingGrant
    }

    suspend fun revokeGrant(uriString: String) {
        val uri = Uri.parse(uriString)
        val releaseFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.releasePersistableUriPermission(uri, releaseFlags)
        }
        permissionRepository.revokeGrant(uriString)
    }

    fun isDocumentInsideScope(targetUri: Uri, scopeUri: Uri): Boolean =
        isDocumentInsideTree(context.contentResolver, targetUri, scopeUri)

    fun isDocumentInsideTree(
        contentResolver: ContentResolver,
        targetUri: Uri,
        treeUri: Uri
    ): Boolean {
        if (targetUri == treeUri) return true
        if (targetUri.authority != treeUri.authority) return false
        return runCatching {
            val treeId = DocumentsContract.getTreeDocumentId(treeUri)
            val docId = if (DocumentsContract.isDocumentUri(context, targetUri)) {
                DocumentsContract.getDocumentId(targetUri)
            } else {
                DocumentsContract.getTreeDocumentId(targetUri)
            }
            docId == treeId || docId.startsWith("$treeId/") || docId.startsWith("$treeId:")
        }.getOrDefault(targetUri.toString().startsWith(treeUri.toString()))
    }

    fun deriveDisplayName(uri: Uri): String {
        val seg = uri.lastPathSegment.orEmpty()
        val afterColon = seg.substringAfterLast(':', seg)
        val clean = afterColon.substringAfterLast('/').trim()
        return clean.ifBlank { "Selected Resource" }
    }
}
