package com.example.localai

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import com.example.data.local.LocalAiModelEntity
import com.example.data.local.SwiRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID

data class GgufInspectionResult(
    val validGgufMagic: Boolean,
    val formatVersion: Int,
    val tensorCount: Long,
    val kvCount: Long,
    val architecture: String,
    val modelName: String,
    val contextLength: Int,
    val quantizationHint: String,
    val errorReason: String? = null
)

data class MemoryPreflightResult(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val estimatedRequiredMb: Long,
    val safeToLoad: Boolean,
    val recommendedContextLength: Int,
    val recommendedThreads: Int,
    val recommendedMaxTokens: Int,
    val warningMessage: String? = null
)

/**
 * Genuine binary GGUF header parser (magic 0x46554747 == "GGUF").
 * Rejects renamed PDFs, text files, zip archives, and truncated headers.
 */
object GgufHeaderParser {
    private const val GGUF_MAGIC_LE = 0x46554747
    private const val GGUF_VALUE_TYPE_UINT32 = 4
    private const val GGUF_VALUE_TYPE_STRING = 8

    fun parseStream(input: InputStream, fileNameHint: String = "model.gguf"): GgufInspectionResult {
        val headerBuf = ByteArray(1024 * 64)
        var totalRead = 0
        while (totalRead < headerBuf.size) {
            val r = input.read(headerBuf, totalRead, headerBuf.size - totalRead)
            if (r <= 0) break
            totalRead += r
        }
        return parseBytes(headerBuf.copyOf(totalRead), fileNameHint)
    }

    fun parseBytes(bytes: ByteArray, fileNameHint: String = "model.gguf"): GgufInspectionResult {
        if (bytes.size < 24) {
            return GgufInspectionResult(
                validGgufMagic = false,
                formatVersion = 0,
                tensorCount = 0L,
                kvCount = 0L,
                architecture = "unknown",
                modelName = fileNameHint,
                contextLength = 0,
                quantizationHint = "UNKNOWN",
                errorReason = "File too small (${bytes.size} bytes) to contain a valid GGUF header."
            )
        }

        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        if (magic != GGUF_MAGIC_LE) {
            return GgufInspectionResult(
                validGgufMagic = false,
                formatVersion = 0,
                tensorCount = 0L,
                kvCount = 0L,
                architecture = "unknown",
                modelName = fileNameHint,
                contextLength = 0,
                quantizationHint = "INVALID",
                errorReason = "Invalid GGUF magic header (0x${magic.toUInt().toString(16)} != GGUF). Refusing renamed or non-GGUF file."
            )
        }

        val version = bb.int
        if (version !in 1..3) {
            return GgufInspectionResult(
                validGgufMagic = false,
                formatVersion = version,
                tensorCount = 0L,
                kvCount = 0L,
                architecture = "unknown",
                modelName = fileNameHint,
                contextLength = 0,
                quantizationHint = "UNSUPPORTED_V$version",
                errorReason = "Unsupported GGUF format version $version (expected v2 or v3)."
            )
        }

        val tensorCount = bb.long
        val kvCount = bb.long
        if (tensorCount < 0L || kvCount < 0L || tensorCount > 1_000_000L || kvCount > 1_000_000L) {
            return GgufInspectionResult(
                validGgufMagic = false,
                formatVersion = version,
                tensorCount = tensorCount,
                kvCount = kvCount,
                architecture = "unknown",
                modelName = fileNameHint,
                contextLength = 0,
                quantizationHint = "CORRUPTED",
                errorReason = "Corrupted GGUF tensor/metadata count (tensors=$tensorCount, kv=$kvCount)."
            )
        }

        var arch = "llama"
        var modelName = fileNameHint.substringBeforeLast('.')
        var ctxLen = LocalAIConfiguration.CONSERVATIVE_CONTEXT_LENGTH
        val quant = inferQuantFromFilename(fileNameHint)

        runCatching {
            val maxEntries = minOf(kvCount.toInt(), 32)
            for (i in 0 until maxEntries) {
                if (bb.remaining() < 12) break
                val keyLen = bb.long.toInt()
                if (keyLen <= 0 || keyLen > 256 || bb.remaining() < keyLen + 4) break
                val keyBytes = ByteArray(keyLen)
                bb.get(keyBytes)
                val key = String(keyBytes, Charsets.UTF_8)
                val valType = bb.int
                when (valType) {
                    GGUF_VALUE_TYPE_STRING -> {
                        if (bb.remaining() < 8) break
                        val strLen = bb.long.toInt()
                        if (strLen < 0 || strLen > 4096 || bb.remaining() < strLen) break
                        val strBytes = ByteArray(strLen)
                        bb.get(strBytes)
                        val strVal = String(strBytes, Charsets.UTF_8)
                        if (key == "general.architecture" && strVal.isNotBlank()) arch = strVal
                        if (key == "general.name" && strVal.isNotBlank()) modelName = strVal
                    }
                    GGUF_VALUE_TYPE_UINT32 -> {
                        if (bb.remaining() < 4) break
                        val u32 = bb.int
                        if (key.endsWith(".context_length") && u32 > 0) ctxLen = u32
                    }
                    else -> break
                }
            }
        }

        return GgufInspectionResult(
            validGgufMagic = true,
            formatVersion = version,
            tensorCount = tensorCount,
            kvCount = kvCount,
            architecture = arch,
            modelName = modelName,
            contextLength = ctxLen,
            quantizationHint = quant
        )
    }

