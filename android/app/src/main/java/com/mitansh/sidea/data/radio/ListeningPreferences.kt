package com.mitansh.sidea.data.radio

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class ListeningPreferences private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("listening-preferences", Context.MODE_PRIVATE)
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()

    var offlineOnly: Boolean
        get() = prefs.getBoolean("offline", false)
        set(value) = update { putBoolean("offline", value) }
    var hideCreate: Boolean
        get() = prefs.getBoolean("hide-create", false)
        set(value) = update { putBoolean("hide-create", value) }
    var reduceAnimations: Boolean
        get() = prefs.getBoolean("reduce-motion", false)
        set(value) = update { putBoolean("reduce-motion", value) }
    var broadcastPlayback: Boolean
        get() = prefs.getBoolean("broadcast", false)
        set(value) = update { putBoolean("broadcast", value) }
    var monoAudio: Boolean
        get() = prefs.getBoolean("mono", false)
        set(value) = update { putBoolean("mono", value) }
    var automix: Boolean
        get() = prefs.getBoolean("automix", false)
        set(value) = update { putBoolean("automix", value) }
    var crossfadeSeconds: Int
        get() = prefs.getInt("crossfade-seconds", 0)
        set(value) = update { putInt("crossfade-seconds", value.coerceIn(0, 12)) }
    var gapless: Boolean
        get() = prefs.getBoolean("gapless", true)
        set(value) = update { putBoolean("gapless", value) }
    var smartShuffle: Boolean
        get() = prefs.getBoolean("smart-shuffle", false)
        set(value) = update { putBoolean("smart-shuffle", value) }
    var fewerRepeats: Boolean
        get() = prefs.getBoolean("fewer-repeats", false)
        set(value) = update { putBoolean("fewer-repeats", value) }
    var keepAwakeInCar: Boolean
        get() = prefs.getBoolean("car-awake", false)
        set(value) = update { putBoolean("car-awake", value) }

    var excludeFamilyMusic: Boolean
        get() = prefs.getBoolean("exclude-family", false)
        set(value) = update { putBoolean("exclude-family", value) }
    fun excludesTrack(track: com.mitansh.sidea.core.Track): Boolean =
        isTasteExcluded(track.uid) || excludeFamilyMusic && listOf(track.artist, track.album.orEmpty(), track.title)
            .any { familyTerms.containsMatchIn(it) }

    val isPrivate: Boolean get() = prefs.getLong("private-until", 0) > System.currentTimeMillis()
    fun setPrivate(enabled: Boolean) = update {
        putLong("private-until", if (enabled) System.currentTimeMillis() + 6 * 60 * 60 * 1000L else 0)
    }
    var recommendationLanguages: Set<String>
        get() = prefs.getStringSet("recommendation-languages", emptySet()).orEmpty().toSet()
        set(value) = update { putStringSet("recommendation-languages", value.toSet()) }

    fun isTasteExcluded(id: String) = id in prefs.getStringSet("taste-excluded", emptySet()).orEmpty()
    @Synchronized fun setTasteExcluded(id: String, excluded: Boolean) = update {
        val current = prefs.getStringSet("taste-excluded", emptySet()).orEmpty()
        putStringSet("taste-excluded", if (excluded) current + id else current - id)
    }

    @Synchronized private fun update(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        changes.value++
    }

    companion object {
        private val familyTerms = Regex("\\b(nursery rhymes?|kids songs?|music for kids|children's music|kids bop|kidz bop|cocomelon)\\b",
            RegexOption.IGNORE_CASE)
        @Volatile private var instance: ListeningPreferences? = null
        fun of(context: Context): ListeningPreferences = instance ?: synchronized(this) {
            instance ?: ListeningPreferences(context.applicationContext).also { instance = it }
        }
    }
}
