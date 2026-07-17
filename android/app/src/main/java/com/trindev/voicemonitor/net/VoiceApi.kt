package com.trindev.voicemonitor.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Result of an API call. Never thrown across the API boundary:
 * every failure mode is represented as a value.
 */
sealed class ApiResult<out T> {
    /** HTTP 2xx with a successfully parsed body. */
    data class Ok<T>(val value: T) : ApiResult<T>()

    /**
     * Non-2xx HTTP response. `code`/`message` come from the backend's
     * `{"error": {code, message}}` body when parseable, otherwise a
     * fallback derived from the HTTP status.
     */
    data class Failure(val httpCode: Int, val code: String, val message: String) : ApiResult<Nothing>()

    /** Transport-level failure: IOException, timeout, unreachable host, etc. */
    data class NetworkError(val exception: Exception) : ApiResult<Nothing>()
}

/**
 * Thin OkHttp client for the voice-api backend (API contract v1).
 *
 * The base URL is read from [baseUrlProvider] on every request so a
 * Settings change takes effect immediately without recreating the client.
 * All calls run on [Dispatchers.IO] and never throw.
 */
class VoiceApi(private val baseUrlProvider: () -> String) {

    private companion object {
        const val TIMEOUT_SECONDS = 15L
        const val AUDIO_FIELD = "audio"
        const val AUDIO_FILENAME = "speech.wav"
    }

    private val wavMediaType = "audio/wav".toMediaType()

    /** Single client instance; 15s connect/read/write/call timeouts per spec. */
    private val client = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /**
     * `POST /v1/command` — multipart/form-data with the WAV bytes in a
     * field named "audio" (filename "speech.wav", content type audio/wav).
     */
    suspend fun postCommand(wavBytes: ByteArray): ApiResult<CommandResponse> = withContext(Dispatchers.IO) {
        execute(
            buildRequest = {
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(AUDIO_FIELD, AUDIO_FILENAME, wavBytes.toRequestBody(wavMediaType))
                    .build()
                Request.Builder()
                    .url("${baseUrl()}/v1/command")
                    .post(body)
                    .build()
            },
            parse = { ApiJson.decodeFromString<CommandResponse>(it) },
        )
    }

    /** `GET /v1/healthz` — backend liveness + model warm state. */
    suspend fun healthz(): ApiResult<HealthzResponse> = withContext(Dispatchers.IO) {
        execute(
            buildRequest = {
                Request.Builder()
                    .url("${baseUrl()}/v1/healthz")
                    .get()
                    .build()
            },
            parse = { ApiJson.decodeFromString<HealthzResponse>(it) },
        )
    }

    /** Defensive trim: SettingsStore already strips trailing '/', but the provider is generic. */
    private fun baseUrl(): String = baseUrlProvider().trim().trimEnd('/')

    /**
     * Runs a request and maps every outcome to an [ApiResult].
     * Request building, execution, and body parsing all happen inside the
     * try so that no exception (bad URL, transport error, malformed body)
     * ever escapes to the caller.
     */
    private fun <T> execute(buildRequest: () -> Request, parse: (String) -> T): ApiResult<T> {
        return try {
            val request = buildRequest()
            client.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    ApiResult.Ok(parse(bodyText))
                } else {
                    failureFrom(response.code, response.message, bodyText)
                }
            }
        } catch (e: CancellationException) {
            // Preserve structured concurrency: cancellation must propagate.
            throw e
        } catch (e: IOException) {
            ApiResult.NetworkError(e)
        } catch (e: Exception) {
            // Bad base URL, malformed 2xx body, or any other unexpected error.
            ApiResult.NetworkError(e)
        }
    }

    /**
     * Parses the standard `{"error": {code, message}}` envelope tolerantly.
     * Falls back to an HTTP-status-derived code when the body is missing,
     * malformed, or has blank fields.
     */
    private fun failureFrom(httpCode: Int, httpMessage: String, bodyText: String): ApiResult.Failure {
        val parsed = try {
            ApiJson.decodeFromString<ApiErrorBody>(bodyText)
        } catch (_: Exception) {
            null
        }
        val code = parsed?.error?.code?.takeIf { it.isNotBlank() } ?: "HTTP_$httpCode"
        val message = parsed?.error?.message?.takeIf { it.isNotBlank() }
            ?: httpMessage.takeIf { it.isNotBlank() }
            ?: "HTTP $httpCode"
        return ApiResult.Failure(httpCode, code, message)
    }
}
