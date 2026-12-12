package com.roxymayford.roxterm.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.roxymayford.roxterm.R
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.service.ButlerReminderNotificationHelper
import com.roxymayford.roxterm.ui.MainActivity
import java.util.concurrent.TimeUnit

/**
 * Pembangun [RemoteViews] dan penjadwal WorkManager untuk widget home screen 2x2 Ratatoskr
 * dengan latar diorama Bumi + Yggdrasil serta `<ViewFlipper>` otomatis 4 slide.
 */
object RatatoskrWidgetUpdater {

    private data class SlideSlotIds(
        val bubbleContainerId: Int,
        val badgeId: Int,
        val counterId: Int,
        val messageId: Int,
        val petZoneId: Int,
        val petImageId: Int
    )

    private const val TAG = "RatatoskrWidgetUpdater"
    private const val UNIQUE_WORK_NAME = "roxterm_ratatoskr_widget_refresh"
    private const val PERIODIC_INTERVAL_MINUTES = 15L
    private const val REQUEST_CODE_NEXT_BUBBLE = 8100
    private const val REQUEST_CODE_OPEN_APP = 8101
    private const val REQUEST_CODE_OPEN_BUTLER = 8102

    private const val COLOR_BADGE_ACTIVE = 0xFF5E3696.toInt()
    private const val COLOR_BADGE_WORKING = 0xFF1C6E42.toInt()
    private const val COLOR_BADGE_TASK_PENDING = 0xFFB06D00.toInt()
    private const val COLOR_BADGE_TASK_OVERDUE = 0xFF9E1638.toInt()
    private const val COLOR_BADGE_SCREEN_TIME = 0xFF265BB8.toInt()

    private val SLIDE_SLOTS = listOf(
        SlideSlotIds(
            bubbleContainerId = R.id.widget_bubble_0,
            badgeId = R.id.widget_bubble_badge_0,
            counterId = R.id.widget_bubble_counter_0,
            messageId = R.id.widget_bubble_text_0,
            petZoneId = R.id.widget_pet_zone_0,
            petImageId = R.id.widget_pet_image_0
        ),
        SlideSlotIds(
            bubbleContainerId = R.id.widget_bubble_1,
            badgeId = R.id.widget_bubble_badge_1,
            counterId = R.id.widget_bubble_counter_1,
            messageId = R.id.widget_bubble_text_1,
            petZoneId = R.id.widget_pet_zone_1,
            petImageId = R.id.widget_pet_image_1
        ),
        SlideSlotIds(
            bubbleContainerId = R.id.widget_bubble_2,
            badgeId = R.id.widget_bubble_badge_2,
            counterId = R.id.widget_bubble_counter_2,
            messageId = R.id.widget_bubble_text_2,
            petZoneId = R.id.widget_pet_zone_2,
            petImageId = R.id.widget_pet_image_2
        ),
        SlideSlotIds(
            bubbleContainerId = R.id.widget_bubble_3,
            badgeId = R.id.widget_bubble_badge_3,
            counterId = R.id.widget_bubble_counter_3,
            messageId = R.id.widget_bubble_text_3,
            petZoneId = R.id.widget_pet_zone_3,
            petImageId = R.id.widget_pet_image_3
        )
    )

    /**
     * Memeriksa apakah minimal satu widget Ratatoskr terpasang di home screen pengguna.
     */
    fun hasActiveWidgets(context: Context): Boolean {
        return getActiveWidgetIds(context).isNotEmpty()
    }

    /**
     * Mengembalikan daftar ID widget Ratatoskr aktif yang terdaftar di [AppWidgetManager].
     */
    fun getActiveWidgetIds(context: Context): IntArray {
        val appContext = context.applicationContext
        return runCatching {
            val manager = AppWidgetManager.getInstance(appContext)
            manager.getAppWidgetIds(ComponentName(appContext, RatatoskrWidgetProvider::class.java))
        }.getOrElse { err ->
            SafeLogger.w(TAG, "Unable to query active Ratatoskr widget IDs", err)
            IntArray(0)
        }
    }

    /**
     * Memperbarui seluruh widget Ratatoskr aktif berdasarkan [snapshot] terbaru.
     */
    fun updateAllWidgets(
        context: Context,
        snapshot: RatatoskrWidgetSnapshot,
        targetIds: IntArray? = null
    ) {
        val appContext = context.applicationContext
        val ids = targetIds ?: getActiveWidgetIds(appContext)
        if (ids.isEmpty()) {
            return
        }
        val manager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull() ?: return
        val views = buildRemoteViews(appContext, snapshot)
        runCatching {
            manager.updateAppWidget(ids, views)
        }.onFailure { err ->
            SafeLogger.w(TAG, "Failed updating Ratatoskr AppWidget RemoteViews", err)
        }
    }

    /**
     * Menggeser `<ViewFlipper>` ke slide berikutnya secara instan via pembaruan parsial.
     */
    fun showNextSlide(context: Context) {
        val appContext = context.applicationContext
        val ids = getActiveWidgetIds(appContext)
        if (ids.isEmpty()) {
            return
        }
        val manager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull() ?: return
        val partialViews = RemoteViews(appContext.packageName, R.layout.widget_ratatoskr)
        partialViews.showNext(R.id.widget_slide_flipper)
        runCatching {
            manager.partiallyUpdateAppWidget(ids, partialViews)
        }.onFailure { err ->
            SafeLogger.w(TAG, "Failed advancing Ratatoskr ViewFlipper slide", err)
        }
    }

