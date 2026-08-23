package com.skald.presentation.online

/**
 * One-shot handoff for the library's "search online" suggestion: the library
 * screen sets a pending query and pushes [OnlineScreen]; the model consumes it
 * on init and runs the search immediately.
 */
object OnlineSearchBus {
    private var pending: String? = null

    fun request(query: String) { pending = query.take(120).trim() }

    fun consumePendingQuery(): String? = pending.also { pending = null }
}
