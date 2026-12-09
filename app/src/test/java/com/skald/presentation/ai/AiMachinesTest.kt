/*
 * Skald — reducers behind the Ask, Character, Model browser and Hardware ranking screens.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.ai

import com.skald.presentation.character.ImageSearch
import com.skald.presentation.character.ImageSearchEvent
import com.skald.presentation.character.ImageSearchMachine
import com.skald.presentation.chat.AskEffect
import com.skald.presentation.chat.AskEvent
import com.skald.presentation.chat.AskMachine
import com.skald.presentation.chat.AskScreen
import com.skald.presentation.chat.AskTurn
import com.skald.presentation.chat.askScreen
import com.skald.presentation.hardware_ranking.RankingMachine
import com.skald.presentation.hardware_ranking.RankingScreen
import com.skald.presentation.hardware_ranking.Sweep
import com.skald.presentation.hardware_ranking.SweepEffect
import com.skald.presentation.hardware_ranking.SweepEvent
import com.skald.presentation.hardware_ranking.rankingScreen
import com.skald.presentation.model_browser.FilesEvent
import com.skald.presentation.model_browser.ModelBrowserMachine
import com.skald.presentation.model_browser.RepoFiles
import com.skald.presentation.model_browser.RepoSearch
import com.skald.presentation.model_browser.SearchEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class AiMachinesTest {

    // Ask

    @Test
    fun `a question is claimed once`() {
        val first = AskMachine.reduce(AskTurn.Idle, AskEvent.Send("Who is the Fool?"))
        assertEquals(AskTurn.Thinking("Who is the Fool?"), first.state)
        assertEquals(listOf(AskEffect.Ask("Who is the Fool?")), first.effects)

        val second = AskMachine.reduce(first.state, AskEvent.Send("again"))
        assertEquals(first.state, second.state)
        assertEquals(emptyList<AskEffect>(), second.effects)
    }

    @Test
    fun `a failed answer keeps the question for try again`() {
        val failed = AskMachine.reduce(AskTurn.Thinking("q"), AskEvent.Failed("oom")).state
        assertEquals(AskTurn.Failed("q", "oom"), failed)
        val retry = AskMachine.reduce(failed, AskEvent.Retry)
        assertEquals(AskTurn.Thinking("q"), retry.state)
        assertEquals(listOf(AskEffect.Ask("q")), retry.effects)
    }

    @Test
    fun `retry with nothing failed does nothing`() {
        val t = AskMachine.reduce(AskTurn.Idle, AskEvent.Retry)
        assertEquals(AskTurn.Idle, t.state)
        assertEquals(emptyList<AskEffect>(), t.effects)
    }

    @Test
    fun `abandon ends any turn`() {
        assertEquals(AskTurn.Idle, AskMachine.reduce(AskTurn.Thinking("q"), AskEvent.Abandon).state)
        assertEquals(AskTurn.Idle, AskMachine.reduce(AskTurn.Failed("q", "x"), AskEvent.Abandon).state)
    }

    @Test
    fun `ask screen follows the turn`() {
        assertEquals(AskScreen.Empty, askScreen(AskTurn.Idle, 0))
        assertEquals(AskScreen.Content, askScreen(AskTurn.Idle, 3))
        assertEquals(AskScreen.Thinking, askScreen(AskTurn.Thinking("q"), 3))
        assertEquals(AskScreen.Error("oom"), askScreen(AskTurn.Failed("q", "oom"), 3))
    }

    // Character image search

    @Test
    fun `image search ends found or empty`() {
        val searching = ImageSearchMachine.reduce(ImageSearch.Idle, ImageSearchEvent.Start)
        assertEquals(ImageSearch.Searching, searching)
        assertEquals(ImageSearch.NothingFound, ImageSearchMachine.reduce(searching, ImageSearchEvent.Results(emptyList())))
        assertEquals(ImageSearch.Idle, ImageSearchMachine.reduce(ImageSearch.NothingFound, ImageSearchEvent.Close))
    }

    @Test
    fun `late image results after close are dropped`() {
        assertEquals(ImageSearch.Idle, ImageSearchMachine.reduce(ImageSearch.Idle, ImageSearchEvent.Results(emptyList())))
    }

    // Model browser

    @Test
    fun `hub search ends in exactly one state`() {
        val s = ModelBrowserMachine.reduce(RepoSearch.Idle, SearchEvent.Start)
        assertEquals(RepoSearch.Searching, s)
        assertEquals(RepoSearch.Empty, ModelBrowserMachine.reduce(s, SearchEvent.Loaded(emptyList())))
        assertEquals(RepoSearch.Failed("offline"), ModelBrowserMachine.reduce(s, SearchEvent.Failed("offline")))
    }

    @Test
    fun `a late search answer does not overwrite a settled one`() {
        assertEquals(RepoSearch.Empty, ModelBrowserMachine.reduce(RepoSearch.Empty, SearchEvent.Failed("late")))
    }

    @Test
    fun `closing the repo drops its file listing`() {
        assertEquals(RepoFiles.Closed, ModelBrowserMachine.reduce(RepoFiles.Closed, FilesEvent.Close))
    }

    // Hardware ranking

    @Test
    fun `a sweep never starts twice`() {
        val start = RankingMachine.reduce(Sweep.Idle, SweepEvent.Start)
        assertEquals(Sweep.Running, start.state)
        assertEquals(listOf(SweepEffect.Run), start.effects)
        assertEquals(emptyList<SweepEffect>(), RankingMachine.reduce(start.state, SweepEvent.Start).effects)
    }

    @Test
    fun `sweep failure is kept until the next start`() {
        val failed = RankingMachine.reduce(Sweep.Running, SweepEvent.Failed("probe crashed")).state
        assertEquals(Sweep.Failed("probe crashed"), failed)
        assertEquals(failed, RankingMachine.reduce(failed, SweepEvent.Finished).state)
        assertEquals(Sweep.Running, RankingMachine.reduce(failed, SweepEvent.Start).state)
    }

    @Test
    fun `ranking screen keeps measured rows while testing`() {
        assertEquals(RankingScreen.Testing, rankingScreen(Sweep.Running, hasRows = false))
        assertEquals(RankingScreen.Content, rankingScreen(Sweep.Running, hasRows = true))
        assertEquals(RankingScreen.Empty, rankingScreen(Sweep.Idle, hasRows = false))
        assertEquals(RankingScreen.Error("x"), rankingScreen(Sweep.Failed("x"), hasRows = true))
    }
}
