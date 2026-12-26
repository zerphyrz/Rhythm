/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.local.data.repository

import chromahub.rhythm.app.network.DeezerArtist
import java.text.Normalizer

/**
 * Decides which online search result, if any, is the artist in the library. A wrong face is worse
 * than none, so only the same name counts; accents, case and punctuation may differ.
 */
internal object ArtistPhotoMatcher {
    private val BRACKETED = Regex("""\s*[(\[][^)\]]*[)\]]\s*""")
    private val CHANNEL_SUFFIX = Regex(
        """(\s*-\s*topic|vevo|\s+official(\s+(youtube\s+)?channel|\s+music)?|\s+youtube\s+channel)$""",
        RegexOption.IGNORE_CASE
    )
    private val GUESTS = Regex("""\s+(feat|ft|featuring)\b\.?.*$|\s*[,;/].*$""", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("""\p{M}+""")
    private val SEPARATORS = Regex("""[^\p{L}\p{N}]+""")

    /** Deezer answers with one of these when it has no photo. */
    private val EMPTY_PICTURES = listOf("/artist//", "d41d8cd98f00b204e9800998ecf8427e")

    /** Names to look up, most exact first. */
    fun searchNames(name: String): List<String> {
        val full = name.trim()
        val plain = full.replace(BRACKETED, " ").trim().replace(CHANNEL_SUFFIX, "").trim()
        val main = plain.replace(GUESTS, "").trim()
        return listOf(full, plain, main).filter { it.isNotEmpty() }.distinctBy(::normalize)
    }

    fun match(results: List<DeezerArtist>, name: String): String? {
        val wanted = normalize(name)
        return results
            .filter { normalize(it.name) == wanted }
            .sortedByDescending { it.nbFan }
            .firstNotNullOfOrNull(::photo)
    }

    private fun photo(artist: DeezerArtist): String? =
        listOf(artist.pictureXl, artist.pictureBig, artist.pictureMedium, artist.picture)
            .firstOrNull { url -> !url.isNullOrBlank() && EMPTY_PICTURES.none { it in url } }

    private fun normalize(name: String): String {
        val simple = Normalizer.normalize(name, Normalizer.Form.NFKD)
            .replace(MARKS, "")
            .lowercase()
            .replace("&", " and ")
            .replace(SEPARATORS, "")
        return simple.ifEmpty { name.trim().lowercase() }
    }
}