    /**
     * Merakit [RemoteViews] 2x2 lengkap berisi keempat slide bubble otomatis dan sprite pet Ratatoskr.
     */
    fun buildRemoteViews(
        context: Context,
        snapshot: RatatoskrWidgetSnapshot
    ): RemoteViews {
        val bubbles = RatatoskrWidgetFormatter.buildAllBubbles(snapshot)
        val views = RemoteViews(context.packageName, R.layout.widget_ratatoskr)

        views.setImageViewResource(
            R.id.widget_status_dot,
            if (snapshot.isSshConnected) {
                R.drawable.dot_ratatoskr_online
            } else {
                R.drawable.dot_ratatoskr_offline
            }
        )
        views.setTextViewText(
            R.id.widget_title,
            "RATATOSKR Lv.${snapshot.butlerLevel.coerceAtLeast(1)}"
        )

        val nextBubblePendingIntent = buildNextBubblePendingIntent(context)
        val openAppPendingIntent = buildLaunchPendingIntent(context, openButler = false)
        val openButlerPendingIntent = buildLaunchPendingIntent(context, openButler = true)

        views.setOnClickPendingIntent(R.id.widget_btn_next, nextBubblePendingIntent)
        views.setOnClickPendingIntent(R.id.widget_title, openAppPendingIntent)

        for (i in SLIDE_SLOTS.indices) {
            val slot = SLIDE_SLOTS[i]
            val bubble = bubbles.getOrNull(i) ?: continue
            views.setTextViewText(slot.badgeId, bubble.badgeLabel)
            views.setTextColor(
                slot.badgeId,
                resolveBadgeColor(bubble.slide, snapshot.overdueTaskCount)
            )
            views.setTextViewText(slot.counterId, bubble.counterText)
            views.setTextViewText(slot.messageId, bubble.message)
            views.setImageViewResource(slot.petImageId, resolvePetDrawable(bubble.petMood))
            views.setOnClickPendingIntent(slot.bubbleContainerId, nextBubblePendingIntent)
            views.setOnClickPendingIntent(
                slot.petZoneId,
                if (bubble.opensButlerOnPetTap) openButlerPendingIntent else openAppPendingIntent
            )
        }
        return views
    }

    /**
     * Menjadwalkan pembaruan periodik widget melalui WorkManager selama widget aktif di home screen.
     */
    fun schedulePeriodicRefresh(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val request = PeriodicWorkRequestBuilder<RatatoskrWidgetRefreshWorker>(
                PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES
            ).build()
            WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
            SafeLogger.d(TAG, "Scheduled periodic Ratatoskr widget refresh worker")
        }.onFailure { err ->
            SafeLogger.w(TAG, "WorkManager unavailable while scheduling Ratatoskr widget refresh", err)
        }
    }

    /**
     * Membatalkan worker periodik widget saat semua widget Ratatoskr dilepas dari home screen.
     */
    fun cancelPeriodicRefresh(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
            SafeLogger.d(TAG, "Cancelled periodic Ratatoskr widget refresh worker")
        }.onFailure { err ->
            SafeLogger.w(TAG, "WorkManager unavailable while cancelling Ratatoskr widget refresh", err)
        }
    }

    private fun resolveBadgeColor(slide: RatatoskrBubbleSlide, overdueCount: Int): Int {
        return when (slide) {
            RatatoskrBubbleSlide.ACTIVE_AGENTS -> COLOR_BADGE_ACTIVE
            RatatoskrBubbleSlide.WORKING_AGENTS -> COLOR_BADGE_WORKING
            RatatoskrBubbleSlide.PENDING_TASKS -> {
                if (overdueCount > 0) COLOR_BADGE_TASK_OVERDUE else COLOR_BADGE_TASK_PENDING
            }
            RatatoskrBubbleSlide.SCREEN_TIME -> COLOR_BADGE_SCREEN_TIME
        }
    }

    private fun resolvePetDrawable(mood: RatatoskrPetMood): Int {
        return when (mood) {
            RatatoskrPetMood.CALM -> R.drawable.ratatoskr_pet_calm
            RatatoskrPetMood.WORKING -> R.drawable.ratatoskr_pet_working
            RatatoskrPetMood.ALERT -> R.drawable.ratatoskr_pet_alert
            RatatoskrPetMood.PROUD -> R.drawable.ratatoskr_pet_proud
            RatatoskrPetMood.TIRED -> R.drawable.ratatoskr_pet_tired
        }
    }

    private fun buildNextBubblePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, RatatoskrWidgetProvider::class.java).apply {
            action = RatatoskrWidgetProvider.ACTION_NEXT_BUBBLE
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_NEXT_BUBBLE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildLaunchPendingIntent(
        context: Context,
        openButler: Boolean
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openButler) {
                putExtra(ButlerReminderNotificationHelper.EXTRA_OPEN_BUTLER, true)
            }
        }
        val requestCode = if (openButler) REQUEST_CODE_OPEN_BUTLER else REQUEST_CODE_OPEN_APP
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
