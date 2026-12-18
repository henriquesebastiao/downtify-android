package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.HiddenSongsDto
import com.henriquesebastiao.downtify.core.network.dto.HiddenSongsEditDto
import com.henriquesebastiao.downtify.core.network.dto.HiddenSongsResultDto
import com.henriquesebastiao.downtify.core.network.dto.PlaylistNameDto
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * Other people's playlists and the songs hidden from one's own imported playlists, from the mobile
 * client contract's playlist routes; apart from [DowntifyApi] only to keep each interface small.
 * Servers before sharing answer 404.
 */
interface PlaylistSharingApi {
    /** Follow someone's public playlist: it stays in the user's lists and follows the owner's changes. */
    @POST("api/v1/playlists/follow")
    suspend fun follow(@Body body: PlaylistNameDto)

    @DELETE("api/v1/playlists/follow")
    suspend fun unfollow(@Query("name") name: String)

    /** Clears the `new` marker of a playlist shared with the user. */
    @POST("api/v1/playlists/seen")
    suspend fun markSeen(@Body body: PlaylistNameDto)

    /** The songs the user hid from an imported playlist of theirs. */
    @GET("api/v1/playlists/hidden")
    suspend fun hiddenSongs(@Query("name") name: String): HiddenSongsDto

    /** Hides tracks from an imported playlist of the user's, or shows hidden ones again (`409` on any other). */
    @POST("api/v1/playlists/hidden")
    suspend fun editHidden(@Body body: HiddenSongsEditDto): HiddenSongsResultDto
}
