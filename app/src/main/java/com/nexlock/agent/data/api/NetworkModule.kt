package com.nexlock.agent.data.api

import com.nexlock.agent.data.model.ApiResponse
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object NetworkModule {

    // Fallback only: used before enrollment, or if no host was saved. Once enrolled, NexLockApp
    // restores the host the phone actually enrolled against (the QR's serverUrl).
    const val DEFAULT_BASE_URL = "https://api.nexusdig.in/"
    private var baseUrl: String = DEFAULT_BASE_URL

    fun normalize(url: String): String = url.trim().let { if (it.endsWith("/")) it else "$it/" }

    fun setBaseUrl(url: String) {
        if (url.isBlank()) return
        val normalized = normalize(url)
        if (normalized == baseUrl) return
        baseUrl = normalized
        rebuildRetrofit()
    }

    fun getBaseUrl(): String = baseUrl

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(loggingInterceptor)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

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

    // Retrofit's response.body() is always null for a non-2xx HTTP response — the real error
    // JSON only lives in errorBody(), which callers otherwise never read, so every failed call
    // fell back to a generic message regardless of what the backend actually said. Parses the
    // same {success, message, ...} shape the success path uses.
    fun <T> errorMessage(response: retrofit2.Response<ApiResponse<T>>): String? {
        return try {
            val raw = response.errorBody()?.string() ?: return null
            val adapter = moshi.adapter(ApiResponse::class.java)
            adapter.fromJson(raw)?.message
        } catch (e: Exception) {
            null
        }
    }
}
