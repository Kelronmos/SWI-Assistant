package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ChatMessageEntity
import com.example.data.local.SwiDatabase
import com.example.data.local.SwiRepository
import com.example.data.remote.MultiModelLlmService
import com.example.domain.AiPersona
import com.example.domain.LlmEngine
import com.example.domain.SwiGovernanceEngine
import com.example.localai.EndpointCircuitBreaker
import com.example.localai.GgufHeaderParser
import com.example.localai.LlamaNativeBridge
import com.example.localai.LocalAIConfiguration
import com.example.localai.LocalAIOrchestrator
import com.example.localai.LocalAiHealthState
import com.example.localai.LocalInferenceRequest
import com.example.localai.LocalInferenceSession
import com.example.localai.LocalModelLoader
import com.example.localai.LocalModelManager
import com.example.localai.LocalModelRegistry
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineLocalAiTest {
    private lateinit var context: Context
    private lateinit var db: SwiDatabase
    private lateinit var swiRepo: SwiRepository
    private lateinit var modelRegistry: LocalModelRegistry
    private lateinit var modelLoader: LocalModelLoader
    private lateinit var modelManager: LocalModelManager
    private lateinit var orchestrator: LocalAIOrchestrator

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SwiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        swiRepo = SwiRepository(db.swiDao())
        modelRegistry = LocalModelRegistry(swiRepo)
        modelLoader = LocalModelLoader(context)
        modelManager = LocalModelManager(context, modelRegistry, modelLoader)
        orchestrator = LocalAIOrchestrator(context, MultiModelLlmService(), modelManager)
        modelManager.modelsDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    @After
    fun teardown() {
        db.close()
        modelManager.modelsDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun buildSyntheticGgufBytes(
        arch: String = "llama",
        modelName: String = "SmolLM2-360M-Q4_K_M",
        contextLength: Int = 2048
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        fun writeIntLE(v: Int) {
            baos.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }
        fun writeLongLE(v: Long) {
            baos.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        }
        fun writeGgufString(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            writeLongLE(bytes.size.toLong())
            baos.write(bytes)
        }
        // Magic "GGUF" = 0x46554747
        writeIntLE(0x46554747)
        // Version 3
        writeIntLE(3)
        // Tensor count = 12
        writeLongLE(12L)
        // KV count = 3
        writeLongLE(3L)

        // KV 1: general.architecture = arch (type 8 = STRING)
        writeGgufString("general.architecture")
        writeIntLE(8)
        writeGgufString(arch)

        // KV 2: general.name = modelName (type 8 = STRING)
        writeGgufString("general.name")
        writeIntLE(8)
        writeGgufString(modelName)

        // KV 3: llama.context_length = contextLength (type 4 = UINT32)
        writeGgufString("$arch.context_length")
        writeIntLE(4)
        writeIntLE(contextLength)

        // Dummy tensor padding payload
        baos.write(ByteArray(128) { 0x2A })
        return baos.toByteArray()
    }

    @Test
    fun `config rejects legacy 12_0_0_1 typo and accepts localhost presets`() {
        val bad12 = LocalAIConfiguration.validateEndpoint("http://12.0.0.1:11434/v1/chat/completions")
        assertFalse(bad12.valid)
        assertEquals(LocalAiHealthState.LOCAL_ENDPOINT_INVALID, bad12.state)
        assertTrue(bad12.message.contains("12.0.0.1"))

        val blank = LocalAIConfiguration.validateEndpoint("")
        assertFalse(blank.valid)
        assertEquals(LocalAiHealthState.LOCAL_ENDPOINT_INVALID, blank.state)

        val localhost = LocalAIConfiguration.validateEndpoint(LocalAIConfiguration.DEFAULT_LOCALHOST_URL)
        assertTrue(localhost.valid)
        assertEquals("127.0.0.1", localhost.host)
        assertEquals(11434, localhost.port)

        val emu = LocalAIConfiguration.validateEndpoint(LocalAIConfiguration.EMULATOR_HOST_URL)
        assertTrue(emu.valid)
        assertEquals("10.0.2.2", emu.host)
    }

    @Test
    fun `endpoint diagnostics detects stopped service vs responsive local server`() = runTest {
        // Test unreachable port -> LOCAL_SERVICE_STOPPED
        val stopped = LocalAIConfiguration.runEndpointDiagnostics("http://127.0.0.1:59997", "llama3.2")
        assertEquals(LocalAiHealthState.LOCAL_SERVICE_STOPPED, stopped.overallState)
        assertFalse(stopped.tcpReachable)

        // Spin up local ephemeral ServerSocket responding to /v1/models
        val server = ServerSocket(0)
        val port = server.localPort
        val srvThread = thread(isDaemon = true) {
            runCatching {
                server.accept().use { sock ->
                    val reader = sock.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val json = """{"data":[{"id":"llama3.2"}]}"""
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${json.length}\r\nConnection: close\r\n\r\n$json"
                    sock.getOutputStream().write(resp.toByteArray())
                    sock.getOutputStream().flush()
                }
            }
        }
        try {
            val ready = LocalAIConfiguration.runEndpointDiagnostics("http://127.0.0.1:$port", "llama3.2")
            assertTrue(ready.tcpReachable)
            assertTrue(ready.serviceResponsive)
            assertEquals(LocalAiHealthState.LOCAL_READY, ready.overallState)
            assertTrue(ready.discoveredModels.contains("llama3.2"))
        } finally {
            server.close()
            srvThread.join(1000)
        }
    }

    @Test
    fun `circuit breaker opens after failures and resets cleanly`() {
        val cb = EndpointCircuitBreaker(failureThreshold = 3, cooldownMs = 60_000L)
        assertTrue(cb.canAttempt(1000L))
        cb.recordFailure(1000L)
        cb.recordFailure(1001L)
        assertTrue(cb.canAttempt(1002L))
        cb.recordFailure(1003L)
        assertFalse(cb.canAttempt(1004L))
        assertTrue(cb.canAttempt(62_000L))
        cb.reset()
        assertEquals(0, cb.currentFailureCount())
        assertTrue(cb.canAttempt(1004L))
    }

    @Test
    fun `GGUF header parser validates magic metadata and rejects fake or renamed files`() {
        val validBytes = buildSyntheticGgufBytes(arch = "qwen2", modelName = "Qwen2.5-0.5B", contextLength = 4096)
        val ok = GgufHeaderParser.parseBytes(validBytes, "qwen2.5-0.5b-q4_k_m.gguf")
        assertTrue(ok.validGgufMagic)
        assertEquals(3, ok.formatVersion)
        assertEquals("qwen2", ok.architecture)
        assertEquals("Qwen2.5-0.5B", ok.modelName)
        assertEquals(4096, ok.contextLength)

        val fakePdf = "%PDF-1.4\n1 0 obj\n<<>>".toByteArray()
        val bad = GgufHeaderParser.parseBytes(fakePdf, "renamed_fake.gguf")
        assertFalse(bad.validGgufMagic)
        assertNotNull(bad.errorReason)
    }

    @Test
    fun `model manager imports GGUF validates SHA256 verifies tampering and deletes cleanly`() = runTest {
        val tempSrc = File(context.cacheDir, "smollm2-q4_k_m.gguf")
        tempSrc.writeBytes(buildSyntheticGgufBytes())

        val imported = modelManager.importModelFromUri(Uri.fromFile(tempSrc), "smollm2-q4_k_m.gguf")
        assertTrue("Expected valid GGUF import to succeed", imported.isSuccess)
        val entity = imported.getOrThrow()
        assertEquals("VERIFIED", entity.verificationStatus)
        assertEquals(64, entity.sha256Hash.length)

        val verified = modelManager.verifyModel(entity.modelId)
        assertTrue(verified.isSuccess)

        // Corrupt file on disk -> verifyModel MUST fail!
        File(entity.localFilePath).appendBytes(byteArrayOf(0x01, 0x02, 0x03))
        val tampered = modelManager.verifyModel(entity.modelId)
        assertTrue(tampered.isFailure)

        modelManager.deleteModel(entity.modelId)
        assertFalse(File(entity.localFilePath).exists())
        assertEquals(0, modelRegistry.getAllModelsOnce().size)
    }

    @Test
    fun `memory preflight calculates conservative defaults and native bridge safely handles missing so`() {
        val smallPreflight = modelLoader.runMemoryPreflight(10L * 1024L * 1024L)
        assertEquals(1024, smallPreflight.recommendedContextLength)
        assertEquals(2, smallPreflight.recommendedThreads)
        assertEquals(96, smallPreflight.recommendedMaxTokens)

        val impossibleSize = modelLoader.runMemoryPreflight(999L * 1024L * 1024L * 1024L)
        assertFalse(impossibleSize.safeToLoad)
        assertNotNull(impossibleSize.warningMessage)

        val session = LocalInferenceSession("test-id", "/nonexistent", 1024, 2, nativeHandle = 0L)
        session.cancel()
        assertTrue(session.isCancelled)
        val genRes = session.generate("hello")
        assertTrue(genRes.isFailure)
        session.close()
        assertFalse(session.isActive)
        // Missing native .so in container never throws UnsatisfiedLinkError
        assertFalse(LlamaNativeBridge.isNativeLibraryBundled())
    }

    @Test
    fun `offline orchestrator answers LOCAL_LLAMA safely without crashing on 12_0_0_1`() = runTest {
        val trust = SwiGovernanceEngine.checkHardwareTrust()
        val req = LocalInferenceRequest(
            prompt = "Hello Joe, check my phone storage and battery",
            persona = AiPersona.JOE,
            preferredEngine = LlmEngine.LOCAL_LLAMA,
            history = emptyList(),
            memories = emptyList(),
            localEndpointUrl = "http://12.0.0.1:11434/v1/chat/completions",
            deviceOffline = true,
            hardwareTrust = trust
        )
        val outcome = orchestrator.routeAndGenerate(req) { }
        assertTrue(outcome.success)
        assertTrue(outcome.isOfflineExecution)
        assertEquals(LlmEngine.SWI_LOCAL, outcome.usedEngine)
        assertEquals(LocalAiHealthState.LOCAL_ENDPOINT_INVALID, outcome.healthState)
        assertNotNull(outcome.fallbackNote)
        assertFalse(outcome.canGrantFileAuthorization)
        assertFalse(outcome.canBypassHumanPermit)
        assertFalse(orchestrator.verifyModelOutputCannotAuthorize(outcome.text))
    }

    @Test
    fun `offline orchestrator handles airplane mode when cloud engine selected without network calls`() = runTest {
        val trust = SwiGovernanceEngine.checkHardwareTrust()
        val req = LocalInferenceRequest(
            prompt = "Remember my recovery checkpoint is clean",
            persona = AiPersona.ALITA,
            preferredEngine = LlmEngine.GEMINI,
            history = emptyList(),
            memories = emptyList(),
            deviceOffline = true,
            hardwareTrust = trust
        )
        val outcome = orchestrator.routeAndGenerate(req) { }
        assertTrue(outcome.success)
        assertTrue(outcome.isOfflineExecution)
        assertEquals(LlmEngine.SWI_LOCAL, outcome.usedEngine)
        assertTrue(outcome.text.contains("[ACTION:MEMORY|"))
    }
}
