package com.example.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class SwiFolderPurpose(val id: String, val label: String) {
    MEMORY("MEMORY", "Memory"),
    WORKFLOW("WORKFLOW", "Workflow"),
    BOTH("BOTH", "Memory + Workflow");

    companion object {
        fun fromId(id: String): SwiFolderPurpose =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BOTH
    }
}

data class SwiFolderBinding(
    val uriString: String,
    val displayName: String,
    val purpose: SwiFolderPurpose = SwiFolderPurpose.BOTH,
    val fileCount: Int = 0,
    val summaryPreview: String = "",
    val lastSyncedAtMs: Long = System.currentTimeMillis()
)

data class SwiWorkflowItem(
    val folderName: String,
    val fileName: String,
    val title: String,
    val instruction: String
)

data class FolderScanResult(
    val fileCount: Int,
    val memoryFacts: List<String>,
    val workflows: List<SwiWorkflowItem>,
    val summaryPreview: String
)

data class AuthorizedExternalApp(
    val packageName: String,
    val displayName: String,
    val taskNote: String = "Launch, draft text, share & search",
    val authorizedByUser: Boolean = true,
    val addedAtMs: Long = System.currentTimeMillis()
)

object FolderWorkflowManager {

    private val readableExtensions = setOf("txt", "md", "json", "cp", "yaml", "yml", "csv", "log", "prompt")

