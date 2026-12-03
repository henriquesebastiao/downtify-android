package com.henriquesebastiao.downtify.core.network.session

/**
 * What the cookie jar and the Origin interceptor read: the current web session.
 * [WebSessionStore] is the persistent implementation; tests use a fake.
 */
interface WebSessionSource {
    val current: WebSession?
    fun save(session: WebSession)

    /** Forgets the web session; the device token is untouched. */
    fun clear()
}
