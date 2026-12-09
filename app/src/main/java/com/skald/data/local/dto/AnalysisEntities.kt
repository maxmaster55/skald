/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.dto

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * The book-level analysis record: one row per book, the single thing the
 * progress UI observes and the pipeline's resume point.
 */
@Entity(tableName = "BookAnalysisEntity")
data class BookAnalysisEntity(
    @PrimaryKey val bookId: Int,
    val stage: String,
    val status: String,
    val currentItem: String?,
    val completedItems: Int,
    val totalItems: Int,
    val error: String?,
    val attempt: Int,
    val totalCharacters: Int,
    val totalWords: Int,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Per-stage status. Kept separate from [BookAnalysisEntity] so a resumed run can
 * ask "which stages are already DONE" and skip straight past them instead of
 * redoing an hour of embedding because character extraction crashed.
 */
@Entity(
    tableName = "AnalysisStageEntity",
    primaryKeys = ["bookId", "stage"],
    indices = [Index("bookId")]
)
data class AnalysisStageEntity(
    val bookId: Int,
    val stage: String,
    val status: String,
    val completedItems: Int,
    val totalItems: Int,
    val error: String?,
    val updatedAt: Long
)

@Entity(
    tableName = "ChapterEntity",
    indices = [Index("bookId"), Index(value = ["bookId", "index"], unique = true)]
)
data class ChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    val index: Int,
    val title: String,
    val nested: Boolean,
    val startOffset: Int,
    val endOffset: Int,
    val readerIndex: Int,
    val readerLength: Int,
    val wordCount: Int,
    val analysisStatus: String
)

/**
 * A semantic chunk of a chapter, and the unit everything downstream retrieves.
 *
 * This table does hold text, and that is the one deliberate copy of the novel in
 * the database. Keyword search needs the words, result rows need a snippet, and
 * the alternative — re-parsing a 900-page EPUB to render a search result — is
 * seconds of work per query. Chapters and highlights store offsets only.
 */
@Entity(
    tableName = "ChunkEntity",
    indices = [Index("bookId"), Index("chapterId"), Index(value = ["bookId", "index"])]
)
data class ChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    val chapterId: Long,
    val chapterIndex: Int,
    val index: Int,
    val startOffset: Int,
    val endOffset: Int,
    val readerIndex: Int,
    val text: String,
    val wordCount: Int
)

/**
 * A chunk's vector, in its own table so that listing or searching chunks does not
 * drag every embedding through the cursor. Vectors are read in pages during
 * search and never all held at once.
 */
@Entity(
    tableName = "EmbeddingEntity",
    indices = [Index("bookId"), Index("model")]
)
data class EmbeddingEntity(
    @PrimaryKey val chunkId: Long,
    val bookId: Int,
    /** Which engine produced this, so a model swap invalidates only its own rows. */
    val model: String,
    val dimension: Int,
    /** Little-endian float32 array. */
    val vector: ByteArray
) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is EmbeddingEntity && chunkId == other.chunkId && model == other.model)

    override fun hashCode(): Int = chunkId.hashCode() * 31 + model.hashCode()
}

@Entity(
    tableName = "NovelEntityEntity",
    indices = [Index("bookId"), Index(value = ["bookId", "type"])]
)
data class NovelEntityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    val type: String,
    val name: String,
    val aliases: String,
    val description: String?,
    val gender: String?,
    val mentionCount: Int,
    val firstChapterIndex: Int,
    val lastChapterIndex: Int,
    val source: String,

    /** MAIN / IMPORTANT / MINOR / UNKNOWN. Gates the image search. */
    @ColumnInfo(defaultValue = "UNKNOWN") val importance: String = "UNKNOWN",

    // Image metadata. References only — the bytes are never stored here; Coil
    // fetches and caches them at display time.
    @ColumnInfo(defaultValue = "NULL") val imageUrl: String? = null,
    @ColumnInfo(defaultValue = "NULL") val imageSourceUrl: String? = null,
    @ColumnInfo(defaultValue = "NULL") val imageSourceName: String? = null,
    @ColumnInfo(defaultValue = "NULL") val imageThumbnailUrl: String? = null,
    @ColumnInfo(defaultValue = "0") val imageSearchedAt: Long = 0L,
    @ColumnInfo(defaultValue = "PENDING") val imageStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "0") val imageUserSelected: Boolean = false
)

