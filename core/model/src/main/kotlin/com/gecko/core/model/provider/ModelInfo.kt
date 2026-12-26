package com.gecko.core.model.provider

data class ModelInfo(
    val providerId: ProviderId,
    val modelId: String,
    val displayName: String,
    val contextWindowTokens: Int,
    val supportsStreaming: Boolean,
    val supportsImages: Boolean,
) {
    /**
     * Whether an image can be refused before sending. OpenAI-style catalogs (OpenAI, DeepSeek, Kimi,
     * NVIDIA NIM, a self-hosted server) don't report capabilities, so there [supportsImages] is only a
     * guess that is wrong for every model we don't recognise. Those servers get to answer themselves.
     */
    val definitelyRejectsImages: Boolean
        get() = !supportsImages && providerId != ProviderId.OPENAI
}
