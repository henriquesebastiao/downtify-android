package com.henriquesebastiao.downtify.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.data.library.LibrarySnapshot
import com.henriquesebastiao.downtify.core.data.offline.DownloadActivity
import com.henriquesebastiao.downtify.core.data.offline.OfflineLocationChange
import com.henriquesebastiao.downtify.core.data.offline.OfflineRepository
import com.henriquesebastiao.downtify.core.data.offline.OfflineState
import com.henriquesebastiao.downtify.core.data.session.ConnectionState
import com.henriquesebastiao.downtify.core.data.session.ServerRepository
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import com.henriquesebastiao.downtify.core.data.settings.ThemeMode
import com.henriquesebastiao.downtify.core.data.settings.UserSettings
import com.henriquesebastiao.downtify.core.model.AppFont
import com.henriquesebastiao.downtify.core.model.NormalizationLevel
import com.henriquesebastiao.downtify.core.model.OfflinePlanner
import com.henriquesebastiao.downtify.core.model.OfflineProgress
import com.henriquesebastiao.downtify.core.model.PlaybackContextType
import com.henriquesebastiao.downtify.core.model.StreamFormat
import com.henriquesebastiao.downtify.core.model.StreamQuality
import com.henriquesebastiao.downtify.core.model.Transcoding
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val serverName: String = "",
    val username: String = "",
    val address: String = "",
    val baseUrl: String = "",
    val version: String = "",
    val apiVersion: Int = 0,
    val connection: ConnectionState = ConnectionState.Unknown,
    val transcoding: Transcoding = Transcoding(),
    val settings: UserSettings = UserSettings(),
    val qualityOptions: List<StreamQuality> = listOf(StreamQuality.Original),
    val offlineUsedBytes: Long = 0,
    val offlineDirectory: String = "",
    val locationChange: OfflineLocationChange = OfflineLocationChange.Idle,
    val keepAllSongs: Boolean = false,
    val allSongsProgress: OfflineProgress? = null,
    val downloadActivity: DownloadActivity = DownloadActivity.Idle,
    val librarySongCount: Int = 0,
    val libraryBytes: Long = 0,
    val clientCertificate: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val server: ServerRepository,
    private val settings: SettingsRepository,
    private val offline: OfflineRepository,
    private val library: LibraryRepository,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = combine(
        combine(server.session, server.clientCertificate, ::Pair),
        server.serverInfo,
        server.connection,
        settings.settings,
        combine(
            offline.state,
            offline.locationChange,
            offline.activity.onStart { emit(DownloadActivity.Idle) },
            library.library,
        ) { offlineState, locationChange, activity, snapshot ->
            OfflineSummary(offlineState, locationChange, activity, snapshot)
        },
    ) { (session, clientCert), info, connection, prefs, summary ->
        val transcoding = info?.capabilities?.transcoding ?: Transcoding()
        val offlineState = summary.offlineState
        val tracks = summary.snapshot?.tracks.orEmpty()
        SettingsUiState(
            serverName = session?.serverName.orEmpty().ifBlank { info?.name.orEmpty() },
            username = session?.username.orEmpty(),
            address = session?.baseUrl.orEmpty().substringAfter("://"),
            baseUrl = session?.baseUrl.orEmpty(),
            version = info?.version.orEmpty(),
            apiVersion = info?.apiVersion ?: 0,
            connection = connection,
            transcoding = transcoding,
            settings = prefs,
            qualityOptions = qualityOptions(transcoding),
            offlineUsedBytes = offlineState?.usedBytes ?: 0,
            offlineDirectory = offline.locationLabel(),
            locationChange = summary.locationChange,
            keepAllSongs = offlineState?.isKept(PlaybackContextType.Songs, "") == true,
            allSongsProgress = offlineState?.kept(PlaybackContextType.Songs, "")?.progress,
            downloadActivity = summary.activity,
            librarySongCount = tracks.size,
            libraryBytes = tracks.sumOf { it.size.coerceAtLeast(0) },
            clientCertificate = clientCert,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState())

    init {
        viewModelScope.launch { server.refresh() }
    }

    fun setWifiQuality(value: StreamQuality) = launch { settings.setWifiQuality(value) }
    fun setMobileQuality(value: StreamQuality) = launch { settings.setMobileQuality(value) }
    fun setNormalizeVolume(value: Boolean) = launch { settings.setNormalizeVolume(value) }
    fun setNormalizationLevel(value: NormalizationLevel) = launch { settings.setNormalizationLevel(value) }
    fun setTheme(value: ThemeMode) = launch { settings.setTheme(value) }
    fun setDynamicColor(value: Boolean) = launch { settings.setDynamicColor(value) }
    fun setAmoled(value: Boolean) = launch { settings.setAmoled(value) }
    fun setFont(value: AppFont) = launch { settings.setFont(value) }
    fun setFloatingNavBar(value: Boolean) = launch { settings.setFloatingNavBar(value) }
    fun setDownloadWifiOnly(value: Boolean) = launch { settings.setDownloadWifiOnly(value) }
    fun setOfflineLimit(bytes: Long) = launch { settings.setOfflineLimit(bytes) }
    fun setOfflineDirectory(uri: String?) = launch { offline.setDirectory(uri) }
    fun downloadAllSongs(removeLimit: Boolean = false) = launch {
        if (removeLimit) settings.setOfflineLimit(OfflinePlanner.UNLIMITED)
        offline.setKept(PlaybackContextType.Songs, "", keep = true)
    }
    fun removeAllSongs() = launch { offline.setKept(PlaybackContextType.Songs, "", keep = false) }
    fun setReadAhead(tracks: Int) = launch { settings.setReadAhead(tracks) }
    fun setStreamCacheMb(mb: Int) = launch { settings.setStreamCacheMb(mb) }
    fun setReadAheadMobile(enabled: Boolean) = launch { settings.setReadAheadMobile(enabled) }
    fun setClientCertificate(alias: String?) = launch {
        server.setClientCertificate(alias)
        server.refresh()
    }
    fun unpair() = launch { server.unpair() }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private data class OfflineSummary(
        val offlineState: OfflineState?,
        val locationChange: OfflineLocationChange,
        val activity: DownloadActivity,
        val snapshot: LibrarySnapshot?,
    )

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        private val SUGGESTED = mapOf(
            StreamFormat.Opus to listOf(96, 128, 160, 256),
            StreamFormat.Aac to listOf(128, 192, 256),
            StreamFormat.Mp3 to listOf(128, 192, 320),
        )

        fun qualityOptions(transcoding: Transcoding): List<StreamQuality> {
            if (!transcoding.available) return listOf(StreamQuality.Original)
            val transcoded = SUGGESTED.flatMap { (format, bitrates) ->
                if (transcoding.formats.isNotEmpty() && format.wireName !in transcoding.formats) {
                    return@flatMap emptyList()
                }
                bitrates.filter {
                    transcoding.bitrates.isEmpty() || it in transcoding.bitrates
                }.map { StreamQuality(format, it) }
            }
            return listOf(StreamQuality.Original) + transcoded
        }
    }
}
