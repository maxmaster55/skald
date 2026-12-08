/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source.site

import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Request-shape tests for scraped sources that were broken on every call:
 * the right HTTP method, path and body must reach a fake server, and the
 * parsed result must come back. Each source is pointed at a MockWebServer.
 */
class SourceRequestTest {

    private lateinit var server: MockWebServer
    private val routes = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    private lateinit var base: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val handler = routes.entries.firstOrNull { path.startsWith(it.key) }?.value
                return handler?.invoke(request) ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
        base = server.url("/").toString()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun route(prefix: String, body: String, code: Int = 200) {
        routes[prefix] = { MockResponse().setResponseCode(code).setBody(body) }
    }

    private fun take(): RecordedRequest = server.takeRequest(1, TimeUnit.SECONDS)!!

    private fun book(sourceId: String, remoteId: String, url: String) =
        OnlineBook(sourceId, remoteId, "Book", "Author", null, url)

    // --- S6-1: POST bodies must actually be POSTed --------------------------------

    @Test
    fun `wuxiaworld grpc call is a POST with a grpc-web frame`() = runBlocking {
        // An empty data frame: decodes to "no novel", which is a clean empty list.
        routes["/wuxiaworld.api.v2.Novels/GetNovel"] = {
            MockResponse().setBody(Buffer().write(byteArrayOf(0, 0, 0, 0, 0)))
        }
        val source = WuxiaWorldSource(baseUrl = base, apiRoot = base)

        val chapters = source.chapters(book("wuxiaworld", "my-novel", base + "novel/my-novel"))

        assertTrue(chapters.isSuccess)
        val request = take()
        assertEquals("POST", request.method)
        assertEquals("/wuxiaworld.api.v2.Novels/GetNovel", request.path)
        assertEquals("application/grpc-web+proto", request.getHeader("Content-Type"))
        val body = request.body.readByteArray()
        assertEquals(0, body[0].toInt()) // uncompressed gRPC frame
        assertTrue(String(body, Charsets.ISO_8859_1).contains("my-novel"))
    }

    @Test
    fun `fictionzone proxy call is a POST with the inner path in the body`() = runBlocking {
        route("/api/__api_party/fictionzone", """{"data":{"novels":[{"title":"Zone","slug":"zone","image":""}]}}""")

        val books = FictionZoneSource(base).popular().getOrThrow()

        assertEquals(listOf("Zone"), books.map { it.title })
        val request = take()
        assertEquals("POST", request.method)
        val payload = JSONObject(request.body.readUtf8())
        assertTrue(payload.getString("path").startsWith("/platform/browse?"))
        assertEquals("GET", payload.getString("method"))
    }

    @Test
    fun `wtrlab chapter text is a POST to the reader api`() = runBlocking {
        route("/api/reader/get", """{"success":true,"data":{"data":{"body":["Line one","Line two"]}}}""")
        val url = base + "en/serie-7/slug/chapter-3"

        val text = WtrLabSource(base).chapterContent(
            book("WTRLAB", "/en/serie-7/slug", base + "en/serie-7/slug"),
            OnlineChapter(index = 0, title = "Chapter 3", url = url)
        ).getOrThrow()

        assertEquals("Line one\n\nLine two", text)
        val request = take()
        assertEquals("POST", request.method)
        assertEquals("/api/reader/get", request.path)
        val payload = JSONObject(request.body.readUtf8())
        assertEquals(7, payload.getInt("raw_id"))
        assertEquals(3, payload.getInt("chapter_no"))
        assertEquals("ai", payload.getString("translate"))
    }

    @Test
    fun `foxteller search is a POST with a json query`() = runBlocking {
        route("/search", """<a href="/novel/dragon"><span class="ellipsis-1">Dragon</span></a>""")

        val books = FoxtellerSource(base).search("dragon").getOrThrow()

        assertEquals(listOf("Dragon"), books.map { it.title })
        val request = take()
        assertEquals("POST", request.method)
        assertEquals("dragon", JSONObject(request.body.readUtf8()).getString("query"))
    }

    @Test
    fun `storyseedling chapter text posts to the content endpoint with the nonce`() = runBlocking {
        val url = base + "series/1/ch-1"
        route("/series/1/ch-1/content", "<p>Hello seed</p>")
        route("/series/1/ch-1/", "<script>loadChapter('1', 'nonce42')</script>")

        val text = StorySeedlingSource(base).chapterContent(
            book("storyseedling", "series/1", base + "series/1"),
            OnlineChapter(index = 0, title = "Ch 1", url = url)
        ).getOrThrow()

        assertEquals("Hello seed", text)
        val page = take()
        assertEquals("GET", page.method)
        val content = take()
        assertEquals("POST", content.method)
        assertEquals("/series/1/ch-1/content", content.path)
        assertEquals("nonce42", content.getHeader("X-Nonce"))
        assertEquals("""{"captcha_response": ""}""", content.body.readUtf8())
    }

    // --- S6-8: response bodies must not be re-used as URLs -------------------------

