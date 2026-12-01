package com.mitansh.sidea.ui

import com.mitansh.sidea.core.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import com.mitansh.sidea.data.youtube.CatalogKind
import com.mitansh.sidea.data.youtube.catalogOr
import com.mitansh.sidea.data.youtube.collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mitansh.sidea.data.youtube.YouTubeCatalog
import androidx.lifecycle.ViewModelProvider

data class SearchUiState(
    val query: String = "",
    val results: List<Track> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val recent: List<RecentSearch> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val collections: List<com.mitansh.sidea.data.youtube.CatalogCard> = emptyList(),
)

class SearchCoordinator(
    private val scope: CoroutineScope,
    private val history: SearchHistory = SearchHistory(),
    private val debounceMs: Long = 350,
    private val completeQuery: suspend (String) -> List<String> = { emptyList() },
    private val lookupCollections: suspend (String) -> List<com.mitansh.sidea.data.youtube.CatalogCard> = { emptyList() },
    private val lookup: suspend (String) -> List<Track>,
) {
    private val mutableState = MutableStateFlow(SearchUiState(recent = history.list()))
    val state: StateFlow<SearchUiState> = mutableState.asStateFlow()
    private var request: Job? = null
    private var generation = 0L

    fun updateQuery(query: String) {
        start(query, debounceMs, suggest = true)
    }

    fun search(query: String = mutableState.value.query) {
        if (query.isNotBlank()) history.query(query)
        start(query, 0, suggest = false)
    }

    fun recordSelection(track: Track) { history.song(track); refreshHistory() }
    fun removeRecent(key: String) { history.remove(key); refreshHistory() }
    fun clearHistory() { history.clear(); refreshHistory() }
    private fun refreshHistory() { mutableState.value = mutableState.value.copy(recent = history.list()) }

    private fun start(query: String, waitMs: Long, suggest: Boolean) {
        request?.cancel()
        val current = ++generation
        mutableState.value = SearchUiState(query = query, loading = query.isNotBlank(), recent = history.list())
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        request = scope.launch {
            if (waitMs > 0) delay(waitMs)
            coroutineScope {
                if (suggest && trimmed.length >= 2) launch {
                    val completions = try {
                        completeQuery(trimmed).asSequence().map(String::trim)
                            .filter { it.isNotEmpty() && it.length <= 120 }.distinctBy { it.lowercase() }.take(4).toList()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (generation == current) mutableState.value = mutableState.value.copy(suggestions = completions)
                }
                if (trimmed.length >= 2) launch {
                    val collections = lookupCollections(trimmed)
                    if (generation == current) mutableState.value = mutableState.value.copy(collections = collections)
                }
                fetchResults(trimmed, current)
            }
        }
    }

    private suspend fun fetchResults(query: String, current: Long) {
        try {
            val result = lookup(query)
            if (generation == current) mutableState.value = mutableState.value.copy(results = result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (generation == current) mutableState.value = mutableState.value.copy(error = failure.message ?: "Search failed")
        } finally {
            if (generation == current) mutableState.value = mutableState.value.copy(loading = false)
        }
    }
}

class SearchViewModel(catalog: YouTubeCatalog, history: SearchHistory) : ViewModel() {
    val searches = SearchCoordinator(viewModelScope, history, completeQuery = catalog::suggestions,
        lookupCollections = { query ->
            kotlinx.coroutines.coroutineScope {
                val artists = async { catalogOr(emptyList()) { catalog.collections(query, CatalogKind.ARTIST) } }
                val releases = async { catalogOr(emptyList()) { catalog.collections(query, CatalogKind.RELEASE) } }
                val artistCards = artists.await().take(3)
                val releaseCards = releases.await().take(4)
                artistCards.take(1) + releaseCards.take(1) + artistCards.drop(1) + releaseCards.drop(1)
            }
        }, lookup = catalog::search)
}

class SearchViewModelFactory(private val catalog: YouTubeCatalog, private val history: SearchHistory) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(catalog, history) as T
}
