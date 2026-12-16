package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.system.AuthorizedExternalApp
import com.example.system.DeviceControlManager
import com.example.system.SwiFolderBinding
import com.example.system.SwiFolderPurpose
import com.example.system.ZipMergeReport
import com.example.ui.SwiComponentState
import com.example.ui.SwiCoreViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: SwiCoreViewModel,
    onBack: () -> Unit,
    onOpenWorkspace: () -> Unit = {},
    onOpenLocalModels: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val components by viewModel.components.collectAsStateWithLifecycle()
    val lastMerge by viewModel.lastZipMergeReport.collectAsStateWithLifecycle()
    val isMergeBusy by viewModel.isMergeBusy.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedLauncherApps.collectAsStateWithLifecycle()

    var joeDirective by remember(prefs.joeDirectiveOverride) { mutableStateOf(prefs.joeDirectiveOverride) }
    var alitaDirective by remember(prefs.alitaDirectiveOverride) { mutableStateOf(prefs.alitaDirectiveOverride) }
    var geminiModel by remember(prefs.geminiModelId) { mutableStateOf(prefs.geminiModelId) }
    var openaiModel by remember(prefs.openaiModelId) { mutableStateOf(prefs.openaiModelId) }
    var grokModel by remember(prefs.grokModelId) { mutableStateOf(prefs.grokModelId) }
    var claudeModel by remember(prefs.claudeModelId) { mutableStateOf(prefs.claudeModelId) }
    var localLlamaEndpoint by remember(prefs.localLlamaEndpoint) { mutableStateOf(prefs.localLlamaEndpoint) }
    var localLlamaModel by remember(prefs.localLlamaModelId) { mutableStateOf(prefs.localLlamaModelId) }
    var gitRepoSlug by remember(prefs.gitRepoSlug) { mutableStateOf(prefs.gitRepoSlug) }

    var selectedFolderPurpose by remember { mutableStateOf(SwiFolderPurpose.BOTH) }
    var showAppPickerDialog by remember { mutableStateOf(false) }
    var showManualAppDialog by remember { mutableStateOf(false) }

    val requiredRuntimePermissions = remember {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    val assistantRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val held = result.resultCode == Activity.RESULT_OK || DeviceControlManager.isDefaultAssistantHeld(context)
        viewModel.recordAssistantPermitResult(held)
    }

    val addFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.addSwiFolder(uri, selectedFolderPurpose)
        }
    }

    LaunchedEffect(prefs) {
        joeDirective = prefs.joeDirectiveOverride
        alitaDirective = prefs.alitaDirectiveOverride
        geminiModel = prefs.geminiModelId
        openaiModel = prefs.openaiModelId
        grokModel = prefs.grokModelId
        claudeModel = prefs.claudeModelId
        localLlamaEndpoint = prefs.localLlamaEndpoint
        localLlamaModel = prefs.localLlamaModelId
        gitRepoSlug = prefs.gitRepoSlug
    }

    val uploadPackageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName = "uploaded_cp_package"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    displayName = cursor.getString(idx) ?: displayName
                }
            }
            viewModel.importAndMergePackage(uri, displayName)
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportMergedZipArchive(uri)
        }
    }

    val exportWebZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportPublicHtmlArchive(uri)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Top Header Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("settings_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to previous screen"
                    )
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SWI Settings & Package Merge",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Control Package (CP), ZIP merge, & component rebuild",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 0A. SWI Memory & Workflow Folders
            item {
                val folders = prefs.swiFolders
                val workflows = prefs.swiWorkflows
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "SWI Memory & Workflow Folders",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Text(
                            text = "Link device folders so Joe & Alita can read your notes, knowledge files, and workflow steps directly in conversation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(SwiFolderPurpose.entries) { purpose ->
                                FilterChip(
                                    selected = selectedFolderPurpose == purpose,
                                    onClick = { selectedFolderPurpose = purpose },
                                    label = { Text(purpose.label) },
                                    modifier = Modifier.testTag("folder_purpose_${purpose.id}")
                                )
                            }
                        }

                        Button(
                            onClick = { addFolderLauncher.launch(null) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_swi_folder_button")
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Add Folder for ${selectedFolderPurpose.label}")
                        }

                        if (folders.isEmpty()) {
                            Text(
                                text = "No folders linked yet. Tap 'Add Folder' to pick a folder from your phone.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            folders.forEach { folder ->
                                LinkedFolderRow(
                                    folder = folder,
                                    onRescan = { viewModel.rescanSwiFolder(folder.uriString) },
                                    onRemove = { viewModel.removeSwiFolder(folder.uriString) }
                                )
                            }
                        }

                        if (workflows.isNotEmpty()) {
                            Text(
                                text = "Indexed Workflows (${workflows.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            workflows.take(5).forEach { wf ->
                                Text(
                                    text = "• ${wf.title} (${wf.folderName}/${wf.fileName})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 0B. Authorized Other Apps & Full Device Task Permission
            item {
                val authorizedApps = prefs.authorizedApps
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AdminPanelSettings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Device Access & Authorized Apps",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Text(
                            text = "Add other installed apps here and grant SWI device access to operate tasks on them. Every requested app task still shows clickable options and asks a human to Allow or Deny.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Full Cross-App Task Access",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Allow SWI to launch, draft text, and trigger tasks on added apps (after human confirmation)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = prefs.fullCrossAppAccessEnabled,
                                onCheckedChange = viewModel::setFullCrossAppAccess,
                                modifier = Modifier.testTag("full_cross_app_access_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    viewModel.refreshInstalledApps()
                                    showAppPickerDialog = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_installed_app_button")
                            ) {
                                Icon(Icons.Default.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Installed App")
                            }
                            OutlinedButton(
                                onClick = { showManualAppDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_manual_app_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("By Package")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { permLauncher.launch(requiredRuntimePermissions) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_grant_runtime_button")
                            ) {
                                Text("Runtime Perms")
                            }
                            OutlinedButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        val rm = context.getSystemService(RoleManager::class.java)
                                        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                                            !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                                        ) {
                                            assistantRoleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                                            return@OutlinedButton
                                        }
                                    }
                                    DeviceControlManager.openAssistantSettings(context)
                                    viewModel.recordAssistantPermitResult(DeviceControlManager.isDefaultAssistantHeld(context))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_grant_assistant_button")
                            ) {
                                Text("Assistant Permit")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { DeviceControlManager.openSystemSettingsSection(context, "USAGE") },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Usage Access")
                            }
                            OutlinedButton(
                                onClick = { DeviceControlManager.openSystemSettingsSection(context, "APP") },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("App Permissions")
                            }
                        }

                        if (authorizedApps.isEmpty()) {
                            Text(
                                text = "No external apps added yet. Tap 'Add Installed App' to authorize apps like WhatsApp, Gmail, Chrome, or Notes.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            authorizedApps.forEach { app ->
                                AuthorizedAppRow(
                                    app = app,
                                    onToggle = { enabled -> viewModel.toggleAuthorizedApp(app.packageName, enabled) },
                                    onRemove = { viewModel.removeAuthorizedApp(app.packageName) }
                                )
                            }
                        }
                    }
                }
            }

            // 0. 3-Month Trial & Token Expiry + Kelronmos Git Discipline
            item {
                val expired = prefs.isTokenExpired()
                val daysLeft = prefs.daysRemaining()
                val expiryText = if (prefs.tokenExpiresAtMs > 0L) {
                    SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(prefs.tokenExpiresAtMs))
                } else {
                    "90 days from activation"
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        1.dp,
                        if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "3-Month Trial & Token Window",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (expired) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.tertiaryContainer
                                }
                            ) {
                                Text(
                                    text = if (expired) "EXPIRED" else "$daysLeft / 90 DAYS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (expired) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.tertiary
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = if (expired) {
                                "Your 3-month token access window expired on $expiryText. Renew GitHub & Hostinger tokens in AI Studio Secrets, then reset the window."
                            } else {
                                "3-month free trial active ($daysLeft days remaining, expires $expiryText). External GitHub & Hostinger operations are gated by this token expiry window."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        LinearProgressIndicator(
                            progress = { (daysLeft / 90f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = gitRepoSlug,
                            onValueChange = { gitRepoSlug = it },
                            label = { Text("Git Discipline Repository (Kelronmos)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("git_repo_slug_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.saveGitRepoSlug(gitRepoSlug) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save Git Target")
                            }
                            Button(
                                onClick = viewModel::renewTokenAccessWindow,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("renew_token_window_button")
                            ) {
                                Text("Renew 90-Day Window")
                            }
                        }
                    }
                }
            }

            // 1. CP Upload & ZIP Merge Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Archive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "CP Upload & ZIP Update Merge",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Text(
                            text = "Upload a Control Package (.cp, .json, or .zip) to merge persona directives, model routing, memories, and conversation threads into SWI Core. Unsafe binaries (.dex/.jar/.so/.apk) are automatically rejected.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (isMergeBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { uploadPackageLauncher.launch(arrayOf("*/*")) },
                                enabled = !isMergeBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("upload_cp_zip_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FileUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Upload CP / ZIP")
                            }

                            OutlinedButton(
                                onClick = {
                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                    exportZipLauncher.launch("swi_merged_$stamp.zip")
                                },
                                enabled = !isMergeBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_merged_zip_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Archive,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Export ZIP")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                exportWebZipLauncher.launch("swi_public_html_$stamp.zip")
                            },
                            enabled = !isMergeBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_public_html_zip_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Archive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Export Web public_html (.zip) for Hostinger")
                        }

                        if (prefs.lastCpPackageName.isNotBlank()) {
                            Text(
                                text = "Active Merged Package: ${prefs.lastCpPackageName} (${prefs.lastCpPackageHash.take(16)}...)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }

                        lastMerge?.let { report ->
                            MergeReportSummaryBox(report)
                        }
                    }
                }
            }

            // 2. Component Rebuild Matrix
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.BuildCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "SWI Rebuild Components",
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                            Button(
                                onClick = viewModel::rebuildAllComponents,
                                modifier = Modifier.testTag("rebuild_all_components_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Rebuild All")
                            }
                        }

                        if (prefs.lastRebuildTimestamp > 0L) {
                            val formatted = SimpleDateFormat("MMM d, HH:mm:ss", Locale.US)
                                .format(Date(prefs.lastRebuildTimestamp))
                            Text(
                                text = "Last full rebuild: $formatted",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }

                        components.forEach { comp ->
                            ComponentRebuildRow(
                                component = comp,
                                onRebuild = { viewModel.rebuildComponent(comp.id) }
                            )
                        }
                    }
                }
            }

            // 3. CP Directives & Multi-Model ID Configuration
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "CP Persona Directives & Model IDs",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }

                        OutlinedTextField(
                            value = joeDirective,
                            onValueChange = { joeDirective = it },
                            label = { Text("Joe CP System Directive Override") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("joe_directive_input"),
                            maxLines = 3
                        )

                        OutlinedTextField(
                            value = alitaDirective,
                            onValueChange = { alitaDirective = it },
                            label = { Text("Alita CP System Directive Override") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("alita_directive_input"),
                            maxLines = 3
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = geminiModel,
                                onValueChange = { geminiModel = it },
                                label = { Text("Gemini Model") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = openaiModel,
                                onValueChange = { openaiModel = it },
                                label = { Text("OpenAI Model") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = grokModel,
                                onValueChange = { grokModel = it },
                                label = { Text("Grok Model") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = claudeModel,
                                onValueChange = { claudeModel = it },
                                label = { Text("Claude Model") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        OutlinedTextField(
                            value = localLlamaEndpoint,
                            onValueChange = { localLlamaEndpoint = it },
                            label = { Text("Local Llama / Free Public Server URL (OpenAI v1)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("local_llama_endpoint_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = localLlamaModel,
                                onValueChange = { localLlamaModel = it },
                                label = { Text("Llama / Local Model ID") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = {
                                    localLlamaEndpoint = "http://127.0.0.1:11434/v1/chat/completions"
                                    localLlamaModel = "llama3.2"
                                },
                                modifier = Modifier.align(Alignment.CenterVertically)
                            ) {
                                Text("Localhost Preset")
                            }
                        }

                        Button(
                            onClick = {
                                viewModel.saveDirectivesAndModels(
                                    joeDirective = joeDirective,
                                    alitaDirective = alitaDirective,
                                    geminiModel = geminiModel,
                                    openaiModel = openaiModel,
                                    grokModel = grokModel,
                                    claudeModel = claudeModel,
                                    localLlamaEndpoint = localLlamaEndpoint,
                                    localLlamaModel = localLlamaModel
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_cp_settings_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Settings & Routing")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenLocalModels,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_open_local_models_button")
                            ) {
                                Text("Local Models & Diag")
                            }
                            OutlinedButton(
                                onClick = onOpenWorkspace,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_open_workspace_button")
                            ) {
                                Text("File Workspace")
                            }
                        }
                    }
                }
            }

            // 4. Core Switches
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Runtime Preferences", style = MaterialTheme.typography.titleLarge)
                        SettingsToggleRow("PII Redaction", prefs.piiRedactionEnabled, viewModel::setPiiRedaction)
                        SettingsToggleRow("Strict Boundary Mode", prefs.strictGovernanceMode, viewModel::setStrictGovernance)
                        SettingsToggleRow("Auto-Speak Replies", prefs.autoSpeakEnabled, viewModel::setAutoSpeak)
                        SettingsToggleRow("Automated Local Backups", prefs.autoBackupEnabled, viewModel::setAutoBackup)
                        SettingsToggleRow("Obsidian Dark Theme", prefs.darkThemeEnabled, viewModel::setDarkTheme)
                    }
                }
            }
        }
    }

    if (showAppPickerDialog) {
        InstalledAppPickerDialog(
            apps = installedApps,
            alreadyAddedPackages = prefs.authorizedApps.map { it.packageName }.toSet(),
            onDismiss = { showAppPickerDialog = false },
            onSelectApp = { appInfo ->
                viewModel.addAuthorizedApp(
                    packageName = appInfo.packageName,
                    displayName = appInfo.displayName
                )
                showAppPickerDialog = false
            }
        )
    }

    if (showManualAppDialog) {
        ManualAddAppDialog(
            onDismiss = { showManualAppDialog = false },
            onAdd = { name, pkg, note ->
                viewModel.addAuthorizedApp(pkg, name, note)
                showManualAppDialog = false
            }
        )
    }
}

@Composable
private fun LinkedFolderRow(
    folder: SwiFolderBinding,
    onRescan: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${folder.displayName} • ${folder.purpose.label}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = folder.summaryPreview.ifBlank { "${folder.fileCount} files" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRescan) {
                Icon(
                    imageVector = Icons.Default.Sync,
                    contentDescription = "Rescan folder for memory and workflows",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Remove folder",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun AuthorizedAppRow(
    app: AuthorizedExternalApp,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = app.authorizedByUser,
                onCheckedChange = onToggle
            )
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Remove authorized app",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun InstalledAppPickerDialog(
    apps: List<DeviceControlManager.InstalledLauncherAppInfo>,
    alreadyAddedPackages: Set<String>,
    onDismiss: () -> Unit,
    onSelectApp: (DeviceControlManager.InstalledLauncherAppInfo) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps else apps.filter {
            it.displayName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Authorize Installed App") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search apps on device") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = "No matching installed apps found. You can add any package ID manually.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        items(filtered, key = { it.packageName }) { appInfo ->
                            val added = appInfo.packageName in alreadyAddedPackages
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !added) { onSelectApp(appInfo) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = appInfo.displayName,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = appInfo.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (added) "ADDED" else "ADD",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (added) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun ManualAddAppDialog(
    onDismiss: () -> Unit,
    onAdd: (displayName: String, packageName: String, taskNote: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("Launch, draft messages & open links") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add App by Package Name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("App Name (e.g. WhatsApp, Gmail)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pkg,
                    onValueChange = { pkg = it },
                    label = { Text("Package ID (e.g. com.whatsapp)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Allowed Tasks Note") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(name, pkg, note) },
                enabled = pkg.isNotBlank()
            ) {
                Text("Authorize App")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun MergeReportSummaryBox(report: ZipMergeReport) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Merge Verified: ${report.packageName}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Text(
                text = "Scanned ${report.entriesScanned} entries • +${report.mergedMemories} memories • +${report.mergedSessions} channels • +${report.mergedMessages} messages • ${report.updatedSettingsCount} CP settings",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            if (report.discoveredFiles.isNotEmpty()) {
                Text(
                    text = "Files: ${report.discoveredFiles.take(5).joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            if (report.rejectedUnsafeEntries.isNotEmpty()) {
                Text(
                    text = "Blocked unsafe entries: ${report.rejectedUnsafeEntries.joinToString("; ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun ComponentRebuildRow(
    component: SwiComponentState,
    onRebuild: () -> Unit
) {
    val statusColor = when (component.status) {
        "REBUILT", "ACTIVE" -> MaterialTheme.colorScheme.tertiary
        "REBUILDING" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.error
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = component.name,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = component.status,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
                Text(
                    text = component.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onRebuild,
                modifier = Modifier.testTag("rebuild_${component.id}_button")
            ) {
                Text("Rebuild")
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
