package com.twizted.studio

import com.jonhenson81.coreai.CoreAIContracts.InferenceProvider
import com.jonhenson81.coreai.CoreAIContracts.InferenceRequest
import com.jonhenson81.coreai.CoreAIContracts.InferenceResult
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CompletionStage

/**
 * Host adapter that lets CoreAI use Twizted Studio's existing JNI llama.cpp
 * runtime. CoreAI owns the shared inference contract; the app retains native
 * model loading, file access, and device thread selection.
 */
class TwiztedCoreAIInferenceProvider(
    private val nativeGenerate: (String, String, Int, Int) -> String
) : InferenceProvider {
    override fun providerId(): String = "twizted-native"

    override fun generate(request: InferenceRequest): CompletionStage<InferenceResult> {
        require(request.modelId.isNotBlank()) { "A selected GGUF model path is required." }
        return CompletableFuture.supplyAsync {
            try {
                // The caller passes the already-assembled writing prompt as one
                // user message, preserving Twizted's existing prompt formatting.
                val prompt = request.messages.joinToString(separator = "\n\n") { it.content }
                require(prompt.isNotBlank()) { "The inference prompt is empty." }
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
                val output = nativeGenerate(
                    request.modelId,
                    prompt,
                    request.maxOutputTokens,
                    threads
                )
                InferenceResult(output, emptyMap<String, Any>())
            } catch (error: Throwable) {
                throw CompletionException(error)
            }
        }
    }
}
