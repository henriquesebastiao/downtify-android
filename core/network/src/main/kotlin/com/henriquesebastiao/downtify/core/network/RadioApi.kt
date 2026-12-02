package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.RadioStatusDto
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST

/** Optional server radio contract. A 404 means this server has no enabled radio. */
interface RadioApi {
    @GET("api/v1/radio")
    suspend fun status(): Response<RadioStatusDto>

    @Headers("X-Downtify-Radio: 1")
    @POST("api/v1/radio/wake")
    suspend fun prepare(): JsonObject
}
