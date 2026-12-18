package com.henriquesebastiao.downtify.core.network.dto

import com.henriquesebastiao.downtify.core.model.BuyLink
import com.henriquesebastiao.downtify.core.model.BuyLinks
import kotlinx.serialization.Serializable

/** `GET /api/buy`: `{kind, query, links}`. */
@Serializable
data class BuyLinksDto(val kind: String = "", val query: String = "", val links: List<BuyLinkDto> = emptyList()) {
    fun toModel() = BuyLinks(query, links.map { it.toModel() })
}

@Serializable
data class BuyLinkDto(
    val store: String = "",
    val label: String = "",
    val url: String = "",
    val match: Boolean = false,
    val price: Double? = null,
    val currency: String? = null,
) {
    fun toModel() = BuyLink(store, label, url, match, price?.takeIf { it > 0 }, currency.orEmpty())
}
