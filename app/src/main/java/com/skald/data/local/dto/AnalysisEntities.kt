/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.dto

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
    val source: String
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
