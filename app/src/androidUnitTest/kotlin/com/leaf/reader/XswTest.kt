package com.leaf.reader

import java.io.File
import kotlin.test.*

class XswTest {
    private val root = "https://m.xsw.tw/1742854/"
    private val current = root+"255023301.html"
    private val original = Chapter(current,"第一千零三十章 觀星俱樂部","星辰大道",
        listOf("黃昏時，兩人走進圖書館，看著窗外的燈光。", "這裏收藏了許多著名作家的著作，還有頭髮花白的老館長。"),
        previous=root+"255023299.html",toc=root+"page-1.html",atLatest=true)
    private val convert=SimplifiedChinese { File("src/commonMain/assets/opencc",it).readText() }

    @Test fun simplifiedTextKeepsNavigationAndReadingOrder() {
        val page=convert.chapter(original)
        assertEquals("第一千零三十章 观星俱乐部",page.title)
        assertEquals("黄昏时，两人走进图书馆，看着窗外的灯光。",page.lines.first())
        assertEquals("这里收藏了许多著名作家的著作，还有头发花白的老馆长。",page.lines.last())
        assertEquals("乾坤、干净、台湾、里面、什么、龙与剑 ⚔️",convert.convert("乾坤、乾淨、臺灣、裡面、什麽、龍與劍 ⚔️"))
        assertEquals(original.url,page.url)
        assertEquals(original.toc,page.toc)
        assertEquals(original.previous,page.previous)
        assertTrue(page.atLatest)
        assertEquals(page.lines,rows(listOf(Segment(page,false)),false).map { it.text })
    }

    @Test fun previousChapterJoinsLatestOnlyOnce() {
        val previous=convert.chapter(Chapter(original.previous,"第一千零二十九章 定魄玉","星辰大道",
            listOf("傳說中的圖書館。".repeat(9)),nextChapter=current,toc=original.toc))
        val latest=convert.chapter(original)
        assertEquals(Transition.CHAPTER,transition(previous,latest,emptySet(),emptySet()))
        assertEquals(Transition.STOP,transition(latest,previous,emptySet(),emptySet()))
    }

    @Test fun oldBookmarksStillFindTheTraditionalParagraph() {
        val title="第一千零三十章 觀星俱樂部-星辰大道-台灣小說網手機閱讀"
        val old=Progress(original.toc,title,title,current,0,original.lines[1].hashCode(),40)
        val migrated=convert.progress(old)
        assertEquals("第一千零三十章 观星俱乐部",migrated.title)
        assertEquals("星辰大道",migrated.name)
        assertEquals(old.id,migrated.id)
        val converted=convert.chapter(original)
        assertTrue(converted.containsParagraph(old.hash))
        assertEquals(1,migrated.locate(converted))
        assertEquals(1,migrated.copy(hash=converted.lines[1].hashCode()).locate(converted))
    }

    @Test fun otherSitesAndDirectoryPagesAreUnaffected() {
        for(url in listOf(root,original.toc,"https://m.xsw.tw.example/1742854/255023301.html",
            "https://other.example/1742854/255023301.html")) {
            val page=original.copy(url=url)
            assertSame(page,convert.chapter(page))
            assertFalse(isXswChapter(url))
        }
        assertTrue(staticChapter(current+"?src=share#p1"))
        assertTrue(skipResource(current,"https://pagead2.googlesyndication.com/ads.js"))
        assertFalse(skipResource(current,"https://m.xsw.tw/js/read.js"))
    }
}
