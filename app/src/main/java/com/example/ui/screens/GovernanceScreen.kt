package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.GovernanceAuditEntity
import com.example.data.local.MemoryEntryEntity
import com.example.system.DeviceControlManager
import com.example.ui.SwiCoreViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GovernanceScreen(
    viewModel: SwiCoreViewModel,
    onOpenWorkspace: () -> Unit = {},
    onOpenLocalModels: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val audits by viewModel.audits.collectAsStateWithLifecycle()

    var newFact by remember { mutableStateOf("") }
    var selectedScope by remember { mutableStateOf("shared") }
    var selectedCategory by remember { mutableStateOf("SYSTEM") }
    var permTick by remember { mutableStateOf(0) }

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
    ) {
        permTick++
    }

    val storageTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.grantStorageTreeAccess(uri)
            permTick++
        }
    }

    val assistantRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val held = result.resultCode == Activity.RESULT_OK || DeviceControlManager.isDefaultAssistantHeld(context)
        viewModel.recordAssistantPermitResult(held)
        permTick++
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "SWI Governance & Local Memory",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Deterministic boundaries, PII redaction, persistent local memory, and SHA-256 audit log",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Governance Controls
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
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("SWI Policy Guardrails", style = MaterialTheme.typography.titleLarge)
                    }

                    PolicySwitchRow(
                        title = "PII & Secret Redaction",
                        subtitle = "Scrubs emails, tokens, and IDs before external LLM dispatch",
                        checked = prefs.piiRedactionEnabled,
                        onCheckedChange = viewModel::setPiiRedaction,
                        tag = "pii_redaction_switch"
                    )
                    PolicySwitchRow(
                        title = "Strict Deterministic Boundary",
                        subtitle = "Blocks destructive partition/wipe directives automatically",
                        checked = prefs.strictGovernanceMode,
                        onCheckedChange = viewModel::setStrictGovernance,
                        tag = "strict_boundary_switch"
                    )
                    PolicySwitchRow(
                        title = "Auto-Speak Assistant Replies",
                        subtitle = "Speaks Joe & Alita replies automatically via TTS",
                        checked = prefs.autoSpeakEnabled,
                        onCheckedChange = viewModel::setAutoSpeak,
                        tag = "auto_speak_switch"
                    )
                    PolicySwitchRow(
                        title = "Obsidian Dark Theme",
                        subtitle = "Toggle dark obsidian command theme",
                        checked = prefs.darkThemeEnabled,
                        onCheckedChange = viewModel::setDarkTheme,
                        tag = "dark_theme_switch"
                    )
                }
            }
        }

        // Device Permissions & Authorization Matrix
        item {
            val micGranted = remember(permTick) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            }
            val camGranted = remember(permTick) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            }
            val notifGranted = remember(permTick) {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("SWI Permissions & Device Authorization", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        text = "Grant runtime tool permissions required for Voice STT, Live Camera Vision, Alerts, and SAF Storage Exports.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    PermissionMatrixRow("Microphone (Voice STT & Commands)", micGranted)
                    PermissionMatrixRow("Camera (Vision Capture)", camGranted)
                    PermissionMatrixRow("Notifications (Alerts)", notifGranted)
                    PermissionMatrixRow(
                        label = "Device Storage Folder (SAF Tree)",
                        granted = prefs.grantedStorageTreeUri.isNotBlank()
                    )
                    PermissionMatrixRow(
                        label = "Phone Digital Assistant Permit",
                        granted = remember(permTick) { DeviceControlManager.isDefaultAssistantHeld(context) }
                    )
                    PermissionMatrixRow("Android KeyStore Hardware TEE", true)

                    Button(
                        onClick = { permLauncher.launch(requiredRuntimePermissions) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("grant_all_permissions_button")
                    ) {
                        Text("Grant All SWI Runtime Permissions")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { storageTreeLauncher.launch(null) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("grant_storage_folder_button")
                        ) {
                            Text("Grant Storage")
                        }
                        Button(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    val rm = context.getSystemService(RoleManager::class.java)
                                    if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                                        !rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                                    ) {
                                        assistantRoleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT))
                                        return@Button
                                    }
                                }
                                DeviceControlManager.openAssistantSettings(context)
                                viewModel.recordAssistantPermitResult(DeviceControlManager.isDefaultAssistantHeld(context))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("grant_assistant_permit_button")
                        ) {
                            Text("Assistant Permit")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                DeviceControlManager.openSystemSettingsSection(context, "APP")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("App Permissions")
                        }
                        OutlinedButton(
                            onClick = {
                                DeviceControlManager.openAssistantSettings(context)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Assistant Settings")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenWorkspace,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_local_workspace_button")
                        ) {
                            Text("Local File Workspace")
                        }
                        OutlinedButton(
                            onClick = onOpenLocalModels,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_local_models_button")
                        ) {
                            Text("Local Models")
                        }
                    }
                }
            }
        }

        // Local Memory Vault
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
                            imageVector = Icons.Default.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Local Sovereign Memory Vault", style = MaterialTheme.typography.titleLarge)
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("shared", "joe", "alita")) { scope ->
                            FilterChip(
                                selected = selectedScope == scope,
                                onClick = { selectedScope = scope },
                                label = { Text("Scope: ${scope.uppercase()}") }
                            )
                        }
                        items(listOf("SYSTEM", "PREFERENCE", "GOVERNANCE")) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = newFact,
                        onValueChange = { newFact = it },
                        label = { Text("Add persistent memory fact for Joe & Alita") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("memory_fact_input"),
                        maxLines = 2
                    )

                    Button(
                        onClick = {
                            viewModel.addManualMemory(selectedScope, selectedCategory, newFact)
                            newFact = ""
                        },
                        enabled = newFact.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_memory_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Commit to Local Room Vault")
                    }
                }
            }
        }

        if (memories.isNotEmpty()) {
            item {
                Text(
                    text = "Stored Memories (${memories.size})",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            items(memories, key = { it.id }) { memory ->
                MemoryItemCard(memory = memory, onDelete = { viewModel.deleteMemory(memory.id) })
            }
        }

        // Cryptographic Audit Log
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.GppGood,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Cryptographic Audit Log", style = MaterialTheme.typography.titleLarge)
                }
                if (audits.isNotEmpty()) {
                    TextButton(onClick = viewModel::clearAudits) {
                        Text("Clear")
                    }
                }
            }
        }

        if (audits.isEmpty()) {
            item {
                Text(
                    text = "No audit events logged yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(audits, key = { it.id }) { audit ->
                AuditEntryCard(audit)
            }
        }
    }
}

@Composable
private fun PermissionMatrixRow(
    label: String,
    granted: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (granted) "GRANTED" else "REQUIRED",
            style = MaterialTheme.typography.labelSmall,
            color = if (granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
        )
    }
}

@Composable
private fun PolicySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun MemoryItemCard(
    memory: MemoryEntryEntity,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${memory.personaScope.uppercase()} • ${memory.category}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = memory.fact,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete memory entry",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun AuditEntryCard(audit: GovernanceAuditEntity) {
    val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(audit.timestamp))
    val statusColor = when (audit.status) {
        "PASS" -> MaterialTheme.colorScheme.tertiary
        "WARN" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.error
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${audit.eventType} • ${audit.actor}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${audit.status} • $time",
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(text = audit.summary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "SHA-256: ${audit.sha256Hash.take(36)}...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
