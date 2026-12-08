package com.henriquesebastiao.downtify.core.data.radio

import com.henriquesebastiao.downtify.core.model.RadioStation
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

/** Calls the optional connector with the existing paired-device credentials. */
@Singleton
class RadioRepository @Inject constructor(private val sessions: SessionStore, private val apis: ApiFactory) {
    suspend fun status(): RadioStation = withContext(Dispatchers.IO) {
        val expected = sessions.current ?: throw IOException("Not paired")
        val response = apis.createRadio(expected.baseUrl).status()
        if (!response.isSuccessful) throw HttpException(response)
        if (sessions.current != expected) throw IOException("Association changed")
        val dto = response.body() ?: throw IOException("Missing station status")
        RadioStation(
            dto.online,
            dto.title,
            dto.artist,
            dto.theme,
            dto.trackId,
            dto.coverId,
            dto.trackStartedAt,
            dto.transitionWaitMs,
        )
    }

    suspend fun prepare() = withContext(Dispatchers.IO) {
        val expected = sessions.current ?: throw IOException("Not paired")
        apis.createRadio(expected.baseUrl).prepare()
        if (sessions.current != expected) throw IOException("Association changed")
    }
}
