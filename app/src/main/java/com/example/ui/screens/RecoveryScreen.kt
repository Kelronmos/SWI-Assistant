package com.example.ui.screens

import android.provider.OpenableColumns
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.system.DeviceControlManager
import com.example.ui.SwiCoreViewModel

private data class FastbootCommandSpec(
    val title: String,
    val command: String,
    val description: String
)

@Composable
fun RecoveryScreen(
    viewModel: SwiCoreViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val trust by viewModel.hardwareTrust.collectAsStateWithLifecycle()
    val hashResult by viewModel.recoveryHashResult.collectAsStateWithLifecycle()
    var copiedLabel by remember { mutableStateOf<String?>(null) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var name = "recovery_image.img"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    name = cursor.getString(idx) ?: name
                }
            }
            viewModel.verifyRecoveryImage(uri, name)
        }
    }

    val fastbootSteps = remember {
        listOf(
            FastbootCommandSpec(
                title = "1. Reboot to Bootloader",
                command = "adb reboot bootloader",
                description = "Requires USB Debugging enabled in Developer Options."
            ),
            FastbootCommandSpec(
                title = "2. Verify Unlock Capability",
                command = "fastboot flashing get_unlock_ability",
                description = "Confirms OEM Unlocking toggle is active before unlock."
            ),
            FastbootCommandSpec(
                title = "3. Unlock Bootloader (Wipes Data)",
                command = "fastboot flashing unlock",
                description = "Triggers hardware bootloader confirmation screen on device."
            ),
            FastbootCommandSpec(
                title = "4. Boot Custom Recovery (Non-destructive test)",
                command = "fastboot boot twrp-recovery.img",
                description = "Boots custom recovery RAM-only to test before flashing."
            ),
            FastbootCommandSpec(
                title = "5. Flash Custom Recovery Partition",
                command = "fastboot flash recovery twrp-recovery.img",
                description = "Writes verified custom recovery image to recovery partition."
            ),
            FastbootCommandSpec(
                title = "6. A/B Partition Recovery Flash",
                command = "fastboot flash vendor_boot twrp-vendor_boot.img",
                description = "For modern A/B dynamic-partition devices without dedicated recovery."
            )
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Bootloader & Recovery Workbench",
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                text = "Hardware trust inspection, OEM unlock readiness, fastboot command generator, and recovery image SHA-256 verification",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Hardware & Bootloader Inspection
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Hardware & Boot State", style = MaterialTheme.typography.titleLarge)
                        }
                        IconButton(
                            onClick = viewModel::refreshHardwareTrust,
                            modifier = Modifier.testTag("refresh_trust_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Re-verify hardware trust")
                        }
                    }

                    TrustRow("KeyStore Security", trust.securityLevelLabel)
                    TrustRow("Hardware TEE/HSM", if (trust.insideSecureHardware) "Attested Hardware" else "Software Emulated")
                    TrustRow("Verified Boot State", trust.verifiedBootState)
                    TrustRow("Flash Lock Property", trust.flashLockedProp)
                    TrustRow("Bootloader Version", trust.bootloaderProp)
                    TrustRow("Security Patch", trust.securityPatch)
                    TrustRow("Build Tags", trust.buildTags)

                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { DeviceControlManager.openDeveloperSettings(context) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_dev_options_button")
                    ) {
                        Icon(Icons.Default.DeveloperMode, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Developer Options (OEM Unlock / ADB)")
                    }
                }
            }
        }

        // Recovery Image SHA-256 Verifier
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
                            imageVector = Icons.Default.Build,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Custom Recovery Image Verifier", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        text = "Select a TWRP, OrangeFox, or Lineage recovery .img/.zip via Android SAF to verify its cryptographic SHA-256 digest before flashing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { imagePickerLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verify_recovery_image_button")
                    ) {
                        Text("Select Recovery Image (.img / .zip)")
                    }
                    hashResult?.let { res ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "${res.fileName} (${res.sizeBytes} bytes)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "SHA-256: ${res.sha256}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Fastboot Command Workbench
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Host Fastboot Sequence", style = MaterialTheme.typography.titleLarge)
                }
                copiedLabel?.let { label ->
                    Text(
                        text = "Copied $label",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            Text(
                text = "Android prevents apps from unlocking bootloaders internally; execute these verified commands from a connected host PC in Fastboot mode.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        items(fastbootSteps) { step ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = step.title, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = step.command,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = step.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(step.command))
                            copiedLabel = step.title
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy ${step.title}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrustRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
