/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.images

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The image search is the only network-touching stage, so its parsing, ranking
 * and source selection are pinned down here against recorded responses — no
 * network, and proof the parse works independently of what the live API is
 * doing.
 */
class CharacterImageSearchTest {

    /** Serves recorded bodies by URL substring; records what was asked. */
    private class FakeFetcher(
        private val byUrlPart: Map<String, String>
    ) : HttpFetcher {
        val requested = mutableListOf<String>()
        override fun get(url: String): String {
            requested += url
            return byUrlPart.entries.firstOrNull { url.contains(it.key) }?.value
                ?: error("no fixture for $url")
        }
    }

    // Recorded 2026-08-18 from the live API for
    // "Elizabeth Bennet Pride and Prejudice Jane Austen".
    private val enFixture = """
        {
            "batchcomplete": "",
            "query": {
                "pages": {
                    "2319323": {
                        "pageid": 2319323, "ns": 0, "title": "Elizabeth Bennet", "index": 2,
                        "thumbnail": {
                            "source": "https://upload.wikimedia.org/wikipedia/commons/c/c2/Elisabeth_Bennet_%28d%C3%A9tail%29.jpg?utm_source=en.wikipedia.org&utm_campaign=api&utm_content=thumbnail_unscaled",
                            "width": 322, "height": 524
                        },
                        "original": {
                            "source": "https://upload.wikimedia.org/wikipedia/commons/c/c2/Elisabeth_Bennet_%28d%C3%A9tail%29.jpg?utm_source=en.wikipedia.org&utm_campaign=api&utm_content=original",
                            "width": 322, "height": 524
                        }
                    },
                    "24162": {
                        "pageid": 24162, "ns": 0, "title": "Pride and Prejudice", "index": 1,
                        "thumbnail": {
                            "source": "https://upload.wikimedia.org/wikipedia/commons/thumb/1/17/PrideAndPrejudiceTitlePage.jpg/500px-PrideAndPrejudiceTitlePage.jpg?utm_source=en.wikipedia.org&utm_campaign=api&utm_content=thumbnail",
                            "width": 400, "height": 646
                        },
                        "original": {
                            "source": "https://upload.wikimedia.org/wikipedia/commons/1/17/PrideAndPrejudiceTitlePage.jpg?utm_source=en.wikipedia.org&utm_campaign=api&utm_content=original",
                            "width": 1867, "height": 3016
                        }
                    },
                    "78095893": {
                        "pageid": 78095893, "ns": 0, "title": "Pride and Prejudice (2026 TV series)", "index": 4
                    }
                }
            }
        }
    """.trimIndent()

    // Realistic response a Korean Wikipedia would give for a character that
    // actually has a portrait.
    private val koFixture = """
        {
            "query": {
                "pages": {
                    "42": {
                        "pageid": 42, "ns": 0, "title": "김독자", "index": 1,
                        "thumbnail": {
                            "source": "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a1/Kim_Dokja.jpg/500px-Kim_Dokja.jpg",
                            "width": 400, "height": 600
                        },
                        "original": {
                            "source": "https://upload.wikimedia.org/wikipedia/commons/a/a1/Kim_Dokja.jpg",
                            "width": 800, "height": 1200
                        }
                    }
                }
            }
        }
    """.trimIndent()

    private val noImageFixture = """
        {
            "query": {
                "pages": {
                    "1": { "pageid": 1, "ns": 0, "title": "Something unrelated", "index": 1 }
                }
            }
        }
    """.trimIndent()

    @Test
    fun `parse extracts the recorded en response with utm params stripped`() {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)
        val candidates = search.parse(enFixture, WikiLang.EN)

