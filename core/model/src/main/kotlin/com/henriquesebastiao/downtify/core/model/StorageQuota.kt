package com.henriquesebastiao.downtify.core.model

/**
 * How much the signed-in account has downloaded to the server, and its quota (`GET /api/me/storage`).
 * [limit] and [remaining] are null when the account has no limit (admins never do). Past the limit
 * ([exceeded]) the server refuses new downloads for this account.
 */
data class StorageQuota(val used: Long, val limit: Long?, val remaining: Long?, val exceeded: Boolean) {
    val unlimited: Boolean get() = limit == null

    /** How full it is, 0 to 1 (0 without a limit). */
    val fraction: Float
        get() = if (limit == null || limit <= 0) 0f else (used.toDouble() / limit).toFloat().coerceIn(0f, 1f)

    /** Nine tenths full or more: worth a warning before it runs out, as the web app does. */
    val nearlyFull: Boolean get() = !unlimited && fraction >= NEARLY_FULL

    private companion object {
        const val NEARLY_FULL = 0.9f
    }
}
