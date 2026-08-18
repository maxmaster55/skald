/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.analysis

import androidx.compose.runtime.Immutable

/**
 * Characters, places, events and organisations all land in one table.
 *
 * They differ only by [EntityType]: every one of them has a name, aliases, a
 * description and a set of mentions, and the search UI treats them identically
 * apart from the filter chip. One table means the later extraction stages add
 * rows rather than schemas, and a query like "who keeps helping the protagonist"
 * can rank people and places against each other without a union.
 */
enum class EntityType { CHARACTER, LOCATION, EVENT, ORGANIZATION, OTHER }

@Immutable
data class NovelEntity(
    val id: Long = 0,
    val bookId: Int,
    val type: EntityType,
    val name: String,
    val aliases: List<String> = emptyList(),
    val description: String? = null,
    /** male/female/unknown for characters, reused from the narration analysis. */
    val gender: String? = null,
    val mentionCount: Int = 0,
    val firstChapterIndex: Int = -1,
    val lastChapterIndex: Int = -1,
    /** How this row was produced: HEURISTIC or MODEL. */
    val source: String = "HEURISTIC"
)

/** One appearance of an entity at a known place in the novel. */
@Immutable
data class EntityMention(
    val id: Long = 0,
    val bookId: Int,
    val entityId: Long,
    val chapterId: Long,
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int
)

/**
 * A link between two entities, with the chapter where it is most visible.
 *
 * Derived from co-occurrence inside a chunk — two names in the same passage,
 * repeatedly — which is deterministic, costs no model call, and is good enough
 * to answer "who does the protagonist spend time with". An LLM pass can later
 * overwrite [kind] with something more specific than CO_OCCURRENCE.
 */
@Immutable
data class EntityRelationship(
    val id: Long = 0,
    val bookId: Int,
    val sourceEntityId: Long,
    val targetEntityId: Long,
    val sourceName: String = "",
    val targetName: String = "",
    val kind: String = "CO_OCCURRENCE",
    val weight: Int = 1,
    val evidenceChunkId: Long? = null
)
