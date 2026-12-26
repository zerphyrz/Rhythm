/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.network

/**
 * The GitHub repository ZeroMix is published from.
 *
 * Updates must come from here and not from the original Rhythm project: its builds have another
 * application id and signature, so Android would refuse to install them over ZeroMix.
 */
object ProjectRepository {
    const val OWNER = "zerphyrz"
    const val NAME = "Rhythm"
    const val URL = "https://github.com/$OWNER/$NAME"
    const val RELEASES_URL = "$URL/releases"

    /** The project ZeroMix is based on. */
    const val ORIGINAL_NAME = "Rhythm"
    const val ORIGINAL_URL = "https://github.com/cromaguy/Rhythm"
}
