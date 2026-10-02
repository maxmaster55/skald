/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import com.skald.core.log.logD
import com.skald.core.log.logE
import android.os.Bundle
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Isolated process that loads llama.cpp with Vulkan GPU layers.
 *
 * Runs in its own process (:llamavk) so a native crash inside ggml's Vulkan
 * allocator cannot take down the main app. The main process binds to this
 * service and sends generation/probe requests via Messenger IPC.
 *
 * If this process crashes, the binder dies and the main process treats it as
 * "Vulkan unusable on this device" and falls back to CPU permanently.
 */
class VulkanIsolateService : Service() {

    private val handler = Handler { msg ->
        when (msg.what) {
            MSG_PROBE_VULKAN -> handleProbeVulkan(msg)
            MSG_GENERATE -> handleGenerate(msg)
            MSG_PROBE_BACKENDS -> handleProbeBackends(msg)
            MSG_LOAD -> handleLoad(msg)
            MSG_GENERATE_WITH_HANDLE -> handleGenerateWithHandle(msg)
            MSG_EMBED_WITH_HANDLE -> handleEmbedWithHandle(msg)
            MSG_DECIDE_WITH_HANDLE -> handleDecideWithHandle(msg)
            MSG_FREE -> handleFree(msg)
            MSG_SHUTDOWN -> { stopSelf(); true }
            else -> false
        }
    }
    private val messenger = Messenger(handler)

    private val scope = CoroutineScope(Dispatchers.IO)

    /** Map from handle ID to native handle, per-client. */
    private val handleMap = ConcurrentHashMap<Long, Long>()
    /** Native contexts are not re-entrant; serialize operations per handle. */
    private val handleLocks = ConcurrentHashMap<Long, Any>()
    private val nextHandleId = AtomicLong(1)

    /**
     * Runs [block] on the native handle behind [handleId], or returns null if
     * the handle is gone.
     *
     * The handle is looked up *inside* the per-handle lock, never before it. A
     * handler that read the map first and locked second could be holding a
     * pointer that [handleFree] released in between, and the native call then
     * ran on freed memory. [handleFree] removes the entry while holding this
     * same lock, so a handle seen here stays valid until the block returns.
     */
    private fun <T> withLiveHandle(handleId: Long, block: (Long) -> T): T? {
        val lock = handleLocks[handleId] ?: return null
        return synchronized(lock) {
            val nativeHandle = handleMap[handleId] ?: return@synchronized null
            block(nativeHandle)
        }
    }

    override fun onBind(intent: Intent): IBinder = messenger.getBinder()

    override fun onCreate() {
        super.onCreate()
        logD(TAG, "Vulkan isolate process started, pid=${android.os.Process.myPid()}")
        // Pre-load the native library in this process so crashes happen here,
        // not in the main process. The LlamaJni.available lazy will load it.
        LlamaJni.available
    }

    override fun onDestroy() {
        logD(TAG, "Vulkan isolate process shutting down")
        // Free any remaining handles
        handleMap.forEach { (handleId, nativeHandle) ->
            val lock = handleLocks[handleId]
            if (lock != null) {
                synchronized(lock) {
                    runCatching { LlamaJni.nativeFree(nativeHandle) }
                }
            } else {
                runCatching { LlamaJni.nativeFree(nativeHandle) }
            }
        }
        handleMap.clear()
        handleLocks.clear()
        scope.cancel()
        super.onDestroy()
    }

