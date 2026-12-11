package com.henriquesebastiao.downtify.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumMergeTest {

    private fun local(title: String, number: Int = 0) = track(
        id = title.lowercase().replace(" ", "-"),
        title = title,
        trackNumber = number,
    )

    private fun remote(title: String) = RemoteSong(
        id = "remote-${title.lowercase().replace(" ", "-")}",
        title = title,
        artists = listOf("Artist"),
        album = "Album",
        coverUrl = "",
        durationSeconds = 200,
        url = "https://music.youtube.com/watch?v=${title.lowercase().replace(" ", "_")}",
        source = CatalogSource.YouTube,
        previewUrl = "",
        year = "2024",
        raw = "{}",
    )

    @Test
    fun `folded title match replaces an external row with the local track`() {
        val local = listOf(local("Salt & Glass", 3), local("Low Tide", 1))
        val external = listOf(remote("Low Tide"), remote("Salt & Glass"), remote("Extra"))

        val rows = mergedAlbumRows(local, external)

        assertEquals(
            listOf(
                AlbumRow.Local(local[1], 1),
                AlbumRow.Local(local[0], 0),
                AlbumRow.External(external[2]),
            ),
            rows,
        )
    }

    @Test
    fun `unmatched external rows stay in spine order`() {
        val local = listOf(local("Low Tide", 1))
        val external = listOf(remote("Intro"), remote("Low Tide"), remote("Outro"))

        val rows = mergedAlbumRows(local, external)

        assertEquals(
            listOf(
                AlbumRow.External(external[0]),
                AlbumRow.Local(local[0], 0),
                AlbumRow.External(external[2]),
            ),
            rows,
        )
    }

    @Test
    fun `local tracks not in the external list are appended in local order`() {
        val local = listOf(local("Low Tide", 1), local("Hidden Track", 2))
        val external = listOf(remote("Low Tide"))

        val rows = mergedAlbumRows(local, external)

        assertEquals(
            listOf(
                AlbumRow.Local(local[0], 0),
                AlbumRow.Local(local[1], 1),
            ),
            rows,
        )
    }

    @Test
    fun `empty external returns all local tracks in order`() {
        val local = listOf(local("One", 1), local("Two", 2))

        val rows = mergedAlbumRows(local, emptyList())

        assertEquals(
            listOf(
                AlbumRow.Local(local[0], 0),
                AlbumRow.Local(local[1], 1),
            ),
            rows,
        )
    }

    @Test
    fun `empty local returns all external rows`() {
        val external = listOf(remote("One"), remote("Two"))

        val rows = mergedAlbumRows(emptyList(), external)

        assertEquals(
            listOf(
                AlbumRow.External(external[0]),
                AlbumRow.External(external[1]),
            ),
            rows,
        )
    }

    @Test
    fun `spine order is preserved across mixed rows`() {
        val local = listOf(local("B", 2), local("A", 1))
        val external = listOf(remote("A"), remote("C"), remote("B"))

        val rows = mergedAlbumRows(local, external)

        assertEquals(
            listOf(
                AlbumRow.Local(local[1], 1),
                AlbumRow.External(external[1]),
                AlbumRow.Local(local[0], 0),
            ),
            rows,
        )
    }
}
