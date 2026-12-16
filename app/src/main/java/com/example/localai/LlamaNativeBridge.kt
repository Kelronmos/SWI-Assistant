package com.example.localai

import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean

/**
 * JNI bridge for embedded llama.cpp (`libllama_swi.so`).
 * Detects safely at runtime whether native JNI libraries are compiled into the APK;
 * NEVER throws unhandled UnsatisfiedLinkError and NEVER claims native inference ran if `.so` is absent.
 */
object LlamaNativeBridge {
    private val libraryLoaded: Boolean by lazy {
        runCatching {
            System.loadLibrary("llama_swi")
            true
        }.getOrDefault(false)
    }

    fun isNativeLibraryBundled(): Boolean = libraryLoaded

    fun supportedAbis(): List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()

    external fun nativeInitialize(modelPath: String, contextLength: Int, threads: Int): Long
    external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float
    ): String

    external fun nativeCancel(handle: Long)
    external fun nativeUnload(handle: Long)
    external fun nativeGetStatus(handle: Long): String
}

class LocalInferenceSession(
    val modelId: String,
    val modelPath: String,
    val contextLength: Int,
    val threads: Int,
    private val nativeHandle: Long = 0L
) {
    private val cancelled = AtomicBoolean(false)
    private val unloaded = AtomicBoolean(false)

    val isCancelled: Boolean get() = cancelled.get()
    val isActive: Boolean get() = !unloaded.get()

    fun cancel() {
        cancelled.set(true)
        if (nativeHandle != 0L && LlamaNativeBridge.isNativeLibraryBundled()) {
            runCatching { LlamaNativeBridge.nativeCancel(nativeHandle) }
        }
    }

    fun generate(prompt: String, maxTokens: Int = LocalAIConfiguration.CONSERVATIVE_MAX_OUTPUT_TOKENS): Result<String> {
        if (unloaded.get()) {
            return Result.failure(IllegalStateException("Inference session already unloaded."))
        }
        if (cancelled.get()) {
            return Result.failure(IllegalStateException("Inference session was cancelled."))
        }
        if (!LlamaNativeBridge.isNativeLibraryBundled() || nativeHandle == 0L) {
            return Result.failure(
                IllegalStateException(
                    "Native C++ llama_swi JNI runtime (.so) is not bundled in this APK (ABI=${LlamaNativeBridge.supportedAbis().joinToString()}). " +
                        "SWI routed safely without pretending GGUF weights ran."
                )
            )
        }
        return runCatching {
            LlamaNativeBridge.nativeGenerate(nativeHandle, prompt, maxTokens, 0.7f)
        }
    }

    fun close() {
        if (unloaded.compareAndSet(false, true)) {
            if (nativeHandle != 0L && LlamaNativeBridge.isNativeLibraryBundled()) {
                runCatching { LlamaNativeBridge.nativeUnload(nativeHandle) }
            }
        }
    }
}
