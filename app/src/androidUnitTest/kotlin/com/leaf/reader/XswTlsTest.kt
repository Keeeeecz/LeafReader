package com.leaf.reader

import java.io.File
import java.security.cert.*
import java.time.Instant
import java.util.Date
import javax.net.ssl.*
import kotlin.test.*

class XswTlsTest {
    private fun certificate(path:String) = File(path).inputStream().use {
        CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
    }

    // Replay the 2026-12-26 public handshake against the phone's system root at
    // capture time. These public test certificates are never packaged in the APK.
    private val site=certificate("src/androidUnitTest/resources/xsw/site-2026.cer")
    private val root=certificate("src/androidUnitTest/resources/xsw/android-root.pem")
    private val issuer=certificate("src/androidMain/res/raw/certum_dv_tls_g2_r39.pem")

    private fun offlineVerifier(anchor:X509Certificate):X509ExtendedTrustManager {
        val pkix=PKIXBuilderParameters(setOf(TrustAnchor(anchor,null)),X509CertSelector()).apply {
            date=Date.from(Instant.parse("2026-12-26T14:00:00Z"))
            isRevocationEnabled=false // offline fixture only
        }
        val factory=TrustManagerFactory.getInstance("PKIX")
        factory.init(CertPathTrustManagerParameters(pkix))
        return factory.trustManagers.filterIsInstance<X509ExtendedTrustManager>().single()
    }

    @Test fun missingIssuerIsSuppliedWithoutTrustingIt() {
        val system=offlineVerifier(root)
        assertFailsWith<CertificateException> { system.checkServerTrusted(arrayOf(site),"RSA") }
        val fixed=CompletingTrustManager(system,issuer)
        fixed.checkServerTrusted(arrayOf(site),"RSA")
        fixed.checkServerTrusted(arrayOf(site,issuer),"RSA")
        assertEquals(listOf(root),fixed.acceptedIssuers.toList())
        assertTrue(site.subjectAlternativeNames.any { it[1]=="m.xsw.tw" })
    }

    @Test fun neitherWrongIssuerNorWrongRootCanPass() {
        assertFailsWith<CertificateException> {
            CompletingTrustManager(offlineVerifier(root),root).checkServerTrusted(arrayOf(site),"RSA")
        }
        val unrelated=certificate("src/androidUnitTest/resources/xsw/unrelated.pem")
        assertFailsWith<CertificateException> {
            CompletingTrustManager(offlineVerifier(unrelated),issuer).checkServerTrusted(arrayOf(site),"RSA")
        }
    }

    @Test fun transportIsLimitedToThePublicReader() {
        val chapter="https://m.xsw.tw/1742854/255023301.html"
        assertTrue(xswRequest(chapter,true,chapter,"GET"))
        assertTrue(xswRequest("https://m.xsw.tw/1742854/page-1.html",true,chapter,"GET"))
        assertTrue(xswRequest("https://m.xsw.tw/css/read.css",false,chapter,"GET"))
        assertFalse(xswRequest(chapter,true,chapter,"POST"))
        assertFalse(xswRequest(chapter.replace("https:","http:"),true,chapter,"GET"))
        assertFalse(xswRequest(chapter.replace("tw/","tw.example/"),true,chapter,"GET"))
        assertFalse(xswRequest(chapter.replace("tw/","tw:8443/"),true,chapter,"GET"))
        assertFalse(xswRequest("https://m.xsw.tw/login",true,chapter,"GET"))
        assertFalse(xswRequest("https://m.xsw.tw/js/app.js",false,"https://example.org/","GET"))
    }
}
