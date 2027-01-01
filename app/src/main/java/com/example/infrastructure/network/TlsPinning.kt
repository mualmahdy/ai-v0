package com.example.infrastructure.network

import okhttp3.CertificatePinner
import okhttp3.OkHttpClient
import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Certificate pinning for the sandbox runner over https (contract AI-V0-SEC-SBX-02 §A1): the user
 * approves the runner once — the server certificate's public key is recorded then and pinned in the
 * trust record — and every later connection to that endpoint must present the same key. Loopback
 * (USB) endpoints carry no pin; the bearer token is the shared secret there.
 */
object TlsPinning {

    /** Platform validation PLUS a record of the leaf certificate the server presented. */
    class RecordingTrustManager(private val trustStore: KeyStore? = null) : X509TrustManager {
        private val platform = platformTrustManager(trustStore)
        val lastLeafPin = AtomicReference<String?>()

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = platform.checkClientTrusted(chain, authType)

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            platform.checkServerTrusted(chain, authType)
            chain.firstOrNull()?.let { lastLeafPin.set(pin(it)) }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = platform.acceptedIssuers
    }

    /** OkHttp pin of a certificate: base64(SHA-256(SubjectPublicKeyInfo)). */
    fun pin(certificate: X509Certificate): String =
        "sha256/" + Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded)
        )

    fun hostOf(endpoint: String): String? = runCatching { URI(endpoint).host }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * Installs the recording trust manager (so an approval can observe the certificate) and, when
     * [pin] is given, a pinner that rejects any other key for this endpoint.
     */
    fun apply(builder: OkHttpClient.Builder, endpoint: String, pin: String?, trustStore: KeyStore? = null): RecordingTrustManager {
        val recorder = RecordingTrustManager(trustStore)
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(recorder), null)
        builder.sslSocketFactory(context.socketFactory, recorder)
        if (pin != null) {
            val host = requireNotNull(hostOf(endpoint)) { "no host in endpoint" }
            builder.certificatePinner(CertificatePinner.Builder().add(host, pin).build())
        }
        return recorder
    }

    /** The platform's trust decision, or an explicit trust store (used by the live integration test). */
    private fun platformTrustManager(trustStore: KeyStore?): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(trustStore)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    @Throws(CertificateException::class)
    fun requirePin(observed: String?, expected: String) {
        if (observed == null || observed != expected) {
            throw CertificateException("runner certificate does not match the approved one")
        }
    }
}
