/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import chromahub.rhythm.app.features.local.data.database.RhythmDatabase
import chromahub.rhythm.app.features.local.data.database.entity.toSong
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Song

/** The queue as it was when playback last stopped. */
internal class SavedQueue(val items: List<MediaItem>, val index: Int, val positionMs: Long) {
    companion object {
        fun exists(settings: AppSettings) =
            settings.queuePersistenceEnabled.value && settings.savedQueueIndex.value >= 0 && settings.savedQueue.value.isNotEmpty()

        /** Null if there is none, or if none of its songs are left. */
        suspend fun load(context: Context, settings: AppSettings): SavedQueue? {
            if (!exists(settings)) return null
            val ids = settings.savedQueue.value
            val songs = RhythmDatabase.getInstance(context).songDao().getSongsByIds(ids).associate { it.id to it.toSong() }
            val savedIndex = settings.savedQueueIndex.value
            val index = indexAfterRemoval(ids, savedIndex, songs.keys) ?: return null
            val sameSong = ids.getOrNull(savedIndex) in songs.keys
            return SavedQueue(ids.mapNotNull { songs[it]?.toMediaItem() }, index, if (sameSong) settings.savedPlaybackPosition.value else 0L)
        }

        /** Where the song at [index] of [ids] is once only [left] remain, or the song after it if it is gone. */
        fun indexAfterRemoval(ids: List<String>, index: Int, left: Set<String>): Int? {
            val size = ids.count { it in left }
            return if (size == 0) null else ids.take(index).count { it in left }.coerceAtMost(size - 1)
        }
    }
}

internal fun Song.toMediaItem(): MediaItem {
    val extension = this.path?.substringAfterLast('.', "")?.lowercase() ?: ""
    val mimeType = when (extension) {
        "opus", "opa" -> "audio/ogg"
        "ogg", "oga" -> "audio/ogg"
        "mkv", "mka" -> "audio/x-matroska"
        "mp3" -> "audio/mpeg"
        "m4a", "m4b", "mp4" -> "audio/mp4"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "aac", "adts" -> "audio/aac"
        "ac3" -> "audio/ac3"
        "eac", "eac3" -> "audio/eac3"
        "ac4" -> "audio/ac4"
        "mhm", "mhm1" -> "audio/mhm1"
        "mid", "midi" -> "audio/midi"
        "ape" -> "audio/x-ape"
        "wv" -> "audio/x-wavpack"
        "tta" -> "audio/x-tta"
        "tak" -> "audio/x-tak"
        "aiff", "aif" -> "audio/aiff"
        "dsf", "dff", "dsd" -> "audio/dsd"
        else -> null
    }
    return MediaItem.Builder()
        .setMediaId(this.id)
        .setUri(this.uri)
        .apply {
            if (mimeType != null) {
                setMimeType(mimeType)
            }
        }
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(this.title)
                .setArtist(this.artist)
                .setAlbumTitle(this.album)
                .setDurationMs(this.duration)
                .setArtworkUri(this.artworkUri)
                .build()
        )
        .build()
}
