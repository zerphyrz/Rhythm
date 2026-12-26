/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.net.TestUri
import chromahub.rhythm.app.shared.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {
    private fun song(id: String, title: String, artist: String, album: String = "", genre: String? = null) =
        Song(id = id, title = title, artist = artist, album = album, duration = 1000, uri = TestUri("content", "/$id"), genre = genre)

    private fun find(query: String, vararg songs: Song) = LibrarySearch(songs.toList(), emptyList(), emptyList(), emptyList()).find(query)

    private fun ids(query: String, vararg songs: Song) = find(query, *songs).songs.map { it.id }

    @Test
    fun `the closest titles come first`() {
        val songs = arrayOf(
            song("artist", "Other", "One More"),
            song("inside", "Someone Moreover", "A"),
            song("word", "Just One More Time", "A"),
            song("start", "One More Time (Radio Edit)", "Daft Punk"),
            song("exact", "one more", "A"),
            song("no", "Once", "B")
        )
        assertEquals(listOf("exact", "start", "word", "inside", "artist"), ids("One More", *songs))
    }

    @Test
    fun `words can be spread over title, artist and album`() {
        val songs = arrayOf(song("1", "One More Time", "Daft Punk", "Discovery"), song("2", "Aerodynamic", "Daft Punk", "Discovery"))
        assertEquals(listOf("1"), ids("  daft   TIME ", *songs))
        assertEquals(listOf("1", "2"), ids("discovery punk", *songs))
        assertTrue(ids("daft missing", *songs).isEmpty())
    }

    @Test
    fun `accents, case and character width do not matter`() {
        assertEquals(listOf("1"), ids("beyonce", song("1", "Halo", "Beyoncé")))
        assertEquals(listOf("1"), ids("女神", song("1", "TVアニメ「女神寮の寮母くん。」", "女神寮生")))
        assertEquals(listOf("1"), ids("ABC", song("1", "ＡＢＣ", "x")))
    }

    @Test
    fun `an empty query finds nothing and genres collect their songs`() {
        val songs = arrayOf(song("1", "a", "b", genre = "Gaming"), song("2", "c", "d", genre = "gaming"))
        assertEquals(SearchResults(), find("   ", *songs))
        assertEquals(listOf(listOf("1", "2")), find("gam", *songs).genres.map { genre -> genre.songs.map { it.id } })
    }
}
