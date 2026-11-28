/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.character

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.images.CharacterImageSearch
import com.skald.data.images.ImageCandidate
import com.skald.data.local.room.BookDatabase
import com.skald.data.tts.playback.NarrationController
import com.skald.domain.model.analysis.ImageStatus
import com.skald.domain.model.library.Book
import com.skald.domain.use_case.book.GetBookUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class CharacterState(
    val book: Book = Book.default,
    val name: String = "",
    val gender: String? = null,
    val mentionCount: Int = 0,
    val firstChapterIndex: Int = -1,
    val importance: String = "UNKNOWN",

    val imageUrl: String? = null,
    val sourceUrl: String? = null,
    val sourceName: String? = null,
    val imageStatus: ImageStatus = ImageStatus.PENDING,
    val userSelected: Boolean = false,

    /** The narration voice assigned to this character, when one is. */
    val voiceName: String? = null,

    val candidates: List<ImageCandidate> = emptyList(),
    val searching: Boolean = false
)

/**
 * The character page.
 *
 * Reads the stored row rather than searching on open — discovery is the
 * pipeline's job and happens in the background. The only network call this
 * screen makes is one the user asked for by tapping "Replace image".
 */
@HiltViewModel
class CharacterModel @Inject constructor(
    private val database: BookDatabase,
    private val getBookUseCase: GetBookUseCase,
    private val imageSearch: CharacterImageSearch,
    private val aniList: com.skald.data.metadata.AniListClient,
    private val narration: NarrationController
) : ViewModel() {

    private val _state = MutableStateFlow(CharacterState())
    val state = _state.asStateFlow()

    private var entityId: Long = -1

    private var initJob: kotlinx.coroutines.Job? = null

    fun init(bookId: Int, entityId: Long) {
        this.entityId = entityId
        // Re-analysis replaces entity ids, so this can be called with an id that
        // no longer exists. Start from an empty state (and drop any load still in
        // flight for the previous id) so the last character never lingers on
        // screen under the new one; a missing row then simply leaves it blank.
        initJob?.cancel()
        _state.value = CharacterState()
        initJob = viewModelScope.launch(Dispatchers.Default) {
            val book = getBookUseCase(bookId) ?: return@launch
            val entity = database.novelEntityDao.getEntity(entityId) ?: return@launch
            val voice = narration.cast.value.firstOrNull { it.name == entity.name }

            _state.update {
                it.copy(
                    book = book,
                    name = entity.name,
                    gender = entity.gender,
                    mentionCount = entity.mentionCount,
                    firstChapterIndex = entity.firstChapterIndex,
                    importance = entity.importance,
                    imageUrl = entity.imageUrl,
                    sourceUrl = entity.imageSourceUrl,
                    sourceName = entity.imageSourceName,
                    imageStatus = runCatching { ImageStatus.valueOf(entity.imageStatus) }
                        .getOrDefault(ImageStatus.PENDING),
                    userSelected = entity.imageUserSelected,
                    voiceName = voice?.displayVoiceName
                )
            }
        }
    }

    /** Look for alternatives so the user can pick a different picture. */
    fun findAlternatives() {
        val current = _state.value
        if (current.name.isBlank()) return

        _state.update { it.copy(searching = true) }
        viewModelScope.launch(Dispatchers.Default) {
            val query = imageSearch.buildQuery(
                current.name,
                current.book.title,
                current.book.author.getAsString().orEmpty()
            )
            // AniList first. Wikipedia has articles about these novels but rarely
            // a picture of a given character, whereas AniList catalogues the cast
            // with a portrait each — which is the whole question being asked here.
            val fromAniList = aniList.searchMedia(current.book.title).getOrNull()
                ?.let { media -> aniList.characters(media.id).getOrNull() }
                ?.filter { it.imageLarge != null || it.imageMedium != null }
                ?.map { character ->
                    ImageCandidate(
                        title = character.fullName,
                        imageUrl = character.imageLarge ?: character.imageMedium.orEmpty(),
                        thumbnailUrl = character.imageMedium,
                        sourceUrl = character.siteUrl,
                        sourceName = ANILIST,
                        width = 0,
                        height = 0,
                        rank = 0
                    )
                }
                .orEmpty()
                // The cast comes back whole, so the one being asked about has to
                // be picked out of it by name — including the native name, since
                // a translation may use either.
                .sortedBy { candidate ->
                    when {
                        candidate.title.equals(current.name, ignoreCase = true) -> 0
                        candidate.title.contains(current.name, ignoreCase = true) -> 1
                        else -> 2
                    }
                }

            val fromWiki = imageSearch.search(query)
                .getOrNull()
                ?.let { imageSearch.rank(it, current.name, current.book.title) }
                .orEmpty()

            _state.update {
                it.copy(candidates = fromAniList + fromWiki, searching = false)
            }
        }
    }

    /** A picture the user chose is never overwritten by a later search. */
    fun choose(candidate: ImageCandidate) = viewModelScope.launch(Dispatchers.Default) {
        database.novelEntityDao.setImage(
            id = entityId,
            imageUrl = candidate.imageUrl,
            sourceUrl = candidate.sourceUrl,
            sourceName = candidate.sourceName,
            thumbnailUrl = candidate.thumbnailUrl,
            searchedAt = System.currentTimeMillis(),
            status = ImageStatus.FOUND.name,
            userSelected = true
        )
        init(_state.value.book.id, entityId)
        _state.update { it.copy(candidates = emptyList()) }
    }

    /**
     * Removing marks the character as deliberately pictureless (NONE, user
     * selected) rather than PENDING, so the next background run does not
     * helpfully put back the picture the user just deleted.
     */
    fun removeImage() = viewModelScope.launch(Dispatchers.Default) {
        database.novelEntityDao.setImage(
            id = entityId,
            imageUrl = null,
            sourceUrl = null,
            sourceName = null,
            thumbnailUrl = null,
            searchedAt = System.currentTimeMillis(),
            status = ImageStatus.NONE.name,
            userSelected = true
        )
        init(_state.value.book.id, entityId)
    }

    private companion object {
        const val ANILIST = "AniList"
    }
}
