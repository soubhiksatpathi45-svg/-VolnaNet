package com.example

import android.net.VpnService
import android.os.Build
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.conscrypt.Conscrypt
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.Security
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * DNS-over-HTTPS (DoH) client for AdGuard DNS.
 *
 * - Installs Conscrypt on Android 7.0–9 (API 24–28) so TLS 1.2/1.3 handshakes
 *   with dns.adguard.com succeed reliably.
 * - Routes every upstream socket through [VpnService.protect] to prevent VPN loops.
 * - Uses static AdGuard bootstrap IPs for dns.adguard.com / dns.adguard-dns.com
 *   so DoH resolution never deadlocks on the virtual TUN DNS server.
 * - Falls back seamlessly from primary to secondary AdGuard DoH endpoint.
 */
class AdGuardDnsClient(
    private val vpnService: VpnService,
) {

    private val okHttpClient: OkHttpClient

    init {
        val conscryptProvider = ensureConscryptInstalled()
        val builder = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .socketFactory(ProtectedSocketFactory(vpnService))
            .dns(AdGuardBootstrapDns())
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && conscryptProvider != null) {
            try {
                val trustManagerFactory = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm(),
                )
                trustManagerFactory.init(null as KeyStore?)
                val trustManagers = trustManagerFactory.trustManagers
                val x509TrustManager = trustManagers.firstOrNull { it is X509TrustManager }
                    as? X509TrustManager

                if (x509TrustManager != null) {
                    val sslContext = runCatching {
                        SSLContext.getInstance("TLSv1.3", conscryptProvider)
                    }.getOrElse {
                        SSLContext.getInstance("TLS", conscryptProvider)
                    }
                    sslContext.init(null, arrayOf(x509TrustManager), null)
                    builder.sslSocketFactory(sslContext.socketFactory, x509TrustManager)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Falling back to default SSLSocketFactory with Conscrypt provider", t)
            }
        }

        okHttpClient = builder.build()
    }

    /**
     * Forwards raw binary DNS wire-format bytes to AdGuard DNS-over-HTTPS.
     * Tries the primary endpoint first, falling back to the secondary endpoint on failure.
     */
    suspend fun resolveDnsQuery(rawDnsQuery: ByteArray): ByteArray? {
        executeDohPost(PRIMARY_DOH_URL, rawDnsQuery)?.let { return it }
        return executeDohPost(FALLBACK_DOH_URL, rawDnsQuery)
    }

    private suspend fun executeDohPost(url: String, rawDnsQuery: ByteArray): ByteArray? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", DOH_CONTENT_TYPE)
            .header("Content-Type", DOH_CONTENT_TYPE)
            .post(rawDnsQuery.toRequestBody(DOH_MEDIA_TYPE))
            .build()

        return try {
            val call = okHttpClient.newCall(request)
            call.awaitBytes()
        } catch (e: IOException) {
            Log.d(TAG, "DoH request to $url failed: ${e.message}")
            null
        } catch (t: Throwable) {
            Log.w(TAG, "Unexpected DoH error for $url", t)
            null
        }
    }

    private suspend fun Call.awaitBytes(): ByteArray? = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            try {
                cancel()
            } catch (_: Throwable) {
                // Ignore cancellation cleanup errors.
            }
        }

        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        if (cont.isActive) cont.resume(null)
                        return
                    }
                    val bytes = try {
                        resp.body?.bytes()
                    } catch (e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                        return
                    }
                    if (cont.isActive) {
                        cont.resume(bytes?.takeIf { it.isNotEmpty() })
                    }
                }
            }
        })
    }

    fun close() {
        try {
            okHttpClient.dispatcher.cancelAll()
            okHttpClient.connectionPool.evictAll()
            okHttpClient.dispatcher.executorService.shutdown()
        } catch (_: Throwable) {
            // Best-effort resource teardown.
        }
    }

    /**
     * Custom SocketFactory ensuring every upstream socket is protected from VPN routing
     * BEFORE connecting.
     */
    private class ProtectedSocketFactory(
        private val vpnService: VpnService,
    ) : SocketFactory() {

        override fun createSocket(): Socket {
            val socket = Socket()
            protectOrThrow(socket)
            return socket
        }

        override fun createSocket(host: String?, port: Int): Socket {
            val socket = Socket()
            protectOrThrow(socket)
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            return socket
        }

        override fun createSocket(
            host: String?,
            port: Int,
            localHost: InetAddress?,
            localPort: Int,
        ): Socket {
            val socket = Socket()
            protectOrThrow(socket)
            socket.bind(InetSocketAddress(localHost, localPort))
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            return socket
        }

        override fun createSocket(host: InetAddress?, port: Int): Socket {
            val socket = Socket()
            protectOrThrow(socket)
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            return socket
        }

        override fun createSocket(
            address: InetAddress?,
            port: Int,
            localAddress: InetAddress?,
            localPort: Int,
        ): Socket {
            val socket = Socket()
            protectOrThrow(socket)
            socket.bind(InetSocketAddress(localAddress, localPort))
            socket.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
            return socket
        }

        private fun protectOrThrow(socket: Socket) {
            if (!vpnService.protect(socket)) {
                try {
                    socket.close()
                } catch (_: IOException) {
                    // Ignore close error on unprotected socket.
                }
                throw IOException("Failed to protect upstream DoH socket via VpnService")
            }
        }
    }

    /**
     * Resolves AdGuard DoH hostnames directly via AdGuard's official static anycast IPs
     * so upstream TLS requests never depend on the local VPN DNS tunnel itself.
     * TLS SNI and hostname certificate verification still validate the full domain name.
     */
    private class AdGuardBootstrapDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return if (hostname.equals(PRIMARY_HOST, ignoreCase = true) ||
                hostname.equals(FALLBACK_HOST, ignoreCase = true)
            ) {
                try {
                    listOf(
                        InetAddress.getByAddress(hostname, byteArrayOf(94, 140.toByte(), 14, 14)),
                        InetAddress.getByAddress(hostname, byteArrayOf(94, 140.toByte(), 15, 15)),
                    )
                } catch (_: Throwable) {
                    Dns.SYSTEM.lookup(hostname)
                }
            } else {
                Dns.SYSTEM.lookup(hostname)
            }
        }
    }

    companion object {
        private const val TAG = "AdGuardDnsClient"
        const val PRIMARY_HOST = "dns.adguard.com"
        const val FALLBACK_HOST = "dns.adguard-dns.com"
        const val PRIMARY_DOH_URL = "https://$PRIMARY_HOST/dns-query"
        const val FALLBACK_DOH_URL = "https://$FALLBACK_HOST/dns-query"
        private const val DOH_CONTENT_TYPE = "application/dns-message"
        private val DOH_MEDIA_TYPE = DOH_CONTENT_TYPE.toMediaType()
        private const val TIMEOUT_SECONDS = 4L
        private const val CALL_TIMEOUT_SECONDS = 6L
        private const val CONNECT_TIMEOUT_MS = 4_000

        private val conscryptLock = Any()

        /**
         * Installs Conscrypt as the highest-priority JCA Security provider on Android 7.0–9
         * (API 24–28), guarded against duplicate registration.
         */
        fun ensureConscryptInstalled(): java.security.Provider? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return null
            synchronized(conscryptLock) {
                val existing = Security.getProvider("Conscrypt")
                if (existing != null) return existing
                return try {
                    val provider = Conscrypt.newProvider()
                    Security.insertProviderAt(provider, 1)
                    provider
                } catch (t: Throwable) {
                    Log.w(TAG, "Unable to install Conscrypt security provider", t)
                    null
                }
            }
        }
    }
}
