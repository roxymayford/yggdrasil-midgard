package com.roxymayford.roxterm.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.ui.navigation.AppDependencies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Penerima aksi tombol cepat (`Batal` dan `Coba lagi`) dari notifikasi progres transfer.
 */
class TransferActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != YggNotifier.ACTION_CANCEL && action != YggNotifier.ACTION_RETRY) {
            return
        }

        val id = intent.getIntExtra(YggNotifier.EXTRA_ID, -1)
        if (id < 0) return

        val kind = TransferKind.entries.getOrElse(
            intent.getIntExtra(YggNotifier.EXTRA_KIND, 0)
        ) { TransferKind.DOWNLOAD }
        val theme = YggTheme.entries.getOrElse(
            intent.getIntExtra(YggNotifier.EXTRA_THEME, YggNotifier.themeFor(kind).ordinal)
        ) { YggNotifier.themeFor(kind) }
        val name = intent.getStringExtra(YggNotifier.EXTRA_NAME).orEmpty()
        val percent = intent.getIntExtra(YggNotifier.EXTRA_PERCENT, 0)

        val appContext = context.applicationContext
        val resultNotifId = if (kind == TransferKind.DOWNLOAD) {
            DownloadNotificationHelper.DOWNLOAD_RESULT_NOTIFICATION_ID
        } else {
            UploadNotificationHelper.UPLOAD_RESULT_NOTIFICATION_ID
        }
        val contentIntent = if (kind == TransferKind.DOWNLOAD) {
            DownloadNotificationHelper.createOpenAppPendingIntent(appContext)
        } else {
            UploadNotificationHelper.createOpenAppPendingIntent(appContext)
        }

        val pendingResult = goAsync()
        val deps = AppDependencies.getInstance(appContext)
        deps.appScope.launch {
            try {
                when (action) {
                    YggNotifier.ACTION_CANCEL -> {
                        val customCancel = TransferController.onCancel
                        if (customCancel != null) {
                            customCancel(id)
                        } else {
                            when (kind) {
                                TransferKind.DOWNLOAD -> deps.downloadManager.cancelActiveTasks()
                                TransferKind.UPLOAD -> deps.uploadManager.cancelActiveTasks()
                            }
                        }
                        YggNotifier.show(
                            ctx = appContext,
                            id = resultNotifId,
                            kind = kind,
                            name = name,
                            percent = percent,
                            theme = theme,
                            state = TransferState.CANCELLED,
                            contentIntent = contentIntent
                        )
                    }
                    YggNotifier.ACTION_RETRY -> {
                        YggNotifier.cancel(appContext, id)
                        val customRetry = TransferController.onRetry
                        if (customRetry != null) {
                            customRetry(id)
                            YggNotifier.show(
                                ctx = appContext,
                                id = id,
                                kind = kind,
                                name = name,
                                percent = 0,
                                theme = theme,
                                state = TransferState.PROGRESS,
                                contentIntent = contentIntent
                            )
                        } else {
                            when (kind) {
                                TransferKind.DOWNLOAD -> deps.downloadManager.retryFailedOrCancelledTasks()
                                TransferKind.UPLOAD -> deps.uploadManager.retryFailedOrCancelledTasks()
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                SafeLogger.w(TAG, "Failed handling transfer notification action=$action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "TransferActionReceiver"
    }
}
