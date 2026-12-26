/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.content.ContentResolver
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Loudest sample of every [BIN_MS] milliseconds, 0–255.
 *
 * @param decodedBins how many bins hold data so far; the rest of the song is still being read
 */
class Waveform(val peaks: ByteArray, val decodedBins: Int) {
    fun peak(bin: Int): Float = if (bin in 0 until decodedBins) (peaks[bin].toInt() and 0xFF) / 255f else 0f

    companion object {
        const val BIN_MS = 50L
    }
}

/** Collects the peaks of decoded audio. */
internal class PeakCollector(durationMs: Long) {
    var peaks = ByteArray((durationMs / Waveform.BIN_MS + 1).coerceIn(1, MAX_BINS).toInt())
        private set
    var bins = 0
        private set

    fun add(timeUs: Long, amplitude: Float) {
        val bin = timeUs / (Waveform.BIN_MS * 1000)
        if (bin !in 0 until MAX_BINS) return
        val index = bin.toInt()
        if (index >= peaks.size) peaks = peaks.copyOf((index + 1).coerceAtLeast(peaks.size * 3 / 2))
        val level = (amplitude * 255f).toInt().coerceIn(0, 255)
        if (level > (peaks[index].toInt() and 0xFF)) peaks[index] = level.toByte()
        if (index >= bins) bins = index + 1
    }

    fun snapshot() = Waveform(peaks.copyOf(), bins)

    private companion object {
        const val MAX_BINS = 24 * 60 * 60 * 1000L / Waveform.BIN_MS
    }
}

/** Reads the waveform of songs on the device with the platform decoders, and remembers it. */
object WaveformLoader {
    private const val TAG = "WaveformLoader"
    private const val TIMEOUT_US = 10_000L
    private const val UPDATE_INTERVAL_MS = 250L
    private const val MAX_CACHED_FILES = 200

    private val memory = LruCache<String, Waveform>(8)

    /** Emits a growing waveform while the song is decoded; emits null when it cannot be read. */
    fun load(context: Context, uri: Uri, version: Long): Flow<Waveform?> = flow {
        val key = "$uri@$version"
        memory.get(key)?.let {
            emit(it)
            return@flow
        }
        val directory = File(context.cacheDir, "waveforms")
        val file = File(directory, "${key.hashCode().toUInt()}-${uri.lastPathSegment?.filter(Char::isLetterOrDigit)?.takeLast(40)}.peaks")
        if (file.length() > 0) {
            val peaks = runCatching { file.readBytes() }.getOrNull()
            if (peaks != null) {
                file.setLastModified(System.currentTimeMillis())
                emit(Waveform(peaks, peaks.size).also { memory.put(key, it) })
                return@flow
            }
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT && uri.scheme != ContentResolver.SCHEME_FILE) {
            emit(null)
            return@flow
        }

        val collector = try {
            decode(context, uri) { emit(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cannot read the waveform", e)
            null
        }
        if (collector == null || collector.bins == 0) {
            emit(null)
            return@flow
        }
        val peaks = collector.peaks.copyOf(collector.bins)
        emit(Waveform(peaks, peaks.size).also { memory.put(key, it) })
        runCatching {
            directory.mkdirs()
            val partial = File(directory, "${file.name}.tmp")
            partial.writeBytes(peaks)
            partial.renameTo(file)
            directory.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(MAX_CACHED_FILES).forEach { it.delete() }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun decode(context: Context, uri: Uri, onUpdate: suspend (Waveform) -> Unit): PeakCollector? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
            val collector = PeakCollector(durationMs)
            codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var output = PcmLayout.of(format)
            var inputDone = false
            var lastUpdate = System.currentTimeMillis()
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val index = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = requireNotNull(codec.getInputBuffer(index))
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = codec.dequeueOutputBuffer(info, if (inputDone) TIMEOUT_US else 0)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    output = PcmLayout.of(codec.outputFormat)
                } else if (index >= 0) {
                    val buffer = codec.getOutputBuffer(index)
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset).limit(info.offset + info.size)
                        output.collect(buffer.slice().order(ByteOrder.nativeOrder()), info.presentationTimeUs, collector)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return collector
                    val now = System.currentTimeMillis()
                    if (now - lastUpdate >= UPDATE_INTERVAL_MS) {
                        lastUpdate = now
                        onUpdate(collector.snapshot())
                    }
                }
            }
        } finally {
            codec?.release()
            extractor.release()
        }
    }
}

/** How a decoder lays out its samples. */
internal class PcmLayout(private val encoding: Int, private val channels: Int, private val sampleRate: Int) {

    fun collect(buffer: ByteBuffer, startUs: Long, collector: PeakCollector) {
        val bytesPerSample = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            ENCODING_24BIT -> 3
            AudioFormat.ENCODING_PCM_FLOAT, ENCODING_32BIT -> 4
            else -> 2
        }
        val frames = buffer.remaining() / (bytesPerSample * channels)
        for (frame in 0 until frames) {
            var loudest = 0f
            for (channel in 0 until channels) {
                val at = (frame * channels + channel) * bytesPerSample
                val sample = when (encoding) {
                    AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get(at).toInt() and 0xFF) - 128) / 128f
                    AudioFormat.ENCODING_PCM_FLOAT -> buffer.getFloat(at)
                    ENCODING_24BIT -> buffer.get(at + 2) / 128f
                    ENCODING_32BIT -> buffer.getInt(at) / 2147483648f
                    else -> buffer.getShort(at) / 32768f
                }
                if (abs(sample) > loudest) loudest = abs(sample)
            }
            collector.add(startUs + frame * 1_000_000L / sampleRate, loudest)
        }
    }

    companion object {
        // AudioFormat.ENCODING_PCM_24BIT_PACKED and ENCODING_PCM_32BIT, which need API 31.
        private const val ENCODING_24BIT = 21
        private const val ENCODING_32BIT = 22

        fun of(format: MediaFormat) = PcmLayout(
            encoding = format.intOr(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT),
            channels = format.intOr(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceAtLeast(1),
            sampleRate = format.intOr(MediaFormat.KEY_SAMPLE_RATE, 48_000).coerceAtLeast(1)
        )

        private fun MediaFormat.intOr(key: String, default: Int) = if (containsKey(key)) getInteger(key) else default
    }
}
