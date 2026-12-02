package com.henriquesebastiao.downtify.core.network.session

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds an `Origin` header matching the paired server's base URL for requests that
 * go to that server. The web session cookie is `SameSite=Lax`; sending the Origin
 * header keeps it valid for cookie-authenticated calls.
 */
internal class OriginInterceptor(private val store: WebSessionSource) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val session = store.current
        if (session == null || !AuthInterceptor.belongsTo(request.url, session.baseUrl)) {
            return chain.proceed(request)
        }
        return chain.proceed(
            request.newBuilder().header(ORIGIN, session.baseUrl).build(),
        )
    }

    private companion object {
        const val ORIGIN = "Origin"
    }
}
