package com.henriquesebastiao.downtify.core.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RadioDataSourceTest {
    @Test fun `live bytes bypass the regular audio cache`() {
        val regular = spyk(ByteArrayDataSource(byteArrayOf(1)))
        val live = spyk(ByteArrayDataSource(byteArrayOf(2)))
        val sessions = mockk<SessionStore> {
            every { current } returns Session("https://fixture.test/base", "server", "test", "device", "fixture")
        }
        val source = RadioDataSource(regular, live, sessions)
        try {
            source.open(DataSpec.Builder().setUri(RadioItems.uri).build())
            val result = ByteArray(1)
            source.read(result, 0, 1)
            assertEquals(2.toByte(), result[0])
            assertEquals(Uri.parse("https://fixture.test/base/api/v1/radio/stream"), source.uri)
            verify(exactly = 0) { regular.open(any()) }
        } finally {
            source.close()
        }
    }
}
