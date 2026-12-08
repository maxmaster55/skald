package com.skald.presentation.model_browser

import com.skald.data.models.HuggingFaceFile
import com.skald.data.models.HuggingFaceRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HubBrowseTest {

    private val qwen = HuggingFaceRepo("Qwen/Qwen-GGUF", downloads = 10, likes = 1)
    private val llama = HuggingFaceRepo("meta/Llama-GGUF", downloads = 5, likes = 1)
    private val file = HuggingFaceFile("Qwen/Qwen-GGUF", "qwen-q4_k_m.gguf", 100)

    @Test
    fun `search lands results or a failure that keeps the shown repos`() {
        val searching = HubSearch.Results(listOf(llama)).on(HubSearch.Event.Start)
        assertEquals(HubSearch.Searching(listOf(llama)), searching)
        assertEquals(HubSearch.Results(listOf(qwen)), searching!!.on(HubSearch.Event.Found(listOf(qwen))))
        assertEquals(HubSearch.Failed(listOf(llama), "offline"), searching.on(HubSearch.Event.Fail("offline")))
    }

    @Test
    fun `search outcome outside searching is rejected`() {
        assertNull(HubSearch.NotSearched.on(HubSearch.Event.Found(listOf(qwen))))
        assertNull(HubSearch.Results(emptyList()).on(HubSearch.Event.Fail("late")))
    }

    @Test
    fun `repo files load or fail for the open repo`() {
        val loading = RepoFiles.Closed.on(RepoFiles.Event.Open(qwen))
        assertEquals(RepoFiles.Loading(qwen), loading)
        assertEquals(RepoFiles.Loaded(qwen, listOf(file)), loading!!.on(RepoFiles.Event.Listed(qwen, listOf(file))))
        assertEquals(RepoFiles.Failed(qwen, "404"), loading.on(RepoFiles.Event.Fail(qwen, "404")))
    }

    @Test
    fun `late listing of another repo is rejected`() {
        val loadingLlama = RepoFiles.Loading(llama)
        assertNull(loadingLlama.on(RepoFiles.Event.Listed(qwen, listOf(file))))
        assertNull(loadingLlama.on(RepoFiles.Event.Fail(qwen, "404")))
    }

    @Test
    fun `listing after close is rejected`() {
        assertNull(RepoFiles.Closed.on(RepoFiles.Event.Listed(qwen, listOf(file))))
    }
}
