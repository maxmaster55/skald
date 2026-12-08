package com.skald.presentation.book_info

import com.skald.data.metadata.BookCandidate
import com.skald.data.metadata.MetadataSource
import com.skald.presentation.book_info.CandidateSearch.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CandidateSearchTest {

    private fun candidate(id: String) = BookCandidate(
        source = MetadataSource.OPEN_LIBRARY,
        sourceId = id,
        title = "Title $id",
        authors = listOf("Author"),
        firstPublishYear = null,
        coverUrl = "https://covers.example/$id.jpg",
        sourceUrl = "https://example/$id"
    )

    private val a = candidate("a")
    private val b = candidate("b")

    @Test
    fun `search finds candidates or nothing`() {
        val searching = CandidateSearch.Idle.on(Event.Start)
        assertEquals(CandidateSearch.Searching, searching)
        assertEquals(CandidateSearch.Results(listOf(a)), searching!!.on(Event.Found(listOf(a))))
        assertEquals(CandidateSearch.NoResults, searching.on(Event.Found(emptyList())))
    }

    @Test
    fun `failed pick keeps the list and is not reported as no results`() {
        val applying = CandidateSearch.Results(listOf(a, b)).on(Event.Pick(a))
        assertEquals(CandidateSearch.Applying(listOf(a, b), a), applying)
        val failed = applying!!.on(Event.PickFailed)
        assertEquals(CandidateSearch.ApplyFailed(listOf(a, b)), failed)
        assertEquals(CandidateSearch.Applying(listOf(a, b), b), failed!!.on(Event.Pick(b)))
    }

    @Test
    fun `second pick while one is applying is rejected`() {
        assertNull(CandidateSearch.Applying(listOf(a, b), a).on(Event.Pick(b)))
    }

    @Test
    fun `pick of a candidate not in the list is rejected`() {
        assertNull(CandidateSearch.Results(listOf(a)).on(Event.Pick(b)))
    }

    @Test
    fun `stale results after reset are rejected`() {
        val reset = CandidateSearch.Searching.on(Event.Reset)
        assertEquals(CandidateSearch.Idle, reset)
        assertNull(reset!!.on(Event.Found(listOf(a))))
    }

    @Test
    fun `search cannot restart while searching or applying`() {
        assertNull(CandidateSearch.Searching.on(Event.Start))
        assertNull(CandidateSearch.Applying(listOf(a), a).on(Event.Start))
        assertEquals(CandidateSearch.Searching, CandidateSearch.NoResults.on(Event.Start))
    }

    @Test
    fun `pick failure outside applying is rejected`() {
        assertNull(CandidateSearch.Idle.on(Event.PickFailed))
        assertNull(CandidateSearch.Results(listOf(a)).on(Event.PickFailed))
        assertNull(CandidateSearch.Searching.on(Event.Pick(a)))
    }

    @Test
    fun `failed search is distinct from no results and can be retried`() {
        val cause = java.io.IOException("offline")
        val failed = CandidateSearch.Searching.on(Event.Failed(cause))
        assertEquals(CandidateSearch.SearchFailed(cause), failed)
        assertEquals(null, failed?.on(Event.Pick(candidate("a"))))
        assertEquals(CandidateSearch.Searching, failed?.on(Event.Start))
    }

    @Test
    fun `failure outside a search is rejected`() {
        assertEquals(null, CandidateSearch.Idle.on(Event.Failed(RuntimeException())))
    }
}
