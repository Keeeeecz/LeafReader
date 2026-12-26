package com.leaf.reader

import kotlinx.coroutines.*
import kotlin.test.*

class FeaturesTest {
    private val root = "https://read.example/book/"
    private val p = Progress(root,"渡口","第一章",root+"1",0,0,0)
    private val a = Chapter(p.url,p.title,p.name,listOf("甲".repeat(42),"广告","乙".repeat(43)),
        promos=listOf(1),nextChapter=root+"2",toc=root)
    private val b = a.copy(url=root+"2",title="第二章",lines=listOf("丙".repeat(44)),promos=emptyList(),nextChapter="")

    @Test fun automaticRedirects() {
        assertEquals(Navigation.BLOCK,navigation(p.url,"https://ads.example/",false,false))
        assertEquals(Navigation.BLOCK,navigation(p.url,"https://ads.example/",true,true))
        assertEquals(Navigation.BLOCK,navigation(p.url,root+"ads",false,false))
        assertEquals(Navigation.BLOCK,navigation(p.url,"intent://other",true,false))
        assertEquals(Navigation.BLOCK,navigation(p.url,"https://read.example@ads.example",true,false))
    }

    @Test fun transientChapterFailuresAreBounded() {
        val url="https://m.biqvge99.cc/book/12588526/607176078_2.html"
        val connect=android.webkit.WebViewClient.ERROR_CONNECT
        assertEquals(listOf(400L,1000L,2200L,null),(0..3).map { retryDelay(url,"GET",connect,it) })
        assertNull(retryDelay(url,"POST",connect,0))
        assertNull(retryDelay(url,"GET",403,0))
        assertNull(retryDelay(url,"GET",429,0))
        assertNull(retryDelay(url,"GET",android.webkit.WebViewClient.ERROR_BAD_URL,0))
        assertNull(retryDelay("https://m.biqvge99.cc/book/12588526/","GET",connect,0))
        assertNull(retryDelay(p.url,"GET",connect,0))
    }

    @Test fun staticTemplateDoesNotWaitOnAdScripts() {
        val url="https://m.biqvge99.cc/book/12588526/607176078_2.html"
        assertTrue(skipResource(url,"https://tp.honeymoon25.com/injected.css"))
        assertTrue(skipResource(url,"https://m.biqvge99.cc/js/dj1.js?v=2"))
        assertFalse(skipResource(url,"https://m.biqvge99.cc/css/read.css"))
        assertFalse(skipResource(p.url,"https://example.org/read.js"))
        assertFalse(staticChapter("https://m.biqvge99.cc.example/book/12588526/607176078_2.html"))
    }

    @Test fun readerIdentityDoesNotAllowOffsiteRedirects() {
        val url="https://www.zenshu.net/b/203/145316_2.html"
        assertNotNull(readerAgent(url))
        assertEquals(readerAgent(url),readerAgent("https://www.zenshu.net/b/203/145320.html"))
        assertNull(readerAgent("https://www.zenshu.net.example/b/"))
        assertNull(readerAgent(p.url))
        assertNotNull(readerAgent(p.url,true))
        assertEquals(Navigation.BLOCK,navigation(url,"https://orgen.examplevv.com/yuedu.html",false,true))
    }

    @Test fun intentionalNavigation() {
        assertEquals(Navigation.ALLOW,navigation(p.url,root+"2",true,false))
        assertEquals(Navigation.ALLOW,navigation(p.url,root+"2",false,true))
        assertEquals(Navigation.CONFIRM,navigation(p.url,"https://other.example",true,false))
        assertEquals(Navigation.CONFIRM,navigation(p.url,"https://read.example:9090",true,false))
    }

    @Test fun independentShelf() {
        val empty=emptyList<Progress>()
        val shelf=empty.withProgress(p,true)
        val next=p.copy(url=b.url,title=b.title,paragraph=2)
        assertEquals(listOf(next),shelf.withProgress(next,false))
        assertEquals(shelf,shelf.withProgress(p.copy(id="other"),false))
        assertEquals(empty,empty.withProgress(next,false))
        assertEquals(empty,empty.withProgress(p.copy(url=p.url+"?token=secret"),true))
        assertEquals(listOf(next),shelf.withProgress(next,true))
    }

