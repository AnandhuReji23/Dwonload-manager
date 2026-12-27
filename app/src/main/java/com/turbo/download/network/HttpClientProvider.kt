package com.turbo.download.network

import com.turbo.download.domain.model.ConnectionLimits
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object HttpClientProvider {

    const val USER_AGENT = "TurboDownloadManager/1.0 (Android; Multi-Segment HTTP Engine)"

    fun createClient(): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = ConnectionLimits.GLOBAL_MAX_CONNECTIONS + 16
            maxRequestsPerHost = ConnectionLimits.MAX_CONNECTIONS_PER_FILE
        }

        val connectionPool = ConnectionPool(
            maxIdleConnections = 48,
            keepAliveDuration = 5,
            timeUnit = TimeUnit.MINUTES
        )

        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(connectionPool)
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false) // Managed explicitly by RetryManager with backoff & range resume
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val reqBuilder = original.newBuilder()
                    .header("User-Agent", USER_AGENT)
                if (original.header("Accept-Encoding") == null) {
                    // Request raw byte stream so Content-Length and Content-Range align 1:1 with disk bytes
                    reqBuilder.header("Accept-Encoding", "identity")
                }
                chain.proceed(reqBuilder.build())
            }
            .build()
    }
}
