package com.leaf.reader

import android.content.*
import android.net.*
import android.os.Bundle
import android.webkit.*
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class MainActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store by lazy { getSharedPreferences("reading", MODE_PRIVATE) }
    private lateinit var browser: Browser
    private val prefs get()=Player.prefs
    private val history get()=Player.history
    private val shelf get()=Player.shelf
    private var showShelf by mutableStateOf(false)
    private var external by mutableStateOf("")
    private var blockedHost by mutableStateOf("")
    private var connectionMessage by mutableStateOf("")
    private var direct by mutableStateOf<Progress?>(null)
    private var failed by mutableStateOf(false)
    private var directJob: Job? = null
    private val speaker get()=Player.speaker
    private var session by mutableStateOf<Session?>(null)
    private var preview by mutableStateOf<Chapter?>(null)
    private var address by mutableStateOf("")
    private var choices by mutableStateOf(listOf<String>())
    private var candidate by mutableStateOf<Chapter?>(null)
    private var percent by mutableIntStateOf(0)
    private var autoUrl = ""
    private var pending: Job? = null
    private var backToReading: Session? = null

    private fun toast(message: String) = Toast.makeText(this,message,Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Player.init(this)
        if (Player.active!=null) returnToBook(intent.action==Player.OPEN)
        browser = Browser(this,scope,
            start = { url ->
                if (address.isNotEmpty()) {
                    blockedHost=""
                    address=url
                    candidate=null
                    preview=null
                    percent=0
                }
            },
            found = { page ->
                candidate=page
                if (autoUrl.isNotEmpty()) {
                    val expected=autoUrl
                    autoUrl=""
                    if (page?.likely == true && page.key == expected.substringBefore('#')) enter(page)
                    else toast("未能自动恢复，请检查原网页")
                }
            },
            error = { autoUrl=""; toast(it) },
            progress = { percent=it },
            confirm = { if (session == null && external.isEmpty()) external=it },
            blocked = { host ->
                if (session == null && address.isNotEmpty()) {
                    blockedHost=host
                    percent=0
                    autoUrl=""
                }
            },networkStatus={ connectionMessage=it })
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=pine,background=ivory,surface=ivory,onSurface=ink)) {
                Surface(Modifier.fillMaxSize()) { App() }
            }
        }
        if(savedInstanceState==null || session==null) receive(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    private fun returnToBook(panel:Boolean) {
        val current=Player.active ?: return
        if (::browser.isInitialized) browser.pause()
        directJob?.cancel()
        direct=null
        external=""
        preview=null
        backToReading=null
        session=current
        address=current.current.url
        if(panel) current.narration.panel=true
    }

    private fun receive(intent: Intent) {
        if (intent.action==Player.OPEN) { returnToBook(true); return }
        if (intent.action != Intent.ACTION_SEND) return
        val raw = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val urls = Regex("""https?://[^\s<>"，。！？、）】]+""",RegexOption.IGNORE_CASE)
            .findAll(raw).map { it.value.trimEnd('.',',',')') }.distinct().take(20).toList()
        when (urls.size) {
            0 -> toast("分享内容中未找到网页链接")
            1 -> open(urls.first())
            else -> choices=urls
        }
    }

    // Read the saved URL in an isolated WebView. A failed fetch must never
    // show the source site unless the reader explicitly requests it.
    private fun continueBook(point: Progress) {
        if (!secure(point.url)) { toast("保存的网址无效"); return }
        if (Player.active?.bookId==point.id) { returnToBook(false); return }
        closeReader()
        browser.pause()
        backToReading=null
        direct=point
        failed=false
        address=point.url
        directJob=scope.launch {
            val page=try {
                withTimeoutOrNull(15000) { browser.fetch(point.url) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { null }
            ensureActive()
            if (page != null && page.key == point.url.substringBefore('#') &&
                (page.likely || page.containsParagraph(point.hash))) {
                enter(page,point)
                direct=null
            } else failed=true
        }
    }

    private fun open(raw: String, auto: Boolean=false) {
        val value = raw.trim()
        val url = when {
            value.startsWith("http://",true) -> "https://" + value.drop(7)
            "://" !in value -> "https://$value"
            else -> value
        }
        if (!secure(url)) { toast("请输入有效的 HTTPS 网址"); return }
        closeReader()
        backToReading=null
        autoUrl=if (auto) url else ""
        candidate=null
        address=url
        browser.resume()
        browser.open(url)
    }

    private fun enter(page: Chapter, saved: Progress? = null) {
        browser.pause()
        preview=null
        val point = saved?.takeIf { it.url.substringBefore('#') == page.key }
        if (point != null && !page.containsParagraph(point.hash))
            toast("原文有变化，已定位到附近段落")
        session=Player.attach(page,point)
        backToReading=null
    }

    private fun closeReader() {
        directJob?.cancel()
        direct=null
        external=""
        blockedHost=""
        pending?.cancel()
        session?.position?.let(::persist)
        if(Player.active?.narration?.activeKey.isNullOrEmpty()) Player.detach()
        session=null
    }

    private fun website(url:String,auto:Boolean) {
        if (!secure(url)) { toast("没有可用的网页链接"); return }
        val old=session
        if (!auto && address==url && url == browser.view.url) {
            closeReader()
            candidate=old?.current
            browser.resume()
            return
        }
        open(url,auto)
        if (!auto && old != null && url == old.current.toc) backToReading=old
    }

    private fun home() {
        closeReader()
        address=""
        autoUrl=""
        backToReading=null
        browser.pause()
        browser.view.stopLoading()
        browser.view.clearHistory()
    }

    private fun persist(p:Progress)=Player.save(p)
    private fun writeShelf(items:List<Progress>)=Player.writeShelf(items)
    private fun writeHistory(items:List<Progress>)=Player.writeHistory(items)

    private fun favorite(p:Progress) {
        if (!p.canStore()) { toast("含临时凭证的网址无法保存"); return }
        val remove=shelf.any { it.id==p.id }
        writeShelf(if (remove) shelf.filterNot { it.id==p.id } else shelf.withProgress(p,true))
        toast(if (remove) "已移出书架" else "已加入书架")
    }

    override fun onPause() {
        pending?.cancel()
        session?.apply {
            foreground=false
            if (!narration.playing) cancel()
            position?.let(::persist)
        }
        browser.view.onPause()
        super.onPause()
    }
    override fun onResume() {
        super.onResume()
        session?.foreground=true
        if (speaker.refresh) { speaker.refresh=false; speaker.prepare(true) }
        if (session == null && direct==null && address.isNotEmpty()) browser.resume()
        if (session!=null && Player.service==null && Player.active===session) {
            startService(Intent(this,ListeningService::class.java).setAction("attach"))
        }
    }
    override fun onDestroy() {
        scope.cancel()
        browser.destroy()
        super.onDestroy()
    }

    private fun back() {
        val s=session
        when {
            direct != null -> home()
            s?.narration?.panel == true -> s.narration.panel=false
            s?.settings == true -> s.settings=false
            s?.menu == true -> s.menu=false
            s != null -> home()
            backToReading != null -> {
                val old=backToReading!!
                enter(old.current,old.position)
            }
            browser.view.canGoBack() -> { autoUrl=""; browser.view.goBack() }
            else -> home()
        }
    }

    @Composable
    private fun App() {
        BackHandler(address.isNotEmpty()) { back() }
        val reading = session
        if (reading != null) {
            key(reading) {
                Reader(reading,prefs,{ Player.prefs=it; store.edit().putString("prefs",Json.encodeToString(it)).apply() },
                    { p -> pending?.cancel(); pending=scope.launch { delay(900); if(!reading.narration.playing) { persist(p); Player.service?.publish() } } },
                    ::website,::home,shelf.any { it.id==reading.bookId },::favorite,
                    { if (it) Player.service?.end() else if (reading.narration.playing) Player.service?.pause() else Player.play() },
                    { _,key -> AudioPlayer(reading,key,speaker) })
            }
        } else if (direct != null) {
            val point=direct!!
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
                verticalArrangement=Arrangement.Center,horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
                Text(point.name,style=MaterialTheme.typography.titleLarge)
                Text(point.title,Modifier.padding(vertical=12.dp))
                if (!failed) {
                    CircularProgressIndicator()
                    Text("正在恢复阅读位置…",Modifier.padding(16.dp))
                } else {
                    Text("未能加载正文，请检查网络或在原站完成验证。")
                    Button({ continueBook(point) }) { Text("重试") }
                    TextButton({ open(point.url) }) { Text("查看原网页") }
                }
                TextButton(::home) { Text("返回首页") }
            }
        } else if (address.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
            Home(history,shelf,::favorite,showShelf,{showShelf=it},{ open(it) },::continueBook,{ writeHistory(history-it) },
                { writeHistory(emptyList()); browser.view.clearHistory() },
                {
                    CookieManager.getInstance().removeAllCookies(null)
                    WebStorage.getInstance().deleteAllData()
                    browser.view.clearCache(true)
                    toast("已清除网站数据")
                })
            }
            Player.active?.takeIf { it.narration.activeKey.isNotEmpty() }?.let { current ->
                Surface(onClick={ returnToBook(true) },color=pine) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                        verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                        Text(current.current.title,Modifier.weight(1f),color=ivory,maxLines=1)
                        TextButton({ if(current.narration.playing) Player.service?.pause() else Player.play() }) {
                            Text(if(current.narration.playing) "暂停" else "播放",color=ivory)
                        }
                        TextButton({ Player.detach() }) { Text("结束",color=ivory) }
                    }
                }
            }
            }
        } else {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    TextButton(::home) { Text("首页") }
                    Text(Uri.parse(address).host.orEmpty(),Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                    TextButton({ browser.open(address) }) { Text("刷新") }
                }
                if (blockedHost.isNotEmpty()) {
                    Surface(color=MaterialTheme.colorScheme.secondaryContainer) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text("已拦截网站自动跳转至 "+blockedHost,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Row {
                                TextButton({ blockedHost=""; browser.open(address,retry=true) }) { Text("用阅读器标识重试原网址") }
                                TextButton({ blockedHost="" }) { Text("关闭") }
                            }
                        }
                    }
                }
                if (percent in 1..99) LinearProgressIndicator({ percent/100f },Modifier.fillMaxWidth())
                if(connectionMessage.isNotEmpty()) {
                    Text(connectionMessage,Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),
                        color=MaterialTheme.colorScheme.primary)
                }
                AndroidView(factory={ browser.view },modifier=Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                    TextButton(::back) { Text(if (backToReading != null) "返回阅读" else "返回") }
                    Button({
                        scope.launch {
                            val page = browser.read(browser.view)
                            if (session == null && address.isNotEmpty()) when {
                                page == null -> toast("暂未找到可读正文，请等网页加载后重试")
                                page.likely -> enter(page)
                                else -> preview=page
                            }
                        }
                    }) { Text(if (candidate?.likely == true) "纯净阅读" else "尝试提取正文") }
                }
            }
        }
        if (external.isNotEmpty()) AlertDialog(onDismissRequest={external=""},
            title={Text("即将离开当前网站")},text={Text(Uri.parse(external).host.orEmpty())},
            confirmButton={TextButton({open(external)}) {Text("打开")} },
            dismissButton={TextButton({external=""}) {Text("留在此页")} })
        preview?.let { page ->
            AlertDialog(onDismissRequest={preview=null},title={ Text(page.title,maxLines=2) },
                text={ Text(page.lines.take(3).joinToString("\n").take(300)) },
                confirmButton={ TextButton({enter(page)}) {Text("开始阅读")} },
                dismissButton={ TextButton({preview=null}) {Text("返回网页")} })
        }
        if (choices.isNotEmpty()) AlertDialog(onDismissRequest={choices=emptyList()},title={ Text("选择网页") },
            text={ androidx.compose.foundation.lazy.LazyColumn {
                items(choices.size) { i ->
                    val url=choices[i]
                    TextButton({ choices=emptyList();open(url) }) { Text(url,maxLines=3) }
                }
            } },confirmButton={TextButton({choices=emptyList()}) { Text("取消") }})
    }
}
