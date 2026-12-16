package com.example.core

import com.example.BuildConfig

object SecretsConfig {
    private fun clean(raw: String?): String {
        val value = raw?.trim().orEmpty()
        return if (value.isBlank() || value.startsWith("MY_")) "" else value
    }

    val openAiApiKey: String get() = clean(BuildConfig.OPENAI_API_KEY)
    val xAiApiKey: String get() = clean(BuildConfig.XAI_API_KEY)
    val anthropicApiKey: String get() = clean(BuildConfig.ANTHROPIC_API_KEY)
    val githubToken: String get() = clean(BuildConfig.GITHUB_TOKEN)
    val hostingerToken: String get() = clean(BuildConfig.HOSTINGER_API_TOKEN)

    fun isOpenAiConfigured(): Boolean = openAiApiKey.isNotEmpty()
    fun isXAiConfigured(): Boolean = xAiApiKey.isNotEmpty()
    fun isAnthropicConfigured(): Boolean = anthropicApiKey.isNotEmpty()
    fun isGithubConfigured(): Boolean = githubToken.isNotEmpty()
    fun isHostingerConfigured(): Boolean = hostingerToken.isNotEmpty()
}
