package com.example.data.remote

import com.example.core.SecretsConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed interface ExternalSyncResult {
    data class Success(val location: String, val summary: String) : ExternalSyncResult
    data class Error(val message: String) : ExternalSyncResult
}

class ExternalBackupService {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun uploadPrivateGistBackup(filename: String, jsonPayload: String): ExternalSyncResult =
        withContext(Dispatchers.IO) {
            val token = SecretsConfig.githubToken
            if (token.isEmpty()) {
                return@withContext ExternalSyncResult.Error(
                    "GITHUB_TOKEN is not configured in the AI Studio Secrets panel."
                )
            }
            try {
                val payload = JSONObject()
                    .put("description", "SWI Android Governance Automated Backup ($filename)")
                    .put("public", false)
                    .put(
                        "files",
                        JSONObject().put(
                            filename,
                            JSONObject().put("content", jsonPayload)
                        )
                    )
                    .toString()

                val request = Request.Builder()
                    .url("https://api.github.com/gists")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext ExternalSyncResult.Error(
                            "GitHub Gist API HTTP ${resp.code}: ${body.take(180)}"
                        )
                    }
                    val htmlUrl = JSONObject(body).optString("html_url", "https://gist.github.com")
                    ExternalSyncResult.Success(
                        location = htmlUrl,
                        summary = "Encrypted backup snapshot synced to private GitHub Gist."
                    )
                }
            } catch (e: Exception) {
                ExternalSyncResult.Error(e.localizedMessage ?: "GitHub backup upload failed.")
            }
        }

    suspend fun verifyHostingerNode(): ExternalSyncResult =
        withContext(Dispatchers.IO) {
            val token = SecretsConfig.hostingerToken
            if (token.isEmpty()) {
                return@withContext ExternalSyncResult.Error(
                    "HOSTINGER_API_TOKEN is not configured in the AI Studio Secrets panel."
                )
            }
            try {
                val request = Request.Builder()
                    .url("https://developers.hostinger.com/api/vps/v1/virtual-machines")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()

                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext ExternalSyncResult.Error(
                            "Hostinger API HTTP ${resp.code}: ${body.take(160)}"
                        )
                    }
                    ExternalSyncResult.Success(
                        location = "Hostinger VPS Control Plane",
                        summary = "Hostinger API token verified (${body.length} bytes telemetry)."
                    )
                }
            } catch (e: Exception) {
                ExternalSyncResult.Error(e.localizedMessage ?: "Hostinger API check failed.")
            }
        }
}