    @Test fun noBrokenSurrogatesOrLostPunctuation() {
        val text="甲".repeat(179)+"🌅"+"这是一个很长的句子。".repeat(93)
        val pieces=phrases(text)
        assertEquals(text,pieces.joinToString(""))
        assertTrue(pieces.all { it.length<=180 && !it.last().isHighSurrogate() })
    }

    private class FakeVoice(val ok:Boolean=true):Speech {
        val lines=mutableListOf<String>()
        override suspend fun say(text:String):Boolean { lines.add(text);return ok }
        override fun stop() {}
    }

    @Test fun narrationContinuesWithoutAds() = runBlocking {
        val session=Session(a,null,this,{b},{true},{true})
        val voice=FakeVoice()
        val n=session.narration
        n.start(Row(Segment(a),0).key)
        withTimeout(3000) { n.run(session,voice,{Preferences()}) {} }
        assertEquals(listOf(a.lines.first(),a.lines.last(),b.title,b.lines.first()),voice.lines)
        assertFalse(n.playing)
        assertEquals("已读到末尾",n.message)
    }

    @Test fun backgroundPlaybackDoesNotDependOnReaderComposition() = runBlocking {
        val session=Session(a,null,this,{b},{true},{true})
        val n=session.narration
        val voice=FakeVoice()
        n.panel=true
        n.start(Row(Segment(a),0).key)
        assertTrue(n.panel)
        val keys=mutableListOf<String>()
        withTimeout(3000) {
            n.run(session,voice,{Preferences()}) {
                keys.add(it)
                session.foreground=false
                n.panel=false
            }
        }
        assertEquals(4,keys.size)
        assertEquals(b.lines.first(),voice.lines.last())
        assertEquals(2,session.segments.size)
        assertFalse(n.playing)
    }

    @Test fun silentReaderDoesNotLoadInBackground() = runBlocking {
        var calls=0
        val session=Session(a,null,this,{ calls++;b },{true},{true})
        session.foreground=false
        session.load(0,"scroll")
        session.awaitLoad()
        assertEquals(0,calls)
    }

    @Test fun disabledAutoLoadStopsSpeechAtBoundary() = runBlocking {
        val session=Session(a,null,this,{error("unexpected prefetch")},{true},{true})
        val voice=FakeVoice()
        val n=session.narration
        n.start(Row(Segment(a),2).key)
        n.run(session,voice,{Preferences(preload=2)}) {}
        assertEquals(listOf(a.lines.last()),voice.lines)
        assertEquals(1,session.segments.size)
        assertFalse(n.playing)
    }

    @Test fun engineFailureRetainsPosition() = runBlocking {
        val session=Session(a,null,this,{b},{true},{true})
        val n=session.narration
        val key=Row(Segment(a),0).key
        n.start(key)
        n.run(session,FakeVoice(false),{Preferences()}) {}
        assertFalse(n.playing)
        assertEquals(key,n.activeKey)
        assertTrue(n.message.isNotBlank())
    }

    @Test fun pauseAndResumeAtSamePhrase() = runBlocking {
        val page=a.copy(lines=listOf("你".repeat(380)),promos=emptyList(),nextChapter="")
        val session=Session(page,null,this,{null},{true},{true})
        val n=session.narration
        val key=Row(Segment(page),0).key
        n.start(key)
        val voice=object: Speech {
            var calls=0
            override suspend fun say(text:String):Boolean {
                if (++calls==2) n.pause()
                return n.playing
            }
            override fun stop() {}
        }
        n.run(session,voice,{Preferences()}) {}
        assertEquals(1,n.chunk)
        assertEquals("",n.message)
        n.start(key)
        val resumed=FakeVoice()
        n.run(session,resumed,{Preferences()}) {}
        assertEquals(200,resumed.lines.sumOf { it.length })
    }
}
