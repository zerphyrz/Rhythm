/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import chromahub.rhythm.app.shared.data.model.Album
import chromahub.rhythm.app.shared.data.model.Artist
import chromahub.rhythm.app.shared.data.model.Playlist
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.util.GenreUtils
import java.text.Normalizer
import java.util.Locale

/** A genre with its songs. */
internal data class Genre(val name: String, val songs: List<Song>)

internal data class SearchResults(
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val genres: List<Genre> = emptyList(),
    val playlists: List<Playlist> = emptyList()
)

private val marks = Regex("\\p{Mn}+")

/** Lower case without accents, so that "beyonce" finds "Beyoncé". */
internal fun searchKey(text: String): String =
    marks.replace(Normalizer.normalize(text, Normalizer.Form.NFKD), "").lowercase(Locale.ROOT)

/** The library prepared for searching, so that only the query has to be looked at while typing. */
internal class LibrarySearch(songs: List<Song>, albums: List<Album>, artists: List<Artist>, playlists: List<Playlist>) {
    /** [name] decides the order of the results, [others] can match as well. */
    private class Entry<T>(val item: T, val name: String, val others: String)

    private val songs = songs.map { song ->
        Entry(song, searchKey(song.title), searchKey(listOfNotNull(song.artist, song.album, song.albumArtist, song.genre).joinToString("\n")))
    }
    private val albums = albums.map { Entry(it, searchKey(it.title), searchKey(it.artist)) }
    private val artists = artists.map { Entry(it, searchKey(it.name), "") }
    private val playlists = playlists.map { Entry(it, searchKey(it.name), "") }
    private val genres = songs
        .flatMap { song -> GenreUtils.splitGenres(song.genre).map { it to song } }
        .groupBy({ searchKey(it.first) }, { it })
        .map { (key, entries) -> Entry(Genre(entries.first().first, entries.map { it.second }.distinctBy { it.id }), key, "") }

    fun find(query: String): SearchResults {
        val key = searchKey(query).trim()
        val words = key.split(' ', '\u3000').filter { it.isNotEmpty() }
        if (words.isEmpty()) return SearchResults()
        return SearchResults(songs.find(key, words), albums.find(key, words), artists.find(key, words), genres.find(key, words), playlists.find(key, words))
    }

    /** Every word has to be somewhere; the closer the name is to the query, the earlier the item comes. */
    private fun <T> List<Entry<T>>.find(key: String, words: List<String>): List<T> = this
        .filter { entry -> words.all { it in entry.name || it in entry.others } }
        .sortedBy { entry ->
            when {
                entry.name == key -> 0
                entry.name.startsWith(key) -> 1
                " $key" in entry.name -> 2
                key in entry.name -> 3
                words.any { it in entry.name } -> 4
                else -> 5
            }
        }
        .map { it.item }
}
