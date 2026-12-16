package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ConversationSessionEntity
import com.example.domain.AiPersona
import com.example.domain.ChatQuickOption
import com.example.domain.DispatchedAction
import com.example.domain.EngineTelemetry
import com.example.domain.InferenceUiState
import com.example.domain.LlmEngine
import com.example.system.DeviceControlManager
import com.example.ui.ExportFormat
import com.example.ui.SwiCoreViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommandScreen(
    viewModel: SwiCoreViewModel,
    onNavigateToVision: () -> Unit,
    onNavigateToSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val inferenceState by viewModel.inferenceState.collectAsStateWithLifecycle()
    val engineTelemetry by viewModel.engineTelemetry.collectAsStateWithLifecycle()
    val attachedBitmap by viewModel.attachedBitmap.collectAsStateWithLifecycle()
    val pendingActions by viewModel.pendingActions.collectAsStateWithLifecycle()
    val messageOptions by viewModel.messageOptions.collectAsStateWithLifecycle()
    val deviceTelemetry by viewModel.deviceTelemetry.collectAsStateWithLifecycle()
    val lastFailedPrompt by viewModel.lastFailedPrompt.collectAsStateWithLifecycle()

    val isListening by viewModel.voiceManager.isListening.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.voiceManager.partialTranscript.collectAsStateWithLifecycle()
    val rmsLevel by viewModel.voiceManager.rmsLevel.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.voiceManager.isSpeaking.collectAsStateWithLifecycle()
    val voiceError by viewModel.voiceManager.voiceStatusError.collectAsStateWithLifecycle()

    val activePersona = AiPersona.fromId(prefs.selectedPersonaId)
    val activeEngine = LlmEngine.fromId(prefs.selectedEngineId)

    var inputText by remember { mutableStateOf("") }
    var showSessionsSheet by remember { mutableStateOf(false) }
    var showCommsDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    val exportJpgLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.JPG_1200DPI.mimeType)
    ) { uri ->
        if (uri != null) viewModel.exportChatDocumentToUri(uri, ExportFormat.JPG_1200DPI)
    }
    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.PDF.mimeType)
    ) { uri ->
        if (uri != null) viewModel.exportChatDocumentToUri(uri, ExportFormat.PDF)
    }
    val exportDocxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.WORD_DOCX.mimeType)
    ) { uri ->
        if (uri != null) viewModel.exportChatDocumentToUri(uri, ExportFormat.WORD_DOCX)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.attachImageUri(uri)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startVoiceInput { transcript ->
                inputText = transcript
                viewModel.handleVoiceCommand(transcript)
                inputText = ""
            }
        }
    }

    LaunchedEffect(messages.size, inferenceState) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Header: Persona & Engine Switcher
        PersonaEngineHeader(
            activePersona = activePersona,
            activeEngine = activeEngine,
            engineTelemetry = engineTelemetry,
            isSpeaking = isSpeaking,
            isOffline = deviceTelemetry.networkTransport == "Offline",
            onSelectPersona = viewModel::selectPersona,
            onSelectEngine = viewModel::selectEngine,
            onFuseAll = {
                val prompt = inputText.ifBlank {
                    "Run a Kelronmos SWI V1/V2 diagnostic and summarize key findings across all available AI engines."
                }
                inputText = ""
                viewModel.synthesizeAllEngines(prompt, forceSpeak = prefs.autoSpeakEnabled)
            },
            onOpenExport = { showExportDialog = true },
            onOpenSessions = { showSessionsSheet = true },
            onNewSession = viewModel::createNewSession,
            onOpenQuickComms = { showCommsDialog = true },
            onStopSpeaking = { viewModel.voiceManager.stopSpeaking() },
            onOpenSettings = onNavigateToSettings
        )

        // Conversation Stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (messages.isEmpty() && inferenceState is InferenceUiState.Idle) {
                item {
                    EmptyCommandHero(
                        persona = activePersona,
                        engine = activeEngine,
                        onQuickPrompt = { prompt ->
                            viewModel.sendMessage(prompt)
                        }
                    )
                }
            }

            items(messages, key = { it.id }) { msg ->
                ChatMessageBubble(
                    message = msg,
                    quickOptions = messageOptions[msg.id].orEmpty(),
                    onSelectOption = { opt -> viewModel.sendMessage(opt.prompt) },
                    onSpeak = {
                        viewModel.voiceManager.speak(
                            msg.content,
                            AiPersona.fromId(msg.personaId)
                        )
                    },
                    onCopy = { viewModel.copyMessageText(msg.content) },
                    onShare = { viewModel.shareMessageText(msg.content) }
                )
            }

            when (val state = inferenceState) {
                is InferenceUiState.Loading -> {
                    item {
                        StreamingIndicatorCard(
                            persona = activePersona,
                            engine = activeEngine,
                            text = "${activePersona.displayName} is thinking via ${activeEngine.displayName}..."
                        )
                    }
                }
                is InferenceUiState.Streaming -> {
                    item {
                        StreamingIndicatorCard(
                            persona = state.persona,
                            engine = state.engine,
                            text = state.partialText
                        )
                    }
                }
                is InferenceUiState.Error -> {
                    item {
                        ErrorBannerCard(
                            message = state.message,
                            canRetryOffline = lastFailedPrompt != null,
                            onRetryOffline = viewModel::retryLastPromptOffline,
                            onDismiss = viewModel::dismissError
                        )
                    }
                }
                InferenceUiState.Idle -> Unit
            }

            if (pendingActions.isNotEmpty()) {
                item {
                    ActionDispatchPanel(
                        actions = pendingActions,
                        onAllow = { action ->
                            when (action) {
                                is DispatchedAction.Call -> {
                                    DeviceControlManager.launchDialer(context, action.phoneNumber)
                                    viewModel.logTaskDecision("Call ${action.phoneNumber}", true)
                                    viewModel.removePendingAction(action)
                                }
                                is DispatchedAction.Sms -> {
                                    DeviceControlManager.launchSmsComposer(
                                        context,
                                        action.phoneNumber,
                                        action.message
                                    )
                                    viewModel.logTaskDecision("SMS to ${action.phoneNumber}", true)
                                    viewModel.removePendingAction(action)
                                }
                                is DispatchedAction.SetAlarm -> {
                                    DeviceControlManager.launchSetAlarm(
                                        context,
                                        action.hour,
                                        action.minute,
                                        action.label
                                    )
                                    viewModel.logTaskDecision(
                                        "Set alarm ${"%02d:%02d".format(action.hour, action.minute)}",
                                        true
                                    )
                                    viewModel.removePendingAction(action)
                                }
                                is DispatchedAction.OpenSettings -> {
                                    DeviceControlManager.openSystemSettingsSection(context, action.section)
                                    viewModel.logTaskDecision("Open ${action.section} settings", true)
                                    viewModel.removePendingAction(action)
                                }
                                is DispatchedAction.SaveMemory -> {
                                    viewModel.approveMemoryAction(action)
                                }
                                is DispatchedAction.Backup -> {
                                    if (action.target.equals("DEVICE", ignoreCase = true)) {
                                        viewModel.runLocalArchiveBackup(isAuto = false)
                                        viewModel.logTaskDecision("Save device backup", true)
                                    } else {
                                        val provider = if (action.target.equals("DROPBOX", ignoreCase = true)) {
                                            "Dropbox"
                                        } else {
                                            "Google Drive"
                                        }
                                        viewModel.shareBackupToCloudProvider(provider)
                                        viewModel.logTaskDecision("Backup chats to $provider", true)
                                    }
                                    viewModel.removePendingAction(action)
                                }
                                is DispatchedAction.LaunchAppTask -> {
                                    DeviceControlManager.executeAppTask(
                                        context = context,
                                        packageName = action.packageName,
                                        taskDescription = action.taskDescription,
                                        payloadText = action.payloadText
                                    )
                                    viewModel.logTaskDecision(
                                        "Human authorized ${action.appName}: ${action.taskDescription}",
                                        true
                                    )
                                    viewModel.removePendingAction(action)
                                }
                            }
                        },
                        onDeny = { action, label ->
                            viewModel.logTaskDecision(label, false)
                            viewModel.removePendingAction(action)
                        }
                    )
                }
            }
        }

        // Real-time transcription bar when listening
        AnimatedVisibility(visible = isListening || !voiceError.isNullOrBlank()) {
            LiveTranscriptionBar(
                isListening = isListening,
                partialText = partialTranscript,
                rmsLevel = rmsLevel,
                errorText = voiceError,
                onStop = viewModel::stopVoiceInput,
                onDismissError = { viewModel.voiceManager.clearError() }
            )
        }

        // Attached bitmap preview chip
        AnimatedVisibility(visible = attachedBitmap != null) {
            attachedBitmap?.let { bmp ->
                AttachedImageStrip(
                    bitmap = bmp,
                    onClear = viewModel::clearAttachedBitmap
                )
            }
        }

        // Composer
        CommandComposerBar(
            inputText = inputText,
            onInputChange = { inputText = it },
            isListening = isListening,
            isBusy = inferenceState is InferenceUiState.Loading || inferenceState is InferenceUiState.Streaming,
            persona = activePersona,
            onMicClick = {
                if (isListening) {
                    viewModel.stopVoiceInput()
                } else {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        viewModel.startVoiceInput { transcript ->
                            inputText = transcript
                            viewModel.handleVoiceCommand(transcript)
                            inputText = ""
                        }
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            },
            onCameraClick = onNavigateToVision,
            onGalleryClick = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onSend = {
                val toSend = inputText
                inputText = ""
                viewModel.sendMessage(toSend)
            }
        )
    }

    if (showSessionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSessionsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SessionsSheetContent(
                sessions = sessions,
                activeSessionId = activeSessionId,
                onSelect = {
                    viewModel.selectSession(it)
                    showSessionsSheet = false
                },
                onDelete = viewModel::deleteSession,
                onCreateNew = {
                    viewModel.createNewSession()
                    showSessionsSheet = false
                }
            )
        }
    }

    if (showCommsDialog) {
        QuickCommsDialog(
            onDismiss = { showCommsDialog = false },
            onDial = { number ->
                DeviceControlManager.launchDialer(context, number)
                showCommsDialog = false
            },
            onSms = { number, msg ->
                DeviceControlManager.launchSmsComposer(context, number, msg)
                showCommsDialog = false
            }
        )
    }
    if (showExportDialog) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        ExportGeneratorDialog(
            messageCount = messages.size,
            onDismiss = { showExportDialog = false },
            onCopyTranscript = {
                viewModel.copyFullChatTranscript()
                showExportDialog = false
            },
            onShareTranscript = {
                viewModel.shareFullChatTranscript()
                showExportDialog = false
            },
            onSaveFormat = { fmt ->
                showExportDialog = false
                when (fmt) {
                    ExportFormat.JPG_1200DPI -> exportJpgLauncher.launch("swi_export_1200dpi_$stamp.jpg")
                    ExportFormat.PDF -> exportPdfLauncher.launch("swi_export_$stamp.pdf")
                    ExportFormat.WORD_DOCX -> exportDocxLauncher.launch("swi_export_$stamp.docx")
                }
            },
            onShareFormat = { fmt ->
                showExportDialog = false
                viewModel.shareChatDocument(fmt)
            }
        )
    }
}

