package com.nexlock.agent.data.api

import com.nexlock.agent.data.model.ApiErrorResponse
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
        level = HttpLoggingInterceptor.Level.BASIC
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
