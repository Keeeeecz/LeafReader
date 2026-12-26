package com.leaf.reader

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.net.URI

const val sample = "https://demo.invalid/leaf/1"
fun secure(raw: String): Boolean = runCatching {
    val uri = URI(raw)
    raw.length <= 4096 && uri.scheme.equals("https",true) && !uri.host.isNullOrEmpty() &&
        uri.userInfo == null && uri.port in -1..65535 && '\\' !in raw
}.getOrDefault(false)
fun origin(url: String) = Uri.parse(url).let { it.host?.lowercase() to (if (it.port < 0) 443 else it.port) }

enum class Navigation { ALLOW, BLOCK, CONFIRM }

private val articlePath=Regex("""/book/\d+/\d+(?:_\d+)?\.html""")
fun staticChapter(url:String):Boolean {
    if (isXswChapter(url)) return secure(url)
    if (!url.startsWith("https://m.biqvge99.cc/") || !secure(url)) return false
    return articlePath.matches(URI(url).rawPath)
}

// This template ships the complete chapter and navigation in the initial HTML.
// Avoid the blocking third-party script chain, but keep the book's CSS and links.
fun skipResource(document:String,resource:String):Boolean {
    if (!staticChapter(document)) return false
    if (!secure(resource)) return true
    val target=URI(resource)
    if (target.host!=URI(document).host || target.port !in listOf(-1,443)) return true
    return if(isXswChapter(document)) target.path=="/tj.js"
        else target.path in setOf("/js/dj1.js","/js/dj2.js","/js/pfad.js")
}

internal fun retryDelay(url:String,method:String,code:Int,attempt:Int):Long? {
    if (method!="GET" || !staticChapter(url)) return null
    if (code !in setOf(WebViewClient.ERROR_CONNECT,WebViewClient.ERROR_IO,WebViewClient.ERROR_TIMEOUT,
            WebViewClient.ERROR_FAILED_SSL_HANDSHAKE,WebViewClient.ERROR_UNKNOWN)) return null
    return listOf(400L,1000L,2200L).getOrNull(attempt)
}

// This site sends the phone's stock WebView UA to a third-party landing page.
// Identify our reader directly, without relaxing the navigation policy.
fun readerAgent(url: String, retry: Boolean = false): String? {
    if (!secure(url)) return null
    return if (retry || URI(url).host.lowercase() in setOf("www.zenshu.net","zenshu.net"))
        "LeafReader/0.2.1 (Android; text reader)" else null
}

// App-initiated loadUrl does not enter shouldOverrideUrlLoading. A web page
// may follow an explicit tap, not replace itself on a timer or bounce off-site.
fun navigation(from: String, to: String, gesture: Boolean, redirect: Boolean): Navigation {
    if (!secure(to) || !secure(from)) return Navigation.BLOCK
    val source = URI(from)
    val target = URI(to)
    val same = source.host.equals(target.host,true) &&
        source.port.let { if (it < 0) 443 else it } == target.port.let { if (it < 0) 443 else it }
    return when {
        redirect -> if (same) Navigation.ALLOW else Navigation.BLOCK
        !gesture -> Navigation.BLOCK
        same -> Navigation.ALLOW
        else -> Navigation.CONFIRM
    }
}

