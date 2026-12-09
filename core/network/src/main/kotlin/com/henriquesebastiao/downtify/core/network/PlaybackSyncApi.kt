package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.CommandRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaybackSessionDto
import com.henriquesebastiao.downtify.core.network.dto.SyncLeadRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncLeaveRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncOutputRequest
import com.henriquesebastiao.downtify.core.network.dto.SyncStartRequest
import com.henriquesebastiao.downtify.core.network.dto.TransferRequest
import kotlinx.serialization.json.JsonElement
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * The account's players: Continue here, remote control and synchronized playback. Apart from
 * [DowntifyApi] to keep each interface small. A server before this feature, or without accounts,
 * answers 404; `/lead` answers 409 while the leader is still there. Every call returns a [Response] so
 * the caller reads the status code. A group is a [JsonElement]: an object, or JSON `null` when none
 * (decode it with `NetworkJson.decodeFromJsonElement<SyncGroupDto>`).
 */
interface PlaybackSyncApi {
    @GET("api/playback/sessions")
    suspend fun sessions(@Query("player") player: String): Response<List<PlaybackSessionDto>>

    @POST("api/playback/transfer")
    suspend fun transfer(@Body body: TransferRequest): Response<Unit>

    @POST("api/playback/command")
    suspend fun command(@Body body: CommandRequest): Response<Unit>

    @GET("api/playback/sync")
    suspend fun getSync(): Response<JsonElement>

    @POST("api/playback/sync")
    suspend fun postSync(@Body body: SyncStartRequest): Response<JsonElement>

    @POST("api/playback/sync/leave")
    suspend fun leave(@Body body: SyncLeaveRequest): Response<JsonElement>

    @POST("api/playback/sync/lead")
    suspend fun lead(@Body body: SyncLeadRequest): Response<JsonElement>

    @POST("api/playback/sync/output")
    suspend fun output(@Body body: SyncOutputRequest): Response<JsonElement>

    @DELETE("api/playback/sync")
    suspend fun deleteSync(): Response<Unit>
}
