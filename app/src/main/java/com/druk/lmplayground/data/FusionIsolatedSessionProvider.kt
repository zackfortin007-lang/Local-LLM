package com.druk.lmplayground.data

import com.druk.llamacpp.GenerationBackend

/**
 * Explicit opt-in contract for models that can create independent FUSION sessions.
 * A model that owns one mutable conversation (currently LiteRT-LM) must not implement it.
 */
interface FusionIsolatedSessionProvider {
    val fusionProviderIsRemote: Boolean

    fun createFusionSession(
        contextSize: Int,
        temperature: Float,
        topP: Float,
        repetitionPenalty: Float,
        topK: Int,
        minP: Float,
        seed: Int,
        thinkingBudget: Int,
        systemPrompt: String,
        kvCacheType: Int,
    ): GenerationBackend?
}

/** Conservative settings for one specialist session; never changes the user's chat session. */
data class FusionSessionSettings(
    val contextSize: Int = 2048,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val repetitionPenalty: Float = 1.05f,
    val topK: Int = 40,
    val minP: Float = 0.05f,
    val seed: Int = -1,
    val thinkingBudget: Int = 512,
    val kvCacheType: Int = 1,
) {
    init {
        require(contextSize in 256..32768)
        require(temperature in 0f..2f)
        require(topP in 0.01f..1f)
        require(repetitionPenalty in 0.5f..2f)
        require(topK in 1..256)
        require(minP in 0f..1f)
        require(thinkingBudget in 0..contextSize)
        require(kvCacheType in 0..2)
    }
}

/**
 * Creates fresh specialist sessions only from providers that explicitly promise
 * isolation. Remote execution is denied unless the user enables it for this call.
 */
class FusionIsolatedSessionFactory(
    private val settings: FusionSessionSettings = FusionSessionSettings(),
    private val allowRemote: Boolean = false,
) {
    fun create(
        provider: FusionIsolatedSessionProvider,
        systemPrompt: String,
    ): GenerationBackend {
        require(!provider.fusionProviderIsRemote || allowRemote) {
            "Remote FUSION generation is disabled until explicitly enabled"
        }
        require(systemPrompt.isNotBlank()) { "A specialist system prompt is required" }
        return provider.createFusionSession(
            settings.contextSize, settings.temperature, settings.topP,
            settings.repetitionPenalty, settings.topK, settings.minP,
            settings.seed, settings.thinkingBudget, systemPrompt, settings.kvCacheType,
        ) ?: error("The selected model could not create an isolated FUSION session")
    }
}
