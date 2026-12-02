package com.henriquesebastiao.downtify.core.network.session

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The web session (cookie) for the paired server, kept across launches. The cookie
 * is encrypted with its own Keystore-backed key ([WebSessionCipher]).
 *
 * Reads block on first use (Keystore); call [ensureLoaded] off the main thread
 * before relying on [session].
 */
@Singleton
class WebSessionStore @Inject constructor(@ApplicationContext context: Context) : WebSessionSource {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val cipher = WebSessionCipher(context)
    private val state = MutableStateFlow<WebSession?>(null)
    private val lock = Any()

    @Volatile
    private var loaded = false

    /** The web session, or null. */
    val session: StateFlow<WebSession?>
        get() {
            ensureLoaded()
            return state.asStateFlow()
        }

    override val current: WebSession? get() = session.value

    fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (!loaded) {
                state.value = read()
                loaded = true
            }
        }
    }

    override fun save(session: WebSession) = synchronized(lock) {
        prefs.edit {
            putString(KEY_BASE_URL, session.baseUrl)
            putString(KEY_USERNAME, session.username)
            putString(KEY_COOKIE, cipher.encrypt(session.cookie))
        }
        loaded = true
        state.value = session
    }

    /** Forgets the web session. The device token is not affected. */
    override fun clear() = synchronized(lock) {
        ensureLoaded()
        prefs.edit {
            remove(KEY_BASE_URL)
            remove(KEY_USERNAME)
            remove(KEY_COOKIE)
        }
        state.value = null
    }

    private fun read(): WebSession? {
        val baseUrl = prefs.getString(KEY_BASE_URL, null) ?: return null
        val encrypted = prefs.getString(KEY_COOKIE, null) ?: return null
        val cookie = try {
            cipher.decrypt(encrypted)
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "Could not decrypt the web session cookie; sign in again", e)
            prefs.edit {
                remove(KEY_BASE_URL)
                remove(KEY_USERNAME)
                remove(KEY_COOKIE)
            }
            return null
        }
        return WebSession(
            baseUrl = baseUrl,
            username = prefs.getString(KEY_USERNAME, "").orEmpty(),
            cookie = cookie,
        )
    }

    private companion object {
        const val TAG = "WebSessionStore"
        const val PREFS = "downtify_web_session"
        const val KEY_BASE_URL = "base_url"
        const val KEY_USERNAME = "username"
        const val KEY_COOKIE = "cookie"
    }
}
