package com.trindev.voicemonitor.net

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Shared JSON configuration for all API payloads.
 *
 * `ignoreUnknownKeys = true` keeps parsing tolerant to additive backend
 * changes (e.g. new fields like `action.confirm` were added this way).
 */
val ApiJson: Json = Json { ignoreUnknownKeys = true }

/**
 * Action block of a command response: what the app should do.
 * `confirm` is an optional additive field — absent means `false`.
 */
@Serializable
data class ActionDto(
    val type: String = "NONE",
    val target: String? = null,
    val confirm: Boolean = false,
)

/** Per-stage latency breakdown in milliseconds. */
@Serializable
data class TimingsDto(
    val stt: Long = 0,
    val intent: Long = 0,
    val total: Long = 0,
)

/** Success body of `POST /v1/command` (API contract v1). */
@Serializable
data class CommandResponse(
    val request_id: String = "",
    val transcript: String = "",
    val intent: String = "UNKNOWN",
    val action: ActionDto = ActionDto(),
    val confidence: Double = 0.0,
    val timings_ms: TimingsDto = TimingsDto(),
)

/** Body of `GET /v1/healthz`. */
@Serializable
data class HealthzResponse(
    val status: String = "",
    val engine: String = "",
    val model: String = "",
    val warm: Boolean = false,
)

/** Inner error object: `{"error": {"code": ..., "message": ...}}`. */
@Serializable
data class ApiErrorDetail(
    val code: String = "",
    val message: String = "",
)

/** Envelope used by every backend error path. */
@Serializable
data class ApiErrorBody(
    val error: ApiErrorDetail = ApiErrorDetail(),
)
