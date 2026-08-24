/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.dto

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One chapter of an online book, and the single source of truth for what has
 * been downloaded.
 *
 * Before this table, "downloaded" was a highest-index integer in a JSON sidecar
 * written by one of the two download paths, and the chapter list itself was
 * never persisted at all — so a finished download showed nothing as downloaded,
 * and a source that failed to answer showed no chapters whatsoever. LNReader
 * keys its Chapter rows on (novelId, path) with an isDownloaded flag per row,
 * which is exactly the shape that makes both problems go away: the list
 * survives offline, and each chapter carries its own state.
 *
 * [bookKey] is "sourceId:remoteId" — the same key the online screen already
 * uses to track a book across sources.
 */
@Entity(
    tableName = "OnlineChapterEntity",
    indices = [
        // Re-fetching a chapter list must update rows, never duplicate them:
        // the remote URL is what identifies a chapter across refreshes, since
        // position shifts whenever the site inserts a missing chapter.
        Index(value = ["bookKey", "url"], unique = true),
        Index(value = ["bookKey", "position"]),
        Index(value = ["bookId"])
    ]
)
data class OnlineChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookKey: String,
    /** Position in the source's own ordering, 0-based. */
    val position: Int,
    val title: String,
    /** Remote page this chapter is fetched from; the identity of the row. */
    val url: String,
    /** Whether [com.skald.data.download.OnlineBookImporter] holds its text. */
    val downloaded: Boolean = false,
    /**
     * Non-blank lines this chapter contributes to the assembled book.
     *
     * The TXT reader indexes by line, not by chapter, so opening "chapter 40"
     * means scrolling to the line it starts on. Summing this column gets there
     * exactly, without reading 40 chapters off disk to count.
     */
    val lines: Int = 0,
    /**
     * Library book these chapters belong to, once imported.
     *
     * The link the library side needs: given a book on the shelf, this is how
     * its chapter list — including everything NOT downloaded yet — is found.
     */
    val bookId: Int? = null
)
