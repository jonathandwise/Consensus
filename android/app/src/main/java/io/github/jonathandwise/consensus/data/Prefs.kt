package io.github.jonathandwise.consensus.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.jonathandwise.consensus.domain.Kind
import io.github.jonathandwise.consensus.domain.SortMode
import io.github.jonathandwise.consensus.domain.Taste
import io.github.jonathandwise.consensus.domain.ViewFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

class Prefs(private val context: Context) {
    private object K {
        val usePacing = booleanPreferencesKey("use_pacing")
        val pacing = floatPreferencesKey("pacing")
        val useTone = booleanPreferencesKey("use_tone")
        val tone = floatPreferencesKey("tone")
        val criticWeight = floatPreferencesKey("critic_weight")
        val liked = stringSetPreferencesKey("liked_genres")
        val avoided = stringSetPreferencesKey("avoided_genres")
        val hiddenFlags = stringSetPreferencesKey("hidden_flags")
        val services = stringSetPreferencesKey("my_services")
        val onlyMine = booleanPreferencesKey("only_my_services")
        val minScore = floatPreferencesKey("min_score")
        val hideEarly = booleanPreferencesKey("hide_early")
        val kind = stringPreferencesKey("kind")
        val window = intPreferencesKey("window_days")
        val sort = stringPreferencesKey("sort")
        val feedUrl = stringPreferencesKey("feed_url")
    }

    val taste: Flow<Taste> = context.dataStore.data.map { p ->
        Taste(
            usePacing = p[K.usePacing] ?: false,
            pacing = p[K.pacing] ?: 50f,
            useTone = p[K.useTone] ?: false,
            tone = p[K.tone] ?: 50f,
            criticWeight = p[K.criticWeight] ?: 0.5f,
            likedGenres = p[K.liked] ?: emptySet(),
            avoidedGenres = p[K.avoided] ?: emptySet(),
            hiddenFlags = p[K.hiddenFlags] ?: emptySet(),
            myServices = (p[K.services] ?: emptySet()).mapNotNull { it.toIntOrNull() }.toSet(),
            onlyMyServices = p[K.onlyMine] ?: false,
            minScore = p[K.minScore] ?: 0f,
            hideEarly = p[K.hideEarly] ?: false,
        )
    }

    val filter: Flow<ViewFilter> = context.dataStore.data.map { p ->
        ViewFilter(
            kind = runCatching { Kind.valueOf(p[K.kind] ?: "ALL") }.getOrDefault(Kind.ALL),
            windowDays = p[K.window] ?: 90,
            sort = runCatching { SortMode.valueOf(p[K.sort] ?: "BEST") }.getOrDefault(SortMode.BEST),
        )
    }

    /** Empty means "use the URL built into the app". */
    val feedUrlOverride: Flow<String> = context.dataStore.data.map { it[K.feedUrl] ?: "" }

    suspend fun saveTaste(t: Taste) {
        context.dataStore.edit { p ->
            p[K.usePacing] = t.usePacing
            p[K.pacing] = t.pacing
            p[K.useTone] = t.useTone
            p[K.tone] = t.tone
            p[K.criticWeight] = t.criticWeight
            p[K.liked] = t.likedGenres
            p[K.avoided] = t.avoidedGenres
            p[K.hiddenFlags] = t.hiddenFlags
            p[K.services] = t.myServices.map { it.toString() }.toSet()
            p[K.onlyMine] = t.onlyMyServices
            p[K.minScore] = t.minScore
            p[K.hideEarly] = t.hideEarly
        }
    }

    suspend fun saveFilter(f: ViewFilter) {
        context.dataStore.edit { p ->
            p[K.kind] = f.kind.name
            p[K.window] = f.windowDays
            p[K.sort] = f.sort.name
        }
    }

    suspend fun saveFeedUrl(url: String) {
        context.dataStore.edit { p ->
            p.remove(K.feedUrl)
            if (url.isNotBlank()) p[K.feedUrl] = url.trim()
        }
    }
}
