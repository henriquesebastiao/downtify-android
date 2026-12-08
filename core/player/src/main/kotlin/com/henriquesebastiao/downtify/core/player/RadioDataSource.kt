package com.henriquesebastiao.downtify.core.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.io.IOException

/** A live MP3 must bypass the seek/replay cache entirely. */
@UnstableApi
internal class RadioDataSource(
    private val regular: DataSource,
    private val live: DataSource,
    private val sessions: SessionStore,
) : DataSource {
    private var active: DataSource? = null
    override fun addTransferListener(listener: TransferListener) {
        regular.addTransferListener(listener)
        live.addTransferListener(listener)
    }
    override fun open(dataSpec: DataSpec): Long {
        val radio = dataSpec.uri == RadioItems.uri
        active = if (radio) live else regular
        val spec = if (radio) {
            val paired = sessions.current ?: throw IOException("Not paired")
            dataSpec.withUri(Uri.parse(RadioItems.url(paired.baseUrl)))
        } else {
            dataSpec
        }
        return checkNotNull(active).open(spec)
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        checkNotNull(active).read(buffer, offset, length)
    override fun getUri(): Uri? = active?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()
    override fun close() {
        try {
            active?.close()
        } finally {
            active = null
        }
    }
}
