package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.PodcastEditRequest
import com.henriquesebastiao.downtify.core.network.dto.PodcastShowDto
import com.henriquesebastiao.downtify.core.network.dto.PodcastSubscribeRequest
import com.henriquesebastiao.downtify.core.network.dto.WebLoginRequest
import com.henriquesebastiao.downtify.core.network.dto.WebLoginResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Web-app routes that need a browser session cookie. Kept separate from [WebApi]
 * so this interface stays under detekt's size limit and its client has no
 * [AuthInterceptor] (a Bearer token would win and make the call device-scoped).
 */
interface PodcastSessionApi {
    @POST("api/auth/login")
    suspend fun login(@Body body: WebLoginRequest): Response<WebLoginResponse>

    @POST("api/podcasts/subscribe")
    suspend fun subscribe(@Body body: PodcastSubscribeRequest): PodcastShowDto

    @PATCH("api/podcasts/shows/{id}")
    suspend fun editShow(@Path("id") showId: Long, @Body body: PodcastEditRequest): PodcastShowDto

    @DELETE("api/podcasts/shows/{id}")
    suspend fun unsubscribe(@Path("id") showId: Long, @Query("keep_files") keepFiles: Boolean): Response<Unit>
}
