package com.leaf.reader

import kotlin.test.*

class ReadingTest {
    private val base = "https://test.invalid/novel/5/"
    private val a = Chapter(base+"1","第十二章 回家（1/2）","归途",
        listOf("甲".repeat(36),"乙".repeat(36)),nextPage=base+"2",nextChapter=base+"3")
    private val b = a.copy(url=base+"2",title="第十二章 回家（2/2）",
        lines=listOf("乙".repeat(36),"丙".repeat(36)),nextPage="")
    private val c = b.copy(url=base+"3",title="第13章",lines=listOf("丁".repeat(45)))
    private fun classify(before:Chapter, after:Chapter) =
        transition(before,after,setOf(before.key),setOf(before.fingerprint))

    @Test fun pageBeforeChapter() {
        assertEquals(Transition.PAGE,classify(a,b))
        assertEquals(Transition.STOP,classify(a,c))
        assertEquals(Transition.CHAPTER,classify(b,c))
    }
    @Test fun rejectBadLinks() {
        listOf(c.copy(title="第十五章"),c.copy(book="其他"),c.copy(likely=false),
            c.copy(url=base+"4"),c.copy(lines=b.lines),c.copy(title="番外")).forEach {
            assertEquals(Transition.STOP,classify(b,it))
        }
        assertEquals(Transition.STOP,classify(b.copy(conflict=true),c))
        assertEquals(Transition.STOP,classify(a,b.copy(title="第十二章 回家（3/3）")))
        assertEquals(Transition.STOP,transition(b,c,setOf(c.key),emptySet()))
    }
    @Test fun preserveDialogueAndRemoveOverlap() {
        assertEquals(1,overlap(a,b))
        val d = b.copy(lines=listOf("广告","我说，广告。"),promos=listOf(0))
        assertEquals(listOf("我说，广告。"),rows(listOf(Segment(d,false)),false).map {it.text})
        assertEquals(2,rows(listOf(Segment(d,false)),true).size)
        assertEquals(0,overlap(d,d.copy(lines=listOf("我说，广告。","后文"))))
    }
    @Test fun resumeAfterEdit() {
        val p = Progress("x","归途","章",b.url,1,b.lines.last().hashCode(),0)
        assertEquals(2,p.locate(b.copy(lines=listOf("新段")+b.lines)))
    }
    @Test fun sameNameDifferentBook() {
        assertEquals(Transition.STOP,classify(b.copy(toc=base+"toc"),c.copy(toc=base+"other")))
    }
    @Test fun missingPageMustNotSkipToNextChapter() {
        assertEquals(Transition.STOP,classify(a.copy(nextPage=""),c))
        assertEquals(Transition.STOP,classify(a.copy(title="第十二章 回家"),b.copy(title="第十二章 回家（3/3）")))
    }
    @Test fun traditionalChapterNavigation() {
        assertEquals(Transition.CHAPTER,classify(b.copy(title="第一回　桃園"),c.copy(title="第二回　風雲")))
        assertEquals(Transition.STOP,classify(b.copy(title="第一卷 第一回"),c.copy(title="第二卷 第二回")))
    }
}
