package com.henriquesebastiao.downtify.core.data.cast

import com.henriquesebastiao.downtify.core.model.CastMedia
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.CastApi
import com.henriquesebastiao.downtify.core.network.dto.SignRequestDto
import com.henriquesebastiao.downtify.core.network.dto.SignedUrlsDto
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastUrlSignerTest {
    private val base = "http://192.168.1.5:8000"
    private val api = mockk<CastApi>()
    private var session: Session? = Session(base, "srv", "Home", "d1", "token")
    private val sessions = mockk<SessionStore> { every { current } answers { this@CastUrlSignerTest.session } }
    private val apis = mockk<ApiFactory> { every { createCast(any()) } returns api }
    private var now = 1_000_000_000L
    private val signer = CastUrlSigner(sessions, apis).also { it.clock = { now } }

    private fun answerEach() {
        coEvery { api.sign(any()) } answers {
            val body = firstArg<SignRequestDto>()
            SignedUrlsDto(body.items.map { it.path + "?exp=1&kid=d1&sig=s" }, expiresAt = now / 1000 + body.ttl)
        }
    }

    @Test
    fun `a queue is signed once, in batches the server takes`() = runTest {
        answerEach()
        val targets = (1..700).map { CastMedia.stream("t$it") }
        val first = signer.sign(targets)
        assertEquals(700, first.size)
        assertEquals("$base/api/v1/tracks/t1/stream?exp=1&kid=d1&sig=s", first[CastMedia.stream("t1")])
        signer.sign(targets)
        coVerify(exactly = 2) { api.sign(any()) }
    }

    @Test
    fun `an address close to expiring is asked for again`() = runTest {
        answerEach()
        val target = CastMedia.cover("t1")
        signer.sign(listOf(target))
        now += 23 * 60 * 60 * 1000L + 1
        assertEquals(null, signer.cached(target))
        signer.sign(listOf(target))
        coVerify(exactly = 2) { api.sign(any()) }
    }

    @Test
    fun `nothing is signed when the server can't be reached`() = runTest {
        coEvery { api.sign(any()) } throws IOException("down")
        assertTrue(signer.sign(listOf(CastMedia.stream("t1"))).isEmpty())
    }

    @Test
    fun `another pairing doesn't reuse the old addresses`() = runTest {
        answerEach()
        val target = CastMedia.stream("t1")
        signer.sign(listOf(target))
        session = Session(base, "srv", "Home", "d2", "token2")
        assertEquals(null, signer.cached(target))
    }
}
