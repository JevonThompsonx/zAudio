package com.jsquared.zaudio.localai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** One instruction plus one question in, the model's answer out. */
interface TextEngine : AutoCloseable {
    suspend fun generate(
        system: String,
        user: String,
        /** The longest answer, in tokens. A small model that starts to repeat itself is cut off here. */
        most: Int = PhoneTextLimits.OUTPUT_TOKENS,
    ): String
}

/**
 * LiteRT-LM on the CPU. A GPU is faster on some phones, but it is missing or
 * broken on others and fails in native code, where the app cannot recover.
 */
class LiteRtTextEngine(
    model: File,
    contextTokens: Int,
    cache: File,
) : TextEngine {
    private val engine =
        Engine(
            EngineConfig(
                modelPath = model.absolutePath,
                backend = Backend.CPU(),
                maxNumTokens = contextTokens,
                cacheDir = cache.absolutePath,
            ),
        )

    init {
        try {
            engine.initialize()
        } catch (expected: Throwable) {
            runCatching { engine.close() }
            throw expected
        }
    }

    override suspend fun generate(
        system: String,
        user: String,
        most: Int,
    ): String =
        withContext(Dispatchers.IO) {
            val config =
                ConversationConfig(
                    systemInstruction = Contents.of(system),
                    // Greedy: the same question always gives the same answer.
                    samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0),
                    thinkingConfig = ThinkingConfig(enableThinking = false),
                    maxOutputToken = most,
                )
            engine.createConversation(config).use { conversation -> conversation.answer(user) }
        }

    /**
     * Cancelling the coroutine asks the native loop to stop and then waits for
     * it: closing a conversation that is still working crashes the process.
     */
    private suspend fun Conversation.answer(user: String): String =
        coroutineScope {
            val failure = AtomicReference<Throwable?>(null)
            val job =
                async(Dispatchers.IO) {
                    try {
                        sendMessage(Message.user(user)).toString()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (expected: Exception) {
                        failure.set(expected)
                        ""
                    }
                }
            val text =
                try {
                    job.await()
                } catch (e: CancellationException) {
                    cancelProcess()
                    throw e
                }
            failure.get()?.let { throw it }
            text
        }

    override fun close() = engine.close()
}

/** What fits in the phone model's context, estimated without its tokenizer. */
object PhoneTextLimits {
    const val OUTPUT_TOKENS = 220
    private const val CHARS_PER_TOKEN = 3.0

    /** How long the question may be beside the instruction. */
    fun room(
        contextTokens: Int,
        system: String,
    ): Int = ((contextTokens - OUTPUT_TOKENS) * CHARS_PER_TOKEN).toInt() - system.length
}
