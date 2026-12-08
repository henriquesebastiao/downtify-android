package com.henriquesebastiao.downtify.core.model

/** Optional station metadata, never a library track or a downloaded song. */
data class RadioStation(
    val online: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val theme: String? = null,
    val trackId: String? = null,
    val coverId: String? = null,
    val trackStartedAt: Long? = null,
    val transitionWaitMs: Long? = null,
)