    fun inferQuantFromFilename(name: String): String {
        val upper = name.uppercase()
        val match = Regex("Q[2-8]_[0-9A-Z_]+|F16|F32|IQ[1-4]_[A-Z]+").find(upper)
        return match?.value ?: "Q4_K_M"
    }
}

class LocalModelRegistry(
    private val swiRepository: SwiRepository
) {
    val models: Flow<List<LocalAiModelEntity>> = swiRepository.localAiModels

    suspend fun getAllModelsOnce(): List<LocalAiModelEntity> = swiRepository.getLocalAiModelsOnce()
    suspend fun getModel(modelId: String): LocalAiModelEntity? = swiRepository.getLocalAiModel(modelId)
    suspend fun saveModel(entity: LocalAiModelEntity) = swiRepository.upsertLocalAiModel(entity)

    suspend fun updateLoadState(modelId: String, loadingStatus: String, verificationStatus: String? = null) {
        val existing = getModel(modelId) ?: return
        saveModel(
            existing.copy(
                loadingStatus = loadingStatus,
                verificationStatus = verificationStatus ?: existing.verificationStatus,
                lastUsedAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteModel(modelId: String) = swiRepository.deleteLocalAiModel(modelId)
}

class LocalModelLoader(
    private val context: Context
) {
    fun runMemoryPreflight(fileSizeBytes: Long): MemoryPreflightResult {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val totalMb = info.totalMem / (1024L * 1024L)
        val availMb = info.availMem / (1024L * 1024L)
        val modelMb = (fileSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
        val estimatedReqMb = modelMb + 256L
        val safe = availMb >= estimatedReqMb && !info.lowMemory
        val warning = if (!safe) {
            "Insufficient free RAM for safe load: needs ~${estimatedReqMb}MB, available ${availMb}MB (total ${totalMb}MB)."
        } else {
            null
        }
        return MemoryPreflightResult(
            totalRamMb = totalMb,
            availableRamMb = availMb,
            estimatedRequiredMb = estimatedReqMb,
            safeToLoad = safe,
            recommendedContextLength = LocalAIConfiguration.CONSERVATIVE_CONTEXT_LENGTH,
            recommendedThreads = LocalAIConfiguration.CONSERVATIVE_THREADS,
            recommendedMaxTokens = LocalAIConfiguration.CONSERVATIVE_MAX_OUTPUT_TOKENS,
            warningMessage = warning
        )
    }

    fun checkAbiCompatibility(): Pair<Boolean, String> {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val hasArm64Or64 = abis.any { it.contains("arm64", ignoreCase = true) || it.contains("x86_64", ignoreCase = true) }
        return hasArm64Or64 to abis.joinToString(", ").ifBlank { "unknown" }
    }

    suspend fun loadModelSession(
        entity: LocalAiModelEntity
    ): Result<LocalInferenceSession> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(entity.localFilePath)
            require(file.exists() && file.isFile) { "Model file missing on disk: ${entity.fileName}" }

            val header = file.inputStream().use { GgufHeaderParser.parseStream(it, entity.fileName) }
            require(header.validGgufMagic) { header.errorReason ?: "Invalid GGUF header" }

            val actualSha = computeFileSha256(file)
            require(actualSha.equals(entity.sha256Hash, ignoreCase = true)) {
                "SHA-256 verification failed for ${entity.fileName}: file modified or corrupted."
            }

            val mem = runMemoryPreflight(file.length())
            require(mem.safeToLoad) { mem.warningMessage ?: "Low memory preflight refusal" }

            val handle = if (LlamaNativeBridge.isNativeLibraryBundled()) {
                val h = LlamaNativeBridge.nativeInitialize(
                    file.absolutePath,
                    minOf(entity.contextLength.coerceAtLeast(256), LocalAIConfiguration.CONSERVATIVE_CONTEXT_LENGTH),
                    LocalAIConfiguration.CONSERVATIVE_THREADS
                )
                require(h != 0L) { "llama_swi native initialization returned null context" }
                h
            } else {
                0L
            }

            LocalInferenceSession(
                modelId = entity.modelId,
                modelPath = file.absolutePath,
                contextLength = minOf(entity.contextLength, LocalAIConfiguration.CONSERVATIVE_CONTEXT_LENGTH),
                threads = LocalAIConfiguration.CONSERVATIVE_THREADS,
                nativeHandle = handle
            )
        }
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

class LocalModelManager(
    private val context: Context,
    private val registry: LocalModelRegistry,
    private val loader: LocalModelLoader
) {
    val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    val models: Flow<List<LocalAiModelEntity>> = registry.models

    private val _activeSession = MutableStateFlow<LocalInferenceSession?>(null)
    val activeSession: StateFlow<LocalInferenceSession?> = _activeSession.asStateFlow()

    private val _selectedModelId = MutableStateFlow<String?>(null)
    val selectedModelId: StateFlow<String?> = _selectedModelId.asStateFlow()

    suspend fun importModelFromUri(uri: Uri, displayName: String): Result<LocalAiModelEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanName = displayName.trim().ifBlank { "imported_model.gguf" }
                val destFile = File(modelsDir, "${System.currentTimeMillis()}_${cleanName.replace(Regex("[^A-Za-z0-9._-]"), "_")}")

                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            digest.update(buf, 0, read)
                            out.write(buf, 0, read)
                            totalBytes += read
                        }
                        out.flush()
                    }
                } ?: error("Unable to read selected model stream")

                val header = destFile.inputStream().use { GgufHeaderParser.parseStream(it, cleanName) }
                if (!header.validGgufMagic) {
                    destFile.delete()
                    error(header.errorReason ?: "Selected file is not a valid GGUF model.")
                }

                val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
                val (_, abiLabel) = loader.checkAbiCompatibility()
                val mem = loader.runMemoryPreflight(totalBytes)
                val entity = LocalAiModelEntity(
                    modelId = "gguf-${UUID.randomUUID().toString().take(8)}",
                    modelName = header.modelName,
                    modelFamily = header.architecture,
                    fileName = cleanName,
                    localFilePath = destFile.absolutePath,
                    sizeBytes = totalBytes,
                    sha256Hash = shaHex,
                    quantization = header.quantizationHint,
                    architecture = abiLabel,
                    contextLength = header.contextLength,
                    ggufVersion = header.formatVersion,
                    verificationStatus = "VERIFIED",
                    availabilityStatus = if (mem.safeToLoad) "OFFLINE_READY" else "INSUFFICIENT_RAM",
                    loadingStatus = "UNLOADED"
                )
                registry.saveModel(entity)
                _selectedModelId.value = entity.modelId
                entity
            }
        }

    suspend fun verifyModel(modelId: String): Result<LocalAiModelEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val model = registry.getModel(modelId) ?: error("Model not found in registry")
            val file = File(model.localFilePath)
            require(file.exists()) { "Model file missing on disk" }
            val header = file.inputStream().use { GgufHeaderParser.parseStream(it, model.fileName) }
            require(header.validGgufMagic) { header.errorReason ?: "Invalid GGUF header" }
            val actualSha = loader.computeFileSha256(file)
            val matches = actualSha.equals(model.sha256Hash, ignoreCase = true)
            val updated = model.copy(
                verificationStatus = if (matches) "VERIFIED" else "CORRUPTED",
                availabilityStatus = if (matches) "OFFLINE_READY" else "CORRUPTED",
                loadingStatus = if (matches) model.loadingStatus else "ERROR"
            )
            registry.saveModel(updated)
            require(matches) { "Checksum mismatch! Expected ${model.sha256Hash.take(12)}, got ${actualSha.take(12)}" }
            updated
        }
    }

    suspend fun loadModel(modelId: String): Result<LocalInferenceSession> {
        val model = registry.getModel(modelId)
            ?: return Result.failure(IllegalArgumentException("Model $modelId not found"))
        registry.updateLoadState(modelId, "LOADING")
        _activeSession.value?.close()
        _activeSession.value = null

        val sessionRes = loader.loadModelSession(model)
        if (sessionRes.isSuccess) {
            val session = sessionRes.getOrThrow()
            _activeSession.value = session
            _selectedModelId.value = modelId
            val stateLabel = if (LlamaNativeBridge.isNativeLibraryBundled()) "LOADED" else "VERIFIED_STAGED"
            registry.updateLoadState(modelId, stateLabel, verificationStatus = "VERIFIED")
        } else {
            registry.updateLoadState(modelId, "ERROR")
        }
        return sessionRes
    }

    suspend fun unloadActiveModel() {
        val current = _activeSession.value
        current?.close()
        _activeSession.value = null
        current?.modelId?.let { registry.updateLoadState(it, "UNLOADED") }
    }

    suspend fun deleteModel(modelId: String) = withContext(Dispatchers.IO) {
        if (_activeSession.value?.modelId == modelId) {
            unloadActiveModel()
        }
        registry.getModel(modelId)?.let { entity ->
            runCatching { File(entity.localFilePath).delete() }
        }
        registry.deleteModel(modelId)
        if (_selectedModelId.value == modelId) {
            _selectedModelId.value = null
        }
    }

    fun selectModel(modelId: String) {
        _selectedModelId.value = modelId
    }
}
