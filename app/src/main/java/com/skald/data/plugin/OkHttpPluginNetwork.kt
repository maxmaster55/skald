/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Headers.Companion.toHeaders
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Plugin `http_get` and plugin downloads over OkHttp. Redirects are followed
 * by hand so every hop is checked against the plugin's allowlist.
 */
class OkHttpPluginNetwork(base: OkHttpClient = OkHttpClient()) : PluginHttp, PluginFetcher {

    private val client = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(Interceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        })
        .build()

    override fun get(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
        maxBytes: Int,
        isAllowed: (String) -> Boolean
    ): PluginHttpResponse {
        val call = client.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val request = Request.Builder().url(current).headers(headers.filterKeys { it.lowercase() !in BLOCKED_HEADERS }.toHeaders()).build()
            call.newCall(request).execute().use { res ->
                if (res.isRedirect) {
                    val next = res.header("Location")?.let { res.request.url.resolve(it)?.toString() }
                        ?: throw IOException("redirect without Location")
                    if (!isAllowed(next)) throw SecurityException("redirect to a host that is not allowed: $next")
                    current = next
                } else {
                    return PluginHttpResponse(res.code, res.request.url.toString(), res.bodyText(maxBytes))
                }
            }
        }
        throw IOException("too many redirects")
    }

    override fun fetch(url: String, maxBytes: Int): ByteArray {
        // Downloads may redirect anywhere https (release CDNs); the sha256 check guards content.
        val res = client.newBuilder().followRedirects(true).followSslRedirects(false)
            .callTimeout(60, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url(url).build()).execute()
        return res.use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code} for $url")
            it.bodyBytes(maxBytes)
        }
    }

    private fun Response.bodyText(maxBytes: Int): String {
        val charset = body?.contentType()?.charset() ?: Charsets.UTF_8
        return String(bodyBytes(maxBytes), charset)
    }

    private fun Response.bodyBytes(maxBytes: Int): ByteArray {
        val body = body ?: return ByteArray(0)
        val length = body.contentLength()
        if (length > maxBytes) throw IOException("body of $length bytes exceeds $maxBytes")
        val source = body.source()
        if (source.request(maxBytes.toLong() + 1)) throw IOException("body exceeds $maxBytes bytes")
        return source.readByteArray()
    }

    private companion object {
        const val MAX_REDIRECTS = 5
        const val USER_AGENT = "Skald plugin host"

        /** Headers a plugin may not set: they would let it impersonate the app or smuggle requests. */
        val BLOCKED_HEADERS = setOf("host", "cookie", "authorization", "proxy-authorization", "content-length", "transfer-encoding")
    }
}
