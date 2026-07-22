package com.trindev.voicemonitor.ondevice

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The intent registry compiled from backend/intents.yaml by
 * scripts/compile_intents.py. Phrases are already normalized with the exact
 * backend pipeline (pythainlp normalize + newmm tokenize) and pre-flagged
 * gated / extendable, so the on-device matcher never needs a Thai tokenizer.
 */
@Serializable
data class CompiledRegistry(
    val fuzzy_threshold: Int = 82,
    val gated_bonus: Int = 10,
    val max_gated_phrase_chars: Int = 3,
    val particles: List<String> = emptyList(),
    val intents: List<CompiledIntent> = emptyList(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): CompiledRegistry = json.decodeFromString(text)
    }
}

@Serializable
data class CompiledIntent(
    val id: String,
    val action: CompiledAction,
    val phrases: List<CompiledPhrase>,
)

@Serializable
data class CompiledAction(
    val type: String = "NONE",
    val target: String? = null,
    val confirm: Boolean = false,
)

@Serializable
data class CompiledPhrase(
    val text: String,
    val gated: Boolean = false,
    val extendable: Boolean = false,
)