@Suppress("SetJavaScriptEnabled")
class Browser(
    private val context: Context, private val scope: CoroutineScope,
    val start: (String) -> Unit, val found: (Chapter?) -> Unit,
    val error: (String) -> Unit, val progress: (Int) -> Unit,
    val confirm: (String) -> Unit, val blocked: (String) -> Unit,
    val networkStatus:(String)->Unit = {}
) {
    private val script = context.assets.open("extract.js").bufferedReader().use { it.readText() }
    private val xsw = XswTransport(context)
    private var probe: Job? = null
    @Volatile private var active = true
    @Volatile private var lastUrl = ""
    private var failed = false
    private var retryJob:Job?=null
    private var retries=0
    private var certificateRejected=false
    private var detected=false
    private fun stopRetry() {
        retryJob?.cancel()
        retryJob=null
        retries=0
        networkStatus("")
    }
    private fun emptyResource()=WebResourceResponse("text/plain","UTF-8",ByteArrayInputStream(byteArrayOf()))
    private val readerHosts = mutableSetOf<Pair<String?,Int>>()

    fun open(url: String, retry: Boolean = false) {
        require(secure(url))
        stopRetry()
        failed=false
        certificateRejected=false
        detected=false
        val site=origin(url)
        if (retry) readerHosts.add(site)
        lastUrl=url
        probe?.cancel()
        view.settings.userAgentString=readerAgent(url,site in readerHosts)
        view.loadUrl(url)
    }

    private fun local(uri: Uri): WebResourceResponse? {
        if (uri.host != "demo.invalid") return null
        val id = uri.lastPathSegment?.takeIf { it in listOf("1","2","3","4","index") } ?: "index"
        return WebResourceResponse("text/html","UTF-8",context.assets.open("sample/$id.html"))
    }

    private fun make() = WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            setSupportMultipleWindows(true)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
        setDownloadListener { _,_,_,_,_ -> }
    }

    val view: WebView by lazy { make().apply {
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, value: Int) { if (active) progress(value) }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!active || !secure(request.url.toString())) {
                    if (active && request.isForMainFrame) error("仅支持安全的 HTTPS 网页")
                    return true
                }
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                return when (navigation(lastUrl,url,request.hasGesture(),request.isRedirect)) {
                    Navigation.ALLOW -> {
                        stopRetry()
                        lastUrl=url
                        false
                    }
                    Navigation.BLOCK -> {
                        if (request.isRedirect) {
                            Log.i("LeafBrowser","Blocked redirect: "+Uri.parse(lastUrl).host+" -> "+request.url.host)
                            blocked(request.url.host.orEmpty())
                        }
                        true
                    }
                    Navigation.CONFIRM -> { confirm(url); true }
                }
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // POST submissions bypass shouldOverrideUrlLoading.
                if (request.isForMainFrame && request.method != "GET" &&
                    (!active || !request.hasGesture() || origin(lastUrl) != origin(request.url.toString()))) {
                    return WebResourceResponse("text/plain","UTF-8",204,"No Content",emptyMap(),null)
                }
                if(!request.isForMainFrame && skipResource(lastUrl,request.url.toString())) return emptyResource()
                return local(request.url) ?: xsw.intercept(lastUrl,request)
            }
            override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) {
                probe?.cancel()
                if(url!=lastUrl) stopRetry()
                failed = false
                detected=false
                certificateRejected=false
                lastUrl = url
                if (active && secure(url)) start(url)
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, reload: Boolean) {
                if (active && secure(url) && lastUrl != url) {
                    stopRetry()
                    lastUrl = url
                    start(url)
                    scan()
                }
            }
            override fun onPageCommitVisible(view:WebView,url:String) {
                if(active && !failed && url==lastUrl && staticChapter(url)) {
                    stopRetry()
                    if(!detected && probe?.isActive!=true) scan()
                }
            }
            override fun onPageFinished(view: WebView, url: String) {
                if (active && !failed && secure(url) && view.url == url && lastUrl==url) {
                    stopRetry()
                    if(!detected && probe?.isActive!=true) scan()
                }
            }
            override fun onReceivedSslError(view:WebView,handler:SslErrorHandler,ssl:SslError) {
                if(ssl.url==lastUrl) {
                    certificateRejected=true
                    failed=true
                    stopRetry()
                    networkStatus("证书校验失败，已停止加载")
                }
                handler.cancel()
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                if (!active || !request.isForMainFrame || certificateRejected) return
                val url=request.url.toString()
                if (lastUrl.substringBefore('#')!=url.substringBefore('#') || retryJob?.isActive==true) return
                failed=true
                probe?.cancel()
                val wait=retryDelay(url,request.method,e.errorCode,retries)
                Log.i("LeafBrowser","Main "+request.url.host+" error="+e.errorCode+" retry="+retries)
                if(wait==null) {
                    val msg=if(retries>0) "多次连接失败，请尝试切换网络后重试" else "网页加载失败，请检查网址或网络"
                    networkStatus(msg)
                    error(msg)
                    return
                }
                retries++
                networkStatus("连接中断，正在重试（"+retries+"/3）")
                val original=lastUrl
                retryJob=scope.launch {
                    delay(wait)
                    if(active && failed && !certificateRejected && lastUrl==original) {
                        failed=false
                        view.loadUrl(original)
                    }
                }
            }
        }
    }

    }

    suspend fun read(web: WebView): Chapter? {
        val url = web.url ?: return null
        if (!secure(url)) return null
        val raw = suspendCancellableCoroutine<String> { cont ->
            val query=if(staticChapter(url)) "document.readyState === 'loading' ? null : (\n"+script+"\n)" else script
            web.evaluateJavascript(query) { value ->
                if (cont.isActive) cont.resumeWith(Result.success(value ?: "null"))
            }
        }
        if (raw.length > 1800000 || web.url != url) return null
        val chapter=runCatching { Json.decodeFromString<Chapter>(raw) }.getOrNull()
            ?.takeIf { it.valid() && it.url == url } ?: return null
        if (!isXswChapter(url)) return chapter
        val converted=withContext(Dispatchers.Default) { Player.chinese.chapter(chapter) }
        return converted.takeIf { web.url==url }
    }

    private fun scan() {
        probe?.cancel()
        val target=lastUrl
        probe = scope.launch {
            var last: Chapter? = null
            repeat(10) {
                delay(if(staticChapter(target) && it<3) 220 else 500)
                if(!active || failed || target!=lastUrl || view.url!=target) return@launch
                val page = read(view)
                if (page != null && page.fingerprint == last?.fingerprint && page.likely) {
                    detected=true
                    found(page)
                    return@launch
                }
                last = page
            }
            found(last)
        }
    }

    // Retry only transport failures, never an HTTP rejection or an untrusted certificate.
    suspend fun fetch(url: String): Chapter? {
        require(secure(url))
        var attempt=0
        while(true) {
            try { return fetchOnce(url) }
            catch(e:TransportFailure) {
                val wait=retryDelay(url,"GET",e.code,attempt++) ?: return null
                Log.i("LeafBrowser","Reading "+Uri.parse(url).host+" error="+e.code+" retry="+attempt)
                delay(wait)
            }
        }
    }
    private class TransportFailure(val code:Int):Exception()
    private suspend fun fetchOnce(url:String):Chapter? {
        val web = make()
        val ready = CompletableDeferred<Boolean>()
        val expected = origin(url)
        var rejected=false
        try {
            web.settings.userAgentString=readerAgent(url,expected in readerHosts)
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.isForMainFrame) ready.complete(false)
                    return true
                }
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url.toString()
                    if (request.method != "GET" || !secure(u) || origin(u) != expected ||
                        (request.isForMainFrame && u.substringBefore('#') != url.substringBefore('#')) ||
                        (!request.isForMainFrame && skipResource(url,u))) {
                        return emptyResource()
                    }
                    return local(request.url) ?: xsw.intercept(url,request)
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, e: WebResourceError) {
                    if (request.isForMainFrame) {
                        rejected=true
                        ready.completeExceptionally(TransportFailure(e.errorCode))
                    }
                }
                override fun onReceivedSslError(view:WebView,handler:SslErrorHandler,ssl:SslError) {
                    if(ssl.url==url) { rejected=true; ready.complete(false) }
                    handler.cancel()
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, e: WebResourceResponse) {
                    if (request.isForMainFrame) { rejected=true; ready.complete(false) }
                }
                override fun onPageCommitVisible(view:WebView,u:String) {
                    if(u==url && staticChapter(u)) ready.complete(true)
                }
                override fun onPageFinished(view: WebView, u: String) { ready.complete(u == url) }
            }
            web.loadUrl(url)
            if (!ready.await()) return null
            var previous: Chapter? = null
            repeat(10) {
                if(rejected || web.url!=url) return null
                val page = read(web)
                if (page != null && page.fingerprint == previous?.fingerprint) return page
                previous = page
                delay(if(staticChapter(url) && it<3) 220 else 500)
            }
            return null
        } finally {
            web.webViewClient=WebViewClient()
            web.stopLoading()
            // Leave Chromium's callback stack before disposing its view.
            Handler(Looper.getMainLooper()).post { web.destroy() }
        }
    }

    fun pause() {
        active = false
        stopRetry()
        probe?.cancel()
        view.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(m){m.pause()})",null)
        view.onPause()
    }
    fun resume() { active = true; view.onResume() }
    fun destroy() { active=false; stopRetry(); probe?.cancel(); view.stopLoading(); view.destroy() }
}
