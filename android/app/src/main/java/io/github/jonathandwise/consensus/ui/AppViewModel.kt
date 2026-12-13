package io.github.jonathandwise.consensus.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.jonathandwise.consensus.BuildConfig
import io.github.jonathandwise.consensus.data.Feed
import io.github.jonathandwise.consensus.data.FeedRepository
import io.github.jonathandwise.consensus.data.FeedSource
import io.github.jonathandwise.consensus.data.Prefs
import io.github.jonathandwise.consensus.data.Provider
import io.github.jonathandwise.consensus.data.Title
import io.github.jonathandwise.consensus.domain.Ranked
import io.github.jonathandwise.consensus.domain.Ranker
import io.github.jonathandwise.consensus.domain.Taste
import io.github.jonathandwise.consensus.domain.ViewFilter
import io.github.jonathandwise.consensus.update.Updater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

data class FeedState(
    val feed: Feed = Feed(),
    val source: FeedSource = FeedSource.CACHE,
    val loading: Boolean = false,
    val error: String? = null,
)

sealed interface UpdateState {
    data object None : UpdateState
    data class Offer(val info: Updater.Available) : UpdateState
    data class Downloading(val info: Updater.Available, val percent: Int) : UpdateState
    data class NeedsPermission(val info: Updater.Available, val apk: File) : UpdateState
    data class Failed(val info: Updater.Available, val message: String) : UpdateState
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val repo = FeedRepository(app)
    private val updater = Updater(app, repo.http)

    private val _feed = MutableStateFlow(FeedState(loading = true))
    val feed: StateFlow<FeedState> = _feed.asStateFlow()

    val taste: StateFlow<Taste> = prefs.taste.stateIn(viewModelScope, SharingStarted.Eagerly, Taste())
    val filter: StateFlow<ViewFilter> = prefs.filter.stateIn(viewModelScope, SharingStarted.Eagerly, ViewFilter())
    val feedUrlOverride: StateFlow<String> = prefs.feedUrlOverride.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val ranked: StateFlow<List<Ranked>> = combine(_feed, taste, filter) { f, t, v ->
        Ranker.rank(f.feed.items, t, v, LocalDate.now())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Genres and streaming services that actually appear in the feed, for the Taste screen. */
    val genres: StateFlow<List<String>> = _feed.map { f ->
        f.feed.items.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val services: StateFlow<List<Provider>> = _feed.map { f ->
        f.feed.items.flatMap { it.providers?.stream.orEmpty() }
            .groupBy { it.id }.values.sortedByDescending { it.size }.map { it.first() }.take(30)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _update = MutableStateFlow<UpdateState>(UpdateState.None)
    val update: StateFlow<UpdateState> = _update.asStateFlow()
    private var dismissedVersion: String? = null
    private var lastUpdateCheck = 0L

    val installedVersion: String get() = updater.installed
    val updatesEnabled: Boolean get() = updater.enabled
    val builtInFeedUrl: String get() = BuildConfig.FEED_URL

    init {
        viewModelScope.launch {
            repo.cached()?.let { cached -> _feed.update { it.copy(feed = cached, source = FeedSource.CACHE) } }
            refresh()
        }
    }

    fun activeFeedUrl(): String = feedUrlOverride.value.ifBlank { BuildConfig.FEED_URL }

    fun refresh() {
        viewModelScope.launch {
            _feed.update { it.copy(loading = true, error = null) }
            val url = prefs.feedUrlOverride.first().ifBlank { BuildConfig.FEED_URL }
            val r = repo.refresh(url)
            _feed.value = FeedState(feed = r.feed, source = r.source, loading = false, error = r.error)
        }
    }

    fun find(key: String): Title? = _feed.value.feed.items.firstOrNull { it.key == key }

    fun setTaste(t: Taste) = viewModelScope.launch { prefs.saveTaste(t) }
    fun setFilter(f: ViewFilter) = viewModelScope.launch { prefs.saveFilter(f) }
    fun setFeedUrl(url: String) = viewModelScope.launch {
        prefs.saveFeedUrl(url)
        refresh()
    }

    // ---------- updates ----------

    fun checkForUpdate(manual: Boolean, onResult: (String) -> Unit = {}) {
        if (!updater.enabled) {
            if (manual) onResult("Development build: updates are off")
            return
        }
        val now = System.currentTimeMillis()
        if (!manual && now - lastUpdateCheck < 60_000) return
        lastUpdateCheck = now
        viewModelScope.launch {
            try {
                val a = updater.check()
                if (a != null && (manual || a.version != dismissedVersion)) {
                    _update.value = UpdateState.Offer(a)
                } else if (manual) {
                    onResult("You're up to date (v${updater.installed})")
                }
            } catch (e: Exception) {
                if (manual) onResult("Couldn't check for updates: ${e.message}")
            }
        }
    }

    fun dismissUpdate() {
        (update.value as? UpdateState.Offer)?.let { dismissedVersion = it.info.version }
        _update.value = UpdateState.None
    }

    fun startUpdate(info: Updater.Available) {
        viewModelScope.launch {
            _update.value = UpdateState.Downloading(info, 0)
            try {
                val apk = updater.download(info) { pct -> _update.value = UpdateState.Downloading(info, pct) }
                if (updater.canInstall()) {
                    _update.value = UpdateState.None
                    updater.install(apk)
                } else {
                    _update.value = UpdateState.NeedsPermission(info, apk)
                }
            } catch (e: Exception) {
                _update.value = UpdateState.Failed(info, e.message ?: "Download failed")
            }
        }
    }

    fun openInstallSettings() = updater.openInstallSettings()

    /** Called when the app comes back to the front (e.g. after granting install permission). */
    fun onResume() {
        val s = _update.value
        if (s is UpdateState.NeedsPermission && updater.canInstall()) {
            _update.value = UpdateState.None
            updater.install(s.apk)
        } else {
            checkForUpdate(false)
        }
    }
}
