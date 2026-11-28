/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.search

import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.local.dto.ChapterEntity
import com.skald.data.local.dto.ChunkEntity
import com.skald.data.local.dto.EntityMentionEntity
import com.skald.data.local.room.BookDatabase
import com.skald.domain.analysis.Vectors
import com.skald.domain.model.analysis.EntityType
import com.skald.domain.model.analysis.SearchFilter
import com.skald.domain.model.analysis.SearchResult
import com.skald.domain.model.analysis.SearchResultType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Hybrid search over one novel: meaning and words, fused.
 *
 * Neither half is sufficient alone, which is why both run on every query.
 * Embeddings answer "which chapters contain arguments between the main
 * characters" — a question with no keyword in common with the passage that
 * answers it — but they are hopeless at a proper noun the model never saw and
 * will happily rank a chunk about a cathedral above one that literally says
 * "Ashford". Keyword matching is the reverse. Fusing them by rank rather than by
 * score means the two never have to be calibrated against each other, which is
 * the usual way hybrid search goes wrong.
 *
 * Memory is bounded deliberately: vectors are read a page at a time and only the
 * running top-k is kept, so search cost does not grow with the size of the book
 * being searched.
 */
@Singleton
class NovelSearchEngine @Inject constructor(
    private val database: BookDatabase,
    private val embeddings: EmbeddingEngineProvider
) {

    suspend fun search(
        bookId: Int,
        query: String,
        filter: SearchFilter = SearchFilter.ALL,
        limit: Int = 40
    ): List<SearchResult> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        val chapters = database.analysisDao.getChapters(bookId)
        val chapterTitles = chapters.associate { it.index to it.title }

        val passages = rankedChunks(bookId, trimmed, limit * 2)

        val results = mutableListOf<SearchResult>()

        if (filter == SearchFilter.ALL || filter == SearchFilter.PASSAGES) {
            results += passages.map { it.toResult(bookId, chapterTitles) }
        }

        if (filter == SearchFilter.ALL || filter == SearchFilter.CHAPTERS) {
            results += chapterResults(bookId, trimmed, passages, limit, chapters)
        }

        // Null means "every type" under ALL, and "no entities at all" under the
        // chapter/passage/quote filters — which is why the guard below tests the
        // filter as well as this value.
        val entityFilter = when (filter) {
            SearchFilter.CHARACTERS -> EntityType.CHARACTER
            SearchFilter.LOCATIONS -> EntityType.LOCATION
            SearchFilter.EVENTS -> EntityType.EVENT
            else -> null
        }
        if (filter == SearchFilter.ALL || entityFilter != null) {
            results += entityResults(bookId, trimmed, passages, entityFilter, chapterTitles)
        }

        if (filter == SearchFilter.ALL || filter == SearchFilter.QUOTES) {
            results += quoteResults(bookId, trimmed, chapterTitles)
        }

        results.sortedByDescending { it.score }.take(limit)
    }

    /* ---------------- passages ---------------- */

    /** A chunk with its fused score and where each half of the search found it. */
    data class ScoredChunk(
        val chunk: ChunkEntity,
        val score: Float,
        val semantic: Boolean
    )

    /**
     * The core retrieval, shared by the search UI and by RAG so that an answer is
     * always grounded in the same passages the user could have found themselves.
     */
    suspend fun rankedChunks(bookId: Int, query: String, limit: Int): List<ScoredChunk> {
        val terms = tokenise(query)

        // Independent halves of the fusion — one walks the term index, the
        // other embeds the query and scans vectors — so running them back to
        // back just added their latencies. The embedding half is much the
        // slower of the two, and now the keyword half rides along inside it.
        val (keyword, semantic) = coroutineScope {
            val keywordAsync = async { keywordRanking(bookId, terms) }
            val semanticAsync = async { semanticRanking(bookId, query, limit * 2) }
            keywordAsync.await() to semanticAsync.await()
        }

        // Reciprocal rank fusion. Working in ranks rather than raw scores means a
        // cosine of 0.42 and a term-frequency of 7 never have to be made
        // comparable — only their positions matter.
        val fused = HashMap<Long, Float>()
        val chunkById = HashMap<Long, ChunkEntity>()
        val fromSemantic = HashSet<Long>()

        keyword.forEachIndexed { rank, scored ->
            chunkById[scored.chunk.id] = scored.chunk
            fused[scored.chunk.id] = (fused[scored.chunk.id] ?: 0f) + rrf(rank)
        }
        semantic.forEachIndexed { rank, scored ->
            chunkById[scored.chunk.id] = scored.chunk
            fused[scored.chunk.id] = (fused[scored.chunk.id] ?: 0f) + rrf(rank)
            fromSemantic.add(scored.chunk.id)
        }

        return fused.entries
            .sortedByDescending { it.value }
            .take(limit)
            .mapNotNull { (id, score) ->
                val chunk = chunkById[id] ?: return@mapNotNull null
                ScoredChunk(
                    chunk = chunk,
                    score = score,
                    // Flagged when only the vector half found it: that is a hit
                    // the user could not have got by typing the words.
                    semantic = id in fromSemantic && keyword.none { it.chunk.id == id }
                )
            }
    }

    /** Rank-fusion constant. 60 is the value the original RRF paper settled on. */
    private fun rrf(rank: Int): Float = 1f / (60f + rank + 1f)

    private suspend fun keywordRanking(bookId: Int, terms: List<String>): List<ScoredChunk> {
        if (terms.isEmpty()) return emptyList()

        val candidates = LinkedHashMap<Long, ChunkEntity>()
        val documentFrequency = HashMap<String, Int>()

        terms.forEach { term ->
            val matches = database.chunkDao.findChunksMatching(bookId, term)
            documentFrequency[term] = matches.size
            matches.forEach { candidates[it.id] = it }
        }
        if (candidates.isEmpty()) return emptyList()

        val corpusSize = database.chunkDao.countChunks(bookId).coerceAtLeast(1)

        return candidates.values
            .map { chunk ->
                val lower = chunk.text.lowercase()
                var score = 0f
                terms.forEach { term ->
                    val occurrences = lower.occurrencesOf(term)
                    if (occurrences == 0) return@forEach
                    // Rare terms carry the query; "the" carries nothing. Saturating
                    // term frequency stops one repetitive passage dominating.
                    val rarity = corpusSize.toFloat() / (1 + (documentFrequency[term] ?: 1))
                    score += kotlin.math.ln(1f + rarity) * (occurrences / (occurrences + 1.2f))
                }
                // A passage matching every word of the query beats one matching
                // half of it twice as often.
                val coverage = terms.count { lower.contains(it) }.toFloat() / terms.size
                ScoredChunk(chunk, score * (0.5f + coverage), semantic = false)
            }
            .filter { it.score > 0f }
            .sortedByDescending { it.score }
    }

    private suspend fun semanticRanking(
        bookId: Int,
        query: String,
        limit: Int
    ): List<ScoredChunk> {
        val engine = embeddings.engine()
        if (!engine.isReady()) return emptyList()

        val stored = database.chunkDao.countEmbeddings(bookId, engine.id)
        if (stored == 0) return emptyList()

        // Engines throw instead of returning a zero vector now. A failed query
        // embed (or an engine released mid-search by a model switch) degrades to
        // keyword-only results rather than failing the whole search.
        val queryVector = try {
            queryEmbedding(engine, query)
        } catch (failure: com.skald.data.embeddings.EmbeddingFailedException) {
            return emptyList()
        }
        val selector = TopKSelector(limit)

        var afterChunkId = 0L
        while (true) {
            coroutineContext.ensureActive()
            val page = database.chunkDao.getEmbeddingPage(bookId, engine.id, PAGE_SIZE, afterChunkId)
            if (page.isEmpty()) break

            page.forEach { row ->
                selector.add(row.chunkId, Vectors.fromBytes(row.vector), queryVector)
            }
            afterChunkId = page.last().chunkId
        }

        val ordered = selector.result().filter { it.second > MIN_SIMILARITY }
        if (ordered.isEmpty()) return emptyList()

        val chunks = database.chunkDao.getChunksByIds(ordered.map { it.first }).associateBy { it.id }
        return ordered.mapNotNull { (id, similarity) ->
            chunks[id]?.let { ScoredChunk(it, similarity, semantic = true) }
        }
    }

    /**
     * One-entry memo for the query vector, keyed by engine id.
     *
     * The search screen re-runs the whole search when only the *filter* changes,
     * and each of those runs used to re-encode an identical question — a full
     * model inference for nothing. Keyed by engine id so a model swap can never
     * score a book against another model's vector.
     */
    @Volatile
    private var cachedQueryKey: Pair<String, String>? = null
    @Volatile
    private var cachedQueryVector: FloatArray? = null

    private suspend fun queryEmbedding(
        engine: com.skald.domain.analysis.EmbeddingEngine,
        query: String
    ): FloatArray {
        val cached = cachedQueryKey
        val vector = cachedQueryVector
        if (cached != null && vector != null && cached.first == engine.id && cached.second == query) {
            return vector
        }
        return engine.embedQuery(query).also {
            cachedQueryKey = engine.id to query
            cachedQueryVector = it
        }
    }

    /* ---------------- chapters, entities, quotes ---------------- */

    /**
     * A chapter is as relevant as its best passage.
     *
     * This is what makes searching "church" return the chapters *about* a church
     * rather than only the ones with the word in the title — the title is one
     * more signal, not the only one.
     */
    private suspend fun chapterResults(
        bookId: Int,
        query: String,
        passages: List<ScoredChunk>,
        limit: Int,
        chapters: List<ChapterEntity>
    ): List<SearchResult> {
        val bestByChapter = passages.groupBy { it.chunk.chapterIndex }

        return chapters.mapNotNull { chapter ->
            val best = bestByChapter[chapter.index]?.maxByOrNull { it.score }
            val titleMatch = chapter.title.contains(query, ignoreCase = true)
            if (best == null && !titleMatch) return@mapNotNull null

            SearchResult(
                type = SearchResultType.CHAPTER,
                title = chapter.title.ifBlank { "Chapter ${chapter.index + 1}" },
                snippet = best?.chunk?.text?.snippet(query) ?: "",
                chapterIndex = chapter.index,
                chapterTitle = chapter.title,
                readerIndex = chapter.readerIndex,
                startOffset = chapter.startOffset,
                endOffset = chapter.endOffset,
                score = (best?.score ?: 0f) + if (titleMatch) TITLE_MATCH_BONUS else 0f,
                semantic = best?.semantic == true
            )
        }.sortedByDescending { it.score }.take(limit)
    }

    /**
     * Entities are ranked by name match *and* by whether they appear in the
     * passages the query just pulled up — which is how "the woman who keeps
     * helping the protagonist" can return a character whose name was never typed.
     */
    private suspend fun entityResults(
        bookId: Int,
        query: String,
        passages: List<ScoredChunk>,
        type: EntityType?,
        chapterTitles: Map<Int, String>
    ): List<SearchResult> {
        val entities = if (type == null) database.novelEntityDao.getEntities(bookId)
        else database.novelEntityDao.getEntitiesOfType(bookId, type.name)
        if (entities.isEmpty()) return emptyList()

        val topChunkIds = passages.take(20).map { it.chunk.id }
        val topChunkIdSet = topChunkIds.toHashSet()
        val readerIndexByChunk = passages.associate { it.chunk.id to it.chunk.readerIndex }

        // Every mention row for the book, once. This used to be one query per
        // result row (`getMentions` inside the map below) plus one for the top
        // chunks — an entity-heavy query could easily run twenty round trips
        // where one does the work.
        val mentions = database.novelEntityDao.getMentionsForBook(bookId)
        // One mention per entity, taken from the top passages, so the reader
        // index and the offsets below describe the same place in the book.
        // Mixing the first-ever mention's offsets with another chunk's reader
        // index sent the reader to a spot that was neither.
        val firstResultMentionByEntity = HashMap<Long, EntityMentionEntity>()
        mentions.forEach { mention ->
            if (mention.chunkId in topChunkIdSet) {
                firstResultMentionByEntity.merge(mention.entityId, mention) { kept, next ->
                    if (next.id < kept.id) next else kept
                }
            }
        }
        val appearancesInResults = mentions
            .filter { it.chunkId in topChunkIdSet }
            .groupingBy { it.entityId }
            .eachCount()

        return entities.mapNotNull { entity ->
            val nameMatch = entity.name.isNotBlank() &&
                (containsWord(entity.name, query) || containsWord(query, entity.name))
            val inResults = appearancesInResults[entity.id] ?: 0
            if (!nameMatch && inResults == 0) return@mapNotNull null

            val resultType = when (entity.type) {
                EntityType.LOCATION.name -> SearchResultType.LOCATION
                EntityType.EVENT.name -> SearchResultType.EVENT
                else -> SearchResultType.CHARACTER
            }
            val resultMention = firstResultMentionByEntity[entity.id]

            SearchResult(
                type = resultType,
                title = entity.name,
                snippet = entity.description
                    ?: "${entity.mentionCount} mentions" +
                    if (entity.firstChapterIndex >= 0) {
                        ", first in chapter ${entity.firstChapterIndex + 1}"
                    } else "",
                chapterIndex = entity.firstChapterIndex,
                chapterTitle = chapterTitles[entity.firstChapterIndex].orEmpty(),
                readerIndex = resultMention?.let { readerIndexByChunk[it.chunkId] } ?: -1,
                // Offsets are only meaningful with the reader index they were
                // recorded against, so both are absent together.
                startOffset = resultMention?.startOffset ?: -1,
                endOffset = resultMention?.endOffset ?: -1,
                characters = listOf(entity.name),
                score = (if (nameMatch) NAME_MATCH_SCORE else 0f) +
                    inResults.coerceAtMost(MAX_COUNTED_APPEARANCES) * APPEARANCE_SCORE,
                entityId = entity.id
            )
        }.sortedByDescending { it.score }.take(20)
    }

    private suspend fun quoteResults(
        bookId: Int,
        query: String,
        chapterTitles: Map<Int, String>
    ): List<SearchResult> =
        database.highlightDao.searchQuotes(bookId, query).map { quote ->
            SearchResult(
                type = SearchResultType.QUOTE,
                title = quote.note ?: quote.selectedText.take(60),
                snippet = quote.selectedText,
                chapterIndex = quote.chapterIndex,
                chapterTitle = chapterTitles[quote.chapterIndex].orEmpty(),
                readerIndex = quote.readerIndex,
                startOffset = quote.startOffset,
                endOffset = quote.endOffset,
                score = QUOTE_SCORE
            )
        }

    /* ---------------- helpers ---------------- */

    private fun ScoredChunk.toResult(bookId: Int, chapterTitles: Map<Int, String>) = SearchResult(
        type = SearchResultType.PASSAGE,
        title = chapterTitles[chunk.chapterIndex]?.ifBlank { null }
            ?: "Chapter ${chunk.chapterIndex + 1}",
        snippet = chunk.text,
        chapterIndex = chunk.chapterIndex,
        chapterTitle = chapterTitles[chunk.chapterIndex].orEmpty(),
        readerIndex = chunk.readerIndex,
        startOffset = chunk.startOffset,
        endOffset = chunk.endOffset,
        score = score,
        semantic = semantic,
        chunkId = chunk.id
    )

    /**
     * Whole-word, case-insensitive containment. Plain `contains` matched a name
     * like "Al" inside "final" and "Ed" inside "needed".
     */
    private fun containsWord(haystack: String, needle: String): Boolean {
        val pattern = "(?<![\\p{L}\\p{N}])" + Regex.escape(needle.trim()) + "(?![\\p{L}\\p{N}])"
        return Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(haystack)
    }

    private fun tokenise(query: String): List<String> = query.lowercase()
        .split(SPLIT)
        .filter { it.length > 2 && it !in STOPWORDS }
        .distinct()

    private fun String.occurrencesOf(term: String): Int {
        var count = 0
        var index = indexOf(term)
        while (index >= 0) {
            count++
            index = indexOf(term, index + term.length)
        }
        return count
    }

    /** A window around the first match, so the row shows why it matched. */
    private fun String.snippet(query: String, width: Int = 240): String {
        val at = indexOf(query, ignoreCase = true).takeIf { it >= 0 } ?: 0
        val start = (at - width / 3).coerceAtLeast(0)
        val end = (start + width).coerceAtMost(length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < length) "…" else ""
        return prefix + substring(start, end).trim() + suffix
    }

    private companion object {
        const val PAGE_SIZE = 256
        const val MIN_SIMILARITY = 0.15f
        const val TITLE_MATCH_BONUS = 0.05f

        // Passage scores are reciprocal-rank-fusion sums, at most about 2/61
        // (0.033). Entity scores live on that same scale: a name match ranks
        // near the top passages instead of above every one of them, and
        // appearances in the results are a tie-breaker, not a second tier.
        const val NAME_MATCH_SCORE = 0.03f
        const val APPEARANCE_SCORE = 0.0005f
        const val MAX_COUNTED_APPEARANCES = 20
        const val QUOTE_SCORE = 0.04f

        val SPLIT = Regex("[^\\p{L}\\p{N}]+")

        /** Question words included: "what happened when" should not drive retrieval. */
        val STOPWORDS = setOf(
            "the", "and", "for", "that", "this", "with", "from", "was", "were", "are",
            "his", "her", "she", "him", "they", "them", "their", "you", "your", "has",
            "had", "have", "been", "who", "what", "when", "where", "which", "does",
            "did", "how", "why", "there", "here", "into", "out", "about", "any"
        )
    }
}
