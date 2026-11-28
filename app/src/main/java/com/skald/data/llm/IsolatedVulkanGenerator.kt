/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.skald.core.log.logD
import com.skald.core.log.logE
import com.skald.data.llm.VulkanIsolateIpc.MSG_FREE
import com.skald.data.llm.VulkanIsolateIpc.MSG_GENERATE
import com.skald.data.llm.VulkanIsolateIpc.MSG_GENERATE_WITH_HANDLE
import com.skald.data.llm.VulkanIsolateIpc.MSG_EMBED_WITH_HANDLE
import com.skald.data.llm.VulkanIsolateIpc.MSG_DECIDE_WITH_HANDLE
import com.skald.data.llm.VulkanIsolateIpc.MSG_LOAD
import com.skald.data.llm.VulkanIsolateIpc.MSG_PROBE_BACKENDS
import com.skald.data.llm.VulkanIsolateIpc.MSG_PROBE_VULKAN
import com.skald.data.llm.VulkanIsolateIpc.MSG_SHUTDOWN
import com.skald.data.llm.VulkanIsolateIpc.REPLY_ERROR
import com.skald.data.llm.VulkanIsolateIpc.REPLY_EMBED_RESULT
import com.skald.data.llm.VulkanIsolateIpc.REPLY_DECIDE_RESULT
import com.skald.data.llm.VulkanIsolateIpc.REPLY_FREE_RESULT
import com.skald.data.llm.VulkanIsolateIpc.REPLY_GENERATE_RESULT
import com.skald.data.llm.VulkanIsolateIpc.REPLY_LOAD_RESULT
import com.skald.data.llm.VulkanIsolateIpc.REPLY_PROBE_BACKENDS_RESULT
import com.skald.data.llm.VulkanIsolateIpc.REPLY_PROBE_RESULT
import com.skald.data.llm.VulkanIsolateIpc.TAG
import com.skald.data.tts.TtsPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

/**
 * Main-process wrapper that talks to the isolated :llamavk process via Messenger.
 *
 * If the isolate process crashes (binder death) or returns failure, this class
 * persists a "Vulkan isolate failed" flag so future generations skip the isolate
 * and fall straight to CPU in the main process.
 *
 * Every reply Messenger below is bound to the main Looper on purpose: a Handler
 * needs a running Looper to receive messages, and all of these calls run on
 * Dispatchers.IO threads that have none. The callback only completes a
 * CompletableDeferred, so the main thread is never doing real work here.
 */
/** The two raw strings [LlamaJni.nativeProbeBackends]/[LlamaJni.nativeBackendInfo] would have returned. */
data class BackendProbeResult(val probeResult: String, val backendInfo: String)

