package fi.metropolia.facilitymanagement.data.remote.retrofit

import fi.metropolia.facilitymanagement.data.remote.ApiConfig
import fi.metropolia.facilitymanagement.data.remote.ApiJson
import fi.metropolia.facilitymanagement.data.remote.Endpoints
import fi.metropolia.facilitymanagement.data.remote.Session
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Auth/transport failure. Must be an IOException so OkHttp reports it instead of crashing its thread. */
class ApiAuthException(message: String) : IOException(message)

/**
 * Same rules as the Ktor `ApiAuthorization` plugin (iOS):
 * only the configured API host, HTTPS for authenticated calls, bearer token from the MSAL session.
 */
internal class AuthInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val base = ApiConfig.baseUrl.toHttpUrl()
        val url = request.url
        if (url.scheme != base.scheme || url.host != base.host || url.port != base.port ||
            !url.encodedPath.startsWith(base.encodedPath)
        ) throw ApiAuthException("Unexpected API destination")

        if (url.encodedPath == base.encodedPath + Endpoints.LOGIN || url.encodedPath == base.encodedPath + Endpoints.HEALTH) {
            return chain.proceed(request)
        }
        // Debug builds may use a local dev server over plain HTTP, without a token (never send one over HTTP).
        if (!url.isHttps && ApiConfig.isLocalDevServer(url.scheme, url.host)) {
            val devUser = ApiConfig.devUserHeader() ?: return chain.proceed(request)
            return chain.proceed(request.newBuilder().header(ApiConfig.DEV_USER_HEADER, devUser).build())
        }

        if (!url.isHttps) throw ApiAuthException("Authenticated API requests require HTTPS")
        val provider = Session.accessToken
        // OkHttp runs interceptors on its own worker thread, so blocking for the MSAL token is safe here.
        val bearer = try {
            if (provider != null) runBlocking { provider() } else Session.token
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw ApiAuthException(e.message ?: "Unable to acquire an access token")
        }
        if (provider !== Session.accessToken) throw ApiAuthException("The signed-in account changed")
        if (bearer.isNullOrBlank()) throw ApiAuthException("Sign in to access the WeClean API")

        return chain.proceed(request.newBuilder().header("Authorization", "Bearer $bearer").build())
    }
}

/**
 * `name.local` (the dev Mac on the same Wi-Fi, debug builds): mDNS answers get lost now and then, and Android caches a
 * failed lookup for 10 s by exact name, so retry with the name in a different letter case (DNS ignores case, the cache
 * doesn't). IPv4 first: the dev server doesn't listen on IPv6. Every other host uses the system resolver unchanged.
 */
internal class LocalHostDns(
    private val attempts: Int = 4,
    private val retryDelayMs: Long = 300,
    private val system: Dns = Dns.SYSTEM,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        if (!hostname.endsWith(".local", ignoreCase = true)) return system.lookup(hostname)
        var last: UnknownHostException? = null
        for (i in 0 until attempts) {
            if (i > 0) Thread.sleep(retryDelayMs)
            try {
                return system.lookup(hostname.take(i).uppercase() + hostname.drop(i)).sortedBy { it !is Inet4Address }
            } catch (e: UnknownHostException) {
                last = e
            }
        }
        throw last ?: UnknownHostException(hostname)
    }
}

object RetrofitClient {

    fun okHttpClient(vararg extraInterceptors: Interceptor): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor())
            .apply { extraInterceptors.forEach { addInterceptor(it) } }
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(LocalHostDns())
            .connectTimeout(ApiConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(ApiConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(ApiConfig.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()

    /** [client] is injectable for tests. Base URL must end with "/". */
    fun create(baseUrl: String = ApiConfig.baseUrl, client: OkHttpClient = okHttpClient()): WeCleanService =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(WeCleanService::class.java)
}
