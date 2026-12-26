package com.leaf.reader

import kotlinx.coroutines.*
import kotlin.test.*

class SessionTest {
    private val base = "https://example.com/books/story/"
    private fun chapter(n:Int) = Chapter(base+n,"第"+n+"章","故事",listOf("第"+n+"段"+"文".repeat(55)),nextChapter=base+(n+1))

    @Test fun noRecursionAndRespectSettings() = runBlocking {
        var calls = 0
        val s = Session(chapter(1),null,this,{ calls++;chapter(calls+1) },{true},{false})
        s.load(1,"line")
        s.load(2,"line")
        assertEquals(0,calls)
        s.load(0,"line")
        s.load(0,"line")
        yield()
        s.load(0,"line")
        yield()
        assertEquals(1,calls)
        assertEquals(2,s.segments.size)
        assertEquals(chapter(1).url,s.current.url)
        s.load(0,"next")
        yield()
        assertEquals(3,s.segments.size)
    }

    @Test fun cancelledFetchCannotAppend() = runBlocking {
        val delayed = CompletableDeferred<Chapter>()
        val s = Session(chapter(1),null,this,{ delayed.await() },{true},{true})
        s.load(0,"line")
        yield()
        s.cancel()
        delayed.complete(chapter(2))
        yield()
        assertFalse(s.loading)
        assertEquals(1,s.segments.size)
    }

    @Test fun stopWhenDestinationIsNotAllowed() = runBlocking {
        val s = Session(chapter(1),null,this,{ error("must not fetch") },{false},{true})
        s.load(0,"line")
        assertTrue(s.status.isNotEmpty())
        assertFalse(s.loading)
        assertEquals("",s.recoveryUrl)
    }

    @Test fun failedLoadKeepsCurrentChapterAndOffersNextUrl() = runBlocking {
        var attempts = 0
        val s = Session(chapter(1),null,this,{ if (++attempts == 1) null else chapter(2) },{true},{true})
        s.load(0,"line")
        yield()
        assertEquals(chapter(1),s.tail)
        assertEquals(chapter(2).url,s.recoveryUrl)
        s.load(0)
        yield()
        assertEquals("",s.recoveryUrl)
        assertEquals(2,s.segments.size)
    }

    @Test fun followOpaqueLinksAcrossThreeChapters() = runBlocking {
        val pages = listOf("q5c6qqai8","6c9566ulf","59rc55z50").map { base+it+".html" }
        val chapters = listOf("第一章","第二章","第三章（第一更）").mapIndexed { i, title ->
            chapter(i+1).copy(title=title, url=pages[i], toc=base,
                previous=pages.getOrNull(i-1).orEmpty(), nextChapter=pages.getOrNull(i+1).orEmpty())
        }
        val requested = mutableListOf<String>()
        val s = Session(chapters.first(),null,this,{ url ->
            requested.add(url)
            chapters.single { it.url == url }
        },{true},{true})
        for (i in 0..2) {
            s.load(0,pages[i]+"#40")
            yield()
        }
        assertEquals(pages.drop(1),requested)
        assertEquals(chapters,s.segments.map { it.chapter })
        assertTrue(s.segments.all { it.heading })
        assertEquals("",s.status)
    }
}