class IsolatedVulkanGenerator private constructor(
    private val context: Context,
    private val prefs: TtsPreferences
) {

    private val serviceRef = AtomicReference<Messenger?>()
    private val deathRecipient = object : IBinder.DeathRecipient {
        override fun binderDied() = onServiceDied()
    }

    /**
     * Callers awaiting the connection callback. [bindAndGetMessenger] suspends on
     * this instead of busy-waiting with Thread.sleep; [onServiceConnected] /
     * [onServiceDisconnected] complete it from the main Looper.
     */
    private val pendingBind = AtomicReference<CompletableDeferred<Messenger?>?>(null)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val messenger = Messenger(binder)
            serviceRef.set(messenger)
            try {
                binder.linkToDeath(deathRecipient, 0)
                logD(TAG, "Bound to Vulkan isolate service")
            } catch (e: RemoteException) {
                logE(TAG, "linkToDeath failed: ${e.message}")
                onServiceDied()
                pendingBind.getAndSet(null)?.complete(null)
                return
            }
            pendingBind.getAndSet(null)?.complete(messenger)
        }
        override fun onServiceDisconnected(name: ComponentName) {
            logD(TAG, "Vulkan isolate service disconnected")
            serviceRef.set(null)
            pendingBind.getAndSet(null)?.complete(null)
        }
    }

    private var bound = false
    /** Set after binder death so an in-flight caller cannot rebind the dead service. */
    private var bindingDisabled = false

    companion object {
        @Volatile
        private var INSTANCE: IsolatedVulkanGenerator? = null

        fun get(context: Context, prefs: TtsPreferences): IsolatedVulkanGenerator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: IsolatedVulkanGenerator(context, prefs).also { INSTANCE = it }
            }
        }

        /** For testing / forced recreation. */
        fun reset() {
            INSTANCE = null
        }
    }

    /**
     * Try to probe Vulkan in the isolate. Returns true if the isolate process
     * successfully loaded the model with GPU layers and generated one token.
     * Persists failure so we don't retry after a crash.
     */
    suspend fun probeVulkan(modelPath: String): Boolean {
        if (vulkanIsolateFailed()) return false
        if (!LlamaJni.available) return false

        val messenger = bindAndGetMessenger()
            ?: return false

        return try {
            val result = CompletableDeferred<Boolean>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_PROBE_RESULT -> {
                        result.complete(msg.arg1 == 1)
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(false)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_PROBE_VULKAN).apply {
                replyTo = replyMessenger
                data = Bundle().apply { putString("modelPath", modelPath) }
            }
            messenger.send(msg)
            withTimeoutOrNull(30_000) { result.await() } ?: false
        } catch (e: Exception) {
            logE(TAG, "Probe IPC failed: ${e.message}")
            false
        }
    }

    /**
     * Runs the hardware-enumeration probe inside the isolate on first use.
     * Once a probe or model load has killed the isolate, the persisted failure
     * flag makes this a cheap no-op on later launches instead of recreating the
     * service just to crash it again.
     */
    suspend fun probeBackends(): BackendProbeResult? {
        if (vulkanIsolateFailed()) return null
        if (!LlamaJni.available) return null
        val messenger = bindAndGetMessenger() ?: return null

        return try {
            val result = CompletableDeferred<BackendProbeResult?>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_PROBE_BACKENDS_RESULT -> {
                        val data = msg.getData()
                        result.complete(
                            BackendProbeResult(
                                probeResult = data.getString("probeResult").orEmpty(),
                                backendInfo = data.getString("backendInfo").orEmpty()
                            )
                        )
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(null)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_PROBE_BACKENDS).apply {
                replyTo = replyMessenger
            }
            messenger.send(msg)
            withTimeoutOrNull(30_000) { result.await() }
        } catch (e: Exception) {
            logE(TAG, "Probe-backends IPC failed: ${e.message}")
            null
        }
    }

    /**
     * Load a model in the isolate with GPU layers. Returns a handle ID on success,
     * null on failure. The handle is owned by the isolate and must be freed with
     * [freeHandle] when done.
     */
    suspend fun loadModel(
        modelPath: String,
        nCtx: Int = 2048,
        nGpuLayers: Int = 99,
        nThreads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
        seed: Long = 0
    ): Long? {
        if (vulkanIsolateFailed()) return null
        if (!LlamaJni.available) return null

        val messenger = bindAndGetMessenger()
            ?: return null

        return try {
            val result = CompletableDeferred<Long?>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_LOAD_RESULT -> {
                        val data = msg.getData()
                        result.complete(data.getLong("handleId", -1).takeIf { it > 0 })
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(null)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_LOAD).apply {
                replyTo = replyMessenger
                data = Bundle().apply {
                    putString("modelPath", modelPath)
                    putInt("nCtx", nCtx)
                    putInt("nGpuLayers", nGpuLayers)
                    putInt("nThreads", nThreads)
                    putLong("seed", seed)
                }
            }
            messenger.send(msg)
            withTimeoutOrNull(30_000) { result.await() } ?: null
        } catch (e: Exception) {
            logE(TAG, "Load IPC failed: ${e.message}")
            null
        }
    }

    /**
     * Generate text using a previously loaded handle in the isolate.
     */
    suspend fun generateWithHandle(handleId: Long, prompt: String, nPredict: Int): String? {
        if (vulkanIsolateFailed()) return null
        if (!LlamaJni.available) return null

        val messenger = bindAndGetMessenger()
            ?: return null

        return try {
            val result = CompletableDeferred<String?>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_GENERATE_RESULT -> {
                        val text = msg.getData().getString("text") ?: ""
                        result.complete(text)
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(null)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_GENERATE_WITH_HANDLE).apply {
                replyTo = replyMessenger
                data = Bundle().apply {
                    putLong("handleId", handleId)
                    putString("prompt", prompt)
                    putInt("nPredict", nPredict)
                }
            }
            messenger.send(msg)
            withTimeoutOrNull(60_000) { result.await() } ?: null
        } catch (e: Exception) {
            logE(TAG, "Generate-with-handle IPC failed: ${e.message}")
            null
        }
    }

    /** Embed text using a model handle owned by the isolated Vulkan process. */
    suspend fun embedWithHandle(handleId: Long, text: String): FloatArray? {
        if (vulkanIsolateFailed()) return null
        if (!LlamaJni.available) return null

        val messenger = bindAndGetMessenger() ?: return null

        return try {
            val result = CompletableDeferred<FloatArray?>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_EMBED_RESULT -> {
                        result.complete(msg.getData().getFloatArray("embedding"))
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(null)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_EMBED_WITH_HANDLE).apply {
                replyTo = replyMessenger
                data = Bundle().apply {
                    putLong("handleId", handleId)
                    putString("text", text)
                }
            }
            messenger.send(msg)
            withTimeoutOrNull(60_000) { result.await() }
        } catch (e: Exception) {
            logE(TAG, "Embed IPC failed: ${e.message}")
            null
        }
    }

    /**
     * Score labelled options in one forward pass using a handle owned by the
     * isolate. Null means "no decision" (isolate unavailable, old native library,
     * timeout), so callers fall back to generation.
     */
    suspend fun decideWithHandle(handleId: Long, prompt: String, labels: Array<String>): FloatArray? {
        if (vulkanIsolateFailed()) return null
        if (!LlamaJni.available) return null

        val messenger = bindAndGetMessenger() ?: return null

        return try {
            val result = CompletableDeferred<FloatArray?>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_DECIDE_RESULT -> {
                        result.complete(msg.getData().getFloatArray("scores"))
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(null)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_DECIDE_WITH_HANDLE).apply {
                replyTo = replyMessenger
                data = Bundle().apply {
                    putLong("handleId", handleId)
                    putString("prompt", prompt)
                    putStringArray("labels", labels)
                }
            }
            messenger.send(msg)
            withTimeoutOrNull(60_000) { result.await() }
        } catch (e: Exception) {
            logE(TAG, "Decide IPC failed: ${e.message}")
            null
        }
    }

    /**
     * Free a previously loaded handle in the isolate.
     */
    suspend fun freeHandle(handleId: Long): Boolean {
        if (!LlamaJni.available) return false

        val messenger = bindAndGetMessenger()
            ?: return false

        return try {
            val result = CompletableDeferred<Boolean>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_FREE_RESULT -> {
                        result.complete(true)
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(false)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_FREE).apply {
                replyTo = replyMessenger
                data = Bundle().apply { putLong("handleId", handleId) }
            }
            messenger.send(msg)
            withTimeoutOrNull(10_000) { result.await() } ?: false
        } catch (e: Exception) {
            logE(TAG, "Free IPC failed: ${e.message}")
            false
        }
    }

    /** Release an isolate handle without blocking a UI caller. */
    fun freeHandleAsync(handleId: Long) {
        ioScope.launch { freeHandle(handleId) }
    }

    /**
     * Generate text using the isolated Vulkan process (legacy one-shot API).
     * Returns null if the isolate is unavailable / crashed / failed.
     */
    suspend fun generate(modelPath: String, prompt: String, nPredict: Int): String? {
        if (vulkanIsolateFailed()) return null
        if (!LlamaJni.available) return null

        val messenger = bindAndGetMessenger()
            ?: return null

        return try {
            val result = CompletableDeferred<String?>()
            val replyMessenger = Messenger(Handler(Looper.getMainLooper()) { msg ->
                when (msg.what) {
                    REPLY_GENERATE_RESULT -> {
                        val text = msg.getData().getString("text") ?: ""
                        result.complete(text)
                        true
                    }
                    REPLY_ERROR -> {
                        result.complete(null)
                        true
                    }
                    else -> false
                }
            })
            val msg = Message.obtain(null, MSG_GENERATE).apply {
                replyTo = replyMessenger
                data = Bundle().apply {
                    putString("modelPath", modelPath)
                    putString("prompt", prompt)
                    putInt("nPredict", nPredict)
                }
            }
            messenger.send(msg)
            withTimeoutOrNull(60_000) { result.await() } ?: null
        } catch (e: Exception) {
            logE(TAG, "Generate IPC failed: ${e.message}")
            null
        }
    }

    /**
     * Bind to the isolate service and return its Messenger, or null on failure.
     *
     * Synchronised because several callers can arrive here at once (the startup
     * backend probe, the GPU-layers pre-flight, the first model load), and two
     * of them calling bindService() with the same connection would register the
     * DeathRecipient twice. Callers that arrive while a bind is already pending
     * share the same [pendingBind] deferred rather than issuing a second
     * bindService() call. Suspends instead of busy-waiting; the deferred is
     * completed from [ServiceConnection] callbacks running on the main Looper.
     */
    private suspend fun bindAndGetMessenger(): Messenger? {
        // This also covers low-frequency cleanup calls such as freeHandle(),
        // which do not otherwise need to know whether this install has failed.
        if (vulkanIsolateFailed()) return null
        serviceRef.get()?.let { return it }

        val deferred = synchronized(this) {
            if (bindingDisabled) return@synchronized null
            serviceRef.get()?.let { return it }

            pendingBind.get()?.let { return@synchronized it }

            val newDeferred = CompletableDeferred<Messenger?>()
            pendingBind.set(newDeferred)

            if (!bound) {
                val intent = Intent(context, VulkanIsolateService::class.java)
                // This binding is owned by the application singleton, not an
                // Activity. Keep :llamavk important while a foreground scan
                // continues with the screen off or the app backgrounded.
                bound = context.bindService(
                    intent,
                    connection,
                    Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT
                )
                if (!bound) {
                    logE(TAG, "bindService returned false")
                    pendingBind.set(null)
                    newDeferred.complete(null)
                }
            }
            newDeferred
        }

        return deferred?.let { withTimeoutOrNull(5_000) { it.await() } }
    }

    private fun onServiceDied() {
        logE(TAG, "Vulkan isolate process died — marking Vulkan as permanently failed")
        serviceRef.set(null)
        val shouldUnbind = synchronized(this) {
            pendingBind.getAndSet(null)?.complete(null)
            bindingDisabled = true
            if (!bound) {
                false
            } else {
                // Remove the dead registration before any later caller can try
                // to bind again. Otherwise Android may restart :llamavk to
                // satisfy the stale BIND_IMPORTANT connection.
                bound = false
                true
            }
        }
        if (shouldUnbind) {
            runCatching { context.unbindService(connection) }
                .onFailure { logD(TAG, "Dead Vulkan isolate already unbound: ${it.message}") }
        }
        markVulkanIsolateFailed()
    }

    /** Persist the "isolate failed" flag so we never retry this install. */
    private fun markVulkanIsolateFailed() {
        runBlocking { prefs.setVulkanIsolateFailed(true) }
    }

    /** Check the persisted flag — true means "do not retry isolate, it crashed before". */
    fun vulkanIsolateFailed(): Boolean {
        return runBlocking { prefs.vulkanIsolateFailed.first() }
    }

    /** Clean up on app shutdown. */
    fun shutdown() {
        if (bound) {
            val messenger = serviceRef.getAndSet(null)
            if (messenger != null) {
                try {
                    messenger.send(Message.obtain(null, MSG_SHUTDOWN))
                } catch (e: RemoteException) { }
            }
            context.unbindService(connection)
            bound = false
        }
        ioScope.cancel()
    }
}
