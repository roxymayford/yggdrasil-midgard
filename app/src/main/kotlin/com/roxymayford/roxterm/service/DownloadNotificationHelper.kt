package com.roxymayford.roxterm.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.ForegroundInfo
import com.roxymayford.roxterm.R
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.ui.MainActivity

/**
 * Pengelola saluran notifikasi unduhan Outbox (`roxterm_download_transfer`),
 * [ForegroundInfo] `FOREGROUND_SERVICE_TYPE_DATA_SYNC`, serta notifikasi ringkasan akhir bebas-rahasia.
 */
object DownloadNotificationHelper {

    const val CHANNEL_ID = "roxterm_download_transfer"
    const val DOWNLOAD_FG_NOTIFICATION_ID = 4203
    const val DOWNLOAD_RESULT_NOTIFICATION_ID = 4204
    private const val REQUEST_OPEN_DOWNLOAD = 4211
    private const val TAG = "DownloadNotify"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_download_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_download_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildForegroundInfo(
        context: Context,
        sourceAgent: String,
        currentIndex: Int,
        totalCount: Int,
        percent: Int
    ): ForegroundInfo {
        ensureChannel(context)
        val safeAgent = sanitizeNotificationAgentLabel(sourceAgent)
        val clampedTotal = totalCount.coerceAtLeast(1)
        val clampedIndex = currentIndex.coerceIn(1, clampedTotal)
        val clampedPct = percent.coerceIn(0, 100)

        val contentText = "File $clampedIndex/$clampedTotal • $clampedPct% terunduh"
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(context.getString(R.string.notification_download_progress_title, safeAgent))
            .setContentText(contentText)
            .setProgress(100, clampedPct, percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(createOpenAppPendingIntent(context))
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                DOWNLOAD_FG_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(DOWNLOAD_FG_NOTIFICATION_ID, notification)
        }
    }

    fun notifySummaryResult(
        context: Context,
        sourceAgentLabel: String,
        savedCount: Int,
        verifySkippedCount: Int,
        failedCount: Int,
        waitingWifiCount: Int
    ) {
        if (savedCount <= 0 && failedCount <= 0 && waitingWifiCount <= 0) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val safeAgent = sanitizeNotificationAgentLabel(sourceAgentLabel)

        val title = if (failedCount > 0) {
            context.getString(R.string.notification_download_failed_title, safeAgent)
        } else {
            context.getString(R.string.notification_download_done_title, safeAgent)
        }

        val summaryParts = buildList {
            if (savedCount > 0) add("$savedCount tersimpan")
            if (verifySkippedCount > 0) add("$verifySkippedCount tanpa hash")
            if (failedCount > 0) add("$failedCount gagal")
            if (waitingWifiCount > 0) add("$waitingWifiCount menunggu Wi-Fi")
        }
        val body = summaryParts.joinToString(" • ")

        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(createOpenAppPendingIntent(context))
            .build()

        try {
            manager.notify(DOWNLOAD_RESULT_NOTIFICATION_ID, notification)
        } catch (se: SecurityException) {
            SafeLogger.w(TAG, "POST_NOTIFICATIONS denied while posting download summary", se)
        }
    }

    private fun sanitizeNotificationAgentLabel(rawAgent: String): String {
        val clean = ShellQuoteEscaper.sanitizeTmuxLiteralPayload(rawAgent, 32)
        return clean.ifBlank { "outbox" }
    }

    private fun createOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN_DOWNLOAD,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