@Composable
private fun PersonaEngineHeader(
    activePersona: AiPersona,
    activeEngine: LlmEngine,
    engineTelemetry: Map<LlmEngine, EngineTelemetry>,
    isSpeaking: Boolean,
    isOffline: Boolean,
    onSelectPersona: (AiPersona) -> Unit,
    onSelectEngine: (LlmEngine) -> Unit,
    onFuseAll: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenSessions: () -> Unit,
    onNewSession: () -> Unit,
    onOpenQuickComms: () -> Unit,
    onStopSpeaking: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "SWI COMMAND",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isOffline) {
                            Text(
                                text = "OFFLINE SWI ENGINE ARMED",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isSpeaking) {
                        IconButton(
                            onClick = onStopSpeaking,
                            modifier = Modifier.testTag("stop_tts_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = stringResource(R.string.cd_stop_tts),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenExport,
                        modifier = Modifier.testTag("export_share_hub_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileDownload,
                            contentDescription = "Export and share chat (1200 DPI JPG, PDF, Word)",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    IconButton(
                        onClick = onOpenQuickComms,
                        modifier = Modifier.testTag("quick_comms_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Quick Call and SMS",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onOpenSessions,
                        modifier = Modifier.testTag("sessions_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = "Conversation sessions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onNewSession,
                        modifier = Modifier.testTag("new_session_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddComment,
                            contentDescription = "New conversation channel",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Open Settings and Package Merge",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Dual Persona Selector: Joe vs Alita
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PersonaCardButton(
                    persona = AiPersona.JOE,
                    avatarRes = R.drawable.img_joe_avatar_1797428504130,
                    selected = activePersona == AiPersona.JOE,
                    accent = MaterialTheme.colorScheme.primary,
                    onClick = { onSelectPersona(AiPersona.JOE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("persona_joe_button")
                )
                PersonaCardButton(
                    persona = AiPersona.ALITA,
                    avatarRes = R.drawable.img_alita_avatar_1797428503134,
                    selected = activePersona == AiPersona.ALITA,
                    accent = MaterialTheme.colorScheme.secondary,
                    onClick = { onSelectPersona(AiPersona.ALITA) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("persona_alita_button")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Multi-Model Engine Switcher
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LlmEngine.entries) { engine ->
                    val tel = engineTelemetry[engine]
                    val selected = engine == activeEngine
                    val ready = tel?.isConfigured ?: false
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectEngine(engine) },
                        modifier = Modifier.testTag("engine_chip_${engine.id}"),
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                tel?.isBusy == true -> MaterialTheme.colorScheme.secondary
                                                ready -> MaterialTheme.colorScheme.tertiary
                                                else -> MaterialTheme.colorScheme.outline
                                            }
                                        )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = engine.shortName,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
                item {
                    AssistChip(
                        onClick = onFuseAll,
                        modifier = Modifier.testTag("fuse_all_ai_chip"),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        },
                        label = {
                            Text(
                                text = "Fuse All AI",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonaCardButton(
    persona: AiPersona,
    avatarRes: Int,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = avatarRes),
                contentDescription = if (persona == AiPersona.JOE) {
                    stringResource(R.string.cd_joe_avatar)
                } else {
                    stringResource(R.string.cd_alita_avatar)
                },
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, accent, CircleShape),
                contentScale = ContentScale.Crop
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = persona.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = persona.badgeTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
                Text(
                    text = persona.roleTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyCommandHero(
    persona: AiPersona,
    engine: LlmEngine,
    onQuickPrompt: (String) -> Unit
) {
    val accent = if (persona == AiPersona.JOE) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondary
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "Hi! ${persona.displayName} is ready (${engine.displayName})",
                style = MaterialTheme.typography.titleLarge,
                color = accent
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Talk to me naturally or give a phone command. Any task that changes settings, sends messages, saves memory, or backs up chats asks you to Allow or Deny first. Your chats stay saved on this device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            val suggestions = listOf(
                "Help me get started",
                "Check my folders and workflows",
                "Back up my chats to Google Drive",
                "Set an alarm for 7:00 AM"
            )
            suggestions.forEach { suggestion ->
                AssistChip(
                    onClick = { onQuickPrompt(suggestion) },
                    label = {
                        Text(
                            text = suggestion,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatMessageBubble(
    message: ChatMessageEntity,
    quickOptions: List<ChatQuickOption> = emptyList(),
    onSelectOption: (ChatQuickOption) -> Unit = {},
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    val isUser = message.role == "user"
    val persona = AiPersona.fromId(message.personaId)
    val accent = if (persona == AiPersona.JOE) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondary
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 330.dp),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            color = if (isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            border = BorderStroke(
                1.dp,
                if (isUser) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            )
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isUser) "OPERATOR" else "${persona.displayName.uppercase()} • ${message.modelLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) MaterialTheme.colorScheme.primary else accent
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = message.governanceStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (message.governanceStatus == "VERIFIED") {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
                }

                if (!message.imagePath.isNullOrBlank()) {
                    val bmp = remember(message.imagePath) {
                        runCatching {
                            val file = File(message.imagePath)
                            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
                        }.getOrNull()
                    }
                    bmp?.let {
                        Spacer(modifier = Modifier.height(8.dp))
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = "Attached vision frame",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (!isUser && quickOptions.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        quickOptions.forEachIndexed { idx, opt ->
                            AssistChip(
                                onClick = { onSelectOption(opt) },
                                label = {
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier.testTag("chat_option_chip_$idx")
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isUser) {
                            "Operator prompt"
                        } else {
                            "${message.latencyMs}ms • ~${message.tokenEstimate} tok"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onCopy) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy message",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onShare) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share message",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (!isUser) {
                            IconButton(onClick = onSpeak) {
                                Icon(
                                    imageVector = Icons.Default.VolumeUp,
                                    contentDescription = "Speak response aloud",
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingIndicatorCard(
    persona: AiPersona,
    engine: LlmEngine,
    text: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${persona.displayName.uppercase()} STREAMING • ${engine.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ErrorBannerCard(
    message: String,
    canRetryOffline: Boolean,
    onRetryOffline: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss error",
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
            if (canRetryOffline) {
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onRetryOffline,
                    modifier = Modifier.testTag("solve_offline_button")
                ) {
                    Text("Solve Offline (SWI Reasoning Engine)")
                }
            }
        }
    }
}

@Composable
private fun ActionDispatchPanel(
    actions: List<DispatchedAction>,
    onAllow: (DispatchedAction) -> Unit,
    onDeny: (DispatchedAction, String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { action ->
            val taskTitle = when (action) {
                is DispatchedAction.Call -> "Call ${action.phoneNumber}"
                is DispatchedAction.Sms -> "Send SMS to ${action.phoneNumber}"
                is DispatchedAction.SetAlarm -> "Set alarm for ${"%02d:%02d".format(action.hour, action.minute)}"
                is DispatchedAction.OpenSettings -> "Open ${action.section} Settings"
                is DispatchedAction.SaveMemory -> "Save Memory to Device"
                is DispatchedAction.Backup -> when (action.target.uppercase()) {
                    "DROPBOX" -> "Back up chats to Dropbox"
                    "DEVICE" -> "Save backup on device"
                    else -> "Back up chats to Google Drive"
                }
                is DispatchedAction.LaunchAppTask -> "Run task on ${action.appName}"
            }
            val taskDetail = when (action) {
                is DispatchedAction.Call -> "Opens your phone dialer ready to call ${action.phoneNumber}."
                is DispatchedAction.Sms -> if (action.message.isNotBlank()) "Message: \"${action.message}\"" else "Opens your SMS app for ${action.phoneNumber}."
                is DispatchedAction.SetAlarm -> "Creates an alarm (${action.label}) in your Clock app."
                is DispatchedAction.OpenSettings -> "Opens your Android ${action.section} settings page."
                is DispatchedAction.SaveMemory -> "\"${action.fact}\""
                is DispatchedAction.Backup -> if (action.target.equals("DEVICE", ignoreCase = true)) {
                    "Writes an encrypted JSON snapshot of your chats and memories to device storage."
                } else {
                    "Prepares your chat & memory backup file so you can upload it directly to ${action.target}."
                }
                is DispatchedAction.LaunchAppTask -> buildString {
                    append("${action.taskDescription} (${action.packageName})")
                    if (action.payloadText.isNotBlank()) {
                        append("\nPayload: \"${action.payloadText}\"")
                    }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when (action) {
                                is DispatchedAction.Call -> Icons.Default.Call
                                is DispatchedAction.Sms -> Icons.Default.Sms
                                is DispatchedAction.SetAlarm -> Icons.Default.Alarm
                                is DispatchedAction.OpenSettings -> Icons.Default.Settings
                                is DispatchedAction.SaveMemory -> Icons.Default.AutoAwesome
                                is DispatchedAction.Backup -> Icons.Default.Backup
                                is DispatchedAction.LaunchAppTask -> Icons.Default.Apps
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "HUMAN AUTHORIZATION • ALLOW OR DENY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = taskTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                    Text(
                        text = taskDetail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onDeny(action, taskTitle) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("deny_task_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Deny")
                        }
                        Button(
                            onClick = { onAllow(action) },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("allow_task_button")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Allow")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTranscriptionBar(
    isListening: Boolean,
    partialText: String,
    rmsLevel: Float,
    errorText: String?,
    onStop: () -> Unit,
    onDismissError: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "micPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(550), RepeatMode.Reverse),
        label = "pulseAlpha"
    )
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        color = if (errorText != null) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        },
        border = BorderStroke(
            1.dp,
            if (errorText != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = null,
                tint = if (errorText != null) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = (pulse + rmsLevel).coerceIn(0.4f, 1f))
                }
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = errorText ?: partialText.ifBlank { "Listening... speak clearly for real-time transcription" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (isListening) {
                TextButton(onClick = onStop) {
                    Text("Stop")
                }
            } else if (errorText != null) {
                IconButton(onClick = onDismissError) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss voice error")
                }
            }
        }
    }
}

@Composable
private fun AttachedImageStrip(
    bitmap: Bitmap,
    onClear: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Attached frame preview",
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = "Vision frame attached (${bitmap.width}x${bitmap.height})",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onClear) {
            Icon(Icons.Default.Close, contentDescription = "Remove attached image")
        }
    }
}

@Composable
private fun CommandComposerBar(
    inputText: String,
    onInputChange: (String) -> Unit,
    isListening: Boolean,
    isBusy: Boolean,
    persona: AiPersona,
    onMicClick: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCameraClick,
                modifier = Modifier.testTag("camera_vision_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = stringResource(R.string.cd_camera_capture),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onGalleryClick,
                modifier = Modifier.testTag("gallery_picker_button")
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = "Attach image from gallery",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedTextField(
                value = inputText,
                onValueChange = onInputChange,
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_input_field"),
                placeholder = {
                    Text(
                        text = "Ask ${persona.displayName}...",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
            )
            IconButton(
                onClick = onMicClick,
                modifier = Modifier.testTag("mic_toggle_button")
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = stringResource(R.string.cd_mic_toggle),
                    tint = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                )
            }
            IconButton(
                onClick = onSend,
                enabled = !isBusy,
                modifier = Modifier.testTag("send_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = stringResource(R.string.cd_send_message),
                    tint = if (isBusy) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
        }
    }
}

@Composable
private fun SessionsSheetContent(
    sessions: List<ConversationSessionEntity>,
    activeSessionId: Long?,
    onSelect: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onCreateNew: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Local Conversation Channels",
                style = MaterialTheme.typography.titleLarge
            )
            Button(onClick = onCreateNew) {
                Text("New Channel")
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider()
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
        ) {
            items(sessions, key = { it.id }) { session ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(session.id) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (session.id == activeSessionId) FontWeight.Bold else FontWeight.Normal,
                            color = if (session.id == activeSessionId) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Text(
                            text = "${session.personaId.uppercase()} • ${session.engineId.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (sessions.size > 1) {
                        IconButton(onClick = { onDelete(session.id) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Delete conversation channel",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun QuickCommsDialog(
    onDismiss: () -> Unit,
    onDial: (String) -> Unit,
    onSms: (String, String) -> Unit
) {
    var phone by remember { mutableStateOf("") }
    var smsBody by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Direct Call & SMS Dispatch") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Launches Android's native system dialer or SMS composer with zero invasive background permissions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = smsBody,
                    onValueChange = { smsBody = it },
                    label = { Text("SMS Message (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onDial(phone) },
                    enabled = phone.isNotBlank()
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Dial")
                }
                Button(
                    onClick = { onSms(phone, smsBody) },
                    enabled = phone.isNotBlank()
                ) {
                    Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("SMS")
                }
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
private fun ExportGeneratorDialog(
    messageCount: Int,
    onDismiss: () -> Unit,
    onCopyTranscript: () -> Unit,
    onShareTranscript: () -> Unit,
    onSaveFormat: (ExportFormat) -> Unit,
    onShareFormat: (ExportFormat) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chat Share & Export Generator") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Export $messageCount messages as high-resolution 1200 DPI JPG, multi-page PDF, Word (.docx), or plain text.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCopyTranscript,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("copy_full_chat_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy All")
                    }
                    OutlinedButton(
                        onClick = onShareTranscript,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_full_chat_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share Txt")
                    }
                }
                HorizontalDivider()
                listOf(
                    Triple(ExportFormat.JPG_1200DPI, Icons.Default.Image, "1200 DPI JPG"),
                    Triple(ExportFormat.PDF, Icons.Default.PictureAsPdf, "PDF Document"),
                    Triple(ExportFormat.WORD_DOCX, Icons.Default.Description, "Word (.docx)")
                ).forEach { (fmt, icon, title) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(title, style = MaterialTheme.typography.titleSmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { onSaveFormat(fmt) }) {
                                Text("Save")
                            }
                            Button(onClick = { onShareFormat(fmt) }) {
                                Text("Share")
                            }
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
