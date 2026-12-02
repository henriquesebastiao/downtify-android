package com.henriquesebastiao.downtify.core.network.session

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Clears the web session when the server rejects the cookie (401/403). This must
 * not be installed on the device-token client: a 401 there means the device was
 * unpaired, which is handled by [AuthInterceptor].
 */
internal class WebSessionAuthInterceptor(private val store: WebSessionSource) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val session = store.current
        if (session == null || !AuthInterceptor.belongsTo(request.url, session.baseUrl)) {
            return chain.proceed(request)
        }
        val response = chain.proceed(request)
        if (response.code in CLEAR_CODES) {
            store.clear()
        }
        return response
    }

    private companion object {
        val CLEAR_CODES = setOf(401, 403)
    }
}
