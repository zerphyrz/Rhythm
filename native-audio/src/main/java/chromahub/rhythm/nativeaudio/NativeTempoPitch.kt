/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.nativeaudio

import android.util.Log
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * Music-grade tempo and pitch engine. Audio goes in at normal speed and comes out stretched, with
 * parameter changes applied live and without interruption.
 *
 * Buffers must be direct and in native byte order. Not thread-safe.
 */
interface TempoPitchEngine : Closeable {
    fun setParameters(speed: Double, pitch: Double)
    fun reset()
    fun write(buffer: ByteBuffer, offset: Int, frames: Int)
    fun endInput()

    /** Fills [buffer] from index 0 and returns the frames rendered; 0 means more input is needed. */
    fun read(buffer: ByteBuffer, maxFrames: Int): Int

    /** Input frame (since the last [reset]) that is heard at the next frame [read] returns. */
    fun inputPosition(): Double
}

class NativeTempoPitch private constructor(
    private var handle: Long,
    private val isFloat: Boolean
) : TempoPitchEngine {

    override fun setParameters(speed: Double, pitch: Double) = nativeSetParameters(handle, speed, pitch)

    override fun reset() = nativeReset(handle)

    override fun write(buffer: ByteBuffer, offset: Int, frames: Int) {
        nativeWrite(handle, buffer, offset, frames, isFloat)
    }

    override fun endInput() = nativeEndInput(handle)

    override fun read(buffer: ByteBuffer, maxFrames: Int): Int = nativeRead(handle, buffer, maxFrames, isFloat)

    override fun inputPosition(): Double = nativeInputPosition(handle)

    override fun close() {
        nativeDestroy(handle)
        handle = 0L
    }

    companion object {
        private const val TAG = "NativeTempoPitch"

        /** Whether the engine can run on this device; callers fall back to Media3's Sonic otherwise. */
        val isAvailable: Boolean by lazy {
            NativeAudioSafetyGuard.canLoadNativeLibrary() && runCatching {
                System.loadLibrary("zeromix_tempo")
            }.onFailure { Log.w(TAG, "Tempo engine unavailable, using the basic fallback", it) }.isSuccess
        }

        fun create(channels: Int, sampleRate: Int, isFloat: Boolean): NativeTempoPitch {
            check(isAvailable) { "zeromix_tempo is not loaded" }
            val handle = nativeCreate(channels, sampleRate)
            check(handle != 0L) { "Unable to allocate the tempo engine" }
            return NativeTempoPitch(handle, isFloat)
        }

        @JvmStatic private external fun nativeCreate(channels: Int, sampleRate: Int): Long
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeSetParameters(handle: Long, speed: Double, pitch: Double)
        @JvmStatic private external fun nativeReset(handle: Long)
        @JvmStatic private external fun nativeWrite(handle: Long, buffer: ByteBuffer, offset: Int, frames: Int, isFloat: Boolean): Int
        @JvmStatic private external fun nativeEndInput(handle: Long)
        @JvmStatic private external fun nativeRead(handle: Long, buffer: ByteBuffer, maxFrames: Int, isFloat: Boolean): Int
        @JvmStatic private external fun nativeInputPosition(handle: Long): Double
    }
}
