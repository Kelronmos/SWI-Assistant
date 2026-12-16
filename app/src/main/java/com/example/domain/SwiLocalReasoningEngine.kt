package com.example.domain

import android.content.Context
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MemoryEntryEntity
import com.example.system.AuthorizedExternalApp
import com.example.system.DeviceControlManager
import com.example.system.SwiFolderBinding
import com.example.system.SwiWorkflowItem
import java.util.Locale

/**
 * Conversational On-Device SWI Reasoning & Task Clarification Engine
 * Translates natural conversation into verified Allow/Deny actions,
 * asks friendly clarifying questions with advice and options when unsure,
 * and integrates linked Memory/Workflow folders and Settings-authorized apps.
 */
object SwiLocalReasoningEngine {

    fun reasonOffline(
        context: Context,
        persona: AiPersona,
        prompt: String,
        history: List<ChatMessageEntity>,
        memories: List<MemoryEntryEntity>,
        hardwareTrust: HardwareTrustReport,
        extraDirective: String = "",
        swiFolders: List<SwiFolderBinding> = emptyList(),
        swiWorkflows: List<SwiWorkflowItem> = emptyList(),
        authorizedApps: List<AuthorizedExternalApp> = emptyList(),
        fullCrossAppAccessEnabled: Boolean = false
    ): String {
        val clean = prompt.trim()
        val lower = clean.lowercase(Locale.US)
        val telemetry = DeviceControlManager.readSystemTelemetry(context)

        // 1. Specific Remember / Memory command -> Allow/Deny verification
        if (lower.startsWith("remember ") || lower.contains("save to memory") || lower.contains("remember that ")) {
            val fact = clean
                .replace(Regex("(?i)^(please\\s+)?(remember that|remember|save to memory:?)[\\s]*"), "")
                .trim()
            if (fact.isNotEmpty()) {
                return buildString {
                    append("Got it! I can save that to your device memory right away:\n\"$fact\"\n\n")
                    append("Tap Allow below to store it safely on your phone, or Deny to skip.")
                    append("\n[ACTION:MEMORY|$fact]")
                }
            }
        }

        // 2. Specific Call with phone number -> Allow/Deny verification
        val callMatch = Regex("(?i)\\b(?:call|dial|ring)\\s+(\\+?[0-9\\-\\s]{5,18})").find(clean)
        if (callMatch != null) {
            val number = callMatch.groupValues[1].replace(" ", "")
            return "Sure! I've got the phone dialer ready to call $number. Please tap Allow below to open the dialer, or Deny to cancel.\n[ACTION:CALL|$number]"
        }
        if (lower == "call" || lower.contains("call someone") || lower.contains("make a call")) {
            return buildString {
                append("I'd be happy to help you place a call, though I didn't catch the phone number.\n\n")
                append("Tip: Tell me the exact number (like \"Call +15550199\"), or tap an option below.")
                append("\n[OPTION:Call +15550199|Call +15550199]")
                append("\n[OPTION:Send a Text Instead|Text +15550199 saying Hello!]")
            }
        }

        // 3. Specific SMS with phone number -> Allow/Deny verification
        val smsMatch = Regex("(?i)\\b(?:sms|text|message)\\s+(?:to\\s+)?(\\+?[0-9\\-]{5,18})\\s*(?:saying|:)?\\s*(.*)").find(clean)
        if (smsMatch != null) {
            val number = smsMatch.groupValues[1].trim()
            val body = smsMatch.groupValues[2].trim().ifBlank { "Hi there, just checking in." }
            return "Ready to send that message! Here is the draft for $number:\n\"$body\"\n\nTap Allow below to open your Messages app with this text, or Deny to edit it first.\n[ACTION:SMS|$number|$body]"
        }
        if (lower == "text" || lower == "sms" || lower == "send a message" || lower == "message") {
            return buildString {
                append("Sure, I can draft a text message for you — just let me know who it's for and what you'd like to say.\n\n")
                append("Advice: Sending via your native Messages app lets you double-check the recipient before hitting send.")
                append("\n[OPTION:Text +15550199 Check-In|Text +15550199 saying Checking in — all good here!]")
                append("\n[OPTION:Open Quick Call & SMS|Call +15550199]")
            }
        }

        // 4. Specific Alarm -> Allow/Deny verification; vague alarm -> Clarify with options
        val alarmMatch = Regex("(?i)\\b(?:set\\s+(?:an\\s+)?alarm|alarm|wake\\s+me)\\s+(?:for\\s+|at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?").find(clean)
        if (alarmMatch != null) {
            var hh = alarmMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 7
            val mm = alarmMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            val ampm = alarmMatch.groupValues[3].lowercase(Locale.US)
            if (ampm == "pm" && hh < 12) hh += 12
            if (ampm == "am" && hh == 12) hh = 0
            val timeStr = String.format(Locale.US, "%02d:%02d", hh, mm)
            return "I've set up an alarm for $timeStr. Tap Allow below if you'd like me to add it to your Clock app now, or Deny to cancel.\n[ACTION:ALARM|$hh|$mm|SWI Reminder]"
        }
        if (lower.contains("alarm") || lower.contains("timer") || lower.contains("wake me")) {
            return buildString {
                append("I can definitely set an alarm for you! What time would you like?\n\n")
                append("Here are a few quick picks, or just tell me the exact time (for example, \"Set alarm for 6:45 AM\"):")
                append("\n[OPTION:7:00 AM Morning|Set alarm for 7:00 am]")
                append("\n[OPTION:8:30 AM Work|Set alarm for 8:30 am]")
                append("\n[OPTION:6:00 PM Evening|Set alarm for 6:00 pm]")
            }
        }

        // 5. Cross-app task operation on apps added in Settings
        val grantedApps = authorizedApps.filter { it.authorizedByUser }
        val matchedApp = grantedApps.firstOrNull { app ->
            val shortPkg = app.packageName.substringAfterLast('.').lowercase(Locale.US)
            lower.contains(app.displayName.lowercase(Locale.US)) ||
                (shortPkg.length >= 3 && lower.contains(shortPkg))
        }
        if (matchedApp != null) {
            if (!fullCrossAppAccessEnabled) {
                return buildString {
                    append("I see ${matchedApp.displayName} in your app list, though SWI Cross-App Device Access is currently turned off in Settings.\n\n")
                    append("Advice: Turn on Full Cross-App Task Access in Settings first, or tap Allow below to open App Settings.")
                    append("\n[OPTION:Check My Folders|What workflows are in my linked folders?]")
                    append("\n[ACTION:SETTINGS|APP]")
                }
            }
            val payloadMatch = Regex("(?i)(?:saying|with|text|search|open|url|link|write|send)\\s+[\"']?([^\"']+)[\"']?$").find(clean)
            val extractedPayload = payloadMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
                .takeIf { it.lowercase(Locale.US) != matchedApp.displayName.lowercase(Locale.US) }
                .orEmpty()
            return buildString {
                append("Sure! Because ${matchedApp.displayName} is authorized in Settings, I've prepared this task for you:\n")
                append("• Target App: ${matchedApp.displayName} (${matchedApp.packageName})\n")
                append("• Requested Task: \"${clean.take(120)}\"\n\n")
                append("Please tap Allow below for human authorization to operate this task in ${matchedApp.displayName}, or choose another option.")
                append("\n[OPTION:Open ${matchedApp.displayName} Directly|Open ${matchedApp.displayName}]")
                append("\n[OPTION:Save Task to Memory|Remember workflow for ${matchedApp.displayName}: ${clean.take(80)}]")
                append("\n[ACTION:APP_TASK|${matchedApp.packageName}|${matchedApp.displayName}|${clean.take(100)}|$extractedPayload]")
            }
        }

        if (lower.contains("other app") || lower.contains("operate app") || lower.contains("run task on") ||
            lower.contains("authorized app") || lower.contains("workflow") || lower.contains("folder")
        ) {
            return buildString {
                if (swiFolders.isNotEmpty() || swiWorkflows.isNotEmpty()) {
                    append("Here is what you have linked in Settings for SWI Memory & Workflows:\n")
                    swiFolders.take(4).forEach { f ->
                        append("• Folder '${f.displayName}' (${f.purpose.label} • ${f.fileCount} files)\n")
                    }
                    if (swiWorkflows.isNotEmpty()) {
                        append("\nAvailable Workflows:\n")
                        swiWorkflows.take(3).forEach { w ->
                            append("• ${w.title} (from ${w.folderName})\n")
                        }
                    }
                    append("\n")
                } else {
                    append("You haven't linked any Memory/Workflow folders in Settings yet — once you add a folder there, I can read your notes and workflows automatically.\n\n")
                }

                if (grantedApps.isNotEmpty() && fullCrossAppAccessEnabled) {
                    append("Authorized Apps ready for Human-Approved tasks: ${grantedApps.joinToString { it.displayName }}.\n")
                    append("Tap any option below to start, and I'll still ask you to Allow or Deny before opening the app:")
                    grantedApps.take(3).forEach { app ->
                        append("\n[OPTION:Run task on ${app.displayName}|Open ${app.displayName}]")
                    }
                } else {
                    append("To let SWI run tasks on other apps, add those apps and enable Cross-App Device Access in Settings. Tap Allow below if you want me to open App Settings.")
                    append("\n[ACTION:SETTINGS|APP]")
                }

                swiWorkflows.take(2).forEach { wf ->
                    append("\n[OPTION:Run ${wf.title}|${wf.instruction.take(120)}]")
                }
            }
        }

        // 6. Settings & Phone controls
        if (lower.contains("wifi") || lower.contains("wi-fi")) {
            return "I can open your phone's Wi-Fi settings for you so you can switch networks. Tap Allow below to continue.\n[ACTION:SETTINGS|WIFI]"
        }
        if (lower.contains("bluetooth")) {
            return "I can jump straight to your Bluetooth settings so you can pair or manage devices. Tap Allow below to open it.\n[ACTION:SETTINGS|BLUETOOTH]"
        }
        if (lower.contains("assistant settings") || lower.contains("assistant permit") || lower.contains("default assistant")) {
            return "To let me handle phone tasks as your default assistant, we can open Android's Digital Assistant settings. Tap Allow below when you're ready.\n[ACTION:SETTINGS|ASSISTANT]"
        }

        // 6. Backups: Drive, Dropbox, Google, Device, or SWI Storage
        if (lower.contains("backup") || lower.contains("back up") || lower.contains("swi storage") ||
            lower.contains("dropbox") || lower.contains("google drive")
        ) {
            return when {
                lower.contains("swi storage") || lower.contains("buy") -> buildString {
                    append("Good question! Managed SWI Cloud Storage is still under active development and isn't ready for purchase yet.\n\n")
                    append("In the meantime, all your chats and memories stay safely stored on your device, and I recommend backing up a copy to Google Drive, Dropbox, or your local folder. Would you like me to prepare one now?")
                    append("\n[OPTION:Back up to Google Drive|Back up my chats to Google Drive]")
                    append("\n[OPTION:Back up to Dropbox|Back up my chats to Dropbox]")
                    append("\n[OPTION:Save On-Device Now|Save a backup snapshot on this device]")
                }
                lower.contains("dropbox") -> {
                    "I've gathered your chats and saved memories into a portable backup file ready for Dropbox. Tap Allow below to save or send it to your Dropbox account.\n[ACTION:BACKUP|DROPBOX]"
                }
                lower.contains("drive") || lower.contains("google") -> {
                    "I've packaged your conversations and memories into a backup file ready for Google Drive. Tap Allow below to pick your Drive folder or share it to Drive.\n[ACTION:BACKUP|DRIVE]"
                }
                lower.contains("device") || lower.contains("local") || lower.contains("snapshot") -> {
                    "I can create an encrypted snapshot right inside your phone's storage. Tap Allow below to save it now.\n[ACTION:BACKUP|DEVICE]"
                }
                else -> buildString {
                    append("Your chats and memories are already saved automatically on this device. Keeping a cloud copy is smart in case you change phones — just note that SWI Managed Storage is still under development.\n\n")
                    append("Where would you like to back up today?")
                    append("\n[OPTION:Google Drive|Back up my chats to Google Drive]")
                    append("\n[OPTION:Dropbox|Back up my chats to Dropbox]")
                    append("\n[OPTION:On-Device Snapshot|Save a backup snapshot on this device]")
                }
            }
        }

        // 7. Memory recall & relevant facts
        val promptTokens = clean.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length > 2 }
            .toSet()