        assertEquals(2, candidates.size)
        val bennet = candidates.first { it.title == "Elizabeth Bennet" }
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/c/c2/Elisabeth_Bennet_%28d%C3%A9tail%29.jpg",
            bennet.imageUrl
        )
        assertEquals(
            "https://upload.wikimedia.org/wikipedia/commons/c/c2/Elisabeth_Bennet_%28d%C3%A9tail%29.jpg",
            bennet.thumbnailUrl
        )
        assertEquals(322, bennet.width)
        assertEquals(524, bennet.height)
        assertEquals(2, bennet.rank)
        assertEquals("Wikipedia (en)", bennet.sourceName)
        assertEquals(
            "https://en.wikipedia.org/wiki/Elizabeth_Bennet",
            bennet.sourceUrl
        )
    }

    @Test
    fun `parse drops pages that have no picture at all`() {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)
        assertTrue(search.parse(noImageFixture, WikiLang.EN).isEmpty())
    }

    @Test
    fun `parse handles a ko response`() {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)
        val candidates = search.parse(koFixture, WikiLang.KO)

        assertEquals(1, candidates.size)
        assertEquals("김독자", candidates[0].title)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/a/a1/Kim_Dokja.jpg", candidates[0].imageUrl)
        assertEquals("https://ko.wikipedia.org/wiki/%EA%B9%80%EB%8F%85%EC%9E%90", candidates[0].sourceUrl)
        assertEquals("Wikipedia (ko)", candidates[0].sourceName)
    }

    @Test
    fun `rank puts a page named after the character first`() {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)
        val candidates = search.parse(enFixture, WikiLang.EN)

        val ranked = search.rank(candidates, "Elizabeth Bennet", "Pride and Prejudice")

        assertEquals("Elizabeth Bennet", ranked.first().title)
        assertTrue(ranked.first().imageUrl.contains("Elisabeth_Bennet"))
    }

    @Test
    fun `rank rejects icon sized pictures`() {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)
        val tiny = ImageCandidate(
            title = "Elizabeth Bennet", imageUrl = "https://example/tiny.png",
            thumbnailUrl = null, sourceUrl = "https://en.wikipedia.org/", sourceName = "Wikipedia (en)",
            width = 40, height = 40, rank = 1
        )
        val good = ImageCandidate(
            title = "Elizabeth Bennet", imageUrl = "https://example/big.png",
            thumbnailUrl = null, sourceUrl = "https://en.wikipedia.org/", sourceName = "Wikipedia (en)",
            width = 400, height = 600, rank = 2
        )
        assertEquals(listOf(good), search.rank(listOf(tiny, good), "Elizabeth Bennet", ""))
    }

    @Test
    fun `wikis are chosen by the query script`() {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)

        assertEquals(listOf(WikiLang.KO), search.wikisFor("김독자 전지적 독자 시점"))
        assertEquals(listOf(WikiLang.ZH), search.wikisFor("萧炎 斗破苍穹"))
        assertEquals(listOf(WikiLang.ZH, WikiLang.JA), search.wikisFor("周明瑞 ハンター"))
        assertEquals(listOf(WikiLang.KO, WikiLang.EN), search.wikisFor("Kim Dokja 전지적 독자 시점"))
        assertEquals(listOf(WikiLang.EN), search.wikisFor("Kim Dokja Omniscient Reader"))
    }

    @Test
    fun `find queries the matching wiki and en and the best candidate wins`() = runBlocking {
        val fetcher = FakeFetcher(
            mapOf(
                "en.wikipedia.org" to noImageFixture,
                "ko.wikipedia.org" to koFixture
            )
        )
        val search = CharacterImageSearch(fetcher, online = true)

        val best = search.find("Kim Dokja 전지적 독자 시점", "전지적 독자 시점", "")
            .getOrThrow()
            .let { search.rank(it, "김독자", "전지적 독자 시점") }
            .firstOrNull()

        assertEquals("김독자", best?.title)
        assertEquals("Wikipedia (ko)", best?.sourceName)
        assertTrue(fetcher.requested.any { it.contains("ko.wikipedia.org/w/api.php") })
        assertTrue(fetcher.requested.any { it.contains("en.wikipedia.org/w/api.php") })
    }

    @Test
    fun `find keeps the results of a wiki that succeeded when another failed`() = runBlocking {
        val fetcher = FakeFetcher(
            mapOf("ko.wikipedia.org" to koFixture)
        )
        val search = CharacterImageSearch(fetcher, online = true)

        // The en request has no fixture, so the fake throws for it; the ko
        // result must survive on its own.
        val candidates = search.find("Kim Dokja 전지적 독자 시점", "전지적 독자 시점", "")
            .getOrThrow()

        assertEquals(1, candidates.size)
        assertEquals("김독자", candidates[0].title)
    }

    @Test
    fun `find reports failure only when every wiki failed`() = runBlocking {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)

        val result = search.find("Totally Unknown Name", "No Such Book", "")

        assertTrue(result.isFailure)
    }

    @Test
    fun `find with a blank query is an empty success`() = runBlocking {
        val search = CharacterImageSearch(FakeFetcher(emptyMap()), online = true)
        assertTrue(search.find("", "", "").getOrThrow().isEmpty())
    }
}