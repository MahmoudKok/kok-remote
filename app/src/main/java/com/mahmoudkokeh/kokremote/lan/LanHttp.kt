package com.mahmoudkokeh.kokremote.lan

import android.net.ConnectivityManager
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.security.AlgorithmParameters
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.TlsVersion
import org.bouncycastle.asn1.x509.Certificate
import org.json.JSONArray
import org.json.JSONObject

internal enum class LanChallengePhase { Socket, Tcp, Tls, Http }

internal class LanChallengeIo(val phase: LanChallengePhase, val failure: IOException) : IOException(failure)

private class ChallengeTrace {
    @Volatile var phase = LanChallengePhase.Socket
}

internal class LanHttp(
    route: LanRoute,
    connectivity: ConnectivityManager,
    val address: LanAddress,
    val pin: String,
) {
    private val trust = PinnedDesktopTrust(pin)
    private val tls = SSLContext.getInstance("TLSv1.3").apply { init(null, arrayOf(trust), null) }
    private val http = OkHttpClient.Builder()
        .apply {
            // Android already routes ordinary sockets to this network when it is the active default.
            if (connectivity.activeNetwork != route.network) socketFactory(route.network.socketFactory)
        }
        .dns { name -> if (name == LAN_DNS) listOf(address.ip) else throw UnknownHostException() }
        .sslSocketFactory(tls.socketFactory, trust)
        .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
            .tlsVersions(TlsVersion.TLS_1_3).build()))
        .protocols(listOf(Protocol.HTTP_1_1))
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .eventListenerFactory { call ->
            val trace = call.request().tag(ChallengeTrace::class.java)
            if (trace == null) EventListener.NONE else object : EventListener() {
                override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
                    trace.phase = LanChallengePhase.Tcp
                }

                override fun secureConnectStart(call: Call) {
                    trace.phase = LanChallengePhase.Tls
                }

                override fun connectionAcquired(call: Call, connection: Connection) {
                    trace.phase = LanChallengePhase.Http
                }
            }
        }
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (request.tag(AtomicBoolean::class.java)?.compareAndSet(false, true) != true) {
                throw IOException("Repeated LAN request")
            }
            chain.proceed(request)
        }
        .connectTimeout(3, TimeUnit.SECONDS)
        .writeTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()
    private val streamHttp = http.newBuilder().connectionPool(ConnectionPool())
        .readTimeout(8, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()

    private fun request(
        path: String, method: String, token: String?, body: JSONObject?, query: Map<String, String>,
    ): Request {
        val url = HttpUrl.Builder().scheme("https").host(LAN_DNS).port(address.port).encodedPath(path)
        query.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return Request.Builder().url(url.build()).header("Host", address.authority)
            .header("Accept-Encoding", "identity")
            .tag(AtomicBoolean::class.java, AtomicBoolean())
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
            .build()
    }

    suspend fun json(
        path: String,
        method: String = "GET",
        token: String? = null,
        body: JSONObject? = null,
        expected: Set<Int> = setOf(200),
        timeoutMs: Long? = null,
        traceChallenge: Boolean = false,
    ): LanResponse {
        val trace = if (traceChallenge) ChallengeTrace() else null
        val request = request(path, method, token, body, emptyMap())
        val call = http.newCall(if (trace == null) request else request.newBuilder().tag(ChallengeTrace::class.java, trace).build())
        if (timeoutMs != null) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        return try {
            execute(call) { response ->
                if (response.code !in expected) throw response.failure()
                LanResponse(response.code, if (response.code == 204) "" else response.readBounded(64 * 1024))
            }
        } catch (error: IOException) {
            if (trace == null || error is LanFailure) throw error
            throw LanChallengeIo(trace.phase, error)
        }
    }

    suspend fun stream(token: String, query: Map<String, String>, read: (Response) -> Unit) {
        execute(streamHttp.newCall(request("/v1/stream", "GET", token, null, query))) { response ->
            if (response.code != 200) throw response.failure()
            read(response)
        }
    }

    suspend fun close(revokeToken: String? = null) = withContext(NonCancellable + Dispatchers.IO) {
        // Evicting an idle TLS connection can write a close alert to the socket.
        http.dispatcher.cancelAll()
        try {
            if (revokeToken != null) {
                json("/v1/session", "DELETE", revokeToken, expected = setOf(204))
            }
        } catch (_: IOException) {
            // If the desktop is unreachable, its inactivity deadline still applies.
        } finally {
            streamHttp.connectionPool.evictAll()
            http.connectionPool.evictAll()
        }
    }

    private suspend fun <T> execute(call: Call, consume: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            if (it.handshake?.tlsVersion != TlsVersion.TLS_1_3) throw LanFailure("tls_unavailable")
                            consume(it)
                        }
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                        return
                    }
                    continuation.resume(result)
                }
            })
        }
}

