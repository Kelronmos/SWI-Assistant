package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.SecretsConfig
import com.example.data.local.BackupSnapshotEntity
import com.example.domain.AiPersona
import com.example.domain.EngineTelemetry
import com.example.domain.LlmEngine
import com.example.ui.SwiCoreViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    viewModel: SwiCoreViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val engineTelemetry by viewModel.engineTelemetry.collectAsStateWithLifecycle()
    val deviceTelemetry by viewModel.deviceTelemetry.collectAsStateWithLifecycle()
    val backups by viewModel.backups.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val hostingerStatus by viewModel.hostingerStatus.collectAsStateWithLifecycle()
    val isListening by viewModel.voiceManager.isListening.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.voiceManager.isSpeaking.collectAsStateWithLifecycle()
    val companionApps by viewModel.companionAiApps.collectAsStateWithLifecycle()

    val activePersona = AiPersona.fromId(prefs.selectedPersonaId)
    val activeEngine = LlmEngine.fromId(prefs.selectedEngineId)

    val safExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = viewModel.buildBackupJsonForExport()
                val bytes = json.toByteArray(Charsets.UTF_8)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                    }
                }
                viewModel.recordSafExport(uri, bytes.size.toLong(), json)
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "System & Process Telemetry",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Active AI processes, hardware resource monitors, and automated backup pipelines",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Active AI Process Matrix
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
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Active AI Engine Processes",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    Text(
                        text = "Persona: ${activePersona.displayName} • Primary Route: ${activeEngine.displayName} • Voice STT: ${if (isListening) "ACTIVE" else "STANDBY"} • TTS: ${if (isSpeaking) "SPEAKING" else "IDLE"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    LlmEngine.entries.forEach { engine ->
                        val tel = engineTelemetry[engine] ?: EngineTelemetry(engine, false)
                        EngineProcessRow(
                            telemetry = tel,
                            isSelected = engine == activeEngine
                        )
                    }
                }
            }
        }

        // Companion AI Apps (Share-to-SWI Discovery)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Companion AI Apps (Share-to-SWI)",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Gemini runs keyless via Firebase AI Logic. Share any response from installed AI apps into SWI Core via Android's Share Sheet for drift checks and unified synthesis.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    companionApps.forEach { appInfo ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = appInfo.displayName,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (appInfo.isInstalled) "Installed • Share-to-SWI Ready" else "Not installed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (appInfo.isInstalled) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            if (appInfo.isInstalled) {
                                OutlinedButton(
                                    onClick = {
                                        com.example.system.DeviceControlManager.launchCompanionApp(
                                            context,
                                            appInfo.packageName
                                        )
                                    }
                                ) {
                                    Text("Open")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Device Hardware & Storage Telemetry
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
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Device Hardware Telemetry",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    Text(
                        text = "${deviceTelemetry.deviceModel} • Android ${deviceTelemetry.androidVersion} (API ${deviceTelemetry.apiLevel})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val ramRatio = if (deviceTelemetry.ramTotalMb > 0) {
                        (deviceTelemetry.ramUsedMb.toFloat() / deviceTelemetry.ramTotalMb.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    TelemetryMeter(
                        label = "RAM Allocation",
                        detail = "${deviceTelemetry.ramUsedMb} MB / ${deviceTelemetry.ramTotalMb} MB",
                        progress = ramRatio
                    )

                    val storageUsedGb = (deviceTelemetry.storageTotalGb - deviceTelemetry.storageFreeGb).coerceAtLeast(0.0)
                    val storageRatio = if (deviceTelemetry.storageTotalGb > 0.0) {
                        (storageUsedGb / deviceTelemetry.storageTotalGb).toFloat().coerceIn(0f, 1f)
                    } else 0f
                    TelemetryMeter(
                        label = "Internal Storage",
                        detail = String.format(
                            Locale.US,
                            "%.1f GB free of %.1f GB",
                            deviceTelemetry.storageFreeGb,
                            deviceTelemetry.storageTotalGb
                        ),
                        progress = storageRatio
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Battery: ${deviceTelemetry.batteryPercent}% (${if (deviceTelemetry.isCharging) "Charging" else "Discharging"}, ${deviceTelemetry.batteryTempC}°C)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Net: ${deviceTelemetry.networkTransport}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
        }

        // Device Memory & Cloud Backup Hub
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Backup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Device Memory & Cloud Backup Hub",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    Text(
                        text = "Your conversations and memories are saved on this device automatically. Back them up anytime to Google Drive, Dropbox, Android Files, or GitHub Gist.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Automated Local Snapshots",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Periodically archive local conversations, memory, and audits",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.autoBackupEnabled,
                            onCheckedChange = viewModel::setAutoBackup,
                            modifier = Modifier.testTag("auto_backup_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.runLocalArchiveBackup(isAuto = false) },
                            enabled = !isBackupBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("backup_now_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Snapshot Now")
                        }
                        OutlinedButton(
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                safExportLauncher.launch("swi_backup_$stamp.json")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_saf_button")
                        ) {
                            Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Drive / Files")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.shareBackupToCloudProvider("Google Drive") },
                            enabled = !isBackupBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("drive_backup_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Google Drive")
                        }
                        OutlinedButton(
                            onClick = { viewModel.shareBackupToCloudProvider("Dropbox") },
                            enabled = !isBackupBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dropbox_backup_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Dropbox")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = viewModel::pushGithubBackup,
                            enabled = !isBackupBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("github_backup_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("GitHub Gist")
                        }
                        OutlinedButton(
                            onClick = viewModel::verifyHostingerConnection,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hostinger_verify_button")
                        ) {
                            Icon(Icons.Default.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hostinger API")
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("swi_storage_status_card"),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "SWI Managed Cloud Storage • Still Under Development",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Paid SWI cloud storage plans are not live yet. Your chats and memories stay safe on your device, and you can back them up today to Google Drive, Dropbox, or GitHub Gist.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    val daysLeft = prefs.daysRemaining()
                    val expired = prefs.isTokenExpired()
                    Text(
                        text = "Tokens (AI Studio Secrets): GitHub=${if (SecretsConfig.isGithubConfigured()) "CONFIGURED" else "UNSET"} • Hostinger=${if (SecretsConfig.isHostingerConfigured()) "CONFIGURED" else "UNSET"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Git Discipline: ${prefs.gitRepoSlug} • 3-Month Trial: ${if (expired) "EXPIRED" else "$daysLeft/90 days remaining"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                    )

                    hostingerStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (backups.isNotEmpty()) {
            item {
                Text(
                    text = "Backup Snapshot Ledger",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            items(backups, key = { it.id }) { snapshot ->
                BackupSnapshotCard(snapshot)
            }
        }
    }
}

@Composable
private fun EngineProcessRow(
    telemetry: EngineTelemetry,
    isSelected: Boolean
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            1.dp,
            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            telemetry.isBusy -> MaterialTheme.colorScheme.secondary
                            telemetry.isConfigured -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.outline
                        }
                    )
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${telemetry.engine.displayName} (${telemetry.engine.modelId})",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${telemetry.engine.providerLabel} • " +
                        when {
                            telemetry.isBusy -> "RUNNING"
                            telemetry.isConfigured -> "READY"
                            else -> "NEEDS SECRET"
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${telemetry.totalRequests} req",
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    text = if (telemetry.lastLatencyMs > 0) "${telemetry.lastLatencyMs}ms" else "--",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun TelemetryMeter(
    label: String,
    detail: String,
    progress: Float
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.labelLarge)
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun BackupSnapshotCard(snapshot: BackupSnapshotEntity) {
    val timeText = SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(snapshot.createdAt))
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = snapshot.label, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = snapshot.target,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "$timeText • ${snapshot.itemCount} records • ${snapshot.sizeBytes} bytes",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "SHA-256: ${snapshot.checksumSha256.take(32)}...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
