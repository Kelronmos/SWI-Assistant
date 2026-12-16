package com.example.ui.screens

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.LocalFileAuditEntity
import com.example.data.local.LocalFileGrantEntity
import com.example.system.files.WorkspaceEntry
import com.example.ui.SwiCoreViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalWorkspaceScreen(
    viewModel: SwiCoreViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val controller = viewModel.workspaceController

    val grants by controller.grants.collectAsStateWithLifecycle()
    val audits by controller.fileAudits.collectAsStateWithLifecycle()
    val entries by controller.workspaceEntries.collectAsStateWithLifecycle()
    val openedDoc by controller.openedDocument.collectAsStateWithLifecycle()
    val editorText by controller.editorText.collectAsStateWithLifecycle()
    val hasUnsaved by controller.hasUnsavedChanges.collectAsStateWithLifecycle()
    val isAppPrivate by controller.isAppPrivateScope.collectAsStateWithLifecycle()
    val activeScopeUri by controller.activeScopeUri.collectAsStateWithLifecycle()
    val activeScopeLabel by controller.activeScopeLabel.collectAsStateWithLifecycle()
    val fireflyBanner by controller.fireflyBanner.collectAsStateWithLifecycle()
    val lastResult by controller.lastOperationResult.collectAsStateWithLifecycle()
    val conflictDialog by controller.conflictDialog.collectAsStateWithLifecycle()
    val biometricInfo by controller.biometricInfo.collectAsStateWithLifecycle()
    val allowFallback by controller.allowDeviceCredentialFallback.collectAsStateWithLifecycle()

    var showCreateDialog by remember { mutableStateOf(false) }
    var showAuditDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var deleteConfirmTarget by remember { mutableStateOf<WorkspaceEntry?>(null) }
    var pendingSafCreateContent by remember { mutableStateOf("") }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null && activity != null) {
            controller.registerSafFolderGrant(
                uri = uri,
                activity = activity,
                returnedFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
    }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && activity != null) {
            var name = "selected_file"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
            controller.registerSafSingleFileGrantAndOpen(uri, name, activity)
        }
    }

    val createSafFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null && activity != null) {
            var name = "new_document.txt"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
            controller.registerAndWriteCreatedSafDocument(
                uri = uri,
                displayName = name,
                content = pendingSafCreateContent,
                activity = activity
            )
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header Bar
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("workspace_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Local Workspace & File Governance", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Biometric Authority • JOE Policy • ALITA Integrity • SAF",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { showAuditDialog = true },
                    modifier = Modifier.testTag("view_file_audit_button")
                ) {
                    Text("Audits (${audits.size})")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // FIREFLY Live Status & Biometric Readiness
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = "Biometric Human Authority",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Human Authority & FIREFLY Status", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = biometricInfo.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Allow Device PIN/Pattern Fallback",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = allowFallback,
                                onCheckedChange = controller::setAllowDeviceCredentialFallback,
                                modifier = Modifier.testTag("biometric_fallback_switch")
                            )
                        }

                        fireflyBanner?.let { banner ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = when (banner.severity) {
                                    "ERROR" -> MaterialTheme.colorScheme.errorContainer
                                    "WARNING" -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.tertiaryContainer
                                }
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Text(
                                        text = "FIREFLY [${banner.severity}]: ${banner.title}",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Text(
                                        text = banner.detail,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        lastResult?.let { res ->
                            Text(
                                text = "Last Decision: ${res.operation.name} -> ${res.authorizationState.name} | Grant=${res.androidGrantState.name} | Integrity=${res.integrityState.name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }

            // SAF Actions Row
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Android Storage Access Framework (SAF)", style = MaterialTheme.typography.titleMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { openFolderLauncher.launch(null) },
                                modifier = Modifier.testTag("saf_select_folder_button")
                            ) {
                                Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Select Folder")
                            }
                            Button(
                                onClick = {
                                    openFileLauncher.launch(
                                        arrayOf(
                                            "text/plain",
                                            "application/json",
                                            "application/pdf",
                                            "application/zip",
                                            "application/octet-stream",
                                            "*/*"
                                        )
                                    )
                                },
                                modifier = Modifier.testTag("saf_select_file_button")
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Select File")
                            }
                            OutlinedButton(
                                onClick = { showCreateDialog = true },
                                modifier = Modifier.testTag("saf_create_file_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Create File")
                            }
                            OutlinedButton(
                                onClick = controller::refreshPermissionsAndWorkspace,
                                modifier = Modifier.testTag("saf_refresh_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Refresh")
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(
                                onClick = controller::switchToAppPrivateScope,
                                label = { Text("App-Private Workspace") },
                                modifier = Modifier.testTag("scope_app_private_chip")
                            )
                            Text(
                                text = "Active: $activeScopeLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                }
            }

            // Persisted Local File Permissions & Grants
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Persisted Local File Permissions (${grants.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (grants.isEmpty()) {
                            Text(
                                text = "No external SAF folder or document grants registered yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            grants.forEach { grant ->
                                GrantRowCard(
                                    grant = grant,
                                    isActive = !isAppPrivate && activeScopeUri == grant.uriString,
                                    onActivate = {
                                        if (grant.grantType == "TREE") {
                                            controller.switchToSafTreeScope(grant.uriString, grant.displayName)
                                        }
                                    },
                                    onRevoke = { controller.revokeGrant(grant.uriString) }
                                )
                            }
                        }
                    }
                }
            }

            // Workspace Directory Files
            item {
                Text(
                    text = "Files in $activeScopeLabel (${entries.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        text = "No files in this folder yet. Tap Create File to add a verified file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(entries, key = { it.uriString }) { entry ->
                    WorkspaceFileRow(
                        entry = entry,
                        onOpen = { activity?.let { controller.openWorkspaceEntry(entry, it) } },
                        onRename = {
                            renameTarget = entry
                            renameInput = entry.displayName
                        },
                        onDelete = { deleteConfirmTarget = entry }
                    )
                }
            }

            // Governed File Editor
            openedDoc?.let { doc ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(
                            1.dp,
                            if (hasUnsaved) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${doc.displayName}${if (hasUnsaved) " (UNSAVED)" else ""}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "SHA-256: ${doc.sha256.take(24)}... • ${doc.sizeBytes} B",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (!doc.isEditableText) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Warning, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = doc.refusalReason ?: "Unsupported binary file format",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            } else {
                                OutlinedTextField(
                                    value = editorText,
                                    onValueChange = controller::updateEditorText,
                                    label = { Text("Governed Editor (${doc.mimeType})") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("local_file_editor_input"),
                                    minLines = 6,
                                    maxLines = 14,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            activity?.let { controller.saveOpenedDocument(it, replaceMode = false) }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("save_file_biometric_button")
                                    ) {
                                        Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Authorize & Save")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            activity?.let { controller.saveOpenedDocument(it, replaceMode = true) }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("replace_file_biometric_button")
                                    ) {
                                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Replace")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Create File Dialog (App-Private or Active SAF Tree OR SAF CreateDocument picker)
    if (showCreateDialog) {
        var newFileName by remember { mutableStateOf("swi_note.txt") }
        var newFileContent by remember { mutableStateOf("// SWI Governed Local File\n") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Governed File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newFileName,
                        onValueChange = { newFileName = it },
                        label = { Text("Filename (e.g. notes.txt, config.json, main.kt)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newFileContent,
                        onValueChange = { newFileContent = it },
                        label = { Text("Initial Content") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showCreateDialog = false
                    activity?.let {
                        controller.createFileInActiveScope(it, newFileName, newFileContent)
                    }
                }) {
                    Text("Create in $activeScopeLabel")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        pendingSafCreateContent = newFileContent
                        showCreateDialog = false
                        createSafFileLauncher.launch(newFileName)
                    }) {
                        Text("Pick Location (SAF)")
                    }
                    TextButton(onClick = { showCreateDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    // Rename Dialog
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename ${target.displayName}") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("New Filename") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val name = renameInput
                    renameTarget = null
                    activity?.let { controller.renameEntry(it, target, name) }
                }) {
                    Text("Authorize & Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Confirmation Dialog
    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Confirm Delete") },
            text = { Text("Delete '${target.displayName}'? Fingerprint / human authorization and immutable audit logging are required.") },
            confirmButton = {
                Button(onClick = {
                    deleteConfirmTarget = null
                    activity?.let { controller.deleteEntry(it, target) }
                }) {
                    Text("Authorize Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Concurrent Modification Conflict Dialog
    conflictDialog?.let { conflict ->
        AlertDialog(
            onDismissRequest = controller::dismissConflictDialog,
            title = { Text("Concurrent Modification Detected") },
            text = {
                Text("ALITA detected that '${conflict.displayName}' changed on disk since you opened it. Choose how to proceed safely:")
            },
            confirmButton = {
                Button(onClick = {
                    activity?.let { controller.reloadConflictedDocument(it) }
                }) {
                    Text("Reload Latest")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        controller.dismissConflictDialog()
                        activity?.let { controller.saveOpenedDocument(it, replaceMode = true, ignoreConflict = true) }
                    }) {
                        Text("Overwrite")
                    }
                    TextButton(onClick = controller::dismissConflictDialog) {
                        Text("Abort")
                    }
                }
            }
        )
    }

    // Immutable 12-Field File Audit Log Dialog
    if (showAuditDialog) {
        AlertDialog(
            onDismissRequest = { showAuditDialog = false },
            title = { Text("Immutable Local File Audit Log (${audits.size})") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(audits.take(30), key = { it.eventId }) { a ->
                        FileAuditCard(a)
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showAuditDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun GrantRowCard(
    grant: LocalFileGrantEntity,
    isActive: Boolean,
    onActivate: () -> Unit,
    onRevoke: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isRevoked = grant.revocationStatus != "ACTIVE"
            val isTree = grant.grantType == "TREE"
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${grant.displayName} • ${grant.revocationStatus}",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isRevoked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Authority=${grant.authorityId.take(12)} • Ops=${grant.approvedOperationsCsv}",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isTree && !isRevoked) {
                IconButton(onClick = onActivate) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "Open folder workspace", tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (!isRevoked) {
                IconButton(onClick = onRevoke) {
                    Icon(Icons.Default.LinkOff, contentDescription = "Revoke grant", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun WorkspaceFileRow(
    entry: WorkspaceEntry,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (entry.isDirectory) Icons.Default.FolderOpen else Icons.Default.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${entry.sizeBytes} B • ${if (entry.isAppPrivate) "App-Private" else "SAF"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onOpen) {
                Icon(Icons.Default.Save, contentDescription = "Open document", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Default.DriveFileRenameOutline, contentDescription = "Rename file")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete file", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun FileAuditCard(audit: LocalFileAuditEntity) {
    val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(audit.timestamp))
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${audit.operation} • ${audit.executionResult}", style = MaterialTheme.typography.labelMedium)
                Text(time, style = MaterialTheme.typography.labelSmall)
            }
            Text(
                text = "Auth=${audit.authorizationState} | Grant=${audit.androidGrantState} | Integrity=${audit.integrityState}",
                style = MaterialTheme.typography.labelSmall
            )
            if (audit.providerResponse.isNotBlank()) {
                Text(audit.providerResponse, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
