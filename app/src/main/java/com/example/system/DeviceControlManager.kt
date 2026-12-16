package com.example.system

import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.Settings
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ConversationSessionEntity
import com.example.data.local.GovernanceAuditEntity
import com.example.data.local.MemoryEntryEntity
import com.example.data.local.SwiRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class DeviceTelemetrySnapshot(
    val deviceModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val ramUsedMb: Long,
    val ramTotalMb: Long,
    val storageFreeGb: Double,
    val storageTotalGb: Double,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val batteryTempC: Float,
    val networkTransport: String
)

object DeviceControlManager {

    fun launchDialer(context: Context, phoneNumber: String): Boolean {
        val clean = phoneNumber.trim()
        if (clean.isEmpty()) return false
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(clean)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun launchSmsComposer(context: Context, phoneNumber: String, message: String): Boolean {
        val clean = phoneNumber.trim()
        if (clean.isEmpty()) return false
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(clean)}")).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun openDeveloperSettings(context: Context): Boolean {
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(devIntent) }.isSuccess) return true
        val fallback = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(fallback) }.isSuccess
    }

    fun isDefaultAssistantHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                return rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
            }
        }
        return false
    }

    fun openAssistantSettings(context: Context): Boolean {
        val voiceIntent = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(voiceIntent) }.isSuccess) return true
        val fallback = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(fallback) }.isSuccess
    }

    fun launchSetAlarm(context: Context, hour: Int, minute: Int, label: String): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "SWI Assistant Alarm" })
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun openSystemSettingsSection(context: Context, section: String): Boolean {
        val action = when (section.uppercase()) {
            "WIFI" -> Settings.ACTION_WIFI_SETTINGS
            "BLUETOOTH" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "ASSISTANT", "VOICE" -> Settings.ACTION_VOICE_INPUT_SETTINGS
            "USAGE", "APP_ACCESS" -> Settings.ACTION_USAGE_ACCESS_SETTINGS
            "SECURITY" -> Settings.ACTION_SECURITY_SETTINGS
            "APP" -> Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val intent = if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
            Intent(action, Uri.fromParts("package", context.packageName, null))
        } else {
            Intent(action)
        }.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    data class CompanionAiAppInfo(
        val packageName: String,
        val displayName: String,
        val isInstalled: Boolean
    )

    data class InstalledLauncherAppInfo(
        val packageName: String,
        val displayName: String
    )

    fun listInstalledLauncherApps(context: Context): List<InstalledLauncherAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(mainIntent, 0) }.getOrDefault(emptyList())
        return resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            if (pkg == context.packageName) return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
            InstalledLauncherAppInfo(packageName = pkg, displayName = label)
        }
            .distinctBy { it.packageName }
            .sortedBy { it.displayName.lowercase() }
    }

    fun executeAppTask(
        context: Context,
        packageName: String,
        taskDescription: String,
        payloadText: String = ""
    ): Boolean {
        val cleanPkg = packageName.trim()
        val payload = payloadText.trim()
        if (cleanPkg.isEmpty()) return false

        // 1. URL or deep-link URI targeted to the authorized app
        if (payload.startsWith("http://", ignoreCase = true) ||
            payload.startsWith("https://", ignoreCase = true) ||
            payload.startsWith("geo:", ignoreCase = true) ||
            payload.startsWith("mailto:", ignoreCase = true)
        ) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(payload)).apply {
                setPackage(cleanPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(viewIntent) }.isSuccess) return true
        }

        // 2. If task asks to send/draft/share/compose text into the app, try targeted ACTION_SEND
        val lowerTask = taskDescription.lowercase()
        if (payload.isNotEmpty() &&
            (lowerTask.contains("send") || lowerTask.contains("share") || lowerTask.contains("draft") ||
                lowerTask.contains("post") || lowerTask.contains("write") || lowerTask.contains("message"))
        ) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, payload)
                setPackage(cleanPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(sendIntent) }.isSuccess) return true
        }

        // 3. Copy optional payload to clipboard so it's ready to paste cleanly inside the app
        if (payload.isNotEmpty()) {
            ChatDocumentExporter.copyToClipboard(context, "SWI Task Input", payload)
        }

        // 4. Launch the authorized app directly
        return launchCompanionApp(context, cleanPkg)
    }

    fun detectCompanionAiApps(context: Context): List<CompanionAiAppInfo> {
        val candidates = listOf(
            "com.google.android.apps.bard" to "Google Gemini",
            "com.openai.chatgpt" to "ChatGPT",
            "com.anthropic.claude" to "Claude",
            "ai.x.grok" to "Grok",
            "ai.perplexity.app.android" to "Perplexity"
        )
        val pm = context.packageManager
        return candidates.map { (pkg, label) ->
            val installed = runCatching {
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
            CompanionAiAppInfo(packageName = pkg, displayName = label, isInstalled = installed)
        }
    }

    fun launchCompanionApp(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    fun readSystemTelemetry(context: Context): DeviceTelemetrySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val ramTotalMb = memInfo.totalMem / (1024L * 1024L)
        val ramAvailMb = memInfo.availMem / (1024L * 1024L)
        val ramUsedMb = (ramTotalMb - ramAvailMb).coerceAtLeast(0L)

        val stat = StatFs(Environment.getDataDirectory().path)
        val totalBytes = stat.blockCountLong * stat.blockSizeLong
        val freeBytes = stat.availableBlocksLong * stat.blockSizeLong
        val storageTotalGb = totalBytes / (1024.0 * 1024.0 * 1024.0)
        val storageFreeGb = freeBytes / (1024.0 * 1024.0 * 1024.0)

        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(net)
        val transport = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }

        return DeviceTelemetrySnapshot(
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            ramUsedMb = ramUsedMb,
            ramTotalMb = ramTotalMb,
            storageFreeGb = storageFreeGb,
            storageTotalGb = storageTotalGb,
            batteryPercent = batteryPct,
            isCharging = isCharging,
            batteryTempC = tempC,
            networkTransport = transport
        )
    }

    suspend fun computeUriSha256(context: Context, uri: Uri): Result<Pair<String, Long>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        totalBytes += read
                    }
                } ?: error("Unable to open selected file stream.")
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                hex to totalBytes
            }
        }

    fun serializeBackupSnapshot(
        sessions: List<ConversationSessionEntity>,
        messages: List<ChatMessageEntity>,
        memories: List<MemoryEntryEntity>,
        audits: List<GovernanceAuditEntity>
    ): String {
        val root = JSONObject()
        root.put("schema", "swi-governance-backup-v1")
        root.put("exportedAt", System.currentTimeMillis())
        root.put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")

        val sessionsArr = JSONArray()
        sessions.forEach { s ->
            sessionsArr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("title", s.title)
                    .put("personaId", s.personaId)
                    .put("engineId", s.engineId)
                    .put("updatedAt", s.updatedAt)
            )
        }
        root.put("sessions", sessionsArr)

        val messagesArr = JSONArray()
        messages.forEach { m ->
            messagesArr.put(
                JSONObject()
                    .put("sessionId", m.sessionId)
                    .put("role", m.role)
                    .put("personaId", m.personaId)
                    .put("engineId", m.engineId)
                    .put("modelLabel", m.modelLabel)
                    .put("content", m.content)
                    .put("governanceStatus", m.governanceStatus)
                    .put("createdAt", m.createdAt)
            )
        }
        root.put("messages", messagesArr)

        val memoriesArr = JSONArray()
        memories.forEach { mem ->
            memoriesArr.put(
                JSONObject()
                    .put("personaScope", mem.personaScope)
                    .put("category", mem.category)
                    .put("fact", mem.fact)
                    .put("importance", mem.importance)
                    .put("createdAt", mem.createdAt)
            )
        }
        root.put("memories", memoriesArr)

        val auditsArr = JSONArray()
        audits.forEach { a ->
            auditsArr.put(
                JSONObject()
                    .put("eventType", a.eventType)
                    .put("actor", a.actor)
                    .put("summary", a.summary)
                    .put("sha256Hash", a.sha256Hash)
                    .put("status", a.status)
                    .put("timestamp", a.timestamp)
            )
        }
        root.put("audits", auditsArr)

        return root.toString(2)
    }

    suspend fun writeLocalArchive(context: Context, filename: String, jsonPayload: String): Pair<File, String> =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "backups").apply { mkdirs() }
            val file = File(dir, filename)
            file.writeText(jsonPayload, Charsets.UTF_8)
            val hash = SwiRepository.sha256(jsonPayload)
            file to hash
        }
}