    private fun handleProbeVulkan(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        val modelPath = msg.getData().getString("modelPath") ?: return false

        scope.launch {
            val result = runCatching {
                // Load model with max GPU layers, run one short generation
                val handle = LlamaJni.nativeInit(
                    modelPath = modelPath,
                    nCtx = 512,
                    nGpuLayers = 99,
                    nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                    seed = 0
                )
                if (handle == 0L) {
                    false
                } else {
                    val output = LlamaJni.nativeGenerate(handle, "Test", 8)
                    LlamaJni.nativeFree(handle)
                    output != null && output.isNotEmpty()
                }
            }.getOrDefault(false)

            val reply = Message.obtain(null, REPLY_PROBE_RESULT)
            reply.arg1 = if (result) 1 else 0
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send probe reply: ${e.message}")
            }
        }
        return true
    }

    /**
     * Runs the two enumeration/allocation-probe native calls in this process.
     *
     * This — not [handleGenerate] — is the call that actually removes the
     * crash risk from the main process: [LlamaJni.workingAccelerators] used to
     * call nativeProbeBackends() directly and synchronously from wherever it
     * was first asked, which on a Vulkan 1.1 Mali GPU is the exact allocation
     * that segfaults. Running it here means that crash, if it happens, takes
     * down :llamavk and nothing else.
     */
    private fun handleProbeBackends(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        scope.launch {
            val result = runCatching {
                val probeResult = LlamaJni.nativeProbeBackends()
                val backendInfo = LlamaJni.nativeBackendInfo()
                probeResult to backendInfo
            }
            val reply = Message.obtain(
                null,
                if (result.isSuccess) REPLY_PROBE_BACKENDS_RESULT else REPLY_ERROR
            )
            if (result.isSuccess) {
                val (probeResult, backendInfo) = result.getOrThrow()
                reply.data = Bundle().apply {
                    putString("probeResult", probeResult)
                    putString("backendInfo", backendInfo)
                }
            }
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send probe-backends reply: ${e.message}")
            }
        }
        return true
    }

    private fun handleLoad(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        val bundle = msg.getData()
        val modelPath = bundle.getString("modelPath") ?: return false
        val nCtx = bundle.getInt("nCtx", 2048)
        val nGpuLayers = bundle.getInt("nGpuLayers", 99)
        val nThreads = bundle.getInt(
            "nThreads",
            Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
        )
        val seed = bundle.getLong("seed", 0)

        scope.launch {
            val result = runCatching {
                val nativeHandle = LlamaJni.nativeInit(
                    modelPath = modelPath,
                    nCtx = nCtx,
                    nGpuLayers = nGpuLayers,
                    nThreads = nThreads,
                    seed = seed
                )
                if (nativeHandle == 0L) {
                    throw IllegalStateException("nativeInit returned 0")
                }
                val handleId = nextHandleId.getAndIncrement()
                // Lock first: a handler that finds the handle in the map must
                // always find its lock too.
                handleLocks[handleId] = Any()
                handleMap[handleId] = nativeHandle
                handleId
            }

            val reply = Message.obtain(
                null,
                if (result.isSuccess) REPLY_LOAD_RESULT else REPLY_ERROR
            )
            if (result.isSuccess) {
                val handleId = result.getOrThrow()
                val b = Bundle()
                b.putLong("handleId", handleId)
                reply.setData(b)
            }
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send load reply: ${e.message}")
            }
        }
        return true
    }

    private fun handleGenerateWithHandle(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        val bundle = msg.getData()
        val handleId = bundle.getLong("handleId", -1)
        val prompt = bundle.getString("prompt") ?: return false
        val nPredict = bundle.getInt("nPredict", 64)

        if (!handleMap.containsKey(handleId)) {
            val reply = Message.obtain(null, REPLY_ERROR)
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send generate error reply: ${e.message}")
            }
            return true
        }

        scope.launch {
            val result = runCatching {
                // Re-checked under the lock: the handle may have been freed
                // since the quick check above.
                withLiveHandle(handleId) { nativeHandle ->
                    LlamaJni.nativeGenerate(nativeHandle, prompt, nPredict)
                        ?.toString(Charsets.UTF_8) ?: ""
                } ?: throw IllegalStateException("handle $handleId was freed")
            }

            val reply = Message.obtain(null, if (result.isSuccess) REPLY_GENERATE_RESULT else REPLY_ERROR)
            if (result.isSuccess) {
                val b = Bundle()
                b.putString("text", result.getOrThrow())
                reply.setData(b)
            }
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send generate-with-handle reply: ${e.message}")
            }
        }
        return true
    }

    private fun handleEmbedWithHandle(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        val bundle = msg.getData()
        val handleId = bundle.getLong("handleId", -1)
        val text = bundle.getString("text") ?: return false
        if (!handleMap.containsKey(handleId)) {
            sendError(replyTo, "unknown embedding handle")
            return true
        }

        scope.launch {
            val result = runCatching {
                withLiveHandle(handleId) { nativeHandle ->
                    LlamaJni.nativeEmbed(nativeHandle, text)
                } ?: throw IllegalStateException("handle $handleId was freed")
            }
            val reply = Message.obtain(
                null,
                if (result.isSuccess && result.getOrNull() != null) {
                    REPLY_EMBED_RESULT
                } else {
                    REPLY_ERROR
                }
            )
            result.getOrNull()?.let { vector ->
                reply.data = Bundle().apply { putFloatArray("embedding", vector) }
            }
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send embed reply: ${e.message}")
            }
        }
        return true
    }

    private fun handleDecideWithHandle(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        val bundle = msg.getData()
        val handleId = bundle.getLong("handleId", -1)
        val prompt = bundle.getString("prompt") ?: return false
        val labels = bundle.getStringArray("labels") ?: return false
        if (!handleMap.containsKey(handleId)) {
            sendError(replyTo, "unknown decision handle")
            return true
        }

        scope.launch {
            // Throwable, not Exception: an isolate running an older .so without
            // nativeDecide throws UnsatisfiedLinkError, which is an Error. The
            // caller treats the error reply as "no decision" and falls back.
            val result = try {
                Result.success(
                    withLiveHandle(handleId) { nativeHandle ->
                        LlamaJni.nativeDecide(nativeHandle, prompt, labels)
                    } ?: throw IllegalStateException("handle $handleId was freed")
                )
            } catch (e: Throwable) {
                Result.failure(e)
            }
            val scores = result.getOrNull()
            val reply = Message.obtain(
                null,
                if (scores != null) REPLY_DECIDE_RESULT else REPLY_ERROR
            )
            if (scores != null) {
                reply.data = Bundle().apply { putFloatArray("scores", scores) }
            }
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send decide reply: ${e.message}")
            }
        }
        return true
    }

    private fun sendError(replyTo: Messenger, detail: String) {
        try {
            replyTo.send(Message.obtain(null, REPLY_ERROR).apply {
                data = Bundle().apply { putString("error", detail) }
            })
        } catch (e: RemoteException) {
            logE(TAG, "Failed to send error reply: ${e.message}")
        }
    }

    private fun handleFree(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        val bundle = msg.getData()
        val handleId = bundle.getLong("handleId", -1)

        scope.launch {
            // Take the lock first, then remove the map entry under it, so an
            // in-flight native call finishes before the context is freed and any
            // handler arriving later sees the entry gone (see withLiveHandle).
            val lock = handleLocks[handleId]
            var success = false
            if (lock != null) {
                synchronized(lock) {
                    val nativeHandle = handleMap.remove(handleId)
                    if (nativeHandle != null) {
                        success = true
                        runCatching { LlamaJni.nativeFree(nativeHandle) }
                    }
                    handleLocks.remove(handleId)
                }
            }

            val reply = Message.obtain(null, if (success) REPLY_FREE_RESULT else REPLY_ERROR)
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send free reply: ${e.message}")
            }
        }
        return true
    }

    private fun handleGenerate(msg: Message): Boolean {
        val replyTo = msg.replyTo ?: return false
        val bundle = msg.getData()
        val modelPath = bundle.getString("modelPath") ?: return false
        val prompt = bundle.getString("prompt") ?: return false
        val nPredict = bundle.getInt("nPredict", 64)

        scope.launch {
            val result = runCatching {
                val handle = LlamaJni.nativeInit(
                    modelPath = modelPath,
                    nCtx = 2048,
                    nGpuLayers = 99,
                    nThreads = 4,
                    seed = 0
                )
                if (handle == 0L) {
                    throw IllegalStateException("nativeInit returned 0")
                }
                try {
                    val output = LlamaJni.nativeGenerate(handle, prompt, nPredict)
                        ?.toString(Charsets.UTF_8) ?: ""
                    output
                } finally {
                    LlamaJni.nativeFree(handle)
                }
            }

            val reply = Message.obtain(null, if (result.isSuccess) REPLY_GENERATE_RESULT else REPLY_ERROR)
            if (result.isSuccess) {
                val b = Bundle()
                b.putString("text", result.getOrThrow())
                reply.setData(b)
            } else {
                reply.arg1 = 0
            }
            try {
                replyTo.send(reply)
            } catch (e: RemoteException) {
                logE(TAG, "Failed to send generate reply: ${e.message}")
            }
        }
        return true
    }
}
