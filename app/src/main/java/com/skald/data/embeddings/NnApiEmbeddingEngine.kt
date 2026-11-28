/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.embeddings

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.skald.core.log.logE
import com.skald.domain.analysis.EmbeddingEngine
import com.skald.domain.analysis.Vectors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.coroutines.coroutineContext

/**
 * NPU-accelerated sentence embeddings via TensorFlow Lite + NNAPI delegate.
 *
 * Runs a 384-dim MiniLM encoder (all-MiniLM-L6-v2 converted to TFLite) on the
 * device's NPU through Android's NNAPI. The model is ~23 MB and downloaded once.
 *
 * CRITICAL: an NNAPI driver that cannot take a graph does not say so — it
 * routes the work to `nnapi-reference`, a CPU implementation, and reports
 * success. This engine removes that escape hatch (see [candidates]) so that a
 * delegate which applies is evidence rather than a claim, then times it against
 * plain CPU and keeps whichever actually won.
 *
 * A false "NPU accelerated" badge has already cost this project trust once; the
 * rule since is that nothing is reported that was not measured.
 */
class NnApiEmbeddingEngine(
    private val context: Context,
    private val modelFile: File,
    override val id: String = "minilm-l6-v2-tflite-nnapi",
    override val dimension: Int = 384,
    private val reports: com.skald.data.compute.ComputeReports? = null
) : EmbeddingEngine {

    override val requiresModel: Boolean = true

    /** Which backend the model ended up running on. */
    enum class Accelerator { NPU, GPU, CPU }

    /**
     * What NNAPI was proven to have done, worded as narrowly as the runtime
     * allows.
     *
     * TFLite 2.9's `NnApiDelegate` exposes no node counts — only [hasErrors] and
     * an errno — so "how much of the graph was taken" is not a question that can
     * be answered here. What *can* be established is stronger and simpler: build
     * the delegate with NNAPI's own CPU device disabled and see whether the
     * driver still accepts the graph.
     */
    enum class DelegateStatus {
        /** The driver refused the graph, or the delegate never applied. */
        NONE,
        /** Accepted, but only with NNAPI's CPU device left enabled. */
        PARTIAL,
        /** Accepted with CPU fallback disabled — provably on accelerator hardware. */
        FULL,
        /** Not asked yet. */
        UNKNOWN
    }

    /**
     * The one thread every delegate call is allowed to happen on.
     *
     * TFLite's GPU delegate binds to an EGL context belonging to whichever
     * thread built it, and requires that every later `Invoke` come from that
     * same thread — the upstream delegate README is explicit about it. This
     * engine was loading on [Dispatchers.IO] and inferring on
     * [Dispatchers.Default], two different pools, so the GPU path was being
     * invoked from a thread that had no context: on a good day a silent CPU
     * fallback, otherwise a native crash with no Kotlin frame to blame.
     *
     * One thread also serialises access to the interpreter, which is not
     * thread-safe, so the lock this replaces was never optional either.
     */
    private val inferenceThread = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "skald-embed-$id").apply { isDaemon = true }
    }
    private val inference = inferenceThread.asCoroutineDispatcher()

    @Volatile
    private var interpreter: Interpreter? = null

    @Volatile
    private var delegate: Delegate? = null

    /** What the NNAPI delegate achieved, whether or not it was kept. */
    @Volatile
    var delegateStatus: DelegateStatus? = null

    /** The backend actually in use. Null until the model is loaded. */
    @Volatile
    var accelerator: Accelerator? = null

    private val tokenizer = WordPieceTokenizer(context.assets)

    override suspend fun isReady(): Boolean = modelFile.exists()

    /**
     * Loads the model on whichever backend is *measured* fastest here.
     *
     * Every published number on mobile delegates says the same thing: they are
     * frequently slower than the CPU kernels they replace. ONNX Runtime's own
     * NNAPI page warns that a partially delegated graph runs the leftovers on
     * NNAPI's unoptimised reference implementation, and llama.cpp #5965 measured
     * a 13.6x loss on Adreno/Mali purely in host-to-device copies on a SoC where
     * the memory is shared anyway. Neither is predictable from the device name,
     * and this phone's NNAPI HAL is Huawei's `liteadaptor`, which reports no
     * op-support list we could consult ahead of time.
     *
     * So nothing here is assumed. Each candidate is built and timed on a fixed
     * probe sentence, and the winner is the one that was quicker than plain CPU.
     * A few hundred milliseconds once per model load buys the difference between
     * an accelerator badge that is true and one that is decorative.
     */
    private suspend fun ensureLoaded(): Interpreter = withContext(inference) {
        interpreter ?: run {
            val timings = mutableMapOf<com.skald.data.compute.Backend, Result<Double>>()
            val unavailable = mutableMapOf<com.skald.data.compute.Backend, String>()

            // A model the runtime cannot parse at all took the whole load down
            // before anything was published, so its card stayed on "Not tested"
            // — indistinguishable from a model nobody had got round to running.
            // A hard failure is a result, and a more urgent one than a slow
            // backend.
            val cpu = runCatching {
                Interpreter(
                    loadModelFile(modelFile),
                    Interpreter.Options().setNumThreads(
                        Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
                    )
                )
            }
                .getOrElse { failure ->
                    publish(
                        com.skald.data.compute.Backend.entries.associateWith {
                            Result.failure<Double>(failure)
                        },
                        emptyMap()
                    )
                    throw failure
                }
            val cpuProbe = timeProbe(cpu)
            val cpuNanos = cpuProbe.getOrDefault(Long.MAX_VALUE)
            timings[com.skald.data.compute.Backend.CPU] = cpuProbe.map { it / 1e6 }

            var bestInterpreter = cpu
            var bestDelegate: Delegate? = null
            var bestNanos = cpuNanos
            var bestKind = Accelerator.CPU

            candidates().forEach { (kind, builders) ->
                // Each kind offers its variants best-first and settles for the
                // first that applies. NNAPI's compilation cache is the reason:
                // it saves seconds of driver recompilation per load, but when
                // the driver cannot open its own cache file it fails the whole
                // delegate rather than carrying on without it — and losing the
                // accelerator to save a cache is the wrong trade.
                var lastFailure: Throwable? = null
                val candidate = builders.firstNotNullOfOrNull { build ->
                    runCatching {
                        val d = build()
                        try {
                            d to Interpreter(
                                loadModelFile(modelFile),
                                Interpreter.Options().addDelegate(d)
                            )
                        } catch (failure: Throwable) {
                            // Interpreter construction can fail after the
                            // delegate has opened a driver/cache handle. Close
                            // it here or every rejected candidate leaks native
                            // resources until process death.
                            runCatching { (d as? AutoCloseable)?.close() }
                            throw failure
                        }
                    }.onFailure { e ->
                        lastFailure = e
                        Log.w(TAG, "$kind delegate attempt failed: ${e.message}")
                    }.getOrNull()
                }
                if (candidate == null) {
                    val failure = lastFailure ?: IllegalStateException("$kind offered no delegate")
                    Log.w(TAG, "$kind delegate unavailable: ${failure.message}")
                    timings[kind.reported] = Result.failure(failure)
                    return@forEach
                }

                val (d, engine) = candidate
                // Timed before the verdict is read: NNAPI reports a driver
                // rejection at invoke time, not at construction, so asking
                // before any inference has run always says "fine".
                val probe = timeProbe(engine)
                val nanos = probe.getOrDefault(Long.MAX_VALUE)
                if (kind == Accelerator.NPU) analyseDelegation(d)

                val rejected = kind == Accelerator.NPU && delegateStatus == DelegateStatus.NONE
                if (rejected) {
                    unavailable[kind.reported] = nnApiNote
                } else {
                    timings[kind.reported] = probe.map { it / 1e6 }
                }
                Log.i(
                    TAG,
                    "probe $kind: %.1fms (cpu %.1fms) status=$delegateStatus ok=${probe.isSuccess}"
                        .format(nanos / 1e6, cpuNanos / 1e6)
                )

                if (probe.isSuccess && nanos < bestNanos && !rejected) {
                    if (bestDelegate != null) closeQuietly(bestInterpreter, bestDelegate)
                    else runCatching { bestInterpreter.close() }
                    bestInterpreter = engine
                    bestDelegate = d
                    bestNanos = nanos
                    bestKind = kind
                } else {
                    closeQuietly(engine, d)
                }
            }

            (0 until bestInterpreter.inputTensorCount).forEach { index ->
                val tensor = bestInterpreter.getInputTensor(index)
                Log.i(TAG, "input[$index] ${tensor.name()} ${tensor.dataType()} ${tensor.shape().toList()}")
            }
            // Deliberately the winner, not the CPU interpreter: the race closes
            // every loser as soon as it is beaten, so reading tensors off `cpu`
            // threw "The Interpreter has already been closed" the moment
            // anything won — before publish(), so a model that had just been
            // measured at eight times CPU speed reported nothing at all.
            noteIntegerInputs(bestInterpreter)
            Log.i(TAG, "embeddings running on $bestKind (%.1fms/probe)".format(bestNanos / 1e6))
            publish(timings, unavailable)
            accelerator = bestKind
            delegate = bestDelegate
            interpreter = bestInterpreter
            bestInterpreter
        }
    }

    /** Maps this engine's own enum onto the one the settings screen reports. */
    private val Accelerator.reported: com.skald.data.compute.Backend
        get() = when (this) {
            Accelerator.NPU -> com.skald.data.compute.Backend.NNAPI
            Accelerator.GPU -> com.skald.data.compute.Backend.GPU
            Accelerator.CPU -> com.skald.data.compute.Backend.CPU
        }

    private fun publish(
        timings: Map<com.skald.data.compute.Backend, Result<Double>>,
        unavailable: Map<com.skald.data.compute.Backend, String>
    ) {
        val notes = buildMap {
            gpuIntegerInputs?.let { put(com.skald.data.compute.Backend.GPU, it) }
        }
        val store = reports ?: return
        val missing = unavailable.toMutableMap()
        if (com.skald.data.compute.Backend.GPU !in timings && com.skald.data.compute.Backend.GPU !in missing) {
            missing[com.skald.data.compute.Backend.GPU] =
                gpuUnavailableNote ?: "The GPU delegate failed to build on this device"
        }
        store.publish(
            com.skald.data.compute.ComputeReports.from(
                job = com.skald.data.compute.ComputeJob.SEARCH,
                engineId = id,
                runtime = "TFLite",
                timings = timings,
                unavailable = missing,
                notes = notes
            )
        )
    }

    /**
     * Backends to try, each configured for the hardware it is actually asking
     * for rather than left on defaults.
     *
     * The NNAPI entry disables NNAPI's own CPU device on purpose. Android always
     * offers `nnapi-reference`, an unoptimised CPU implementation, and a vendor
     * driver that cannot take the graph will quietly route it there — which is
     * how a phone reports "running on NNAPI" while being slower than the CPU
     * kernels it replaced. With that device removed the runtime has nothing to
     * hide behind: a delegate that still applies and runs is evidence the work
     * reached accelerator hardware, and one that refuses says so loudly.
     */
    private fun candidates(): List<Pair<Accelerator, List<() -> Delegate>>> = buildList {
        add(
            Accelerator.NPU to buildList {
                // Named devices are tried first, ahead of the default (whatever
                // NNAPI's own device-selection logic picks). Unlike the driver
                // failures this delegate already handles, an unrecognised name
                // fails cleanly at compile time with ANEURALNETWORKS_BAD_DATA —
                // caught the same way as any other build failure below, so a
                // wrong guess costs nothing but is worth ruling out: this
                // device reported NNAPI delegation as FULL (errno 0, no
                // errors) while running exactly as slow as the CPU kernels it
                // replaced, which is the specific symptom Huawei's own liteadaptor
                // HAL is documented to produce when it silently keeps the graph
                // on a CPU-equivalent path despite telling the caller otherwise.
                // A named device that is genuinely the NPU — not whatever the
                // driver's default selection resolved to — is the only way to
                // find out whether a real accelerator was ever reachable here.
                listOf("hisi-kirin-npu", "liteadapter", "npu").forEach { deviceName ->
                    add {
                        NnApiDelegate(
                            NnApiDelegate.Options()
                                .setUseNnapiCpu(false)
                                .setAllowFp16(true)
                                .setAcceleratorName(deviceName)
                                .setExecutionPreference(
                                    NnApiDelegate.Options.EXECUTION_PREFERENCE_SUSTAINED_SPEED
                                )
                                .setCacheDir(delegateCache().absolutePath)
                                .setModelToken("$id-${modelFile.length()}-nnapi-$deviceName")
                        )
                    }
                }
                add {
                    NnApiDelegate(
                        NnApiDelegate.Options()
                            // The proof, as above. API 29 and up only, which is
                            // also the floor for a device with an NPU worth using.
                            .setUseNnapiCpu(false)
                            // Every NPU in this class is fp16 native, so forcing
                            // fp32 buys a conversion per tensor and no accuracy
                            // that survives cosine similarity between normalised
                            // vectors.
                            .setAllowFp16(true)
                            // Indexing a novel is thousands of inferences back to
                            // back — the case this preference exists for. The
                            // default optimises for one-shot latency and clocks
                            // back down between calls.
                            .setExecutionPreference(
                                NnApiDelegate.Options.EXECUTION_PREFERENCE_SUSTAINED_SPEED
                            )
                            // Vendor drivers recompile the graph on every load,
                            // which on this HAL is seconds. Keyed by file length
                            // so a re-download or a different model never reuses
                            // the previous compilation.
                            .setCacheDir(delegateCache().absolutePath)
                            .setModelToken("$id-${modelFile.length()}-nnapi")
                    )
                }
                // Same delegate without the cache, for drivers that cannot open
                // the file they asked for.
                add {
                    NnApiDelegate(
                        NnApiDelegate.Options()
                            .setUseNnapiCpu(false)
                            .setAllowFp16(true)
                            .setExecutionPreference(
                                NnApiDelegate.Options.EXECUTION_PREFERENCE_SUSTAINED_SPEED
                            )
                    )
                }
            }
        )
        // Mali is supported by TFLite's own OpenCL delegate, which carries none
        // of ggml's vendor allowlist — this is the only GPU path on this device.
        val gpu = runCatching { CompatibilityList() }.getOrNull()
        if (gpu?.isDelegateSupportedOnThisDevice == true) {
            add(
                Accelerator.GPU to listOf({
                    GpuDelegate(
                        gpu.bestOptionsForThisDevice
                            // Mali runs fp32 at roughly half rate. The precision
                            // that costs is well below what a cosine similarity
                            // between normalised vectors can distinguish.
                            .setPrecisionLossAllowed(true)
                            .setInferencePreference(
                                GpuDelegate.Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED
                            )
                            // Mali compiles its OpenCL kernels on first load —
                            // several seconds. Serialising them makes every later
                            // load cheap, which is the difference between the GPU
                            // being worth trying and not.
                            .setSerializationParams(
                                delegateCache().absolutePath,
                                "$id-${modelFile.length()}-gpu"
                            )
                            // Without this the delegate tries OpenCL and quietly
                            // drops to OpenGL ES compute shaders when anything
                            // goes wrong. The GL path is both slower and the one
                            // that genuinely needs a live display context, which
                            // is no use to a background indexing service.
                            .setForceBackend(
                                org.tensorflow.lite.gpu.GpuDelegateFactory.Options.GpuBackend.OPENCL
                            )
                    )
                })
            )
        } else {
            gpuUnavailableNote = "TFLite reports no GPU delegate support for this device"
        }
    }

    /** Where NNAPI compilations and Mali kernel binaries are kept between loads. */
    private fun delegateCache(): File =
        File(context.cacheDir, "delegates").also { it.mkdirs() }

    /** Set when the GPU was never even offered, so the report can say why. */
    @Volatile
    private var gpuUnavailableNote: String? = null

    /** Set when the graph is one the GPU delegate structurally cannot take whole. */
    @Volatile
    private var gpuIntegerInputs: String? = null

    /**
     * Notes the one thing that reliably decides whether the GPU can help here.
     *
     * TFLite's GPU delegate has no integer path: a model fed token ids takes
     * INT32 inputs and opens with a GATHER into the embedding table, and the
     * delegate supports neither. The graph is not refused — it is split, the
     * front of it stays on the CPU, and every boundary between the two costs a
     * copy. So the GPU can lose badly on a sentence encoder for a reason that
     * has nothing to do with the GPU, and a bare number invites the user to
     * blame their phone for it.
     */
    private fun noteIntegerInputs(engine: Interpreter) {
        val integerInputs = (0 until engine.inputTensorCount).any {
            engine.getInputTensor(it).dataType() != org.tensorflow.lite.DataType.FLOAT32
        }
        gpuIntegerInputs = if (integerInputs) {
            "Integer token inputs: the delegate has no path for them, so the " +
                "embedding lookup stays on the CPU and the graph runs split"
        } else {
            null
        }
    }

    /**
     * One inference on a fixed sentence, after a warm-up to exclude lazy init.
     *
     * Returns a [Result] rather than a sentinel time. Collapsing a failure into
     * Long.MAX_VALUE meant a delegate that built but could not run was filed as
     * a *successful* trial, and the settings screen dutifully reported the NPU
     * at nine trillion milliseconds instead of saying it had failed.
     */
    private fun timeProbe(engine: Interpreter): Result<Long> = runCatching {
        repeat(2) { runOne(engine, PROBE_TEXT) }
        val startedAt = System.nanoTime()
        repeat(PROBE_RUNS) { runOne(engine, PROBE_TEXT) }
        (System.nanoTime() - startedAt) / PROBE_RUNS
    }.onFailure { Log.w(TAG, "probe failed: ${it.message}") }

    private fun closeQuietly(engine: Interpreter, d: Delegate?) {
        runCatching { engine.close() }
        runCatching { (d as? AutoCloseable)?.close() }
    }

    /**
     * Asks the delegate whether the driver actually took the work.
     *
     * This used to reflect on `getDelegatedNodeCount`/`getTotalNodeCount`, which
     * exist on the C++ delegate but on no Java `NnApiDelegate` in this release
     * line. Every call threw, every load recorded UNKNOWN, and the caller then
     * skipped timing NNAPI because UNKNOWN is not FULL — so the NPU was never
     * measured on any device, and the settings screen reported it unavailable
     * with a note reading "Only null of null graph nodes accepted".
     *
     * [NnApiDelegate.hasErrors] and [NnApiDelegate.getNnapiErrno] are what the
     * runtime does expose, and combined with the disabled CPU device they answer
     * the question that matters: did real accelerator hardware run this.
     */
    private fun analyseDelegation(delegate: Delegate) {
        val nnApi = delegate as? NnApiDelegate
        if (nnApi == null) {
            delegateStatus = DelegateStatus.UNKNOWN
            return
        }
        val errno = runCatching { nnApi.nnapiErrno }.getOrDefault(0)
        val failed = runCatching { nnApi.hasErrors() }.getOrDefault(false)
        delegateStatus = if (failed || errno != 0) DelegateStatus.NONE else DelegateStatus.FULL
        nnApiNote = when {
            !failed && errno == 0 -> ""
            // ANEURALNETWORKS_BAD_DATA / OP_FAILED and friends all mean the same
            // thing to a user: this driver would not take this graph.
            else -> "Driver refused the graph with CPU fallback disabled (errno $errno)"
        }
        Log.i(TAG, "NNAPI: status=$delegateStatus errno=$errno hasErrors=$failed")
    }

    /** Why NNAPI was not usable, when it was not. */
    @Volatile
    private var nnApiNote: String = "Not tried"

    /** Memory-maps the model file for efficient loading. */
    private fun loadModelFile(file: File): ByteBuffer = FileInputStream(file).use { fis ->
        val channel: FileChannel = fis.channel
        channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
            .order(ByteOrder.nativeOrder())
    }

    /** The shared inference body, so the probe measures exactly what embed() does. */
    private fun runOne(engine: Interpreter, text: String): FloatArray {
        // Both the batch size and the sequence length are asked of the model
        // rather than assumed. The sequence length was once hardcoded to 256
        // against an export built for 128, and TFLite rejected every call with
        // "Cannot copy ... 512 bytes from a Java Buffer with 1024 bytes" — the
        // engine then returned a zero vector each time, so search indexed
        // nothing while looking like it worked.
        val shape = engine.getInputTensor(0).shape()
        return runBatch(
            engine,
            listOf(text),
            shape.last(),
            shape.dropLast(1).fold(1) { acc, d -> acc * d }
        ).first()
    }

    /**
     * Runs up to [batchDim] texts through one invocation of the graph and reads
     * one embedding row back per text.
     *
     * These exports are shaped [4, seqLen] — the batch dimension is part of the
     * graph, so a single-text call already pays to run four rows through it with
     * three of them zero-padded. Filling the spare rows with real chunks makes
     * indexing roughly four times faster for free; a [1, seq] export reduces to
     * the old single-row path unchanged.
     */
    private fun runBatch(
        engine: Interpreter,
        texts: List<String>,
        sequenceLength: Int,
        batchDim: Int
    ): List<FloatArray> {
        val encoded = texts.map { tokenizer.encode(it, sequenceLength) }

        // Plain int buffers rather than TensorBuffer: the support library only
        // implements FLOAT32 and UINT8, so asking it for the INT32 tensors a
        // BERT encoder takes throws on every call.
        val inputs = Array(engine.inputTensorCount) { index ->
            val name = engine.getInputTensor(index).name().lowercase()
            intBuffer(
                sequenceLength,
                batchDim,
                when {
                    // Exporters disagree on both the names and the order, so try
                    // the names first and fall back to the conventional order.
                    // Converters that emit "args_0/args_1/args_2" carry no names
                    // at all, which is why the positional fallback has to stay.
                    "mask" in name -> encoded.map { it.second }
                    "type" in name || "segment" in name -> encoded.map { it.third }
                    "ids" in name || "input" in name -> encoded.map { it.first }
                    index == 1 -> encoded.map { it.second }
                    index == 2 -> encoded.map { it.third }
                    else -> encoded.map { it.first }
                }
            )
        }

        val output = ByteBuffer.allocateDirect(engine.getOutputTensor(0).numBytes())
            .order(ByteOrder.nativeOrder())
        engine.runForMultipleInputsOutputs(inputs, mapOf(0 to output))

        output.rewind()
        val floats = output.asFloatBuffer()
        val rowFloats = floats.remaining() / batchDim
        return texts.indices.map { row ->
            floats.position(row * rowFloats)
            FloatArray(rowFloats) { floats.get() }
        }
    }

    /**
     * Fills successive rows with [rows] and zeroes any remaining ones, so the
     * buffer is exactly the size the tensor demands.
     */
    private fun intBuffer(length: Int, batch: Int, rows: List<IntArray>): ByteBuffer =
        ByteBuffer.allocateDirect(length * batch * Int.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .also { buffer ->
                rows.forEach { values ->
                    repeat(length) { index -> buffer.putInt(values.getOrElse(index) { 0 }) }
                }
                repeat(length * (batch - rows.size)) { buffer.putInt(0) }
                buffer.rewind()
            }

    override suspend fun embed(text: String): FloatArray = withContext(inference) {
        try {
            Vectors.normalise(runOne(ensureLoaded(), text))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) {
            // Throw rather than return zeros: see EmbeddingFailedException.
            logE(TAG, "Embedding failed: ${e.message}")
            throw EmbeddingFailedException("Embedding failed: ${e.message}", e)
        }
    }

    override suspend fun embedAll(texts: List<String>): List<FloatArray> = withContext(inference) {
        if (texts.isEmpty()) return@withContext emptyList()
        try {
            val engine = ensureLoaded()
            val shape = engine.getInputTensor(0).shape()
            val sequenceLength = shape.last()
            val batchDim = shape.dropLast(1).fold(1) { acc, d -> acc * d }

            val result = ArrayList<FloatArray>(texts.size)
            texts.chunked(batchDim).forEach { group ->
                // The native invoke blocks, so cancellation is checked between
                // groups; within one it is bounded by the fixed graph width.
                coroutineContext.ensureActive()
                result += runBatch(engine, group, sequenceLength, batchDim)
                    .map { Vectors.normalise(it) }
            }
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Throwable) {
            // All-or-nothing: a partial list would misalign with the caller's
            // chunks, and zero vectors would be stored as if they were real.
            logE(TAG, "Batched embedding failed: ${e.message}")
            throw EmbeddingFailedException("Batched embedding failed: ${e.message}", e)
        }
    }

    override fun close() {
        // Freeing a delegate from a thread other than the one that built it is
        // the same mistake as invoking from one, so the teardown goes through
        // the executor before it is shut down.
        val current = interpreter
        val currentDelegate = delegate
        interpreter = null
        delegate = null
        accelerator = null
        delegateStatus = null
        runCatching {
            if (current != null) inferenceThread.submit { closeQuietly(current, currentDelegate) }.get()
        }
        inference.close()
    }

    companion object {
        private const val TAG = "NnApiEmbedding"

        /** Long enough to fill a chunk-sized graph, short enough to time quickly. */
        private const val PROBE_TEXT =
            "The lamplighter walked the length of the street, and every window " +
                "he passed held a face he had known for thirty years."
        private const val PROBE_RUNS = 5

        /** Filename under the app's `models` directory once downloaded. */
        const val MODEL_FILE = "sentence_transformer.tflite"

        const val MODEL_URL =
            "https://huggingface.co/Madhur-Prakash-Mangal/all-MiniLM-L6-v2-tflite/resolve/main/sentence_transformer.tflite"

        /** ~23 MB — small enough for mobile download. */
        const val MODEL_BYTES = 22_793_792L
    }
}

