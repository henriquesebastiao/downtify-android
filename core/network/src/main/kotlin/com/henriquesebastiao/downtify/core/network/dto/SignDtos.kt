package com.henriquesebastiao.downtify.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SignItemDto(val path: String, val params: Map<String, String> = emptyMap())

/** [ttl] in seconds: the server takes 60 s to 24 h. */
@Serializable
data class SignRequestDto(val items: List<SignItemDto>, val ttl: Int)

/** [urls] in the order of the request's items, relative to the server; [expiresAt] in epoch seconds. */
@Serializable
data class SignedUrlsDto(val urls: List<String>, @SerialName("expires_at") val expiresAt: Long = 0)
