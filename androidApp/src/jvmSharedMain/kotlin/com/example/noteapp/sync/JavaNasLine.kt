package com.example.noteapp.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/** The SHA-256 of a certificate, as browsers and a NAS show it. */
fun fingerprintOf(certificate: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(certificate).joinToString(":") { "%02X".format(it) }

/** For Android and computers. */
class JavaNasLine(
    private val agreed: String?,
    private val system: X509TrustManager = trustedBySystem(),
) : NasLine {
    private val turnedDown = AtomicReference<String?>()
    override fun takeTurnedDown(): String? = turnedDown.getAndSet(null)

    private fun fingerprintOf(chain: Array<out X509Certificate>?): String =
        fingerprintOf((chain?.firstOrNull() ?: throw CertificateException("no certificate")).encoded)

    /**
     * Asks the system, and only when that says no whether it is the very certificate that was agreed to.
     * Android's own wants to know the server's name too, which it takes from the connection.
     */
    private val trust = object : X509ExtendedTrustManager() {
        private fun check(chain: Array<out X509Certificate>?, bySystem: () -> Unit) {
            val fingerprint = fingerprintOf(chain)
            if (fingerprint == agreed) return
            try {
                bySystem()
            } catch (no: CertificateException) {
                turnedDown.set(fingerprint)
                throw no
            }
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain) {
            if (system is X509ExtendedTrustManager) system.checkServerTrusted(chain, authType, socket) else system.checkServerTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain) {
            if (system is X509ExtendedTrustManager) system.checkServerTrusted(chain, authType, engine) else system.checkServerTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain) { system.checkServerTrusted(chain, authType) }

        // Nobody connects to the app this way.
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = throw CertificateException()
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = throw CertificateException()
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException()
        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
    }

    /** At home a NAS goes by a number, which is not what its certificate says. The agreed one is known by itself. */
    private val names = HostnameVerifier { host, session ->
        val fingerprint = runCatching { fingerprintOf((session.peerCertificates.first() as X509Certificate).encoded) }.getOrNull()
        when {
            fingerprint != null && fingerprint == agreed -> true
            USUAL_NAMES.verify(host, session) -> true
            else -> { turnedDown.set(fingerprint); false }
        }
    }

    override val client: HttpClient = HttpClient(OkHttp) {
        followRedirects = false
        engine {
            config {
                sslSocketFactory(SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory, trust)
                hostnameVerifier(names)
                followRedirects(false)
                followSslRedirects(false)
                connectTimeout(15, TimeUnit.SECONDS)
                // Disks that sleep take a while to wake up, and big files to be put away.
                readTimeout(2, TimeUnit.MINUTES)
                writeTimeout(1, TimeUnit.MINUTES)
            }
        }
    }

    override fun close() = client.close()

    private companion object {
        val USUAL_NAMES: HostnameVerifier = OkHttpClient().hostnameVerifier

        fun trustedBySystem(): X509TrustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
    }
}
