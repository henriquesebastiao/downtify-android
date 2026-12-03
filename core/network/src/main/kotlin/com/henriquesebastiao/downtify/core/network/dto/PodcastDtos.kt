package com.henriquesebastiao.downtify.core.network.dto

import com.henriquesebastiao.downtify.core.model.PodcastEpisode
import com.henriquesebastiao.downtify.core.model.PodcastShow
import com.henriquesebastiao.downtify.core.model.ResolvedEpisode
import com.henriquesebastiao.downtify.core.model.ResolvedShow
import com.henriquesebastiao.downtify.core.model.SearchResultShow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The web API's podcast objects (`/api/podcasts/…`). Like the rest of the web API they aren't
// versioned like `/api/v1`, so every field has a default and unknown ones are ignored.

@Serializable
data class PodcastShowDto(
    val id: Long = 0,
    val name: String = "",
    val author: String? = null,
    val description: String? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
    @SerialName("episode_count") val episodeCount: Int = 0,
    @SerialName("downloaded_count") val downloadedCount: Int = 0,
    @SerialName("feed_url") val feedUrl: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    val retention: Int? = null,
    @SerialName("interval_minutes") val intervalMinutes: Int? = null,
    val enabled: Boolean? = null,
) {
    fun toModel() = PodcastShow(
        id = id,
        name = name,
        author = author.orEmpty(),
        description = description.orEmpty(),
        artworkUrl = artworkUrl.orEmpty(),
        episodeCount = episodeCount,
        downloadedCount = downloadedCount,
        feedUrl = feedUrl.orEmpty(),
        sourceUrl = sourceUrl.orEmpty(),
        retention = retention ?: 0,
        intervalMinutes = intervalMinutes ?: DEFAULT_PODCAST_INTERVAL_MINUTES,
        enabled = enabled != false,
    )
}

private const val DEFAULT_PODCAST_INTERVAL_MINUTES = 720

@Serializable
data class PodcastEpisodeDto(
    val id: Long = 0,
    @SerialName("show_id") val showId: Long = 0,
    val title: String? = null,
    val description: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Double? = null,
    @SerialName("season_number") val seasonNumber: Int? = null,
    @SerialName("episode_number") val episodeNumber: Int? = null,
    val filename: String? = null,
    @SerialName("position_seconds") val positionSeconds: Double? = null,
    val played: Boolean? = null,
) {
    fun toModel() = PodcastEpisode(
        id = id,
        showId = showId,
        title = title.orEmpty(),
        description = description.orEmpty(),
        publishedAt = publishedAt.orEmpty(),
        durationSeconds = durationSeconds?.toInt() ?: 0,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        filename = filename?.takeIf { it.isNotBlank() },
        positionSeconds = positionSeconds ?: 0.0,
        played = played == true,
    )
}

/** `GET /api/podcasts/shows/{id}/episodes`. */
@Serializable
data class PodcastEpisodesDto(
    val show: PodcastShowDto = PodcastShowDto(),
    val episodes: List<PodcastEpisodeDto> = emptyList(),
)

/** `PUT /api/podcasts/episodes/{id}/playback`: either field alone is fine. */
@Serializable
data class PodcastPlaybackRequest(
    @SerialName("position_seconds") val positionSeconds: Double? = null,
    val played: Boolean? = null,
)

/** `POST /api/auth/login`: the web session sign-in. */
@Serializable
data class WebLoginRequest(val username: String, val password: String)

/** `POST /api/auth/login`: the server confirms and drops a cookie. */
@Serializable
data class WebLoginResponse(@SerialName("signed_in") val signedIn: Boolean = false, val user: WebLoginUserDto? = null)

@Serializable
data class WebLoginUserDto(val username: String = "")

/** `POST /api/podcasts/subscribe`. */
@Serializable
data class PodcastSubscribeRequest(
    @SerialName("feed_url") val feedUrl: String,
    val name: String,
    val author: String = "",
    val description: String = "",
    @SerialName("artwork_url") val artworkUrl: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
    val retention: Int = 0,
    @SerialName("interval_minutes") val intervalMinutes: Int = 720,
)

/** `PATCH /api/podcasts/shows/{id}`: every field is optional. */
@Serializable
data class PodcastEditRequest(
    val retention: Int? = null,
    @SerialName("interval_minutes") val intervalMinutes: Int? = null,
    val enabled: Boolean? = null,
)

/** One row in `GET /api/podcasts/search`. */
@Serializable
data class PodcastSearchResultDto(
    val name: String = "",
    val author: String? = null,
    @SerialName("feed_url") val feedUrl: String? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
) {
    fun toModel() = SearchResultShow(
        name = name,
        author = author.orEmpty(),
        feedUrl = feedUrl.orEmpty(),
        artworkUrl = artworkUrl.orEmpty(),
    )
}

/** `GET /api/podcasts/search`. */
@Serializable
data class PodcastSearchResultsDto(val results: List<PodcastSearchResultDto> = emptyList())

/** One episode in `POST /api/podcasts/resolve`. */
@Serializable
data class PodcastResolvedEpisodeDto(
    val title: String? = null,
    val description: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Double? = null,
    @SerialName("season_number") val seasonNumber: Int? = null,
    @SerialName("episode_number") val episodeNumber: Int? = null,
) {
    fun toModel() = ResolvedEpisode(
        title = title.orEmpty(),
        description = description.orEmpty(),
        publishedAt = publishedAt.orEmpty(),
        durationSeconds = durationSeconds?.toInt() ?: 0,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
    )
}

/** `POST /api/podcasts/resolve`. */
@Serializable
data class PodcastResolveResultDto(
    val show: PodcastResolvedShowDto = PodcastResolvedShowDto(),
    val episodes: List<PodcastResolvedEpisodeDto> = emptyList(),
    @SerialName("matched_episode_guid") val matchedEpisodeGuid: String? = null,
    @SerialName("already_subscribed") val alreadySubscribed: Boolean = false,
) {
    fun toModel() = ResolvedShow(
        name = show.name,
        author = show.author.orEmpty(),
        description = show.description.orEmpty(),
        artworkUrl = show.artworkUrl.orEmpty(),
        feedUrl = show.feedUrl.orEmpty(),
        sourceUrl = show.sourceUrl.orEmpty(),
        episodes = episodes.map { it.toModel() },
        matchedEpisodeGuid = matchedEpisodeGuid,
        alreadySubscribed = alreadySubscribed,
    )
}

@Serializable
data class PodcastResolvedShowDto(
    val name: String = "",
    val author: String? = null,
    val description: String? = null,
    @SerialName("artwork_url") val artworkUrl: String? = null,
    @SerialName("feed_url") val feedUrl: String? = null,
    @SerialName("source_url") val sourceUrl: String? = null,
)
