package com.henriquesebastiao.downtify.core.network.session

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * Persists the `downtify_session` cookie for the paired server. Loads it only for
 * URLs that belong to the saved [WebSession.baseUrl]; stores an updated value when
 * the server sends a fresh one for the same scope.
 */
internal class WebSessionCookieJar(private val store: WebSessionSource) : CookieJar {

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val session = store.current ?: return emptyList()
        if (!AuthInterceptor.belongsTo(url, session.baseUrl)) return emptyList()
        return listOf(
            Cookie.Builder()
                .name(NAME)
                .value(session.cookie)
                .hostOnlyDomain(url.host)
                .path("/")
                .build(),
        )
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val session = store.current ?: return
        if (!AuthInterceptor.belongsTo(url, session.baseUrl)) return
        val updated = cookies.find { it.name == NAME && it.value.isNotBlank() } ?: return
        if (updated.value != session.cookie) {
            store.save(session.copy(cookie = updated.value))
        }
    }

    private companion object {
        const val NAME = "downtify_session"
    }
}
