/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.widget.glance

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.glance.action.Action
import androidx.glance.appwidget.action.actionSendBroadcast
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.infrastructure.service.MediaPlaybackService

/** A tap that sends one of the actions of [MediaPlaybackService] straight to the player. */
internal fun playerIntent(context: Context, action: String): Intent =
    Intent(context, WidgetButtonReceiver::class.java).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)

internal fun playerAction(context: Context, action: String): Action = actionSendBroadcast(playerIntent(context, action))

class WidgetButtonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val title = context.getSharedPreferences("widget_prefs", Context.MODE_PRIVATE)
            .getString(RhythmMusicWidget.KEY_SONG_TITLE, null)
        val hasSong = !title.isNullOrBlank() && title != "ZeroMix"
        if (hasSong && MediaPlaybackService.send(context, action)) return
        try {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w("WidgetButtonReceiver", "Could not open the app", e)
        }
    }
}
