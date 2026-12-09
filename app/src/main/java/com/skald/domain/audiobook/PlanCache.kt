/*
 * Skald — remembers the last few chapter plans so Play, the estimate and the
 * voice picker stop re-segmenting the same book (audit S1-5).
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

/**
 * Keyed by book and a fingerprint of its text and analysed chapters, so an
 * edited or re-imported book plans afresh instead of showing stale titles.
 * Holds at most [capacity] books, least recently used out first.
 */
class PlanCache<V>(private val capacity: Int = 2) {

    private data class Entry<V>(val bookId: Int, val fingerprint: Int, val value: V)

    private val entries = ArrayDeque<Entry<V>>()

    @Synchronized
    fun get(bookId: Int, fingerprint: Int): V? {
        val hit = entries.firstOrNull { it.bookId == bookId && it.fingerprint == fingerprint } ?: return null
        entries.remove(hit)
        entries.addFirst(hit)
        return hit.value
    }

    @Synchronized
    fun put(bookId: Int, fingerprint: Int, value: V) {
        entries.removeAll { it.bookId == bookId }
        entries.addFirst(Entry(bookId, fingerprint, value))
        while (entries.size > capacity) entries.removeLast()
    }

    /** Returns the cached value or computes, stores and returns it. */
    inline fun getOrPut(bookId: Int, fingerprint: Int, compute: () -> V): V =
        get(bookId, fingerprint) ?: compute().also { put(bookId, fingerprint, it) }
}