internal data class LanResponse(val status: Int, private val text: String) {
    fun json() = JSONObject(text)
    fun array() = JSONArray(text)
}

private fun Response.readBounded(limit: Long): String {
    val source = body.source()
    if (body.contentLength() > limit || source.request(limit + 1)) throw LanFailure("invalid_response")
    return source.readUtf8()
}

private val knownErrors = setOf(
    "invalid_body", "invalid_challenge", "rate_limited", "unavailable", "invalid_pairing",
    "invalid_proof", "already_trusted", "already_pending", "invalid_invitation", "pairing_expired",
    "untrusted_device", "invalid_session", "input_not_allowed", "invalid_batch", "invalid_event",
    "input_busy", "controller_busy", "input_lease_ended", "sequence_mismatch", "input_unavailable",
    "view_not_allowed", "monitors_unavailable", "invalid_stream_request", "invalid_profile",
    "unsupported_monitor_size", "monitor_profile_in_use", "unknown_monitor", "invalid_mode",
)

private fun Response.failure(): LanFailure {
    val code = runCatching { JSONObject(readBounded(2048)).getString("error") }.getOrNull()
    return LanFailure(code?.takeIf(knownErrors::contains) ?: "http_error", this.code)
}

private class PinnedDesktopTrust(private val pin: String) : X509TrustManager {
    private val p256 = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
        .getParameterSpec(ECParameterSpec::class.java)

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
        throw CertificateException("Client certificates are outside Kok Remote trust")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        if (chain.size != 1) throw CertificateException("Expected one Kok Remote certificate")
        val leaf = chain[0]
        val key = leaf.publicKey as? ECPublicKey ?: throw CertificateException("Expected an EC identity")
        val params = key.params ?: throw CertificateException("Missing EC parameters")
        if (params.curve != p256.curve || params.generator != p256.generator ||
            params.order != p256.order || params.cofactor != p256.cofactor ||
            leaf.subjectX500Principal != leaf.issuerX500Principal || leaf.basicConstraints != -1 ||
            leaf.hasUnsupportedCriticalExtension() ||
            leaf.keyUsage?.getOrNull(0) != true ||
            leaf.extendedKeyUsage?.contains("1.3.6.1.5.5.7.3.1") != true ||
            leaf.subjectAlternativeNames?.any { it.getOrNull(0) == 2 && it.getOrNull(1) == LAN_DNS } != true) {
            throw CertificateException("Invalid Kok Remote certificate")
        }
        val spki = try { Certificate.getInstance(leaf.encoded).subjectPublicKeyInfo.encoded }
        catch (error: Exception) { throw CertificateException("Invalid Kok Remote SPKI", error) }
        if (fingerprint(spki) != pin) throw CertificateException("Kok Remote pin mismatch")
        leaf.checkValidity()
        try {
            leaf.verify(key)
        } catch (error: java.security.GeneralSecurityException) {
            throw CertificateException("Invalid Kok Remote certificate signature", error)
        }
    }
}
