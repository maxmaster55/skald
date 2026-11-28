/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.dylibso.chicory.wabt.Wat2Wasm

/**
 * Tiny ABI-v1 plugins written in WAT, compiled with Chicory's JVM wat2wasm.
 * Every module has a bump [skald_alloc], `$pack`, and `$wrap` (turns a buffer
 * into `{"ok":<buffer>}`); [body] is the body of `skald_invoke(ptr, len)`.
 */
object WatPlugins {

    fun module(
        body: String,
        imports: String = "",
        data: String = "",
        memory: String = "1"
    ): ByteArray = Wat2Wasm.parse(
        """
        (module
          $imports
          (memory (export "memory") $memory)
          (global ${'$'}heap (mut i32) (i32.const 4096))
          (data (i32.const 0) "{\"ok\":")
          $data
          (func ${'$'}alloc (export "skald_alloc") (param ${'$'}n i32) (result i32)
            (local ${'$'}p i32)
            (local.set ${'$'}p (global.get ${'$'}heap))
            (global.set ${'$'}heap (i32.add (global.get ${'$'}heap) (local.get ${'$'}n)))
            (block ${'$'}done
              (loop ${'$'}grow
                (br_if ${'$'}done (i32.le_u (global.get ${'$'}heap) (i32.mul (memory.size) (i32.const 65536))))
                (if (i32.eq (memory.grow (i32.const 1)) (i32.const -1)) (then unreachable))
                (br ${'$'}grow)))
            (local.get ${'$'}p))
          (func ${'$'}pack (param i32 i32) (result i64)
            (i64.or (i64.shl (i64.extend_i32_u (local.get 0)) (i64.const 32)) (i64.extend_i32_u (local.get 1))))
          (func ${'$'}wrap (param ${'$'}p i32) (param ${'$'}n i32) (result i64)
            (local ${'$'}o i32)
            (local.set ${'$'}o (call ${'$'}alloc (i32.add (local.get ${'$'}n) (i32.const 7))))
            (memory.copy (local.get ${'$'}o) (i32.const 0) (i32.const 6))
            (memory.copy (i32.add (local.get ${'$'}o) (i32.const 6)) (local.get ${'$'}p) (local.get ${'$'}n))
            (i32.store8 (i32.add (local.get ${'$'}o) (i32.add (local.get ${'$'}n) (i32.const 6))) (i32.const 125))
            (call ${'$'}pack (local.get ${'$'}o) (i32.add (local.get ${'$'}n) (i32.const 7))))
          (func (export "skald_invoke") (param i32 i32) (result i64)
            $body)
        )
        """.trimIndent()
    )

    /** Answers `{"ok": <the request envelope>}`. */
    val echo: ByteArray by lazy { module("(call \$wrap (local.get 0) (local.get 1))") }

    /** Always answers [json] verbatim (an envelope). */
    fun constant(json: String): ByteArray = module(
        body = "(call \$pack (i32.const 64) (i32.const ${json.length}))",
        data = "(data (i32.const 64) \"${esc(json)}\")"
    )

    /**
     * Calls host import [name] with the fixed [request] JSON, answers
     * `{"ok": <host response envelope>}`.
     */
    fun proxy(name: String, request: String): ByteArray {
        require(request.length < 4000)
        return module(
            imports = "(import \"skald\" \"$name\" (func \$host (param i32 i32) (result i64)))",
            data = "(data (i32.const 64) \"${esc(request)}\")",
            body = """
                (local ${'$'}r i64)
                (local.set ${'$'}r (call ${'$'}host (i32.const 64) (i32.const ${request.length})))
                (call ${'$'}wrap (i32.wrap_i64 (i64.shr_u (local.get ${'$'}r) (i64.const 32))) (i32.wrap_i64 (local.get ${'$'}r)))
            """
        )
    }

    /** Logs "hi" [times] times, then answers `{"ok":null}`. */
    fun logger(times: Int): ByteArray = module(
        imports = "(import \"skald\" \"log\" (func \$log (param i32 i32 i32)))",
        data = "(data (i32.const 64) \"hi\") (data (i32.const 80) \"{\\\"ok\\\":null}\")",
        body = """
            (local ${'$'}i i32)
            (block ${'$'}d (loop ${'$'}l
              (br_if ${'$'}d (i32.ge_u (local.get ${'$'}i) (i32.const $times)))
              (call ${'$'}log (i32.const 1) (i32.const 64) (i32.const 2))
              (local.set ${'$'}i (i32.add (local.get ${'$'}i) (i32.const 1)))
              (br ${'$'}l)))
            (call ${'$'}pack (i32.const 80) (i32.const 11))
        """
    )

    /** Answers the card `{"type":"echo","req":<request envelope>}`, to inspect what adapters send. */
    val cardEcho: ByteArray by lazy {
        val prefix = """{"ok":{"type":"echo","req":"""
        module(
            data = "(data (i32.const 200) \"${esc(prefix)}\")",
            body = """
                (local ${'$'}o i32)
                (local.set ${'$'}o (call ${'$'}alloc (i32.add (local.get 1) (i32.const ${prefix.length + 2}))))
                (memory.copy (local.get ${'$'}o) (i32.const 200) (i32.const ${prefix.length}))
                (memory.copy (i32.add (local.get ${'$'}o) (i32.const ${prefix.length})) (local.get 0) (local.get 1))
                (i32.store16 (i32.add (local.get ${'$'}o) (i32.add (local.get 1) (i32.const ${prefix.length}))) (i32.const 0x7d7d))
                (call ${'$'}pack (local.get ${'$'}o) (i32.add (local.get 1) (i32.const ${prefix.length + 2})))
            """
        )
    }

    val spin: ByteArray by lazy { module("(loop \$l (br \$l)) (i64.const 0)") }

    val trap: ByteArray by lazy { module("unreachable") }

    /** Tries memory.grow([pages]); answers "grown" or "denied". */
    fun grow(pages: Int, memory: String = "1"): ByteArray = module(
        memory = memory,
        data = "(data (i32.const 64) \"{\\\"ok\\\":\\\"grown\\\"}\") (data (i32.const 96) \"{\\\"ok\\\":\\\"denied\\\"}\")",
        body = """
            (if (result i64) (i32.eq (memory.grow (i32.const $pages)) (i32.const -1))
              (then (call ${'$'}pack (i32.const 96) (i32.const 15)))
              (else (call ${'$'}pack (i32.const 64) (i32.const 14))))
        """
    )

    fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
