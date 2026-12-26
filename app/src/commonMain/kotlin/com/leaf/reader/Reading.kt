package com.leaf.reader

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class Chapter(
    val url: String, val title: String, val book: String = "",
    val lines: List<String>, val promos: List<Int> = emptyList(),
    val previous: String = "", val nextPage: String = "", val nextChapter: String = "",
    val toc: String = "", val likely: Boolean = true, val conflict: Boolean = false, val anchor: Int = 0,
    val atLatest: Boolean = false, @Transient val originalHashes: List<Int> = emptyList()
) {
    fun matches(index: Int, hash: Int) = lines[index].hashCode() == hash || originalHashes.getOrNull(index) == hash
    fun containsParagraph(hash: Int) = lines.indices.any { matches(it,hash) }
    val next get() = nextPage.ifEmpty { nextChapter }
    val key get() = url.substringBefore('#')
    val fingerprint by lazy { lines.joinToString("\n").hashCode() }
    fun valid() = lines.size in 1..5000 && lines.sumOf { it.length } in 32..250000 &&
        promos.size < lines.size && title.length <= 150 && book.length <= 100 &&
        listOf(url, nextPage, nextChapter, previous, toc).all { it.length <= 4096 }
}

@Serializable
data class Progress(val id: String, val name: String, val title: String, val url: String,
                    val paragraph: Int, val hash: Int, val offset: Int) {
    fun locate(chapter: Chapter): Int {
        val matches = chapter.lines.indices.filter { chapter.matches(it,hash) }
        return matches.minByOrNull { kotlin.math.abs(it - paragraph) }
            ?: paragraph.coerceIn(chapter.lines.indices)
    }
}

@Serializable
data class Preferences(val size: Int = 18, val leading: Float = 1.65f, val margin: Int = 22,
                       val palette: Int = 0, val preload: Int = 0, val gentle: Boolean = false)

fun Progress.canStore(): Boolean {
    val sensitive = Regex("(?i)(token|session|auth|secret|signature|password|access_key|ticket|code|sid)=")
    return !sensitive.containsMatchIn(url) && !sensitive.containsMatchIn(id)
}

// Keep the shelf independent of recent-list eviction and deletion.
fun List<Progress>.withProgress(point: Progress, add: Boolean): List<Progress> {
    if (!point.canStore() || !add && none { it.id == point.id }) return this
    return listOf(point) + filterNot { it.id == point.id }
}

private val number = Regex("""第\s*([零〇一二三四五六七八九十百千两兩\d]+)\s*[章回节節話话]""")
private val volume = Regex("""第\s*[零〇一二三四五六七八九十百千两兩\d]+\s*卷""")
private val pagination = Regex("""[（(]?\s*(?:第\s*)?\d+\s*(?:/|共)\s*\d+\s*页?[）)]?|第\s*\d+\s*[页頁]""")
private fun normalized(s: String) = s.replace(pagination, "").filterNot { it.isWhitespace() }

private fun ordinal(title: String): Int? {
    val value = number.find(title)?.groupValues?.get(1) ?: return null
    value.toIntOrNull()?.let { return it }
    if (value.length > 8 || value.any { it.isDigit() }) return null
    var result = 0
    var digit = 0
    for (c in value.replace('〇','零').replace('两','二').replace('兩','二')) {
        val unit = when (c) { '十' -> 10; '百' -> 100; '千' -> 1000; else -> 0 }
        if (unit > 0) {
            result += digit.coerceAtLeast(1) * unit
            digit = 0
        } else digit = digit * 10 + "零一二三四五六七八九".indexOf(c)
    }
    return result + digit
}

enum class Transition { PAGE, CHAPTER, STOP }

// Only accept the advertised target; redirects, access screens and uncertain order stop the chain.
fun transition(from: Chapter, to: Chapter, seen: Set<String>, fingerprints: Set<Int>): Transition {
    if (from.conflict || from.next.isBlank() || from.next.substringBefore('#') != to.key ||
        to.key in seen || to.fingerprint in fingerprints || !to.likely || !to.valid()) return Transition.STOP
    if (from.book.isNotBlank() && to.book.isNotBlank() && from.book != to.book) return Transition.STOP
    if (from.toc.isNotBlank() && to.toc.isNotBlank() && from.toc != to.toc) return Transition.STOP
    if (volume.find(from.title)?.value != volume.find(to.title)?.value) return Transition.STOP
    val a = ordinal(from.title)
    val b = ordinal(to.title)
    val sameBook = from.book.isNotBlank() && from.book == to.book ||
        from.toc.isNotBlank() && from.toc == to.toc ||
        from.key.substringBefore('?').substringBeforeLast('/') == to.key.substringBefore('?').substringBeforeLast('/') &&
        from.key.substringBefore('?').count { it == '/' } >= 4
    if (!sameBook) return Transition.STOP
    if (from.nextPage.isNotEmpty() && normalized(from.title) == normalized(to.title)) {
        val part = Regex("""(\d+)\s*/\s*\d+""")
        val first = part.find(from.title)?.groupValues?.get(1)?.toIntOrNull()
        val second = part.find(to.title)?.groupValues?.get(1)?.toIntOrNull()
        if (first != null && second != first + 1 || first == null && second != null && second != 2)
            return Transition.STOP
        return Transition.PAGE
    }
    if (from.nextPage.isNotEmpty() && from.nextChapter.isNotEmpty()) return Transition.STOP
    val fraction = Regex("""(\d+)\s*/\s*(\d+)""").find(from.title)?.groupValues
    if (fraction != null && fraction[1] != fraction[2]) return Transition.STOP
    return if (a != null && b == a + 1) Transition.CHAPTER else Transition.STOP
}

fun overlap(before: Chapter, after: Chapter): Int =
    (minOf(6, before.lines.size, after.lines.size - 1) downTo 1).firstOrNull { n ->
        val tail = before.lines.takeLast(n)
        tail.sumOf { it.length } >= 24 && tail == after.lines.take(n)
    } ?: 0

data class Segment(val chapter: Chapter, val heading: Boolean = true, val skip: Int = 0)
data class Row(val segment: Segment, val index: Int) {
    val chapter get() = segment.chapter
    val key get() = chapter.key + "#" + index
    val text get() = if (index < 0) chapter.title else chapter.lines[index]
}

fun rows(parts: List<Segment>, gentle: Boolean) = buildList {
    for (part in parts) {
        if (part.heading) add(Row(part, -1))
        val hidden = if (gentle) emptySet() else part.chapter.promos.toSet()
        part.chapter.lines.indices.filter { it >= part.skip && it !in hidden }.forEach { add(Row(part,it)) }
    }
}
