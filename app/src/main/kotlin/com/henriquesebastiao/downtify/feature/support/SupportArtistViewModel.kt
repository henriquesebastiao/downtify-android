package com.henriquesebastiao.downtify.feature.support

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.catalog.CatalogRepository
import com.henriquesebastiao.downtify.core.model.BuyLinks
import com.henriquesebastiao.downtify.core.model.BuyTarget
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The "Support the artist" sheet: nothing open, or one target and how its links are coming. */
sealed interface SupportArtistState {
    data object Closed : SupportArtistState

    data class Open(val target: BuyTarget, val links: BuyLinks? = null, val failed: Boolean = false) :
        SupportArtistState {
        val loading: Boolean get() = links == null && !failed
    }
}

@HiltViewModel
class SupportArtistViewModel @Inject constructor(private val catalog: CatalogRepository) : ViewModel() {
    private val mutable = MutableStateFlow<SupportArtistState>(SupportArtistState.Closed)
    val state: StateFlow<SupportArtistState> = mutable.asStateFlow()

    private var job: Job? = null

    fun open(target: BuyTarget) {
        if (target.artist.isBlank()) return
        mutable.value = SupportArtistState.Open(target)
        load(target)
    }

    fun retry() {
        val open = mutable.value as? SupportArtistState.Open ?: return
        mutable.value = SupportArtistState.Open(open.target)
        load(open.target)
    }

    fun close() {
        job?.cancel()
        mutable.value = SupportArtistState.Closed
    }

    private fun load(target: BuyTarget) {
        job?.cancel()
        job = viewModelScope.launch {
            // The phone's region picks the iTunes store, as the browser's does on the web.
            val result = catalog.buyLinks(target, Locale.getDefault().country)
            // Another song may have been opened meanwhile.
            val open = mutable.value as? SupportArtistState.Open ?: return@launch
            if (open.target != target) return@launch
            mutable.value = when (result) {
                is ServerResult.Ok -> open.copy(links = result.value)
                else -> open.copy(failed = true)
            }
        }
    }
}
