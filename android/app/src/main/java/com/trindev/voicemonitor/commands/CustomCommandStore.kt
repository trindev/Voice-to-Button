package com.trindev.voicemonitor.commands

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * SharedPreferences-backed store for user-defined command aliases and drawn
 * regions: each list is kept as one JSON string (kotlinx-serialization), tiny
 * by design (a handful of entries). Corrupt or missing JSON degrades to an
 * empty list — never a crash.
 */
class CustomCommandStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _commands = MutableStateFlow(load<CustomCommand>(KEY_COMMANDS))
    private val _regions = MutableStateFlow(load<SavedRegion>(KEY_REGIONS))

    /** Current alias list; updated synchronously by the mutators below. */
    val commands: StateFlow<List<CustomCommand>> = _commands.asStateFlow()

    /** Current drawn-region list; updated synchronously by the mutators below. */
    val regions: StateFlow<List<SavedRegion>> = _regions.asStateFlow()

    fun addCommand(cmd: CustomCommand) = persistCommands(_commands.value + cmd)

    fun removeCommand(cmd: CustomCommand) = persistCommands(_commands.value - cmd)

    fun addRegion(region: SavedRegion) = persistRegions(_regions.value + region)

    /** Replaces the stored region with the same id (label/gesture edits). */
    fun updateRegion(region: SavedRegion) =
        persistRegions(_regions.value.map { if (it.id == region.id) region else it })

    /** Deletes the region AND — cascade — every command bound to it. */
    fun removeRegion(id: String) {
        persistRegions(_regions.value.filterNot { it.id == id })
        persistCommands(CustomCommands.withoutRegion(_commands.value, id))
    }

    private fun persistCommands(list: List<CustomCommand>) {
        _commands.value = list
        prefs.edit().putString(KEY_COMMANDS, json.encodeToString(list)).apply()
    }

    private fun persistRegions(list: List<SavedRegion>) {
        _regions.value = list
        prefs.edit().putString(KEY_REGIONS, json.encodeToString(list)).apply()
    }

    private inline fun <reified T> load(key: String): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            json.decodeFromString(raw)
        } catch (t: Throwable) {
            Log.w(TAG, "Corrupt '$key' JSON; starting empty", t)
            emptyList()
        }
    }

    private companion object {
        const val TAG = "CustomCommandStore"
        const val PREFS_NAME = "voice_monitor_custom_commands"
        const val KEY_COMMANDS = "commands"
        const val KEY_REGIONS = "regions"
        val json = Json { ignoreUnknownKeys = true }
    }
}
