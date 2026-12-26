package com.leaf.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged

val pine = Color(0xFF185747)
val ivory = Color(0xFFF8F8F2)
val ink = Color(0xFF203832)

class Session(
    val first: Chapter, val resume: Progress?,
    private val scope: CoroutineScope, private val fetch: suspend (String) -> Chapter?,
    private val allowed: (String) -> Boolean, private val wifi: () -> Boolean
) {
    var segments by mutableStateOf(listOf(Segment(first)))
        private set
    var current by mutableStateOf(first)
    var position = resume
    var menu by mutableStateOf(false)
    var settings by mutableStateOf(false)
    val narration = Narration()
    val bookId = resume?.id ?: first.toc.ifEmpty { first.key }
    var status by mutableStateOf("")
    var recoveryUrl by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
    var foreground by mutableStateOf(true)
    private var job: Job? = null
    private val seen = mutableSetOf(first.key)
    private val prints = mutableSetOf(first.fingerprint)
    private var lastTrigger = ""
    val tail get() = segments.last().chapter
    suspend fun awaitLoad() { job?.join() }

    fun cancel() {
        job?.cancel()
        loading = false
        lastTrigger = ""
    }

    fun load(mode: Int, trigger: String = "") {
        val auto = trigger.isNotEmpty()
        if ((!foreground && !narration.playing) || loading || tail.next.isEmpty()) return
        if (auto && (status.isNotEmpty() || mode == 2 || mode == 1 && !wifi() || lastTrigger == trigger)) return
        val source = tail
        if (source.conflict || source.next in seen || !allowed(source.next)) {
            status = "无法确认阅读顺序，请查看原网页"
            return
        }
        lastTrigger = trigger
        loading = true
        recoveryUrl = ""
        status = ""
        job = scope.launch {
            try {
                val page = withTimeoutOrNull(10000) { fetch(source.next) }
                ensureActive()
                if (page == null) {
                    recoveryUrl = source.next
                    status = "加载失败，或需要在原网页验证"
                    return@launch
                }
                val type = transition(source,page,seen,prints)
                if (type == Transition.STOP) {
                    status = "章节顺序或内容异常，已暂停拼接"
                    return@launch
                }
                seen += page.key
                prints += page.fingerprint
                val next = Segment(page,type == Transition.CHAPTER,
                    if (type == Transition.PAGE) overlap(source,page) else 0)
                val updated = segments + next
                segments = if (updated.size > 12 && updated.first().chapter != current) updated.drop(1) else updated
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                recoveryUrl = source.next
                status = "加载失败，请重试"
            } finally {
                if (isActive) loading = false
            }
        }
    }
}

