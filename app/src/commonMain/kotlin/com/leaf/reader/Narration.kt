package com.leaf.reader

import androidx.compose.runtime.*

interface Speech {
    val failure: String? get()=null
    suspend fun say(text: String): Boolean
    fun stop()
}

// Keep utterances short enough for all engines and pause at sentence boundaries.
fun phrases(text: String, limit: Int = 180): List<String> {
    require(limit >= 3)
    val parts = mutableListOf<String>()
    var start = 0
    while (start < text.length) {
        var end = minOf(start + limit,text.length)
        if (end < text.length) {
            val mark = text.lastIndexOfAny("。！？；，、…!?;,".toCharArray(),end - 1)
            if (mark >= start + limit/3) end = mark + 1
            if (text[end-1].isHighSurrogate()) end--
        }
        parts += text.substring(start,end)
        start = end
    }
    return parts
}

class Narration {
    var playing by mutableStateOf(false)
    var panel by mutableStateOf(false)
    var activeKey by mutableStateOf("")
    var message by mutableStateOf("")
    var chunk = 0
    fun start(key: String) {
        if (activeKey != key) chunk=0
        activeKey=key
        message=""
        playing=true
    }
    fun pause() { playing=false }
    fun stop() {
        pause()
        activeKey=""
        chunk=0
        message=""
    }

    suspend fun run(session: Session, speech: Speech, preferences: () -> Preferences,
                    focus: suspend (String) -> Unit) {
        while (playing) {
            val visible = rows(session.segments,preferences().gentle)
            val row = visible.firstOrNull { it.key == activeKey } ?: break
            focus(row.key)
            val parts = phrases(row.text)
            while (chunk < parts.size && playing) {
                val success = speech.say(parts[chunk])
                if (!playing) return
                if (!success) {
                    message=speech.failure ?: "朗读失败，请检查音色或语音引擎"
                    pause()
                    return
                }
                chunk++
            }
            if (!playing) return
            fun following(): Row? {
                val items=rows(session.segments,preferences().gentle)
                val i=items.indexOfFirst { it.key == row.key }
                return if (i < 0) null else items.getOrNull(i+1)
            }
            var next=following()
            if (next == null && session.tail.next.isNotEmpty()) {
                session.load(preferences().preload,"speech:"+row.key)
                session.awaitLoad()
                next=following()
            }
            if (next == null) {
                message=session.status.ifEmpty { if (session.tail.atLatest) "已读到网站当前最新章" else if (session.tail.next.isBlank()) "已读到末尾" else "请手动加载后续内容" }
                pause()
                chunk=0
                return
            }
            activeKey=next.key
            chunk=0
        }
        pause()
    }
}
