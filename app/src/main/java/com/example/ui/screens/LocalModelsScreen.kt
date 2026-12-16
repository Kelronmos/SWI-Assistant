package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.LocalAiModelEntity
import com.example.localai.LlamaNativeBridge
import com.example.localai.LocalAIConfiguration
import com.example.ui.SwiCoreViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalModelsScreen(
    viewModel: SwiCoreViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val controller = viewModel.workspaceController
    val models by controller.localModels.collectAsStateWithLifecycle()
    val selectedModelId by controller.selectedModelId.collectAsStateWithLifecycle()
    val activeSession by controller.activeModelSession.collectAsStateWithLifecycle()
    val endpointDiag by controller.endpointDiagnostic.collectAsStateWithLifecycle()
    val memoryPreflight by controller.memoryPreflight.collectAsStateWithLifecycle()
    val isBusy by controller.isBusy.collectAsStateWithLifecycle()

    var endpointInput by remember(prefs.localLlamaEndpoint) { mutableStateOf(prefs.localLlamaEndpoint) }
    var serverModelInput by remember(prefs.localLlamaModelId) { mutableStateOf(prefs.localLlamaModelId) }

    val importGgufLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var name = "model.gguf"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
            controller.importGgufModel(uri, name)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("local_models_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Icon(
                    imageVector = Icons.Default.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Local Models & Offline AI", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "GGUF Verification • ARM64 Memory Preflight • 127.0.0.1 Diagnostics",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Runtime Hardware & Preflight Card
            item {
                val nativeBundled = remember { LlamaNativeBridge.isNativeLibraryBundled() }
                val abis = remember { LlamaNativeBridge.supportedAbis().joinToString().ifBlank { "unknown" } }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("On-Device Inference Capability", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Device ABIs: $abis | Safe Budget: ${memoryPreflight.availableRamMb} MB free / ${memoryPreflight.totalRamMb} MB total",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Conservative Profile: ctx=${memoryPreflight.recommendedContextLength}, threads=${memoryPreflight.recommendedThreads}, maxTokens=${memoryPreflight.recommendedMaxTokens}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Text(
                            text = if (nativeBundled) {
                                "Native JNI libllama_swi.so: BUNDLED & READY"
                            } else {
                                "Native JNI libllama_swi.so: NOT BUNDLED (NDK/CMake absent in build container; SWI Offline Reasoning & Loopback HTTP operate normally)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (nativeBundled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = "Active Runtime Session: ${activeSession?.modelId ?: "None loaded (SWI Offline Reasoning active)"}",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            // Local Server Diagnostics Card (replaces broken 12.0.0.1 defaults)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Local Endpoint Configuration & Diagnostics", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = endpointInput,
                            onValueChange = { endpointInput = it },
                            label = { Text("Local Server URL (127.0.0.1:11434 or LAN)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("diag_endpoint_input")
                        )
                        OutlinedTextField(
                            value = serverModelInput,
                            onValueChange = { serverModelInput = it },
                            label = { Text("Target Server Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = {
                                endpointInput = LocalAIConfiguration.DEFAULT_LOCALHOST_URL
                            }) {
                                Text("127.0.0.1:11434")
                            }
                            OutlinedButton(onClick = {
                                endpointInput = LocalAIConfiguration.EMULATOR_HOST_BASE_URL
                            }) {
                                Text("10.0.2.2:11434")
                            }
                            Button(
                                onClick = {
                                    controller.runLocalEndpointDiagnostics(endpointInput, serverModelInput)
                                },
                                modifier = Modifier.testTag("run_endpoint_diag_button")
                            ) {
                                Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Test Endpoint")
                            }
                        }

                        endpointDiag?.let { diag ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Text("State: ${diag.overallState.name} (${diag.latencyMs}ms)", style = MaterialTheme.typography.labelMedium)
                                    Text(diag.summary, style = MaterialTheme.typography.bodySmall)
                                    if (diag.discoveredModels.isNotEmpty()) {
                                        Text(
                                            text = "Models: ${diag.discoveredModels.joinToString()}",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    if (diag.remediationHint.isNotBlank()) {
                                        Text(
                                            text = "Tip: ${diag.remediationHint}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // GGUF Model Registry & Controls
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Imported GGUF Models (${models.size})", style = MaterialTheme.typography.titleMedium)
                    Button(
                        onClick = { importGgufLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.testTag("import_gguf_model_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import Model")
                    }
                }
            }

            if (models.isEmpty()) {
                item {
                    Text(
                        text = "No GGUF models imported yet. Tap Import Model to validate GGUF header + SHA-256 and store locally inside private storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(models, key = { it.modelId }) { model ->
                    LocalModelCard(
                        model = model,
                        isSelected = selectedModelId == model.modelId,
                        isActiveSession = activeSession?.modelId == model.modelId,
                        onSelect = { controller.selectModel(model.modelId) },
                        onLoad = { controller.loadModel(model.modelId) },
                        onUnload = { controller.unloadModel() },
                        onVerify = { controller.verifyModel(model.modelId) },
                        onDelete = { controller.deleteModel(model.modelId) }
                    )
                }
            }
        }
    }
}

private val LocalAIConfiguration.EMULATOR_HOST_BASE_URL: String
    get() = LocalAIConfiguration.EMULATOR_HOST_URL

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalModelCard(
    model: LocalAiModelEntity,
    isSelected: Boolean,
    isActiveSession: Boolean,
    onSelect: () -> Unit,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onVerify: () -> Unit,
    onDelete: () -> Unit
) {
    val sizeMb = (model.sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (isActiveSession) MaterialTheme.colorScheme.tertiary else if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(model.modelName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${model.modelFamily} • ${model.quantization} • ctx=${model.contextLength} • ${sizeMb}MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "${model.loadingStatus} (${model.availabilityStatus})",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (model.verificationStatus == "VERIFIED") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = "File: ${model.fileName} | Arch=${model.architecture} | SHA-256: ${model.sha256Hash.take(18)}...",
                style = MaterialTheme.typography.labelSmall
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onSelect) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Select")
                }
                if (isActiveSession) {
                    Button(onClick = onUnload) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Unload")
                    }
                } else {
                    Button(onClick = onLoad) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Load Model")
                    }
                }
                OutlinedButton(onClick = onVerify) {
                    Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Verify")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete model", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
