package com.leaf.reader

// Chapter URLs only. Do not change foreign sites, link targets, IDs, or the website itself.
private val xswPath = Regex("""https://m\.xsw\.tw/\d+/\d+(?:_\d+)?\.html(?:[?#].*)?""")
fun isXswChapter(url: String) = xswPath.matches(url)

// OpenCC text dictionaries, loaded only for books that need them. Match the longest
// phrase first; even identity entries (著作, 乾坤) must protect their characters.
class SimplifiedChinese(load: (String) -> String) {
    private class Rules(entries: Map<String, String>) {
        private val single = entries.filterKeys { it.length == 1 }.mapKeys { it.key.first() }
        private val phrases = entries.filterKeys { it.length > 1 }.entries
            .groupBy { it.key.first() }.mapValues { (_, group) -> group.sortedByDescending { it.key.length } }

        fun convert(text: String): String = buildString(text.length) {
            var i = 0
            while (i < text.length) {
                val ch = text[i]
                val match = phrases[ch]?.firstOrNull { text.startsWith(it.key, i) }
                if (match != null) {
                    append(match.value)
                    i += match.key.length
                } else {
                    val replacement = single[ch]
                    if (replacement == null) append(ch) else append(replacement)
                    i++
                }
            }
        }
    }

    private fun dictionary(data: String, reverse: Boolean = false) = buildMap<String,String> {
        for (line in data.lineSequence()) {
            if (line.startsWith('#') || '\t' !in line) continue
            val key = line.substringBefore('\t')
            val choices = line.substringAfter('\t').trim().split(' ')
            if (reverse) {
                // OpenCC's preferred reverse candidates occur first in TWVariants.
                for (variant in choices) if (variant !in this) put(variant, key)
            } else put(key, choices.first())
        }
    }

    private val taiwan = Rules(dictionary(load("TWVariants.txt"), reverse=true) +
        dictionary(load("TWVariantsRevPhrases.txt")))
    private val simplified = Rules(dictionary(load("TSCharacters.txt")) + dictionary(load("TSPhrases.txt")))

    fun convert(text: String) = simplified.convert(taiwan.convert(text))

    fun chapter(source: Chapter): Chapter {
        if (!isXswChapter(source.url)) return source
        return source.copy(
            book=convert(source.book), title=convert(source.title), lines=source.lines.map(::convert),
            originalHashes=source.lines.map { it.hashCode() }
        )
    }

    fun progress(p: Progress): Progress {
        if (!isXswChapter(p.url)) return p
        // Older versions sometimes used the entire HTML title as both fields.
        val parts=p.title.removeSuffix("-台灣小說網手機閱讀").split('-')
        val legacy=p.title.endsWith("-台灣小說網手機閱讀") && parts.size>=2
        return p.copy(name=convert(if (legacy && p.name==p.title) parts.last() else p.name),
            title=convert(if(legacy) parts.dropLast(1).joinToString("-") else p.title))
    }
}
