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
 * Pengelola saluran notifikasi khusus transfer upload (`roxterm_upload_transfer`), pembuatan
 * [ForegroundInfo] `FOREGROUND_SERVICE_TYPE_DATA_SYNC`, serta notifikasi ringkas bebas-rahasia.
 */
object UploadNotificationHelper {

    const val CHANNEL_ID = "roxterm_upload_transfer"
    const val UPLOAD_FG_NOTIFICATION_ID = 4201
    const val UPLOAD_RESULT_NOTIFICATION_ID = 4202
    const val INDETERMINATE_PROGRESS = -1
    private const val REQUEST_OPEN_UPLOAD = 4210
    private const val TAG = "UploadNotify"

    /**
     * Memastikan channel notifikasi upload tersedia (`IMPORTANCE_LOW` agar tidak berbunyi tiap progres chunk).
     */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_upload_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_upload_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Membentuk teks progres notifikasi unggahan bebas-dash baik saat *indeterminate*
     * maupun ketika persentase SFTP tersedia.
     */
    internal fun formatProgressText(
        currentIndex: Int,
        totalCount: Int,
        percent: Int,
        stageLabel: String? = null
    ): String {
        val clampedTotal = totalCount.coerceAtLeast(1)
        val clampedIndex = currentIndex.coerceIn(1, clampedTotal)
        val clampedPct = percent.coerceIn(0, 100)
        return when {
            !stageLabel.isNullOrBlank() -> "File $clampedIndex/$clampedTotal • ${stageLabel.trim()}"
            percent < 0 -> "File $clampedIndex/$clampedTotal • Memuat unggahan…"
            else -> "File $clampedIndex/$clampedTotal • $clampedPct% selesai"
        }
    }

    /**
     * Membangun [ForegroundInfo] tipe `dataSync` untuk [androidx.work.CoroutineWorker.setForeground].
     * Sengaja tidak memuat nama file asli, caption, maupun path rahasia di layar kunci.
     */
    fun buildForegroundInfo(
        context: Context,
        targetAgent: String,
        currentIndex: Int,
        totalCount: Int,
        percent: Int,
        stageLabel: String? = null
    ): ForegroundInfo {
        ensureChannel(context)
        val safeAgent = sanitizeNotificationAgentLabel(targetAgent)
        val isIndeterminate = percent < 0
        val clampedPct = percent.coerceIn(0, 100)

        val contentText = formatProgressText(
            currentIndex = currentIndex,
            totalCount = totalCount,
            percent = percent,
            stageLabel = stageLabel
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(context.getString(R.string.notification_upload_progress_title, safeAgent))
            .setContentText(contentText)
            .setProgress(100, if (isIndeterminate) 0 else clampedPct, isIndeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(createOpenAppPendingIntent(context))
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                UPLOAD_FG_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(UPLOAD_FG_NOTIFICATION_ID, notification)
        }
    }

    /**
     * Menampilkan ringkasan akhir unggahan apabila izin `POST_NOTIFICATIONS` diberikan.
     * Hanya menampilkan jumlah berkas dan agent target sesuai aturan privasi.
     */
    fun notifySummaryResult(
        context: Context,
        targetAgentLabel: String,
        deliveredCount: Int,
        failedCount: Int,
        waitingWifiCount: Int
    ) {
        if (deliveredCount <= 0 && failedCount <= 0 && waitingWifiCount <= 0) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val safeAgent = sanitizeNotificationAgentLabel(targetAgentLabel)

        val title = if (failedCount > 0) {
            context.getString(R.string.notification_upload_failed_title, safeAgent)
        } else {
            context.getString(R.string.notification_upload_done_title, safeAgent)
        }

        val summaryParts = buildList {
            if (deliveredCount > 0) add("$deliveredCount terkirim")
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
            manager.notify(UPLOAD_RESULT_NOTIFICATION_ID, notification)
        } catch (se: SecurityException) {
            SafeLogger.w(TAG, "POST_NOTIFICATIONS denied while posting upload summary", se)
        }
    }

    private fun sanitizeNotificationAgentLabel(rawAgent: String): String {
        val clean = ShellQuoteEscaper.sanitizeTmuxLiteralPayload(rawAgent, 32)
        return clean.ifBlank { "agent" }
    }

    private fun createOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN_UPLOAD,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
