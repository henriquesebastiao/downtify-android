package com.henriquesebastiao.downtify.core.network.session

/** A web-session cookie for the paired server, obtained with the account password. */
data class WebSession(
    /** No trailing slash; may have a path (a reverse proxy). */
    val baseUrl: String,
    val username: String,
    /** The opaque `downtify_session` cookie value. */
    val cookie: String,
) {
    override fun toString(): String = "WebSession(baseUrl=$baseUrl, username=$username, cookie=***)"
}