@Composable
fun Reader(s: Session, prefs: Preferences, update: (Preferences) -> Unit,
           save: (Progress) -> Unit, go: (String,Boolean) -> Unit, exit: () -> Unit,
           inShelf: Boolean, favorite: (Progress) -> Unit, control: (Boolean) -> Unit,
           voicePanel: @Composable (Narration,String) -> Unit) {
    val night = prefs.palette == 2 || prefs.palette == 3 && isSystemInDarkTheme()
    val paper = when { night -> Color(0xFF191E1D); prefs.palette == 1 -> Color(0xFFF4E9CF); else -> ivory }
    val fg = if (night) Color(0xFFCDCEC4) else Color(0xFF302F29)
    val accent = if (night) Color(0xFFAAD9B3) else pine
    val items = remember(s.segments,prefs.gentle) { rows(s.segments,prefs.gentle) }
    val index = remember(s) {
        val i = s.resume?.locate(s.first) ?: s.first.anchor
        if (i == 0 && s.resume == null) 0 else items.indexOfFirst { it.index >= i }.coerceAtLeast(0)
    }
    val state = rememberLazyListState(index,s.resume?.offset?.coerceIn(0,5000) ?: 0)
    val scope = rememberCoroutineScope()
    val current = s.current
    val n = s.narration
    LaunchedEffect(n.activeKey,items,s.foreground) {
        val target = items.indexOfFirst { it.key == n.activeKey }
        if (target >= 0) state.scrollToItem(target)
    }

    LaunchedEffect(items, prefs.preload, s.foreground) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .distinctUntilChanged().collect { (i,offset) ->
                if(n.playing || n.activeKey.isNotEmpty() && !s.foreground) return@collect
                val row = items.getOrNull(i) ?: return@collect
                val page = row.chapter
                s.current = page
                val n = row.index.coerceAtLeast(0)
                val progress = Progress(s.bookId,
                    s.first.book.ifEmpty { s.first.title },page.title,page.url,n,page.lines[n].hashCode(),offset)
                s.position = progress
                save(progress)
            }
    }
    LaunchedEffect(items,prefs.preload,s.foreground) {
        snapshotFlow {
            val info = state.layoutInfo
            if (info.visibleItemsInfo.isNotEmpty() && info.totalItemsCount == items.size + 1 &&
                state.firstVisibleItemIndex + info.visibleItemsInfo.size * 3 >= items.size)
                items.getOrNull(state.firstVisibleItemIndex)?.key else null
        }.collect { if (it != null) s.load(prefs.preload,it) }
    }
    Box(Modifier.fillMaxSize().background(paper).safeDrawingPadding()) {
        LazyColumn(Modifier.fillMaxSize(),state,contentPadding=PaddingValues(top=28.dp,
            bottom=if (n.activeKey.isNotEmpty()) 100.dp else 28.dp)) {
            items(items,key={ it.key }) { r ->
                val header = r.index < 0
                Column(Modifier.fillMaxWidth().background(if (n.activeKey==r.key) accent.copy(alpha=.11f) else Color.Transparent)
                    .clickable { s.menu = !s.menu }
                    .padding(horizontal=prefs.margin.dp,vertical=if (header) 20.dp else 6.dp)) {
                    if (header) Text(r.chapter.book.ifEmpty { r.chapter.url.substringAfter("://").substringBefore("/") },
                        color=accent,fontSize=13.sp,modifier=Modifier.padding(bottom=10.dp))
                    Text(if (header) r.text else "　　"+r.text, color=fg,
                        fontFamily=FontFamily.Serif, fontWeight=if (header) FontWeight.Bold else FontWeight.Normal,
                        fontSize=(prefs.size + if (header) 6 else 0).sp,
                        lineHeight=(prefs.size*prefs.leading + if (header) 8 else 0).sp)
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(when {
                        s.loading -> "正在接续…"
                        s.status.isNotEmpty() -> s.status
                        s.tail.conflict -> "发现多个后续链接"
                        s.tail.atLatest -> "已读到网站当前最新章"
                        s.tail.next.isEmpty() -> "未找到下一章"
                        else -> "已读至本页末尾"
                    },color=fg.copy(alpha=.7f),fontSize=14.sp)
                    Row {
                        if (!s.loading && s.tail.next.isNotEmpty()) TextButton({ s.load(prefs.preload) }) {
                            Text(if (s.status.isNotEmpty()) "重试" else "加载后续",color=accent)
                        }
                        if (s.recoveryUrl.isNotEmpty()) {
                            TextButton({ go(s.recoveryUrl,false) }) {
                                Text(if (s.tail.nextPage.isEmpty()) "打开下一章" else "打开下一页",color=accent)
                            }
                        } else TextButton({ go(s.tail.url,false) }) { Text("原网页",color=accent) }
                        TextButton({ s.menu=true }) { Text("菜单",color=accent) }
                    }
                }
            }
        }
        if (n.activeKey.isNotEmpty() && !s.menu) {
            Surface(Modifier.align(Alignment.BottomCenter),color=paper,shadowElevation=8.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(n.message.ifEmpty { if (n.playing) "正在朗读" else "已暂停" },Modifier.weight(1f),
                        color=fg,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    TextButton({ control(false) }) {
                        Text(if (n.playing) "暂停" else "继续",color=accent)
                    }
                    TextButton({n.panel=true}) { Text("播放器",color=accent) }
                    TextButton({control(true)}) { Text("结束",color=accent) }
                }
            }
        }
        if (s.menu) {
            Surface(color=paper,shadowElevation=5.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(exit) { Text("返回",color=accent) }
                    Column(Modifier.weight(1f)) {
                        Text(current.title,color=fg,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(current.url.substringAfter("://").substringBefore("/"),fontSize=11.sp,color=accent,maxLines=1)
                    }
                    TextButton({ s.position?.let(favorite) }) { Text(if (inShelf) "已收藏" else "加入书架",color=accent) }
                    TextButton({ go(current.url,false) }) { Text("原网页",color=accent) }
                }
            }
            Surface(Modifier.align(Alignment.BottomCenter),color=paper,shadowElevation=8.dp) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    fun navigate(url:String) {
                        control(true)
                        val target = items.indexOfFirst { it.chapter.key == url.substringBefore('#') }
                        if (target >= 0) {
                            s.menu=false
                            scope.launch { state.scrollToItem(target) }
                        } else go(url,true)
                    }
                    @Composable fun action(name:String, enabled:Boolean=true, click:()->Unit) {
                        TextButton(click,enabled=enabled,contentPadding=PaddingValues(4.dp)) {
                            Text(name,color=accent.copy(alpha=if (enabled) 1f else .38f))
                        }
                    }
                    action("上一章",current.previous.isNotEmpty()) { navigate(current.previous) }
                    action("目录") { go(current.toc.ifEmpty { current.url },false) }
                    val pageOnly=current.nextPage.isNotEmpty() && current.nextChapter.isEmpty()
                    action(if(pageOnly) "下一页" else "下一章",current.next.isNotEmpty() && !current.conflict) {
                        navigate(if(pageOnly) current.nextPage else current.nextChapter)
                    }
                    action("听书") { s.menu=false; n.panel=true }
                    action("外观") { s.settings=true }
                }
            }
        }
    }
    if (n.panel) voicePanel(n,items.getOrNull(state.firstVisibleItemIndex)?.key.orEmpty())
    if (s.settings) AlertDialog(onDismissRequest={ s.settings=false },title={ Text("阅读设置") },
        text={ Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("字号  " + prefs.size)
            Slider(prefs.size.toFloat(),{ update(prefs.copy(size=it.toInt())) },valueRange=14f..32f,steps=17)
            Options("主题",listOf("浅色","纸色","夜间","系统"),prefs.palette) { update(prefs.copy(palette=it)) }
            val heights = listOf(1.35f,1.65f,2f)
            Options("行距",listOf("紧凑","适中","宽松"),heights.indexOf(prefs.leading)) { update(prefs.copy(leading=heights[it])) }
            val widths = listOf(12,22,32)
            Options("边距",listOf("窄","中","宽"),widths.indexOf(prefs.margin)) { update(prefs.copy(margin=widths[it])) }
            Options("自动续读",listOf("始终","Wi-Fi","关闭"),prefs.preload) {
                s.cancel()
                update(prefs.copy(preload=it))
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("减少文字过滤",Modifier.weight(1f))
                Switch(prefs.gentle,{ control(true); update(prefs.copy(gentle=it)) })
            }
        } },confirmButton={ TextButton({ s.settings=false; s.menu=false }) { Text("完成") } })
}

@Composable
private fun Options(label:String, options:List<String>, selected:Int, choose:(Int)->Unit) {
    Text(label,modifier=Modifier.padding(top=8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, option ->
            Surface(onClick={ choose(i) },modifier=Modifier.weight(1f).height(48.dp),shape=RoundedCornerShape(12.dp),
                color=if (selected == i) pine else ivory,contentColor=if (selected == i) Color.White else ink) {
                Box(contentAlignment=Alignment.Center) { Text(option,fontSize=13.sp) }
            }
        }
    }
}
