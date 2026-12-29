package com.tomilov.stylishsat.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File

/** All that the app takes from LiteRT-LM. The F-Droid edition replaces this file with one that has no local tutor. */
internal object LocalRuntime {
    const val INCLUDED = true

    fun tutor(context: Context, downloads: ModelDownloadManager, acceleration: LocalAcceleration): TutorEngine =
        LiteRtTutorEngine(context, downloads, acceleration)

    /** Starts [model] on the GPU once, which writes its caches. */
    fun warmUpGpu(model: File, cache: File) {
        val engine = Engine(EngineConfig(modelPath = model.absolutePath, backend = Backend.GPU(),
            maxNumTokens = TutorPromptBuilder.CONTEXT_TOKENS, cacheDir = cache.absolutePath))
        // Readiness is never committed while a native GPU resource is still owned.
        try { engine.initialize() } finally { if (engine.isInitialized()) engine.close() }
    }
}

/** Verified against the published 0.16.1 AAR and its corresponding Kotlin source tag. */
class LiteRtTutorEngine(
    context: Context,
    private val downloads: ModelDownloadManager,
    private val acceleration: LocalAcceleration? = null,
) : TutorEngine {
    private val applicationContext = context.applicationContext
    private val cacheDirectory = File(context.noBackupFilesDir, "litert-cache")

    override fun explain(request: TutorRequest): Flow<TutorEvent> = flow {
        val prompt = TutorPromptBuilder.build(request)
        if (prompt is PromptResult.TooLong) {
            emit(TutorEvent.TooLong(prompt.actualBytes, prompt.allowedBytes))
            return@flow
        }
        prompt as PromptResult.Fits
        val capability = RuntimeCapability.inspect(applicationContext)
        if (!capability.supported) {
            emit(TutorEvent.Unavailable(capability.reason, LocalProblem.UNSUPPORTED_DEVICE)); return@flow
        }
        val file = downloads.modelFile(ModelCatalog.gemma)
        if (file == null) {
            emit(TutorEvent.Unavailable("Download Gemma in Settings first, or use the prepared explanation / ChatGPT.", LocalProblem.MODEL_MISSING))
            return@flow
        }
        try {
            RuntimeResourceGate.exclusive {
                RuntimeCapability.requireAvailableMemory(applicationContext)
                emit(TutorEvent.Loading)
                cacheDirectory.mkdirs()
                val start = System.nanoTime()
                val inferenceContext = currentCoroutineContext()
                val initialized = initializeTutorBackend(
                    gpuRequested = acceleration?.shouldUseGpu() == true,
                    create = { selected ->
                        RuntimeCapability.requireAvailableMemory(applicationContext)
                        Engine(EngineConfig(modelPath = file.absolutePath,
                            backend = if (selected == "GPU") Backend.GPU() else Backend.CPU(threadCount = 4),
                            maxNumTokens = TutorPromptBuilder.CONTEXT_TOKENS,
                            cacheDir = cacheDirectory.absolutePath))
                    },
                    initialize = Engine::initialize,
                    release = { candidate -> if (candidate.isInitialized()) candidate.close() },
                    onGpuFailure = { error -> acceleration?.invalidate("GPU initialization failed; CPU fallback is active. ${error.message.orEmpty()}") },
                    checkCancellation = { inferenceContext.ensureActive() },
                )
                val engine = initialized.first
                val actualBackend = initialized.second
                val loadMillis = (System.nanoTime() - start) / 1_000_000
                var firstTokenMillis = -1L
                try {
                    engine.createConversation(ConversationConfig(
                        systemInstruction = Contents.of(prompt.system),
                        samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.2),
                        automaticToolCalling = false,
                        maxOutputToken = TutorPromptBuilder.OUTPUT_TOKENS,
                        thinkingConfig = ThinkingConfig(enableThinking = false, thinkingTokenBudget = 0),
                    )).use { conversation ->
                        val inferenceStart = System.nanoTime()
                        emit(TutorEvent.Text(if (request.language == "ru") "Тренировочная обратная связь ИИ\n\n" else "AI training feedback\n\n"))
                        if (prompt.omittedExcerpts > 0) emit(TutorEvent.Text(if (request.language == "ru")
                            "Дополнительные выдержки сокращены, чтобы сохранить полный ответ.\n\n" else
                            "Additional excerpts were reduced to keep your complete answer.\n\n"))
                        val chunks = Channel<String>(Channel.UNLIMITED)
                        val finished = CompletableDeferred<Unit>()
                        conversation.sendMessageAsync(prompt.text, object : MessageCallback {
                            override fun onMessage(message: Message) { chunks.trySend(message.toString()) }
                            override fun onDone() { finished.complete(Unit); chunks.close() }
                            override fun onError(throwable: Throwable) { finished.complete(Unit); chunks.close(throwable) }
                        })
                        try {
                            for (text in chunks) {
                                if (text.isNotEmpty()) {
                                    if (firstTokenMillis < 0) firstTokenMillis = (System.nanoTime() - inferenceStart) / 1_000_000
                                    emit(TutorEvent.Text(text))
                                }
                            }
                        } finally {
                            // 0.16.1's convenience Flow has an empty awaitClose. Explicitly cancel
                            // and await the native terminal callback before releasing its resources.
                            if (!finished.isCompleted) conversation.cancelProcess()
                            withContext(NonCancellable) { finished.await() }
                            chunks.cancel()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (actualBackend == "GPU") acceleration?.invalidate("GPU feedback failed; the next request will use CPU. ${error.message.orEmpty()}")
                    // Generation failures never start another answer, even when text was partial.
                    throw error
                } catch (error: LinkageError) {
                    if (actualBackend == "GPU") acceleration?.invalidate("The GPU runtime failed; the next request will use CPU.")
                    throw error
                } finally {
                    try { if (engine.isInitialized()) engine.close() }
                    catch (error: Exception) {
                        if (actualBackend == "GPU") acceleration?.invalidate("GPU cleanup failed; the next request will use CPU.")
                        throw error
                    }
                    catch (error: LinkageError) {
                        if (actualBackend == "GPU") acceleration?.invalidate("GPU cleanup failed; the next request will use CPU.")
                        throw error
                    }
                }
                // Completion is emitted only after the native conversation and engine are closed.
                if (firstTokenMillis < 0) emit(TutorEvent.Failure("The model produced no feedback. Your answer is preserved; retry or use ChatGPT.", LocalProblem.NO_OUTPUT))
                else emit(TutorEvent.Complete(loadMillis, firstTokenMillis, actualBackend))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: LinkageError) {
            emit(TutorEvent.Unavailable("This device cannot load the local runtime. Prepared materials and ChatGPT remain available.", LocalProblem.UNSUPPORTED_DEVICE))
        } catch (error: Exception) {
            emit(TutorEvent.Failure(error.message ?: "Local feedback failed. Your answer is preserved.", error.localProblem))
        }
    }.flowOn(Dispatchers.IO)
}
