/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import chromahub.rhythm.app.features.local.data.repository.ArtistPhotoMatcher
import chromahub.rhythm.app.network.DeezerArtist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistPhotoMatcherTest {
    private fun artist(name: String, fans: Int = 0, photo: String? = "https://img/$name-$fans.jpg") =
        DeezerArtist(id = 1, name = name, link = "", pictureXl = photo, nbFan = fans)

    @Test
    fun `accents case and punctuation do not matter`() {
        assertEquals("https://img/Beyoncé-0.jpg", ArtistPhotoMatcher.match(listOf(artist("Beyoncé")), "beyonce"))
        assertEquals("https://img/AC/DC-0.jpg", ArtistPhotoMatcher.match(listOf(artist("AC/DC")), "ACDC"))
        assertEquals("https://img/Simon and Garfunkel-0.jpg", ArtistPhotoMatcher.match(listOf(artist("Simon and Garfunkel")), "Simon & Garfunkel"))
        assertEquals("https://img/米津玄師-0.jpg", ArtistPhotoMatcher.match(listOf(artist("米津玄師")), "米津玄師"))
    }

    @Test
    fun `a similar name is not a match`() {
        val results = listOf(artist("Adore Delano", 900000), artist("Adorable"), artist("DJ Adore"))
        assertNull(ArtistPhotoMatcher.match(results, "adore"))
        assertNull(ArtistPhotoMatcher.match(emptyList(), "adore"))
    }

    @Test
    fun `the best known artist with a real photo wins`() {
        val results = listOf(
            artist("Season", 5),
            artist("Season", 900, "https://cdn/images/artist//1000x1000-000000-80-0-0.jpg"),
            artist("Season", 700, "https://cdn/images/artist/d41d8cd98f00b204e9800998ecf8427e/1000x1000.jpg"),
            artist("Season", 50)
        )
        assertEquals("https://img/Season-50.jpg", ArtistPhotoMatcher.match(results, "Season"))
    }

    @Test
    fun `channel names and guests are dropped only after the full name`() {
        assertEquals(
            listOf("ALISA TAKIGAWA Official YouTube Channel", "ALISA TAKIGAWA"),
            ArtistPhotoMatcher.searchNames("ALISA TAKIGAWA Official YouTube Channel")
        )
        assertEquals(listOf("Apollo Brown - Topic", "Apollo Brown"), ArtistPhotoMatcher.searchNames("Apollo Brown - Topic"))
        assertEquals(listOf("Tyler, The Creator", "Tyler"), ArtistPhotoMatcher.searchNames("Tyler, The Creator"))
        assertEquals(listOf("Drake feat. Rihanna", "Drake"), ArtistPhotoMatcher.searchNames("Drake feat. Rihanna"))
        assertEquals(listOf("Mac DeMarco"), ArtistPhotoMatcher.searchNames("Mac DeMarco"))
        assertEquals(listOf("Daft Punk"), ArtistPhotoMatcher.searchNames("Daft Punk"))
    }
}
