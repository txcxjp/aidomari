package com.aidomari.app.core.ai

data class HttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
) {
    val isSuccessful: Boolean get() = statusCode in 200..299
}

interface HttpTransport {
    suspend fun post(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse

    suspend fun postWithTimeout(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int,
    ): HttpResponse = post(url, jsonBody, headers)

    suspend fun getWithTimeout(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int,
    ): HttpResponse = get(url, headers)
}
