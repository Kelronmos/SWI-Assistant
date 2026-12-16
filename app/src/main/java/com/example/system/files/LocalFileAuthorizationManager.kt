package com.example.system.files

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.data.local.SwiRepository
import java.util.concurrent.ConcurrentHashMap

data class BoundOperationPermit(
    val permitId: String,
    val requestId: String,
    val authorityId: String,
    val operation: FileOperationType,
    val resourceUriString: String,
    val scope: String,
    val purpose: String,
    val nonce: String,
    val issuedAtMs: Long,
    val expiresAtMs: Long,
    val authStatus: BiometricAuthStatus,
    val authMethod: String
)

/**
 * Integrates real AndroidX BiometricPrompt human authentication with SWI HumanAuthority
 * binding, single-use nonces, lockout/cancellation/hardware-unavailable handling,
 * and strict isolation so MATCH != PERMIT and one-operation auth never grants blanket access.
 */
class LocalFileAuthorizationManager(
    private val context: Context
) {
    private val consumedNonces = ConcurrentHashMap.newKeySet<String>()

    data class BiometricAvailability(
        val strongBiometricReady: Boolean,
        val deviceCredentialReady: Boolean,
        val statusCode: Int,
        val statusMessage: String
    )

    fun checkBiometricAvailability(allowDeviceCredentialFallback: Boolean = false): BiometricAvailability {
        val manager = BiometricManager.from(context)
        val strongCode = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        if (strongCode == BiometricManager.BIOMETRIC_SUCCESS) {
            return BiometricAvailability(
                strongBiometricReady = true,
                deviceCredentialReady = true,
                statusCode = strongCode,
                statusMessage = "Biometric hardware ready (Class 3 Strong)"
            )
        }
        val weakOrCredAuthenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && allowDeviceCredentialFallback) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        val fallbackCode = manager.canAuthenticate(weakOrCredAuthenticators)
        val msg = when (strongCode) {
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "No biometric sensor available on this device"
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "Biometric hardware temporarily unavailable"
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "No fingerprint or biometric enrolled on device"
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "Biometric sensor requires security update"
            else -> "Biometric authentication unavailable (code=$strongCode)"
        }
        return BiometricAvailability(
            strongBiometricReady = false,
            deviceCredentialReady = fallbackCode == BiometricManager.BIOMETRIC_SUCCESS,
            statusCode = strongCode,
            statusMessage = msg
        )
    }

    /**
     * Launches the real system BiometricPrompt anchored to FragmentActivity.
     * Unavailable hardware, cancellation, and lockouts ALWAYS return non-success and NEVER auto-pass.
     */
    fun authenticateWithBiometricPrompt(
        activity: FragmentActivity,
        request: FileOperationRequest,
        allowDeviceCredentialFallback: Boolean,
        onResult: (HumanAuthorityRecord) -> Unit
    ) {
        val availability = checkBiometricAvailability(allowDeviceCredentialFallback)
        if (!availability.strongBiometricReady &&
            !(allowDeviceCredentialFallback && availability.deviceCredentialReady)
        ) {
            val failStatus = when (availability.statusCode) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAuthStatus.NONE_ENROLLED
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricAuthStatus.HARDWARE_UNAVAILABLE
                else -> BiometricAuthStatus.ERROR
            }
            onResult(
                HumanAuthorityRecord(
                    authorityId = "",
                    authMethod = "NONE",
                    authenticatedAtMs = System.currentTimeMillis(),
                    hardwareBacked = false,
                    status = failStatus,
                    detail = availability.statusMessage
                )
            )
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val isDeviceCred = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    result.authenticationType == BiometricPrompt.AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL
                val status = if (isDeviceCred) BiometricAuthStatus.FALLBACK_USED else BiometricAuthStatus.SUCCESS
                val method = if (isDeviceCred) "DEVICE_CREDENTIAL" else "BIOMETRIC_STRONG"
                val now = System.currentTimeMillis()
                val derivedAuthorityId = "AUTH-" + SwiRepository.sha256(
                    "${request.requestId}:${request.nonce}:${request.operation}:$method:$now"
                ).take(16)
                onResult(
                    HumanAuthorityRecord(
                        authorityId = derivedAuthorityId,
                        authMethod = method,
                        authenticatedAtMs = now,
                        hardwareBacked = !isDeviceCred,
                        status = status,
                        detail = "Verified $method for ${request.operation.name} on ${request.resourceDisplayName}"
                    )
                )
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val status = when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                    BiometricPrompt.ERROR_CANCELED -> BiometricAuthStatus.CANCELLED
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> BiometricAuthStatus.LOCKOUT
                    BiometricPrompt.ERROR_HW_UNAVAILABLE,
                    BiometricPrompt.ERROR_HW_NOT_PRESENT -> BiometricAuthStatus.HARDWARE_UNAVAILABLE
                    BiometricPrompt.ERROR_NO_BIOMETRICS,
                    BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> BiometricAuthStatus.NONE_ENROLLED
                    else -> BiometricAuthStatus.ERROR
                }
                onResult(
                    HumanAuthorityRecord(
                        authorityId = "",
                        authMethod = "NONE",
                        authenticatedAtMs = System.currentTimeMillis(),
                        hardwareBacked = false,
                        status = status,
                        detail = errString.toString()
                    )
                )
            }

            override fun onAuthenticationFailed() {
                // Single biometric read failed (mismatch). Keep prompt active until success or lockout/cancel.
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("SWI Human Authority: ${request.operation.name}")
            .setSubtitle("${request.resourceDisplayName} • ${request.purpose.take(64)}")
            .setDescription("Scope: ${request.scope.take(64)} • Single-use nonce verified by JOE")

        if (allowDeviceCredentialFallback && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            builder.setNegativeButtonText("Cancel")
        }

        prompt.authenticate(builder.build())
    }

    /**
     * Binds an authenticated human identity to ONE specific FileOperationRequest.
     * Note: Establishing identity (MATCH) does not equal execution approval (PERMIT).
     */
    fun bindAuthorityToRequest(
        authority: HumanAuthorityRecord,
        request: FileOperationRequest
    ): BoundOperationPermit? {
        val authValid = authority.status == BiometricAuthStatus.SUCCESS ||
            authority.status == BiometricAuthStatus.FALLBACK_USED
        if (!authValid || authority.authorityId.isBlank()) return null
        if (request.nonce.isBlank()) return null

        return BoundOperationPermit(
            permitId = "PERMIT-${request.requestId.take(8)}-${request.nonce.take(8)}",
            requestId = request.requestId,
            authorityId = authority.authorityId,
            operation = request.operation,
            resourceUriString = request.resourceUriString,
            scope = request.scope,
            purpose = request.purpose,
            nonce = request.nonce,
            issuedAtMs = authority.authenticatedAtMs,
            expiresAtMs = request.expiryMs,
            authStatus = authority.status,
            authMethod = authority.authMethod
        )
    }

    fun isNonceConsumed(nonce: String): Boolean = consumedNonces.contains(nonce)

    fun consumeNonce(nonce: String): Boolean {
        if (nonce.isBlank()) return false
        return consumedNonces.add(nonce)
    }
}