    @Test
    fun `foxteller popular parses the library page it fetched`() = runBlocking {
        route(
            "/library",
            """<div class="col-md-6"><a href="/novel/fox" title="Fox Book"><img class="img-fluid" src="/c.jpg"></a></div>"""
        )

        val books = FoxtellerSource(base).popular().getOrThrow()

        assertEquals(listOf("Fox Book"), books.map { it.title })
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `storyseedling browse posts the form once and parses its json reply`() = runBlocking {
        route("/browse", "<div x-data=\"browse('m1')\"></div>")
        route("/ajax", """{"data":{"posts":[{"title":"Seed","permalink":"${base}series/1/","thumbnail":""}]}}""")

        val books = StorySeedlingSource(base).popular().getOrThrow()

        assertEquals(listOf("Seed"), books.map { it.title })
        assertEquals("GET", take().method)
        val post = take()
        assertEquals("POST", post.method)
        val form = post.body.readUtf8()
        assertTrue(form.contains("action=fetch_browse"))
        assertTrue(form.contains("post=m1"))
        assertEquals(2, server.requestCount)
    }

    // --- S6-9: malformed URLs --------------------------------------------------------

    @Test
    fun `mynovels catalog url keeps the slash after the host`() = runBlocking {
        route("/catalog/", """<a class="item" href="/book/x"><div class="title">My Novel</div></a>""")

        val books = MynovelsSource(base).popular().getOrThrow()

        assertEquals(listOf("My Novel"), books.map { it.title })
        assertEquals("/catalog/?ordering=popularity", take().path)
    }

    @Test
    fun `chikari chapter text fetches the absolute chapter url`() = runBlocking {
        val url = base + "api/novels/slug/chapters/1/read"
        route("/api/novels/slug/chapters/1/read", """{"body":"Para one\nPara two"}""")

        val text = ChikariSource(base.trimEnd('/')).chapterContent(
            book("chikari", "slug", base + "slug"),
            OnlineChapter(index = 0, title = "Chapter 1", url = url)
        ).getOrThrow()

        assertEquals("Para one\n\nPara two", text)
        assertEquals("GET", take().method)
    }

    // --- S6-10: JSON parsed from fetched bodies, not URLs or HTML ----------------------

    @Test
    fun `novel7s popular parses the fetched category json`() = runBlocking {
        route(
            "/wp-json/wp/v2/categories",
            """[{"name":"Cat Book","link":"${base}category/cat-book/","description":""}]"""
        )

        val books = Novel7sSource(base).popular().getOrThrow()

        assertEquals(listOf("Cat Book"), books.map { it.title })
    }

    @Test
    fun `novel7s chapter titles read the rendered field`() = runBlocking {
        route("/wp-json/wp/v2/categories", """[{"id":5,"name":"Cat","count":1}]""")
        route("/wp-json/wp/v2/posts", """[{"title":{"rendered":"Prologue"},"link":"${base}prologue/"}]""")

        val chapters = Novel7sSource(base).chapters(
            book("novel7s", "${base}category/cat/", "${base}category/cat/")
        ).getOrThrow()

        assertEquals(listOf("Prologue"), chapters.map { it.title })
    }

    @Test
    fun `wtrlab finder reads buildId from the html shell`() = runBlocking {
        route(
            "/en/novel-finder",
            """<html><script id="__NEXT_DATA__" type="application/json">{"props":{},"buildId":"b42"}</script></html>"""
        )
        route(
            "/_next/data/b42/en/novel-finder.json",
            """{"pageProps":{"series":[{"raw_id":"7","slug":"x","data":{"title":"Wtr Book"}}]}}"""
        )

        val books = WtrLabSource(base).popular().getOrThrow()

        assertEquals(listOf("Wtr Book"), books.map { it.title })
    }

    // --- S6-7: Genesis key scraped once per session ----------------------------------

    @Test
    fun `genesis scrapes the supabase key once and re-scrapes on 401`() = runBlocking {
        var servedKey = "sb_publishable_one"
        var acceptedKey = "sb_publishable_one"
        route("/viewer/", """<html><head><script src="/a.js"></script><script src="/b.js"></script></head></html>""")
        route("/a.js", "var unrelated = 1;")
        routes["/b.js"] = {
            MockResponse().setBody("""const s=createClient("${base}sb","$servedKey");""")
        }
        routes["/sb/rest/v1/chapters"] = { request ->
            if (request.getHeader("apikey") == acceptedKey) {
                MockResponse().setBody("""[{"chapter_content":"Chapter body"}]""")
            } else {
                MockResponse().setResponseCode(401).setBody("""{"message":"Invalid API key"}""")
            }
        }
        val source = GenesisSource(base)
        val novel = book("genesistudio", "/novels/abc", base + "novels/abc")
        suspend fun read(id: Int) =
            source.chapterContent(novel, OnlineChapter(index = id, title = "C$id", url = base + "viewer/$id"))
                .getOrThrow()

        assertEquals("Chapter body", read(1))
        assertEquals(4, server.requestCount) // viewer + 2 bundles + chapter

        assertEquals("Chapter body", read(2))
        assertEquals(5, server.requestCount) // cached key: the chapter request only

        // Site deploy rotates the key: one 401, one re-scrape, one retry.
        servedKey = "sb_publishable_two"
        acceptedKey = "sb_publishable_two"
        assertEquals("Chapter body", read(3))
        assertEquals(10, server.requestCount)
    }
}
