package com.example.billing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

data class HttpResponseData(
    val statusCode: Int,
    val body: String
)

sealed interface HttpExecutionResult {
    data class Response(val data: HttpResponseData) : HttpExecutionResult
    data class NetworkError(val isTimeout: Boolean, val reason: String) : HttpExecutionResult
}

interface HttpClientTransport {
    suspend fun execute(
        url: String,
        method: String,
        headers: Map<String, String>,
        jsonBody: String? = null
    ): HttpExecutionResult
}

/**
 * Lightweight HTTPS-only HTTP client built on Android's standard `HttpURLConnection`
 * with strict timeouts, bounded request/response sizes, safe transient retries,
 * and zero sensitive payload logging.
 */
class SecureHttpClient(
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val maxRequestBytes: Int = DEFAULT_MAX_REQUEST_BYTES,
    private val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val allowInsecureLocalhostForTests: Boolean = false
) : HttpClientTransport {

    override suspend fun execute(
        url: String,
        method: String,
        headers: Map<String, String>,
        jsonBody: String?
    ): HttpExecutionResult = withContext(Dispatchers.IO) {
        val parsedUrl = try {
            URL(url)
        } catch (_: Throwable) {
            return@withContext HttpExecutionResult.NetworkError(false, "Invalid backend URL")
        }

        val scheme = parsedUrl.protocol.lowercase()
        val isLocalTestHost = parsedUrl.host.equals("127.0.0.1", ignoreCase = true) ||
            parsedUrl.host.equals("localhost", ignoreCase = true)
        if (scheme != "https" && !(allowInsecureLocalhostForTests && scheme == "http" && isLocalTestHost)) {
            return@withContext HttpExecutionResult.NetworkError(false, "HTTPS is required")
        }

        val bodyBytes = jsonBody?.toByteArray(Charsets.UTF_8)
        if (bodyBytes != null && bodyBytes.size > maxRequestBytes) {
            return@withContext HttpExecutionResult.NetworkError(false, "Request payload too large")
        }

        val normalizedPath = parsedUrl.path.trimEnd('/')
        val canAutoRetry = !(
            method.equals("POST", ignoreCase = true) &&
                (normalizedPath.endsWith("/v1/account/anonymous") ||
                    normalizedPath.endsWith("/v1/billing/challenge"))
        )

        var attempt = 0
        var lastResult: HttpExecutionResult = HttpExecutionResult.NetworkError(false, "Request not executed")
        while (attempt <= maxRetries) {
            lastResult = executeOnce(parsedUrl, method, headers, bodyBytes)
            val shouldRetry = canAutoRetry && when (val r = lastResult) {
                is HttpExecutionResult.NetworkError -> attempt < maxRetries
                is HttpExecutionResult.Response ->
                    (r.data.statusCode in 502..504 || r.data.statusCode == 500) && attempt < maxRetries
            }
            if (!shouldRetry) return@withContext lastResult
            attempt++
            delay(RETRY_BASE_DELAY_MS * attempt)
        }
        lastResult
    }

    private fun executeOnce(
        url: URL,
        method: String,
        headers: Map<String, String>,
        bodyBytes: ByteArray?
    ): HttpExecutionResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Accept", "application/json")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (bodyBytes != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setFixedLengthStreamingMode(bodyBytes.size)
                }
            }
            if (bodyBytes != null) {
                conn.outputStream.use { out ->
                    out.write(bodyBytes)
                    out.flush()
                }
            }
            val code = conn.responseCode
            val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) readBoundedUtf8(stream, maxResponseBytes) else ""
            HttpExecutionResult.Response(HttpResponseData(statusCode = code, body = text))
        } catch (_: SocketTimeoutException) {
            HttpExecutionResult.NetworkError(isTimeout = true, reason = "Connection or read timed out")
        } catch (e: IOException) {
            HttpExecutionResult.NetworkError(isTimeout = false, reason = e.javaClass.simpleName)
        } catch (t: Throwable) {
            HttpExecutionResult.NetworkError(isTimeout = false, reason = t.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    private fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IOException("Response exceeds maximum allowed size")
                }
                out.write(buf, 0, read)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
        const val DEFAULT_READ_TIMEOUT_MS = 15_000
        const val DEFAULT_MAX_REQUEST_BYTES = 16 * 1024
        const val DEFAULT_MAX_RESPONSE_BYTES = 64 * 1024
        const val DEFAULT_MAX_RETRIES = 1
        private const val RETRY_BASE_DELAY_MS = 450L
    }
}