/**
 * Minimal WordPiece tokenizer for MiniLM. Bundles vocab.txt from assets.
 * No external deps — runs entirely on-device, no network.
 */
class WordPieceTokenizer(private val assets: AssetManager) {

    private val vocab: Map<String, Int> = loadVocab()
    private val unkId: Int = vocab["[UNK]"] ?: 100
    private val clsId: Int = vocab["[CLS]"] ?: 101
    private val sepId: Int = vocab["[SEP]"] ?: 102
    private val padId: Int = vocab["[PAD]"] ?: 0
    private val maxLen = 256

    private fun loadVocab(): Map<String, Int> {
        return try {
            assets.open("vocab.txt").bufferedReader().use { reader ->
                reader.readLines()
                    .mapIndexed { index, token -> token to index }
                    .toMap()
            }
        } catch (e: IOException) {
            // Fallback: minimal vocab for basic operation (will produce poor embeddings)
            mapOf(
                "[PAD]" to 0, "[UNK]" to 100, "[CLS]" to 101, "[SEP]" to 102,
                "the" to 1996, "a" to 170, "and" to 199, "of" to 1997, "to" to 1998
            )
        }
    }

    /**
     * Encodes text to (input_ids, attention_mask, token_type_ids), padded to
     * [maxLen] — which the caller reads off the model, since exports of the same
     * encoder ship with different sequence lengths.
     */
    fun encode(text: String, maxLen: Int = this.maxLen): Triple<IntArray, IntArray, IntArray> {
        val words = basicTokenize(text)
        var tokens = mutableListOf<String>()
        tokens.add("[CLS]")
        for (word in words) {
            tokens.addAll(wordPieceTokenize(word))
        }
        tokens.add("[SEP]")

        val inputIds = tokens.take(maxLen).map { vocab[it] ?: unkId }.toIntArray()
        val attentionMask = inputIds.map { if (it != padId) 1 else 0 }.toIntArray()
        val tokenTypeIds = IntArray(maxLen)

        // Pad to maxLen
        val paddedIds = IntArray(maxLen) { if (it < inputIds.size) inputIds[it] else padId }
        val paddedMask = IntArray(maxLen) { if (it < attentionMask.size) attentionMask[it] else 0 }

        return Triple(paddedIds, paddedMask, tokenTypeIds)
    }

    private fun basicTokenize(text: String): List<String> =
        text.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun wordPieceTokenize(word: String): List<String> {
        val result = mutableListOf<String>()
        var start = 0
        while (start < word.length) {
            var end = word.length
            var curSubstr: String? = null
            while (start < end) {
                val substr = if (start == 0) word.substring(start, end) else "##${word.substring(start, end)}"
                if (vocab.containsKey(substr)) {
                    curSubstr = substr
                    break
                }
                end--
            }
            if (curSubstr != null) {
                result.add(curSubstr)
                start = end
            } else {
                result.add("[UNK]")
                break
            }
        }
        return result
    }
}