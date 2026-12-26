/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import androidx.mediarouter.app.SystemOutputSwitcherDialogController

/**
 * Helper class to show the Android media output switcher
 * On Android 11+: Uses MediaRouter or broadcasts to trigger system output switcher
 * On older versions: Opens Sound Settings
 */
object OutputSwitcherHelper {
    private const val TAG = "OutputSwitcherHelper"
    
    /**
     * Show the system media output switcher
     * 
     * @param context The context to use for showing the dialog
     * @return true if the dialog was shown, false otherwise
     */
    fun showOutputSwitcher(context: Context): Boolean {
        return SystemOutputSwitcherDialogController.showDialog(context) || showFallbackOutputSwitcher(context)
    }

    /**
     * Show fallback output switcher options (Sound settings)
     * 
     * @param context The context to use for showing the dialog
     * @return true if a fallback was shown, false otherwise
     */
    private fun showFallbackOutputSwitcher(context: Context): Boolean {
        // Try various intents that might work on different devices/Android versions
        val intents = listOf(
            Intent(Settings.ACTION_CAST_SETTINGS),
            Intent(Settings.ACTION_SOUND_SETTINGS),
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS), // Bluetooth settings (secondary)
            Intent("android.settings.SOUND_SETTINGS") // Legacy sound settings
        )
        
        for (intent in intents) {
            try {
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                context.startActivity(intent)
                Log.d(TAG, "Showing fallback output switcher via intent: ${intent.action}")
                return true
            } catch (e: Exception) {
                Log.e(TAG, "Error showing fallback intent ${intent.action}: ${e.message}")
            }
        }
        
        Log.e(TAG, "All fallback intents failed")
        return false
    }
} 
