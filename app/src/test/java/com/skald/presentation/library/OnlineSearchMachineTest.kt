package com.skald.presentation.library

import com.skald.domain.model.source.OnlineBook
import com.skald.presentation.online.OnlineSearchEffect
import com.skald.presentation.online.OnlineSearchEvent
import com.skald.presentation.online.OnlineSearchMachine
import com.skald.presentation.online.OnlineSearchPhase
import com.skald.presentation.online.OnlineSearchState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSearchMachineTest {
    private fun hit() = OnlineBook("rr", "2", "t", "a", null, "u")
    private val scope = listOf("royalroad", "scribble")
    private fun typed(q: String, enabled: Boolean = true, scope: List<String> = this.scope) =
        OnlineSearchEvent.QueryChanged(q, enabled, false, scope)

    @Test
    fun `a query with online on starts a sweep over the scope`() {
        val t = OnlineSearchMachine.reduce(OnlineSearchState(), typed("  fool "))
        assertEquals(OnlineSearchPhase.Searching(2), t.state.phase)
        assertEquals("fool", t.state.query)
        assertEquals(listOf(OnlineSearchEffect.Search("fool", scope)), t.effects)
    }

    @Test
    fun `online off, blank query or no catalogs is off and cancels`() {
        listOf(typed("fool", enabled = false), typed("  "), typed("fool", scope = emptyList())).forEach { e ->
            val t = OnlineSearchMachine.reduce(OnlineSearchState(), e)
            assertEquals(OnlineSearchPhase.Off, t.state.phase)
            assertEquals(listOf(OnlineSearchEffect.Cancel), t.effects)
        }
    }

    @Test
    fun `the same query again does nothing`() {
        val searching = OnlineSearchMachine.reduce(OnlineSearchState(), typed("fool")).state
        val t = OnlineSearchMachine.reduce(searching, typed("fool"))
        assertEquals(searching, t.state)
        assertTrue(t.effects.isEmpty())
    }

    @Test
    fun `answers land as results or empty`() {
        val searching = OnlineSearchMachine.reduce(OnlineSearchState(), typed("fool")).state
        val hit = OnlineBook("rr", "1", "Lord of the Mysteries", "Cuttlefish", null, "https://x")
        val results = OnlineSearchMachine.reduce(searching, OnlineSearchEvent.Answered("fool", listOf(hit))).state
        assertEquals(OnlineSearchPhase.Results(listOf(hit), 2), results.phase)
        assertEquals(listOf(hit), results.results)
        val empty = OnlineSearchMachine.reduce(searching, OnlineSearchEvent.Answered("fool", emptyList())).state
        assertEquals(OnlineSearchPhase.Empty(2), empty.phase)
        assertTrue(empty.empty)
    }

    @Test
    fun `a stale answer for an older query is dropped`() {
        val searching = OnlineSearchMachine.reduce(OnlineSearchState(), typed("fools")).state
        val t = OnlineSearchMachine.reduce(searching, OnlineSearchEvent.Answered("fool", listOf(hit())))
        assertEquals(searching, t.state)
    }
}
