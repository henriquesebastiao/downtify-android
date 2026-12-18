package com.henriquesebastiao.downtify.core.network

import com.henriquesebastiao.downtify.core.network.dto.SignRequestDto
import com.henriquesebastiao.downtify.core.network.dto.SignedUrlsDto
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * Signed URLs for a Cast receiver, which fetches media itself and can't send the token
 * ("Signed URLs" in the mobile client contract). Apart from [DowntifyApi] only to keep each
 * interface small.
 */
interface CastApi {
    @POST("api/v1/sign")
    suspend fun sign(@Body body: SignRequestDto): SignedUrlsDto
}
