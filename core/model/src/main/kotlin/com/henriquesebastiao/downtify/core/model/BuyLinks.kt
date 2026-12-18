package com.henriquesebastiao.downtify.core.model

/**
 * What "Support the artist" looks up (`GET /api/buy`): a song when [title] is set, else an album when
 * [album] is, else everything by [artist].
 */
data class BuyTarget(val artist: String, val title: String = "", val album: String = "") {
    /** The line naming it over the links: "Song · Artist", or the artist alone. */
    val heading: String
        get() = title.ifBlank { album }.let { name -> if (name.isBlank()) artist else "$name · $artist" }
}

/** Where to buy something by an artist, as the server lists it: the store's own item first, then searches. */
data class BuyLinks(val query: String, val links: List<BuyLink>)

/**
 * One store's link. [match] is the store's own item (or the artist's website), not a search;
 * [price] is in [currency] and only set when the store said.
 */
data class BuyLink(
    val store: String,
    val label: String,
    val url: String,
    val match: Boolean,
    val price: Double?,
    val currency: String,
) {
    val isWebsite: Boolean get() = store == WEBSITE

    /** Only plain web links open; anything else the server might send is left out. */
    val opens: Boolean get() = url.startsWith("https://", ignoreCase = true) ||
        url.startsWith("http://", ignoreCase = true)

    /** The website's host without "www.", for its row. */
    val host: String
        get() = url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")

    companion object {
        const val WEBSITE = "website"
    }
}
