/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.local.presentation.viewmodel

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.features.local.data.repository.MusicRepository
import chromahub.rhythm.app.shared.data.model.ScanPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

class LibraryNotificationManager(private val context: Application) {

    companion object {
        private const val TAG = "LibraryNotificationManager"
        
        const val OPERATIONS_NOTIFICATION_CHANNEL_ID = "rhythm_operations"
        const val MEDIA_SCAN_NOTIFICATION_ID = 1501
        const val PLAYLIST_IMPORT_NOTIFICATION_ID = 1502
        const val PLAYLIST_EXPORT_NOTIFICATION_ID = 1503
        const val LIBRARY_SETUP_NOTIFICATION_ID = 1504
        const val OPERATION_NOTIFICATION_AUTO_DISMISS_MS = 6000L
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val operationNotificationDismissJobs = mutableMapOf<Int, Job>()
    
    private var isChannelCreated = false

    fun ensureOperationsNotificationChannel() {
        if (isChannelCreated) return

        val channel = NotificationChannel(
            OPERATIONS_NOTIFICATION_CHANNEL_ID,
            context.getString(R.string.notification_operations_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_operations_channel_desc)
            setShowBadge(false)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
        isChannelCreated = true
    }

    private fun createMainActivityPendingIntent(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun showOperationProgressNotification(
        notificationId: Int,
        title: String,
        content: String,
        progress: Int = 0,
        max: Int = 0,
        indeterminate: Boolean = true,
        requestCode: Int = notificationId
    ) {
        val appSettings = chromahub.rhythm.app.shared.data.model.AppSettings.getInstance(context)
        if (!appSettings.libraryOperationsNotificationsEnabled.value) {
            return
        }

        ensureOperationsNotificationChannel()
        operationNotificationDismissJobs.remove(notificationId)?.cancel()

        val notification = NotificationCompat.Builder(
            context,
            OPERATIONS_NOTIFICATION_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setProgress(max.coerceAtLeast(0), progress.coerceAtLeast(0), indeterminate)
            .setContentIntent(createMainActivityPendingIntent(requestCode))
            .build()

        notificationManager.notify(notificationId, notification)
    }

    fun showOperationResultNotification(
        scope: CoroutineScope,
        notificationId: Int,
        title: String,
        content: String,
        isError: Boolean,
        autoDismissMs: Long = OPERATION_NOTIFICATION_AUTO_DISMISS_MS,
        requestCode: Int = notificationId
    ) {
        ensureOperationsNotificationChannel()
        operationNotificationDismissJobs.remove(notificationId)?.cancel()

        val notification = NotificationCompat.Builder(
            context,
            OPERATIONS_NOTIFICATION_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setCategory(
                if (isError) {
                    NotificationCompat.CATEGORY_ERROR
                } else {
                    NotificationCompat.CATEGORY_STATUS
                }
            )
            .setPriority(
                if (isError) {
                    NotificationCompat.PRIORITY_DEFAULT
                } else {
                    NotificationCompat.PRIORITY_LOW
                }
            )
            .setOnlyAlertOnce(true)
            .setOngoing(false)
            .setAutoCancel(true)
            .setProgress(0, 0, false)
            .setContentIntent(createMainActivityPendingIntent(requestCode))
            .build()

        notificationManager.notify(notificationId, notification)
        if (autoDismissMs > 0L) {
            operationNotificationDismissJobs[notificationId] = scope.launch {
                delay(autoDismissMs)
                notificationManager.cancel(notificationId)
                operationNotificationDismissJobs.remove(notificationId)
            }
        }
    }

    fun clearOperationNotifications() {
        operationNotificationDismissJobs.values.forEach { it.cancel() }
        operationNotificationDismissJobs.clear()
        notificationManager.cancel(MEDIA_SCAN_NOTIFICATION_ID)
        notificationManager.cancel(PLAYLIST_IMPORT_NOTIFICATION_ID)
        notificationManager.cancel(PLAYLIST_EXPORT_NOTIFICATION_ID)
        notificationManager.cancel(LIBRARY_SETUP_NOTIFICATION_ID)
    }
}
