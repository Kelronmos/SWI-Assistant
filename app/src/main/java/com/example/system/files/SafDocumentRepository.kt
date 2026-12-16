package com.example.system.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Manages SHA-256 checksums, pre/post-write integrity verification, concurrent modification
 * conflict detection, and local recovery backup copies before destructive replacements.
 */
class LocalFileIntegrityManager(
    private val context: Context
) {
    private val recoveryDir: File
        get() = File(context.filesDir, "file_recovery").apply { mkdirs() }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    suspend fun computeUriSha256(uri: Uri): Result<Pair<String, Long>> = withContext(Dispatchers.IO) {
        runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                    totalBytes += read
                }
            } ?: error("Unable to open input stream for integrity check.")
            digest.digest().joinToString("") { "%02x".format(it) } to totalBytes
        }
    }

    suspend fun computeFileSha256(file: File): Result<Pair<String, Long>> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) error("File does not exist: ${file.name}")
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                    totalBytes += read
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) } to totalBytes
        }
    }

    suspend fun detectConcurrentModification(
        uri: Uri,
        isAppPrivate: Boolean,
        expectedPreviousSha256: String?
    ): Boolean {
        if (expectedPreviousSha256.isNullOrBlank()) return false
        val currentHash = if (isAppPrivate) {
            val file = uri.path?.let { File(it) } ?: return false
            if (!file.exists()) return true
            computeFileSha256(file).getOrNull()?.first
        } else {
            computeUriSha256(uri).getOrNull()?.first
        }
        return currentHash != null && currentHash != expectedPreviousSha256
    }

    suspend fun verifyPostWriteIntegrity(
        uri: Uri,
        isAppPrivate: Boolean,
        expectedWrittenBytes: ByteArray
    ): Pair<IntegrityState, String> {
        val expectedHash = sha256(expectedWrittenBytes)
        val actualHash = if (isAppPrivate) {
            val file = uri.path?.let { File(it) } ?: return IntegrityState.UNKNOWN to ""
            computeFileSha256(file).getOrNull()?.first
        } else {
            computeUriSha256(uri).getOrNull()?.first
        }
        return when {
            actualHash == null -> IntegrityState.UNKNOWN to ""
            actualHash == expectedHash -> IntegrityState.VERIFIED to actualHash
            else -> IntegrityState.CORRUPTED_OR_MISMATCH to actualHash
        }
    }

    suspend fun preserveRecoverySnapshot(
        displayName: String,
        originalBytes: ByteArray
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val backupFile = File(recoveryDir, "${System.currentTimeMillis()}_${safeName}.bak")
            backupFile.writeBytes(originalBytes)
            backupFile.absolutePath
        }.getOrNull()
    }
}

/**
 * Executes Android SAF DocumentFile / ContentResolver and App-Private local storage operations
 * without requiring root or MANAGE_EXTERNAL_STORAGE.
 */
