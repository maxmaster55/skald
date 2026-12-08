/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import com.skald.presentation.book_info.BookInfoLoadEvent.BookLoaded
import com.skald.presentation.book_info.BookInfoLoadEvent.FileResolved
import com.skald.presentation.book_info.BookInfoLoadEvent.PathChanged
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookInfoMachineTest {

    private val loading = BookInfoLoad()
    private val content = BookInfoLoad(BookInfoPhase.Content, FileStatus.Resolved(null))

    @Test
    fun `found book shows content and resolves its file`() {
        val t = BookInfoMachine.reduce(loading, BookLoaded(found = true))
        assertEquals(BookInfoLoad(BookInfoPhase.Content, FileStatus.Resolving), t.state)
        assertEquals(listOf(BookInfoLoadEffect.ResolveFile), t.effects)
    }

    @Test
    fun `missing book navigates back without changing state`() {
        val t = BookInfoMachine.reduce(loading, BookLoaded(found = false))
        assertEquals(loading, t.state)
        assertEquals(listOf(BookInfoLoadEffect.NavigateBack), t.effects)
    }

    @Test
    fun `file resolution lands only on a page with content`() {
        val resolving = BookInfoLoad(BookInfoPhase.Content, FileStatus.Resolving)
        assertEquals(content, BookInfoMachine.reduce(resolving, FileResolved(null)).state)
        assertEquals(loading, BookInfoMachine.reduce(loading, FileResolved(null)).state)
    }

    @Test
    fun `path change re-resolves the file only with content`() {
        val t = BookInfoMachine.reduce(content, PathChanged)
        assertEquals(FileStatus.Resolving, t.state.file)
        assertEquals(listOf(BookInfoLoadEffect.ResolveFile), t.effects)
        assertTrue(BookInfoMachine.reduce(loading, PathChanged).effects.isEmpty())
    }

    @Test
    fun `candidate search runs searching to found or not found`() {
        val s = CandidateSearchMachine.reduce(CandidateSearch.Idle, CandidateEvent.Start)
        assertEquals(CandidateSearch.Searching, s)
        assertTrue(s.isBusy)
        assertEquals(CandidateSearch.NotFound, CandidateSearchMachine.reduce(s, CandidateEvent.Results(emptyList())))
        assertTrue(CandidateSearch.NotFound.hasFailed)
    }

    @Test
    fun `late results after dismiss are dropped`() {
        assertEquals(
            CandidateSearch.Idle,
            CandidateSearchMachine.reduce(CandidateSearch.Idle, CandidateEvent.Results(emptyList()))
        )
    }

    @Test
    fun `apply keeps candidates, fails back to the list, succeeds to idle`() {
        val found = CandidateSearch.Found(emptyList())
        val applying = CandidateSearchMachine.reduce(found, CandidateEvent.Apply)
        assertEquals(CandidateSearch.Applying(emptyList()), applying)
        val failed = CandidateSearchMachine.reduce(applying, CandidateEvent.ApplyFailed)
        assertEquals(CandidateSearch.ApplyFailed(emptyList()), failed)
        assertTrue(failed.hasFailed && !failed.isBusy)
        assertEquals(CandidateSearch.Applying(emptyList()), CandidateSearchMachine.reduce(failed, CandidateEvent.Apply))
        assertEquals(CandidateSearch.Idle, CandidateSearchMachine.reduce(applying, CandidateEvent.ApplySucceeded))
    }

    @Test
    fun `apply without candidates is ignored`() {
        listOf(CandidateSearch.Idle, CandidateSearch.Searching, CandidateSearch.NotFound).forEach {
            assertEquals(it, CandidateSearchMachine.reduce(it, CandidateEvent.Apply))
        }
    }

    @Test
    fun `invariant - idle is neither busy nor failed`() {
        assertFalse(CandidateSearch.Idle.isBusy || CandidateSearch.Idle.hasFailed)
        assertEquals(CandidateSearch.Idle, CandidateSearchMachine.reduce(CandidateSearch.Searching, CandidateEvent.Dismiss))
    }
}
