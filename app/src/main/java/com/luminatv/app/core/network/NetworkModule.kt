package com.luminatv.app.core.network

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @OptIn(ExperimentalSerializationApi::class)
    @Provides
    @Singleton
    fun provideJson(): Json {
        return Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val tagged = if (original.tag(RedirectAuthMetadata::class.java) == null) {
                    val url = original.url
                    original.newBuilder()
                        .tag(
                            RedirectAuthMetadata::class.java,
                            RedirectAuthMetadata(
                                originScheme = url.scheme,
                                originHost = url.host,
                                originPort = url.port,
                                sensitiveHeaderNames = DEFAULT_SENSITIVE_HEADERS
                            )
                        )
                        .build()
                } else {
                    original
                }
                chain.proceed(tagged)
            }
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val meta = request.tag(RedirectAuthMetadata::class.java)
                if (meta == null || meta.isSameOrigin(request.url)) {
                    return@addNetworkInterceptor chain.proceed(request)
                }

                val builder = request.newBuilder()
                val headersToStrip = meta.sensitiveHeaderNames + DEFAULT_SENSITIVE_HEADERS
                for (name in request.headers.names()) {
                    if (name.lowercase() in headersToStrip) {
                        builder.removeHeader(name)
                    }
                }

                if (meta.sensitiveQueryParams.isNotEmpty() && request.url.querySize > 0) {
                    val urlBuilder = request.url.newBuilder()
                    var urlModified = false
                    for (paramName in request.url.queryParameterNames) {
                        val secretMatch = meta.sensitiveQueryParams.entries.firstOrNull { (k, _) ->
                            k.equals(paramName, ignoreCase = true)
                        }
                        if (secretMatch != null) {
                            val values = request.url.queryParameterValues(paramName)
                            if (values.any { it == secretMatch.value }) {
                                urlBuilder.removeAllQueryParameters(paramName)
                                values.filter { it != secretMatch.value }.forEach { remaining ->
                                    if (remaining != null) {
                                        urlBuilder.addQueryParameter(paramName, remaining)
                                    }
                                }
                                urlModified = true
                            }
                        }
                    }
                    if (urlModified) {
                        builder.url(urlBuilder.build())
                    }
                }

                chain.proceed(builder.build())
            }
            .build()
    }

    private val DEFAULT_SENSITIVE_HEADERS = setOf(
        "authorization",
        "x-api-key",
        "proxy-authorization",
        "cookie"
    )
}
