package com.aidomari.app.core.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class DefaultHttpsUrlConnectionTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 120_000,
) : HttpTransport {

    override suspend fun post(
        url: String,
        jsonBody: String,
        headers: Map<String, String>,
    ): HttpResponse = executeRequest(
        url = url,
        method = "POST",
        jsonBody = jsonBody,
        headers = headers,
        timeoutMs = readTimeoutMs,
    )

    override suspend fun get(
        url: String,
        headers: Map<String, String>,
    ): HttpResponse = executeRequest(
        url = url,
        method = "GET",
        jsonBody = null,
        headers = headers,
        timeoutMs = readTimeoutMs,
    )

    override suspend fun postWithTimeout(
        url: String,
        jsonBody: String,
        headers: Map<String, String>,
        timeoutMs: Int,
    ): HttpResponse = executeRequest(
        url = url,
        method = "POST",
        jsonBody = jsonBody,
        headers = headers,
        timeoutMs = timeoutMs,
    )

    override suspend fun getWithTimeout(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Int,
    ): HttpResponse = executeRequest(
        url = url,
        method = "GET",
        jsonBody = null,
        headers = headers,
        timeoutMs = timeoutMs,
    )

    private suspend fun executeRequest(
        url: String,
        method: String,
        jsonBody: String?,
        headers: Map<String, String>,
        timeoutMs: Int,
    ): HttpResponse = withContext(Dispatchers.IO) {
        val targetUrl = URL(url)
        val conn = (targetUrl.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = minOf(connectTimeoutMs, timeoutMs)
            readTimeout = timeoutMs
            if (jsonBody != null) {
                doInput = true
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            } else {
                instanceFollowRedirects = true
            }
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }

        try {
            if (jsonBody != null) {
                conn.outputStream.use { os ->
                    val input = jsonBody.toByteArray(Charsets.UTF_8)
                    os.write(input, 0, input.size)
                    os.flush()
                }
            }

            val statusCode = conn.responseCode
            val isSuccess = statusCode in 200..299
            val stream = if (isSuccess) conn.inputStream else (conn.errorStream ?: conn.inputStream)

            val body = stream?.use { s ->
                BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { br ->
                    br.readText()
                }
            } ?: ""

            HttpResponse(
                statusCode = statusCode,
                body = body,
                headers = extractHeaders(conn),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun extractHeaders(conn: HttpURLConnection): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for ((key, values) in conn.headerFields) {
            if (!key.isNullOrBlank() && !values.isNullOrEmpty()) {
                result[key.lowercase()] = values.joinToString(", ")
            }
        }
        return result
    }
}
