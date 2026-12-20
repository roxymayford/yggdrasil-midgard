package com.roxymayford.roxterm.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.roxymayford.roxterm.R
import com.roxymayford.roxterm.core.common.SafeLogger
import java.util.concurrent.ConcurrentHashMap

enum class TransferKind { DOWNLOAD, UPLOAD }

/** CLOUD = karakter jalan di platform awan, TREE = biji tumbuh jadi Yggdrasil. */
enum class YggTheme { CLOUD, TREE }

/** PROGRESS = lagi jalan, DONE = selesai, FAILED = gagal, CANCELLED = dibatalkan user. */
enum class TransferState { PROGRESS, DONE, FAILED, CANCELLED }

/** Hook opsional untuk menimpa handler aksi Batal / Coba lagi notifikasi transfer. */
object TransferController {
    var onCancel: ((id: Int) -> Unit)? = null
    var onRetry: ((id: Int) -> Unit)? = null
}

/**
 * Pembangun notifikasi progres transfer bergaya piksel (tema `CLOUD` untuk unduhan dan `TREE` untuk
 * unggahan) di atas `NotificationCompat.DecoratedCustomViewStyle` dengan tombol aksi `Batal` / `Coba lagi`.
 */
object YggNotifier {
    private const val TAG = "YggNotifier"
    private const val DONE_TIMEOUT_MS = 4000L

    private const val COLOR_FAILED = 0xFFFF5C5C.toInt()
    private const val COLOR_CANCELLED = 0xFFA9A5C2.toInt()
    private const val COLOR_STAGE_NORMAL = 0xFF3DDC84.toInt()
    private const val COLOR_PERCENT_NORMAL = 0xFFFFC933.toInt()

    const val ACTION_CANCEL = "com.roxymayford.roxterm.service.action.TRANSFER_CANCEL"
    const val ACTION_RETRY = "com.roxymayford.roxterm.service.action.TRANSFER_RETRY"
    const val EXTRA_ID = "id"
    const val EXTRA_THEME = "theme"
    const val EXTRA_KIND = "kind"
    const val EXTRA_NAME = "name"
    const val EXTRA_PERCENT = "percent"

    private val CLOUD = intArrayOf(
        R.drawable.ygg_cloud_0,
        R.drawable.ygg_cloud_1,
        R.drawable.ygg_cloud_2,
        R.drawable.ygg_cloud_3,
        R.drawable.ygg_cloud_4,
        R.drawable.ygg_cloud_5,
        R.drawable.ygg_cloud_6,
        R.drawable.ygg_cloud_7,
        R.drawable.ygg_cloud_8,
        R.drawable.ygg_cloud_9,
        R.drawable.ygg_cloud_10
    )

    private val TREE = intArrayOf(
        R.drawable.ygg_tree_0,
        R.drawable.ygg_tree_1,
        R.drawable.ygg_tree_2,
        R.drawable.ygg_tree_3,
        R.drawable.ygg_tree_4,
        R.drawable.ygg_tree_5
    )

    private val STAGE = arrayOf("Biji", "Tunas", "Bibit", "Pohon Muda", "Pohon Besar", "Yggdrasil")
    private val lastPercent = ConcurrentHashMap<Int, Int>()

    fun themeFor(kind: TransferKind): YggTheme {
        return if (kind == TransferKind.DOWNLOAD) YggTheme.CLOUD else YggTheme.TREE
    }

    fun channelIdFor(kind: TransferKind): String {
        return if (kind == TransferKind.DOWNLOAD) {
            DownloadNotificationHelper.CHANNEL_ID
        } else {
            UploadNotificationHelper.CHANNEL_ID
        }
    }

    internal fun resolveCloudFrameIndex(percent: Int, state: TransferState): Int {
        return if (state == TransferState.DONE) 10 else percent.coerceIn(0, 100) / 10
    }

    internal fun resolveTreeStageIndex(percent: Int, state: TransferState): Int {
        return if (state == TransferState.DONE) 5 else minOf(percent.coerceIn(0, 100) / 20, 5)
    }