        val rankedMemories = memories.mapNotNull { mem ->
            val memTokens = mem.fact.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).toSet()
            val hits = (promptTokens intersect memTokens).size
            if (hits > 0 || memories.size <= 4) mem to hits else null
        }.sortedByDescending { it.second }.take(4).map { it.first }

        // 8. Technical diagnostics ONLY when explicitly requested, still phrased warmly
        if (lower.contains("audit") || lower.contains("security") || lower.contains("boot") || lower.contains("trust")) {
            return buildString {
                append("Here's a quick check on your phone's security health:\n\n")
                append("• Key Storage: ${hardwareTrust.securityLevelLabel} (${if (hardwareTrust.insideSecureHardware) "Hardware protected" else "Software"})\n")
                append("• Verified Boot: ${hardwareTrust.verifiedBootState} (Flash locked: ${hardwareTrust.flashLockedProp})\n")
                append("• Security Patch: ${hardwareTrust.securityPatch}\n\n")
                append("Everything looks steady! Would you like to check battery & storage too, or back up your audit history?")
                append("\n[OPTION:Check Storage & Battery|Check my phone storage and battery]")
                append("\n[OPTION:Back up to Google Drive|Back up my chats to Google Drive]")
            }
        }

        if (lower.contains("ram") || lower.contains("storage") || lower.contains("battery") || lower.contains("health")) {
            return buildString {
                append("Your ${telemetry.deviceModel} is running smoothly right now:\n\n")
                append("• Battery: ${telemetry.batteryPercent}% (${if (telemetry.isCharging) "charging" else "on battery"})\n")
                append("• Free Storage: ${String.format(Locale.US, "%.1f", telemetry.storageFreeGb)} GB available out of ${String.format(Locale.US, "%.1f", telemetry.storageTotalGb)} GB\n")
                append("• Memory Used: ${telemetry.ramUsedMb} MB of ${telemetry.ramTotalMb} MB\n")
                append("• Connection: ${telemetry.networkTransport}")
                if (rankedMemories.isNotEmpty()) {
                    append("\n\nSomething I remember for you:\n")
                    rankedMemories.take(2).forEach { append("• ${it.fact}\n") }
                }
            }
        }

        if (lower.contains("fastboot") || lower.contains("bootloader") || lower.contains("recovery") || lower.contains("twrp")) {
            return buildString {
                append("Here is the safest step-by-step approach before making any bootloader or recovery changes:\n\n")
                append("1. Back up all your chats and personal files first — unlocking the bootloader erases device data.\n")
                append("2. Turn on OEM Unlocking and USB Debugging in Developer Options.\n")
                append("3. Verify your recovery `.img` checksum in the Recovery tab before flashing from a computer.\n\n")
                append("Advice: Want me to back up your SWI chats to Google Drive or Dropbox before you start?")
                append("\n[OPTION:Back up to Drive First|Back up my chats to Google Drive]")
                append("\n[OPTION:Save Local Snapshot|Save a backup snapshot on this device]")
            }
        }

        if (lower.contains("summarize") || lower.contains("fuse") || lower.contains("recap")) {
            val recent = history.takeLast(6).filter { it.role == "assistant" }
            return if (recent.isEmpty()) {
                "We're just getting started in this chat! Once we talk a bit more, I can summarize key takeaways for you anytime."
            } else {
                buildString {
                    append("Here's a friendly recap of what we've covered so far:\n\n")
                    recent.takeLast(3).forEach { msg ->
                        append("• ${msg.content.replace('\n', ' ').take(150)}...\n")
                    }
                    append("\nWant me to save a backup copy of this conversation?")
                    append("\n[OPTION:Save to Google Drive|Back up my chats to Google Drive]")
                    append("\n[OPTION:Remember Key Point|Remember the summary of today's chat]")
                }
            }
        }

        // 9. Ambiguous / short / greeting / undefined command -> conversational clarification + options
        val wordCount = clean.split(Regex("\\s+")).filter { it.isNotBlank() }.size
        if (lower in setOf("hi", "hello", "hey", "help", "what can you do", "menu", "options", "start") || wordCount <= 2) {
            return buildString {
                append("Hey! ${persona.displayName} here — happy to help. Since your request was brief, here are a few things I can help you with right now (and I'll always ask you to Allow or Deny before taking any action on your phone):\n")
                if (rankedMemories.isNotEmpty()) {
                    append("\nBy the way, I still remember: \"${rankedMemories.first().fact}\"\n")
                }
                append("\n[OPTION:Back up Chats|Where can I back up my chats?]")
                append("\n[OPTION:Set an Alarm|Set an alarm]")
                append("\n[OPTION:Check Phone Health|Check my phone storage and battery]")
                append("\n[OPTION:Save a Memory|Remember that I prefer Google Drive backups]")
            }
        }

        // 10. General natural offline conversation
        return buildString {
            append("I heard you: \"${clean.take(180)}\".\n\n")
            if (rankedMemories.isNotEmpty()) {
                append("From your saved device memory, I remember:\n")
                rankedMemories.take(2).forEach { append("• ${it.fact}\n") }
                append("\n")
            }
            if (extraDirective.isNotBlank()) {
                append("Keeping your custom preference in mind (${extraDirective.take(80)}). ")
            }
            append("I'm currently running offline on your device so your data stays private. If you meant for me to carry out a specific phone action — like calling, texting, setting an alarm, or backing up to Google Drive/Dropbox — just tell me the details or pick an option below!")
            append("\n[OPTION:Back up Chats|Where can I back up my chats?]")
            append("\n[OPTION:Set an Alarm|Set an alarm]")
            append("\n[OPTION:Send a Text|Send a message]")
        }
    }
}