class SafDocumentRepository(
    private val context: Context
) {
    val appPrivateWorkspaceDir: File
        get() = File(context.filesDir, "swi_workspace").apply { mkdirs() }

    suspend fun listAppPrivateEntries(): List<WorkspaceEntry> = withContext(Dispatchers.IO) {
        val files = appPrivateWorkspaceDir.listFiles().orEmpty().sortedBy { it.name.lowercase() }
        files.map { file ->
            WorkspaceEntry(
                uriString = Uri.fromFile(file).toString(),
                displayName = file.name,
                mimeType = guessMimeFromName(file.name, file.isDirectory),
                isDirectory = file.isDirectory,
                isAppPrivate = true,
                sizeBytes = file.length(),
                lastModifiedMs = file.lastModified(),
                canWrite = file.canWrite(),
                canDelete = true,
                canRename = true
            )
        }
    }

    suspend fun listTreeChildren(treeUri: Uri): Result<List<WorkspaceEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val entries = mutableListOf<WorkspaceEntry>()
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_FLAGS
            )
            var queriedViaContract = false
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    queriedViaContract = true
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                    while (cursor.moveToNext()) {
                        val childId = if (idIdx >= 0) cursor.getString(idIdx) else null
                        if (childId.isNullOrBlank()) continue
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "file" else "file"
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "application/octet-stream" else "application/octet-stream"
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) cursor.getInt(flagsIdx) else 0
                        entries += WorkspaceEntry(
                            uriString = childUri.toString(),
                            displayName = name,
                            mimeType = mime,
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                            isAppPrivate = false,
                            sizeBytes = size,
                            lastModifiedMs = mod,
                            canWrite = (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0,
                            canDelete = (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0,
                            canRename = (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0
                        )
                    }
                }
            }

            if (!queriedViaContract) {
                val docTree = DocumentFile.fromTreeUri(context, treeUri)
                    ?: error("Unable to open DocumentFile tree for $treeUri")
                docTree.listFiles().forEach { child ->
                    val name = child.name ?: "item"
                    entries += WorkspaceEntry(
                        uriString = child.uri.toString(),
                        displayName = name,
                        mimeType = child.type ?: guessMimeFromName(name, child.isDirectory),
                        isDirectory = child.isDirectory,
                        isAppPrivate = false,
                        sizeBytes = child.length(),
                        lastModifiedMs = child.lastModified(),
                        canWrite = child.canWrite(),
                        canDelete = child.canWrite(),
                        canRename = child.canWrite()
                    )
                }
            }
            entries.sortedWith(compareByDescending<WorkspaceEntry> { it.isDirectory }.thenBy { it.displayName.lowercase() })
        }
    }

    suspend fun inspectCapabilities(uri: Uri, isAppPrivate: Boolean): SafCapabilityFlags = withContext(Dispatchers.IO) {
        if (isAppPrivate) {
            val file = uri.path?.let { File(it) }
            val exists = file?.exists() == true
            val name = file?.name ?: "file"
            return@withContext SafCapabilityFlags(
                canRead = exists && file?.canRead() == true,
                canWrite = file?.canWrite() ?: true,
                supportsCreate = file?.isDirectory == true,
                supportsDelete = exists,
                supportsRename = exists,
                supportsWrite = file?.canWrite() ?: true,
                isDirectory = file?.isDirectory == true,
                mimeType = guessMimeFromName(name, file?.isDirectory == true),
                sizeBytes = file?.length() ?: 0L,
                lastModifiedMs = file?.lastModified() ?: 0L
            )
        }

        var displayName = uri.lastPathSegment ?: "document"
        var mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "application/octet-stream"
        var size = 0L
        var lastMod = 0L
        var flags = 0
        var queried = false

        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    queried = true
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { idx ->
                        displayName = c.getString(idx) ?: displayName
                    }
                    c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE).takeIf { it >= 0 }?.let { idx ->
                        mime = c.getString(idx) ?: mime
                    }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { idx ->
                        size = c.getLong(idx)
                    }
                    c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 && !c.isNull(it) }?.let { idx ->
                        lastMod = c.getLong(idx)
                    }
                    c.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS).takeIf { it >= 0 && !c.isNull(it) }?.let { idx ->
                        flags = c.getInt(idx)
                    }
                }
            }
        }

        val docFile = runCatching { DocumentFile.fromSingleUri(context, uri) }.getOrNull()
        val canReadStream = runCatching {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        }.getOrDefault(false)
        val docCanWrite = docFile?.canWrite() ?: false

        val supportsWrite = (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0 || docCanWrite
        val supportsDelete = (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0 || docCanWrite
        val supportsRename = (flags and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0 || docCanWrite
        val supportsCreate = (flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0 ||
            mime == DocumentsContract.Document.MIME_TYPE_DIR

        SafCapabilityFlags(
            canRead = queried || canReadStream || docFile?.canRead() == true,
            canWrite = supportsWrite,
            supportsCreate = supportsCreate,
            supportsDelete = supportsDelete,
            supportsRename = supportsRename,
            supportsWrite = supportsWrite,
            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR || docFile?.isDirectory == true,
            mimeType = mime,
            sizeBytes = if (size > 0L) size else (docFile?.length() ?: 0L),
            lastModifiedMs = if (lastMod > 0L) lastMod else (docFile?.lastModified() ?: 0L)
        )
    }

    suspend fun readBytes(uri: Uri, isAppPrivate: Boolean, maxBytes: Int = 8 * 1024 * 1024): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (isAppPrivate) {
                    val file = uri.path?.let { File(it) } ?: error("Invalid app-private file URI")
                    if (!file.exists()) error("App-private file not found: ${file.name}")
                    if (file.length() > maxBytes) error("File exceeds ${maxBytes / (1024 * 1024)} MB safe editor limit")
                    return@runCatching file.readBytes()
                }
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) error("File exceeds ${maxBytes / (1024 * 1024)} MB safe streaming cap")
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                } ?: error("Document provider refused input stream for $uri")
            }
        }

    suspend fun createDocument(
        parentUri: Uri?,
        isAppPrivate: Boolean,
        fileName: String,
        mimeType: String,
        initialBytes: ByteArray
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeFilename(fileName)
            if (isAppPrivate) {
                val target = resolveConfinedAppPrivateFile(safeName)
                target.writeBytes(initialBytes)
                return@runCatching Uri.fromFile(target)
            }
            val tree = parentUri ?: error("Destination folder URI is required for SAF file creation.")
            val createdUri = DocumentsContract.createDocument(
                context.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                mimeType.ifBlank { guessMimeFromName(safeName, false) },
                safeName
            ) ?: DocumentFile.fromTreeUri(context, tree)
                ?.createFile(mimeType.ifBlank { guessMimeFromName(safeName, false) }, safeName)
                ?.uri
                ?: error("Provider refused to create document '$safeName'")

            writeBytesInternal(createdUri, false, initialBytes)
            createdUri
        }
    }

    suspend fun writeBytes(uri: Uri, isAppPrivate: Boolean, bytes: ByteArray): Result<Long> =
        withContext(Dispatchers.IO) {
            runCatching { writeBytesInternal(uri, isAppPrivate, bytes) }
        }

    private fun writeBytesInternal(uri: Uri, isAppPrivate: Boolean, bytes: ByteArray): Long {
        if (isAppPrivate) {
            val file = uri.path?.let { File(it) } ?: error("Invalid app-private URI")
            val canonicalTarget = file.canonicalFile
            val canonicalRoot = appPrivateWorkspaceDir.canonicalFile
            require(canonicalTarget.path.startsWith(canonicalRoot.path + File.separator)) {
                "Path traversal refused outside SWI private workspace"
            }
            canonicalTarget.parentFile?.mkdirs()
            canonicalTarget.outputStream().use { out ->
                out.write(bytes)
                out.flush()
            }
            return bytes.size.toLong()
        }
        // Try "wt" (truncate) first, then fallback to "w" if provider does not support "wt"
        val stream = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: error("Provider refused writable OutputStream for $uri")
        stream.use { out ->
            out.write(bytes)
            out.flush()
        }
        return bytes.size.toLong()
    }

    suspend fun deleteDocument(uri: Uri, isAppPrivate: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (isAppPrivate) {
                val file = uri.path?.let { File(it) } ?: error("Invalid app-private URI")
                if (!file.exists()) error("File already missing")
                check(file.delete()) { "Operating system refused to delete ${file.name}" }
                return@runCatching true
            }
            val deletedByContract = runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }.getOrDefault(false)
            if (deletedByContract) return@runCatching true
            val deletedByDocFile = DocumentFile.fromSingleUri(context, uri)?.delete() ?: false
            check(deletedByDocFile) { "Document provider refused DELETE operation for $uri" }
            true
        }
    }

    suspend fun renameDocument(uri: Uri, isAppPrivate: Boolean, newName: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanNewName = sanitizeFilename(newName)
                if (isAppPrivate) {
                    val file = uri.path?.let { File(it) } ?: error("Invalid app-private URI")
                    val target = resolveConfinedAppPrivateFile(cleanNewName)
                    check(!target.exists()) { "Destination '$cleanNewName' already exists" }
                    check(file.renameTo(target)) { "Failed to rename '${file.name}' to '$cleanNewName'" }
                    return@runCatching Uri.fromFile(target)
                }
                val renamedContract = runCatching {
                    DocumentsContract.renameDocument(context.contentResolver, uri, cleanNewName)
                }.getOrNull()
                if (renamedContract != null) return@runCatching renamedContract

                val docFile = DocumentFile.fromSingleUri(context, uri)
                    ?: error("Document provider refused RENAME handle")
                check(docFile.renameTo(cleanNewName)) { "Document provider refused RENAME to '$cleanNewName'" }
                docFile.uri
            }
        }

    fun resolveConfinedAppPrivateFile(name: String): File {
        val safe = sanitizeFilename(name)
        val candidate = File(appPrivateWorkspaceDir, safe).canonicalFile
        val root = appPrivateWorkspaceDir.canonicalFile
        require(candidate.path.startsWith(root.path + File.separator)) {
            "Path traversal outside SWI private workspace rejected"
        }
        return candidate
    }

    fun sanitizeFilename(raw: String): String {
        val stripped = raw.trim().replace('/', '_').replace('\\', '_').replace("..", "_")
        require(stripped.isNotBlank()) { "Filename cannot be blank" }
        return stripped
    }

    fun guessMimeFromName(name: String, isDir: Boolean): String {
        if (isDir) return DocumentsContract.Document.MIME_TYPE_DIR
        return when (name.substringAfterLast('.', "").lowercase()) {
            "json", "cp" -> "application/json"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "xml" -> "text/xml"
            "md" -> "text/markdown"
            "csv" -> "text/csv"
            "html" -> "text/html"
            "kt", "java", "py", "js", "ts", "yaml", "yml", "txt", "log", "properties", "gradle", "kts" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