    internal fun resolveTreeStageLabel(
        percent: Int,
        state: TransferState,
        customStageLabel: String? = null
    ): String {
        return when (state) {
            TransferState.FAILED -> "Layu"
            TransferState.CANCELLED -> "Dibatalkan"
            else -> if (!customStageLabel.isNullOrBlank()) {
                customStageLabel.trim()
            } else {
                STAGE[resolveTreeStageIndex(percent, state)]
            }
        }
    }

    internal fun resolvePercentLabel(percent: Int, state: TransferState): String {
        return when (state) {
            TransferState.PROGRESS -> if (percent < 0) "..." else "${percent.coerceIn(0, 100)}%"
            TransferState.DONE -> "OK!"
            TransferState.FAILED -> "GAGAL"
            TransferState.CANCELLED -> "BATAL"
        }
    }

    fun ensureChannel(ctx: Context, kind: TransferKind) {
        if (kind == TransferKind.DOWNLOAD) {
            DownloadNotificationHelper.ensureChannel(ctx)
        } else {
            UploadNotificationHelper.ensureChannel(ctx)
        }
    }

    /** Dapat dipakai untuk `ForegroundInfo` (WorkManager) maupun `NotificationManager.notify`. */
    fun build(
        ctx: Context,
        id: Int,
        kind: TransferKind,
        name: String,
        percent: Int,
        theme: YggTheme = themeFor(kind),
        channelId: String = channelIdFor(kind),
        info: String? = null,
        stageLabel: String? = null,
        state: TransferState = TransferState.PROGRESS,
        contentIntent: PendingIntent? = null,
        ongoingOverride: Boolean? = null,
        autoCancelOverride: Boolean? = null,
        showActions: Boolean = true
    ): Notification {
        val down = kind == TransferKind.DOWNLOAD
        val clampedPercent = percent.coerceIn(0, 100)

        val rv = if (theme == YggTheme.TREE) {
            val stageIdx = resolveTreeStageIndex(percent, state)
            RemoteViews(ctx.packageName, R.layout.notif_ygg_tree).apply {
                setImageViewResource(
                    R.id.art,
                    when (state) {
                        TransferState.FAILED -> R.drawable.ygg_tree_fail
                        TransferState.CANCELLED -> R.drawable.ygg_tree_cancel
                        else -> TREE[stageIdx]
                    }
                )
                setTextViewText(R.id.stage, resolveTreeStageLabel(percent, state, stageLabel))
                setTextColor(
                    R.id.stage,
                    when (state) {
                        TransferState.FAILED -> COLOR_FAILED
                        TransferState.CANCELLED -> COLOR_CANCELLED
                        else -> COLOR_STAGE_NORMAL
                    }
                )
            }
        } else {
            val frameIdx = resolveCloudFrameIndex(percent, state)
            RemoteViews(ctx.packageName, R.layout.notif_ygg_strip).apply {
                setImageViewResource(
                    R.id.art,
                    when (state) {
                        TransferState.FAILED -> R.drawable.ygg_cloud_fail
                        TransferState.CANCELLED -> R.drawable.ygg_cloud_cancel
                        else -> CLOUD[frameIdx]
                    }
                )
            }
        }

        rv.setImageViewResource(
            R.id.icon,
            if (down) R.drawable.ic_pixel_download else R.drawable.ic_pixel_upload
        )
        rv.setTextViewText(R.id.title, name)
        rv.setTextViewText(R.id.percent, resolvePercentLabel(percent, state))
        rv.setTextColor(
            R.id.percent,
            when (state) {
                TransferState.FAILED -> COLOR_FAILED
                TransferState.CANCELLED -> COLOR_CANCELLED
                else -> COLOR_PERCENT_NORMAL
            }
        )

        val builder = NotificationCompat.Builder(ctx, channelId)
            .setSmallIcon(if (down) R.drawable.ic_stat_download else R.drawable.ic_stat_upload)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(rv)
            .setCustomBigContentView(rv)
            .setContentTitle(name)
            .setContentText(info)
            .setSubText(info)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(
                if (state == TransferState.FAILED) {
                    NotificationCompat.CATEGORY_ERROR
                } else {
                    NotificationCompat.CATEGORY_PROGRESS
                }
            )
            .setOnlyAlertOnce(true)
            .setOngoing(ongoingOverride ?: (state == TransferState.PROGRESS))
            .setAutoCancel(autoCancelOverride ?: (state != TransferState.PROGRESS))

        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }

        if (showActions) {
            when (state) {
                TransferState.PROGRESS -> builder.addAction(
                    R.drawable.ic_action_cancel,
                    "Batal",
                    actionIntent(ctx, ACTION_CANCEL, id, theme, kind, name, clampedPercent)
                )
                TransferState.FAILED, TransferState.CANCELLED -> builder.addAction(
                    R.drawable.ic_action_retry,
                    "Coba lagi",
                    actionIntent(ctx, ACTION_RETRY, id, theme, kind, name, clampedPercent)
                )
                TransferState.DONE -> builder.setTimeoutAfter(DONE_TIMEOUT_MS)
            }
        } else if (state == TransferState.DONE) {
            builder.setTimeoutAfter(DONE_TIMEOUT_MS)
        }

        return builder.build()
    }

    fun show(
        ctx: Context,
        id: Int,
        kind: TransferKind,
        name: String,
        percent: Int,
        theme: YggTheme = themeFor(kind),
        channelId: String = channelIdFor(kind),
        info: String? = null,
        stageLabel: String? = null,
        state: TransferState = TransferState.PROGRESS,
        contentIntent: PendingIntent? = null,
        ongoingOverride: Boolean? = null,
        autoCancelOverride: Boolean? = null,
        showActions: Boolean = true
    ) {
        if (state == TransferState.PROGRESS) {
            val prev = lastPercent.put(id, percent)
            if (prev == percent) return
        } else {
            lastPercent.remove(id)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel(ctx, kind)
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
        val notification = build(
            ctx = ctx,
            id = id,
            kind = kind,
            name = name,
            percent = percent,
            theme = theme,
            channelId = channelId,
            info = info,
            stageLabel = stageLabel,
            state = state,
            contentIntent = contentIntent,
            ongoingOverride = ongoingOverride,
            autoCancelOverride = autoCancelOverride,
            showActions = showActions
        )
        try {
            manager.notify(id, notification)
        } catch (se: SecurityException) {
            SafeLogger.w(TAG, "POST_NOTIFICATIONS denied while posting transfer notification", se)
        }
    }

    fun cancel(ctx: Context, id: Int) {
        lastPercent.remove(id)
        ctx.getSystemService(NotificationManager::class.java)?.cancel(id)
    }

    internal fun showTransferSummary(
        ctx: Context,
        id: Int,
        kind: TransferKind,
        title: String,
        body: String,
        hasFailed: Boolean,
        hasCompleted: Boolean,
        contentIntent: PendingIntent?
    ) {
        when {
            hasFailed -> show(
                ctx = ctx,
                id = id,
                kind = kind,
                name = title,
                percent = 0,
                info = body,
                state = TransferState.FAILED,
                contentIntent = contentIntent
            )
            hasCompleted -> show(
                ctx = ctx,
                id = id,
                kind = kind,
                name = title,
                percent = 100,
                info = body,
                state = TransferState.DONE,
                contentIntent = contentIntent
            )
            else -> show(
                ctx = ctx,
                id = id,
                kind = kind,
                name = title,
                percent = 0,
                info = body,
                state = TransferState.PROGRESS,
                contentIntent = contentIntent,
                ongoingOverride = false,
                autoCancelOverride = true,
                showActions = false
            )
        }
    }

    private fun actionIntent(
        ctx: Context,
        action: String,
        id: Int,
        theme: YggTheme,
        kind: TransferKind,
        name: String,
        percent: Int
    ): PendingIntent {
        val intent = Intent(ctx, TransferActionReceiver::class.java).setAction(action)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_THEME, theme.ordinal)
            .putExtra(EXTRA_KIND, kind.ordinal)
            .putExtra(EXTRA_NAME, name)
            .putExtra(EXTRA_PERCENT, percent)
        val requestCode = id * 2 + if (action == ACTION_CANCEL) 0 else 1
        return PendingIntent.getBroadcast(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
