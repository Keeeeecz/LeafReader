package com.leaf.reader

import android.content.Context
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.FilterInputStream
import java.net.Socket
import java.net.URI
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.*

/**
 * m.xsw.tw currently serves only the leaf. Supply its public Certum intermediate
 * as untrusted chain material, never as a trust anchor. The platform still checks
 * the whole chain, and HttpsURLConnection retains its default hostname verifier.
 */
internal class CompletingTrustManager(
    private val platform: X509ExtendedTrustManager,
    private val issuer: X509Certificate
) : X509ExtendedTrustManager() {
    private fun complete(chain: Array<out X509Certificate>): Array<out X509Certificate> =
        if (chain.size == 1 && chain[0].issuerX500Principal == issuer.subjectX500Principal)
            arrayOf(chain[0], issuer) else chain

    override fun getAcceptedIssuers() = platform.acceptedIssuers
    override fun checkServerTrusted(chain: Array<out X509Certificate>, auth: String) =
        platform.checkServerTrusted(complete(chain),auth)
    override fun checkServerTrusted(chain: Array<out X509Certificate>, auth: String, socket: Socket) =
        platform.checkServerTrusted(complete(chain),auth,socket)
    override fun checkServerTrusted(chain: Array<out X509Certificate>, auth: String, engine: SSLEngine) =
        platform.checkServerTrusted(complete(chain),auth,engine)
    override fun checkClientTrusted(chain: Array<out X509Certificate>, auth: String) =
        platform.checkClientTrusted(chain,auth)
    override fun checkClientTrusted(chain: Array<out X509Certificate>, auth: String, socket: Socket) =
        platform.checkClientTrusted(chain,auth,socket)
    override fun checkClientTrusted(chain: Array<out X509Certificate>, auth: String, engine: SSLEngine) =
        platform.checkClientTrusted(chain,auth,engine)
}

private val bookPath = Regex("""/\d+/(?:\d+(?:_\d+)?\.html|page-\d+\.html)?""")
private val staticPath = Regex("""/[a-zA-Z0-9_./-]+\.(?:css|js|png|jpg|svg|woff2?)""")

internal fun xswRequest(url:String,main:Boolean,document:String,method:String):Boolean {
    if(method!="GET" || !url.startsWith("https://m.xsw.tw/") || !secure(url)) return false
    val path=URI(url).rawPath
    if(".." in path) return false
    if(main) return bookPath.matches(path)
    return document.startsWith("https://m.xsw.tw/") && secure(document) &&
        bookPath.matches(URI(document).rawPath) && staticPath.matches(path)
}

internal class XswTransport(context:Context) {
    private val resources=context.applicationContext.resources
    private val sockets by lazy {
        val ca=resources.openRawResource(R.raw.certum_dv_tls_g2_r39).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }
        val factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val platform=factory.trustManagers.filterIsInstance<X509ExtendedTrustManager>().single()
        SSLContext.getInstance("TLS").apply {
            init(null,arrayOf<TrustManager>(CompletingTrustManager(platform,ca)),null)
        }.socketFactory
    }

    // Called on WebView's request thread. Never replay cookies, POSTs, arbitrary
    // URLs or redirects. On failure WebView gets its normal network/error path.
    fun intercept(document:String,request:WebResourceRequest):WebResourceResponse? {
        val url=request.url.toString()
        if(!xswRequest(url,request.isForMainFrame,document,request.method)) return null
        var connection:HttpsURLConnection?=null
        var handedOff=false
        return try {
            val conn=URI(url).toURL().openConnection() as HttpsURLConnection
            connection=conn
            conn.sslSocketFactory=sockets
            conn.instanceFollowRedirects=false
            conn.connectTimeout=4500
            conn.readTimeout=5500
            conn.setRequestProperty("Accept-Encoding","identity")
            for(name in listOf("User-Agent","Accept","Accept-Language")) {
                request.requestHeaders[name]?.let { conn.setRequestProperty(name,it) }
            }
            val status=conn.responseCode
            if(request.isForMainFrame) Log.i("LeafBrowser","m.xsw.tw HTTPS status=$status")
            if(status in 300..399 || status !in 200..599) return null
            val mime=conn.contentType?.substringBefore(';')?.trim() ?: "application/octet-stream"
            if(request.isForMainFrame && !mime.equals("text/html",true)) return null
            val headers=conn.headerFields.entries.filter { it.key!=null && it.value.isNotEmpty() }
                .filterNot { it.key.lowercase() in setOf("connection","transfer-encoding","set-cookie") }
                .associate { it.key to it.value.joinToString(", ") }
            val input=(if(status>=400) conn.errorStream else conn.inputStream) ?: return null
            val stream=object:FilterInputStream(input) {
                override fun close() {
                    try { super.close() } finally { conn.disconnect() }
                }
            }
            val response=WebResourceResponse(mime,if(mime.startsWith("text/")) "UTF-8" else null,
                status,if(status==200) "OK" else "HTTP $status",headers,stream)
            handedOff=true
            response
        } catch(e:Exception) {
            if(request.isForMainFrame) Log.w("LeafBrowser","m.xsw.tw HTTPS: "+e.javaClass.simpleName)
            null
        } finally {
            if(!handedOff) connection?.disconnect()
        }
    }
}