/**
 * A generated audiobook for one novel.
 *
 * Separate from the novel itself because generation is optional, resumable and
 * independently deletable — a user may want the text and not the audio, or want
 * to reclaim the space without losing their reading position.
 */
@Entity(tableName = "AudiobookEntity", indices = [Index(value = ["bookId"], unique = true)])
data class AudiobookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    /** IDLE / GENERATING / PAUSED / COMPLETE / FAILED. */
    val status: String,
    /** 0..1 across the whole novel. */
    val progress: Float,
    /** Tree/document URI of the output directory. Never a raw filesystem path. */
    val outputUri: String?,
    val durationMs: Long,
    val error: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** Chapter (0-based) generation was asked to start from; earlier ones are SKIPPED. */
    @ColumnInfo(defaultValue = "0") val startChapterIndex: Int = 0,
    /** How many chapters generation stays ahead of playback before pausing. 0 = whole book. */
    @ColumnInfo(defaultValue = "0") val bufferChapters: Int = 0
)

/**
 * One rendered chapter. Chapters are the unit of work and the unit of resume:
 * a cancelled generation keeps every chapter it finished, and re-running skips
 * them rather than re-synthesizing hours of audio.
 */
@Entity(
    tableName = "AudiobookChapterEntity",
    indices = [
        Index("audiobookId"),
        Index(value = ["audiobookId", "chapterIndex"], unique = true)
    ]
)
data class AudiobookChapterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val audiobookId: Long,
    val chapterId: Long,
    val chapterIndex: Int,
    val outputUri: String?,
    val durationMs: Long,
    /** PENDING / GENERATING / COMPLETE / FAILED. */
    val status: String,
    val error: String?,
    val updatedAt: Long,
    /**
     * The plan title this chapter was rendered under, so Play lists chapters
     * without re-segmenting the book. Null on rows written before v26.
     */
    @ColumnInfo(defaultValue = "NULL") val title: String? = null
)

@Entity(
    tableName = "EntityMentionEntity",
    indices = [Index("bookId"), Index("entityId"), Index("chapterId")]
)
data class EntityMentionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    val entityId: Long,
    val chapterId: Long,
    val chapterIndex: Int,
    val chunkId: Long,
    val startOffset: Int,
    val endOffset: Int
)

@Entity(
    tableName = "EntityRelationshipEntity",
    indices = [Index("bookId"), Index("sourceEntityId"), Index("targetEntityId")]
)
data class EntityRelationshipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    val sourceEntityId: Long,
    val targetEntityId: Long,
    val kind: String,
    val weight: Int,
    val evidenceChunkId: Long?
)

@Entity(
    tableName = "HighlightEntity",
    indices = [Index("bookId"), Index(value = ["bookId", "readerIndex"])]
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    val chapterId: Long,
    val chapterIndex: Int,
    val readerIndex: Int,
    val endReaderIndex: Int,
    val startInParagraph: Int,
    val endInParagraph: Int,
    val startOffset: Int,
    val endOffset: Int,
    val selectedText: String,
    val note: String?,
    val style: String,
    val isQuote: Boolean,
    val createdAt: Long
)

/**
 * One turn of a book's Ask-AI conversation.
 *
 * Chat is per-book — switching books starts a different conversation, the
 * same way HighlightEntity rows never leak across books — so every row is
 * looked up and cleared by [bookId], never globally.
 *
 * Deliberately no [SearchResult] sources here: they are what the RAG lookup
 * found at the moment the question was answered, over an index that keeps
 * changing as more of the book gets embedded — replaying them later would be
 * citations for a search that no longer reflects the book's real index. The
 * *answer* is worth keeping; the exact passages behind it are not.
 */
@Entity(
    tableName = "ChatMessageEntity",
    indices = [Index("bookId")]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Int,
    /** "user" or "assistant" — a plain string, not an enum, so Room needs no converter for it. */
    val role: String,
    val text: String,
    /** Only meaningful for an assistant row: whether the model actually answered. */
    val answered: Boolean,
    val createdAt: Long
) {
    companion object {
        const val ROLE_USER = "user"
        const val ROLE_ASSISTANT = "assistant"
    }
}
