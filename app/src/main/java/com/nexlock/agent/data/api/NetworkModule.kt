package com.nexlock.agent.data.api

import com.nexlock.agent.data.model.ApiErrorResponse
import com.nexlock.agent.data.model.ApiResponse
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.nexlock.agent.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

object NetworkModule {

    // Server comes from the build (NEXLOCK_API_URL); saved/QR URLs are ignored so every phone on
    // this agent talks to it first, with NEXLOCK_FALLBACK_URL (Render) as backup.
    val DEFAULT_BASE_URL = normalize(BuildConfig.API_URL)
    private val FALLBACK_URL = normalize(BuildConfig.FALLBACK_URL).toHttpUrl()
    private var baseUrl: String = DEFAULT_BASE_URL

    fun normalize(url: String): String = url.trim().let { if (it.endsWith("/")) it else "$it/" }

    @Suppress("UNUSED_PARAMETER")
    fun setBaseUrl(url: String) = Unit

    fun getBaseUrl(): String = baseUrl

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

    // Primary down (no connection, timeout, or 502/503/504 from its proxy) -> same request once on the fallback host.
    internal fun fallbackInterceptor(fallback: okhttp3.HttpUrl) = Interceptor { chain ->
        val request = chain.request()
        val primary = try { chain.proceed(request) } catch (e: IOException) { null }
        if (primary != null && primary.code !in 502..504) return@Interceptor primary
        primary?.close()
        val url = request.url.newBuilder()
            .scheme(fallback.scheme).host(fallback.host).port(fallback.port).build()
        chain.proceed(request.newBuilder().url(url).build())
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(fallbackInterceptor(FALLBACK_URL))
            .addInterceptor(loggingInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

    private val errorAdapter = moshi.adapter(ApiErrorResponse::class.java)

    private var retrofit: Retrofit = buildRetrofit()

    private fun buildRetrofit(): Retrofit {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
    }

    private fun rebuildRetrofit() {
        retrofit = buildRetrofit()
        apiService = retrofit.create(MdmApiService::class.java)
    }

    var apiService: MdmApiService = retrofit.create(MdmApiService::class.java)
        private set

    // Error payloads can contain different data shapes. Read only the message.
    fun <T> errorMessage(response: retrofit2.Response<ApiResponse<T>>): String? {
        return try {
            val raw = response.errorBody()?.string() ?: return null
            errorAdapter.fromJson(raw)?.message?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }
}