    fun parseFoldersJson(jsonStr: String): List<SwiFolderBinding> {
        if (jsonStr.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val uri = obj.optString("uriString").trim()
                if (uri.isEmpty()) return@mapNotNull null
                SwiFolderBinding(
                    uriString = uri,
                    displayName = obj.optString("displayName", "Selected Folder"),
                    purpose = SwiFolderPurpose.fromId(obj.optString("purpose", "BOTH")),
                    fileCount = obj.optInt("fileCount", 0),
                    summaryPreview = obj.optString("summaryPreview", ""),
                    lastSyncedAtMs = obj.optLong("lastSyncedAtMs", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun serializeFoldersJson(list: List<SwiFolderBinding>): String {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(
                JSONObject()
                    .put("uriString", f.uriString)
                    .put("displayName", f.displayName)
                    .put("purpose", f.purpose.id)
                    .put("fileCount", f.fileCount)
                    .put("summaryPreview", f.summaryPreview)
                    .put("lastSyncedAtMs", f.lastSyncedAtMs)
            )
        }
        return arr.toString()
    }

    fun parseWorkflowsJson(jsonStr: String): List<SwiWorkflowItem> {
        if (jsonStr.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val title = obj.optString("title").trim()
                val instruction = obj.optString("instruction").trim()
                if (title.isEmpty() || instruction.isEmpty()) return@mapNotNull null
                SwiWorkflowItem(
                    folderName = obj.optString("folderName", "Folder"),
                    fileName = obj.optString("fileName", "workflow.txt"),
                    title = title,
                    instruction = instruction
                )
            }
        }.getOrDefault(emptyList())
    }

    fun serializeWorkflowsJson(list: List<SwiWorkflowItem>): String {
        val arr = JSONArray()
        list.forEach { w ->
            arr.put(
                JSONObject()
                    .put("folderName", w.folderName)
                    .put("fileName", w.fileName)
                    .put("title", w.title)
                    .put("instruction", w.instruction)
            )
        }
        return arr.toString()
    }

    fun parseAuthorizedAppsJson(jsonStr: String): List<AuthorizedExternalApp> {
        if (jsonStr.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val pkg = obj.optString("packageName").trim()
                if (pkg.isEmpty()) return@mapNotNull null
                AuthorizedExternalApp(
                    packageName = pkg,
                    displayName = obj.optString("displayName", pkg),
                    taskNote = obj.optString("taskNote", "Launch, draft text, share & search"),
                    authorizedByUser = obj.optBoolean("authorizedByUser", true),
                    addedAtMs = obj.optLong("addedAtMs", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    fun serializeAuthorizedAppsJson(list: List<AuthorizedExternalApp>): String {
        val arr = JSONArray()
        list.forEach { app ->
            arr.put(
                JSONObject()
                    .put("packageName", app.packageName)
                    .put("displayName", app.displayName)
                    .put("taskNote", app.taskNote)
                    .put("authorizedByUser", app.authorizedByUser)
                    .put("addedAtMs", app.addedAtMs)
            )
        }
        return arr.toString()
    }

    fun deriveFolderDisplayName(uri: Uri): String {
        val last = uri.lastPathSegment.orEmpty()
        val afterColon = last.substringAfterLast(':', last)
        val clean = afterColon.substringAfterLast('/').trim()
        return clean.ifBlank { "SWI Folder" }
    }

    suspend fun scanSafFolder(
        context: Context,
        binding: SwiFolderBinding
    ): FolderScanResult = withContext(Dispatchers.IO) {
        val treeUri = Uri.parse(binding.uriString)
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }

        val memoryFacts = mutableListOf<String>()
        val workflows = mutableListOf<SwiWorkflowItem>()
        val fileNames = mutableListOf<String>()
        var totalFiles = 0

        runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext() && totalFiles < 30) {
                    val childId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: "file"
                    val mime = cursor.getString(mimeIdx).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    totalFiles++
                    fileNames += name

                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext in readableExtensions || mime.startsWith("text/")) {
                        val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val text = readSmallTextFile(context, fileUri)
                        if (text.isNotBlank()) {
                            if (binding.purpose == SwiFolderPurpose.MEMORY || binding.purpose == SwiFolderPurpose.BOTH) {
                                extractMemoryFacts(binding.displayName, name, text, memoryFacts)
                            }
                            if (binding.purpose == SwiFolderPurpose.WORKFLOW || binding.purpose == SwiFolderPurpose.BOTH) {
                                extractWorkflow(binding.displayName, name, text)?.let { workflows += it }
                            }
                        }
                    }
                }
            }
        }

        if (memoryFacts.isEmpty() && fileNames.isNotEmpty() &&
            (binding.purpose == SwiFolderPurpose.MEMORY || binding.purpose == SwiFolderPurpose.BOTH)
        ) {
            memoryFacts += "Folder '${binding.displayName}' linked (${fileNames.size} files: ${fileNames.take(5).joinToString(", ")})"
        }

        if (workflows.isEmpty() &&
            (binding.purpose == SwiFolderPurpose.WORKFLOW || binding.purpose == SwiFolderPurpose.BOTH)
        ) {
            workflows += SwiWorkflowItem(
                folderName = binding.displayName,
                fileName = fileNames.firstOrNull() ?: "folder_summary",
                title = "Run ${binding.displayName} Workflow",
                instruction = "Review files in folder '${binding.displayName}' (${fileNames.take(5).joinToString(", ").ifBlank { "ready" }}) and guide me through the workflow steps."
            )
        }

        val preview = if (fileNames.isEmpty()) {
            "Linked • Ready for memories & workflows"
        } else {
            "$totalFiles files (${fileNames.take(3).joinToString(", ")})"
        }

        FolderScanResult(
            fileCount = totalFiles,
            memoryFacts = memoryFacts.distinct().take(12),
            workflows = workflows.take(8),
            summaryPreview = preview
        )
    }

    private fun readSmallTextFile(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(16 * 1024)
                val read = input.read(buf)
                if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    private fun extractMemoryFacts(
        folderName: String,
        fileName: String,
        rawText: String,
        out: MutableList<String>
    ) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        if (fileName.endsWith(".json", ignoreCase = true) || fileName.endsWith(".cp", ignoreCase = true)) {
            runCatching {
                val obj = JSONObject(trimmed)
                val arr = obj.optJSONArray("memories")
                if (arr != null) {
                    for (i in 0 until minOf(arr.length(), 8)) {
                        val entry = arr.opt(i)
                        val fact = when (entry) {
                            is String -> entry
                            is JSONObject -> entry.optString("fact", entry.optString("text", ""))
                            else -> ""
                        }.trim()
                        if (fact.isNotBlank()) out += fact
                    }
                    return
                }
            }
        }
        val lines = trimmed.lines()
            .map { it.trim().removePrefix("- ").removePrefix("* ").trim() }
            .filter { it.length >= 6 && !it.startsWith("{") && !it.startsWith("[") }
        if (lines.isNotEmpty()) {
            val snippet = lines.take(3).joinToString(" | ").take(240)
            out += "[$folderName/$fileName] $snippet"
        }
    }

    private fun extractWorkflow(
        folderName: String,
        fileName: String,
        rawText: String
    ): SwiWorkflowItem? {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return null
        val baseTitle = fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ')
            .replaceFirstChar { it.uppercaseChar() }
        val stepsPreview = lines.take(4).joinToString(" -> ").take(220)
        return SwiWorkflowItem(
            folderName = folderName,
            fileName = fileName,
            title = baseTitle.ifBlank { "Workflow $fileName" },
            instruction = "Follow workflow '$baseTitle' from folder '$folderName': $stepsPreview"
        )
    }
}
