package com.henriquesebastiao.downtify.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RadioStatusDto(
    val online: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val theme: String? = null,
    @SerialName("track_id") val trackId: String? = null,
    @SerialName("cover_id") val coverId: String? = null,
    @SerialName("track_started_at") val trackStartedAt: Long? = null,
    @SerialName("transition_wait_ms") val transitionWaitMs: Long? = null,
)
