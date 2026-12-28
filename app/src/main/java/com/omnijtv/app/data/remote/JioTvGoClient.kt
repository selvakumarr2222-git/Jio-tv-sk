package com.omnijtv.app.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

@Serializable
private data class SendOtpRequest(val number: String)

@Serializable
private data class VerifyOtpRequest(val number: String, val otp: String)

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(val message: String) : ApiResult<Nothing>()
}

/**
 * Lightweight client for a user-hosted JioTV Go server (same auth/playlist architecture
 * used by Fenyx JTV and JioTV Go Omni UI) and arbitrary HTTP/HTTPS M3U playlists.
 */
object JioTvGoClient {

    private val json = Json { ignoreUnknownKeys = true }

    fun normalizeServerUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun normalizeJioNumber(rawNumber: String): String? {
        val digits = rawNumber.filter { it.isDigit() }
        val tenDigits = when {
            digits.length == 10 -> digits
            digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
            else -> return null
        }
        return "+91$tenDigits"
    }

    suspend fun sendOtp(serverUrl: String, mobileNumber: String): ApiResult<String> =
        withContext(Dispatchers.IO) {
            val base = normalizeServerUrl(serverUrl)
            val e164Number = normalizeJioNumber(mobileNumber)
            if (base.isEmpty()) return@withContext ApiResult.Error("Enter your JioTV Go server URL first (e.g. http://127.0.0.1:5001).")
            if (e164Number == null) return@withContext ApiResult.Error("Enter a valid 10-digit Jio mobile number.")

            val payload = json.encodeToString(SendOtpRequest.serializer(), SendOtpRequest(e164Number))
            executePost("$base/login/sendOTP", payload)
        }

    suspend fun verifyOtp(serverUrl: String, mobileNumber: String, otp: String): ApiResult<String> =
        withContext(Dispatchers.IO) {
            val base = normalizeServerUrl(serverUrl)
            val e164Number = normalizeJioNumber(mobileNumber)
            val cleanedOtp = otp.filter { it.isDigit() }
            if (base.isEmpty()) return@withContext ApiResult.Error("Enter your JioTV Go server URL first.")
            if (e164Number == null) return@withContext ApiResult.Error("Enter a valid 10-digit Jio mobile number.")
            if (cleanedOtp.length < 4) return@withContext ApiResult.Error("Enter the OTP code sent to your Jio number.")

            val payload = json.encodeToString(VerifyOtpRequest.serializer(), VerifyOtpRequest(e164Number, cleanedOtp))
            executePost("$base/login/verifyOTP", payload)
        }

    suspend fun fetchJioTvGoPlaylist(serverUrl: String): ApiResult<String> {
        val base = JioTvGoClient.normalizeServerUrl(serverUrl)
        if (base.isEmpty()) return ApiResult.Error("Enter your JioTV Go server URL first.")
        val primary = fetchUrlText("$base/channels?type=m3u&c=split")
        if (primary is ApiResult.Success && primary.data.contains("#EXTINF", ignoreCase = true)) {
            return primary
        }
        val fallback = fetchUrlText("$base/playlist.m3u")
        return if (fallback is ApiResult.Success && fallback.data.contains("#EXTINF", ignoreCase = true)) {
            fallback
        } else {
            primary
        }
    }

    suspend fun fetchUrlText(rawUrl: String): ApiResult<String> = withContext(Dispatchers.IO) {
        val normalized = normalizeServerUrl(rawUrl)
        if (normalized.isEmpty()) return@withContext ApiResult.Error("Please enter a valid M3U playlist URL.")
        val isLocal = normalized.contains("127.0.0.1") || normalized.contains("localhost")

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(normalized).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = if (isLocal) 3_000 else 10_000
                readTimeout = if (isLocal) 12_000 else 20_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "*/*")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                ApiResult.Success(body)
            } else {
                ApiResult.Error("Server returned HTTP $code. ${body.take(160)}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Error(e.message ?: "Could not connect to $normalized")
        } finally {
            connection?.disconnect()
        }
    }

    private fun executePost(endpoint: String, jsonBody: String): ApiResult<String> {
        val isLocal = endpoint.contains("127.0.0.1") || endpoint.contains("localhost")
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = if (isLocal) 3_000 else 12_000
                readTimeout = 25_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                ApiResult.Success(body.ifBlank { "Success" })
            } else {
                ApiResult.Error("HTTP $code: ${body.take(180).ifBlank { "Request rejected by server" }}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Error(
                "Could not reach JioTV Go server (${e.javaClass.simpleName}: ${e.message ?: "check URL & Wi-Fi"})."
            )
        } finally {
            connection?.disconnect()
        }
    }
}
