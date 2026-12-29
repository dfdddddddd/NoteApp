@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.example.noteapp.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlin.concurrent.AtomicReference
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import okio.ByteString.Companion.toByteString
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.credentialForTrust
import platform.Foundation.serverTrust
import platform.Security.SecCertificateCopyData
import platform.Security.SecCertificateRef
import platform.Security.SecTrustCopyCertificateChain
import platform.Security.SecTrustEvaluateWithError
import platform.Security.SecTrustRef

/** For iPad and iPhone, where the system asks about each server it does not trust by itself. */
class AppleNasLine(private val agreed: String?) : NasLine {
    private val turnedDown = AtomicReference<String?>(null)
    override fun takeTurnedDown(): String? = turnedDown.getAndSet(null)

    override val client: HttpClient = HttpClient(Darwin) {
        followRedirects = false
        engine {
            // Disks that sleep take a while to wake up.
            configureSession { timeoutIntervalForRequest = 120.0 }
            handleChallenge { _, _, challenge, answer ->
                val space = challenge.protectionSpace
                val trust = space.serverTrust
                if (space.authenticationMethod != NSURLAuthenticationMethodServerTrust || trust == null || SecTrustEvaluateWithError(trust, null)) {
                    answer(NSURLSessionAuthChallengePerformDefaultHandling, null)
                } else {
                    val fingerprint = fingerprintOf(trust)
                    if (fingerprint != null && fingerprint == agreed) {
                        answer(NSURLSessionAuthChallengeUseCredential, NSURLCredential.credentialForTrust(trust))
                    } else {
                        turnedDown.value = fingerprint
                        answer(NSURLSessionAuthChallengeCancelAuthenticationChallenge, null)
                    }
                }
            }
        }
    }

    override fun close() = client.close()

    /** The SHA-256 of the server's own certificate, the first of those it shows. */
    @Suppress("UNCHECKED_CAST")
    private fun fingerprintOf(trust: SecTrustRef): String? {
        val chain = SecTrustCopyCertificateChain(trust) ?: return null
        try {
            if (CFArrayGetCount(chain) == 0L) return null
            val data = SecCertificateCopyData(CFArrayGetValueAtIndex(chain, 0) as SecCertificateRef) ?: return null
            try {
                val bytes = CFDataGetBytePtr(data)?.readBytes(CFDataGetLength(data).toInt()) ?: return null
                return bytes.toByteString().sha256().hex().uppercase().chunked(2).joinToString(":")
            } finally { CFRelease(data) }
        } finally { CFRelease(chain) }
    }
}
