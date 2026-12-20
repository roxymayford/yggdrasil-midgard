package com.roxymayford.roxterm.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.roxymayford.roxterm.R
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.ButlerTodoItem
import com.roxymayford.roxterm.ui.MainActivity

/**
 * Helper pembuat kanal dan notifikasi pengingat tugas, status agen, serta ringkasan harian
 * Royal Butler lengkap dengan aksi cepat `Selesai`, `Belum`, dan `+15 menit`.
 */
object ButlerReminderNotificationHelper {

    private const val TAG = "ButlerReminderNotif"

    const val CHANNEL_ID = "roxterm_butler_reminders"
    const val CHANNEL_BRIEFING_ID = "roxterm_butler_briefing"
    const val ACTION_MARK_DONE = "com.roxymayford.roxterm.service.action.BUTLER_MARK_DONE"
    const val ACTION_SNOOZE_15M = "com.roxymayford.roxterm.service.action.BUTLER_SNOOZE_15M"
    const val ACTION_KEEP_ACTIVE = "com.roxymayford.roxterm.service.action.BUTLER_KEEP_ACTIVE"
    const val EXTRA_OPEN_BUTLER = "com.roxymayford.roxterm.extra.OPEN_BUTLER"
    const val EXTRA_TODO_ID = "com.roxymayford.roxterm.extra.BUTLER_TODO_ID"

    private const val BASE_NOTIFICATION_ID = 7400
    private const val NOTIFICATION_ID_SPAN = 1000
    private const val DAILY_BRIEFING_NOTIFICATION_ID = 7399

    /**
     * Memastikan kanal notifikasi pengingat Butler tersedia di sistem Android.
     */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) {
            return
        }
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_butler_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_butler_description)
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Memastikan kanal notifikasi ringkasan harian pagi Butler tersedia di sistem Android.
     */
    fun ensureBriefingChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_BRIEFING_ID) != null) {
            return
        }
        val channel = NotificationChannel(
            CHANNEL_BRIEFING_ID,
            context.getString(R.string.notification_channel_butler_briefing_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_butler_briefing_description)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Menghasilkan ID notifikasi deterministik per item tugas untuk pengingat jatuh tempo.
     */
    fun notificationIdFor(todoId: String): Int {
        val bucket = (todoId.hashCode() and Int.MAX_VALUE) % NOTIFICATION_ID_SPAN
        return BASE_NOTIFICATION_ID + bucket
    }

    /**
     * Menghasilkan ID notifikasi deterministik per item tugas untuk pemantauan status agen.
     */
    fun agentNotificationIdFor(todoId: String): Int {
        val bucket = (todoId.hashCode() and Int.MAX_VALUE) % NOTIFICATION_ID_SPAN
        return BASE_NOTIFICATION_ID + NOTIFICATION_ID_SPAN + bucket
    }

    /**
     * Menampilkan notifikasi pengingat jatuh tempo untuk [item] apabila izin notifikasi tersedia.
     */
    fun showDueReminder(context: Context, item: ButlerTodoItem) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        if (!hasPostNotificationPermission(appContext)) {
            SafeLogger.w(TAG, "POST_NOTIFICATIONS denied; skipping Butler reminder notification")
            return
        }
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val notificationId = notificationIdFor(item.id)
        val openPendingIntent = buildOpenActivityIntent(appContext, item.id, notificationId)
        val doneAction = buildReceiverAction(
            context = appContext,
            action = ACTION_MARK_DONE,
            todoId = item.id,
            requestCode = notificationId * 10 + 2,
            labelRes = R.string.notification_action_butler_done
        )
        val snoozeAction = buildReceiverAction(
            context = appContext,
            action = ACTION_SNOOZE_15M,
            todoId = item.id,
            requestCode = notificationId * 10 + 3,
            labelRes = R.string.notification_action_butler_snooze
        )

        val bodyText = buildNotificationBody(item)
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(
                appContext.getString(R.string.notification_butler_reminder_title, item.title)
            )
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(doneAction)
            .addAction(snoozeAction)
            .build()

        safeNotify(manager, notificationId, notification)
    }

    /**
     * Menampilkan notifikasi saat agen yang mengerjakan [item] selesai bekerja (`WORKING -> IDLE`)
     * beserta tombol cepat `Selesai` dan `Belum`.
     */
    fun showAgentTaskFinished(context: Context, item: ButlerTodoItem) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        if (!hasPostNotificationPermission(appContext)) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val agentName = item.linkedAgent?.takeIf { it.isNotBlank() } ?: "agen"
        val notificationId = agentNotificationIdFor(item.id)
        val openPendingIntent = buildOpenActivityIntent(appContext, item.id, notificationId)
        val doneAction = buildReceiverAction(
            context = appContext,
            action = ACTION_MARK_DONE,
            todoId = item.id,
            requestCode = notificationId * 10 + 4,
            labelRes = R.string.notification_action_butler_done
        )
        val keepActiveAction = buildReceiverAction(
            context = appContext,
            action = ACTION_KEEP_ACTIVE,
            todoId = item.id,
            requestCode = notificationId * 10 + 5,
            labelRes = R.string.notification_action_butler_keep_active
        )
        val bodyText = appContext.getString(
            R.string.notification_butler_agent_done_body,
            item.title,
            agentName
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(
                appContext.getString(R.string.notification_butler_agent_done_title, agentName)
            )
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(doneAction)
            .addAction(keepActiveAction)
            .build()

        safeNotify(manager, notificationId, notification)
    }

    /**
     * Menampilkan notifikasi saat agen yang mengerjakan [item] berhenti di status `WAITING_APPROVAL`.
     */
    fun showAgentApprovalNeeded(context: Context, item: ButlerTodoItem) {
        val appContext = context.applicationContext
        ensureChannel(appContext)
        if (!hasPostNotificationPermission(appContext)) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val agentName = item.linkedAgent?.takeIf { it.isNotBlank() } ?: "agen"
        val notificationId = agentNotificationIdFor(item.id)
        val openPendingIntent = buildOpenActivityIntent(appContext, item.id, notificationId)
        val bodyText = appContext.getString(R.string.notification_butler_agent_wait_body, item.title)
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(
                appContext.getString(R.string.notification_butler_agent_wait_title, agentName)
            )
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .build()

        safeNotify(manager, notificationId, notification)
    }

    /**
     * Menampilkan notifikasi ringkasan harian pagi Butler (*Daily Briefing*).
     */
    fun showDailyBriefing(context: Context, title: String, body: String) {
        val appContext = context.applicationContext
        ensureBriefingChannel(appContext)
        if (!hasPostNotificationPermission(appContext)) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        val openPendingIntent = buildOpenActivityIntent(
            context = appContext,
            todoId = "daily_briefing",
            notificationId = DAILY_BRIEFING_NOTIFICATION_ID
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_BRIEFING_ID)
            .setSmallIcon(R.drawable.ic_stat_roxterm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .build()

        safeNotify(manager, DAILY_BRIEFING_NOTIFICATION_ID, notification)
    }

    /**
     * Menghapus notifikasi aktif milik tugas [todoId] bila telah ditandai selesai atau ditunda.
     */
    fun cancelNotification(context: Context, todoId: String) {
        val manager = context.applicationContext.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(notificationIdFor(todoId))
        manager.cancel(agentNotificationIdFor(todoId))
    }

    private fun hasPostNotificationPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun safeNotify(
        manager: NotificationManager,
        notificationId: Int,
        notification: android.app.Notification
    ) {
        try {
            manager.notify(notificationId, notification)
        } catch (e: SecurityException) {
            SafeLogger.w(TAG, "Notification permission unavailable for Butler notification", e)
        }
    }

    private fun buildOpenActivityIntent(
        context: Context,
        todoId: String,
        notificationId: Int
    ): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_BUTLER, true)
            putExtra(EXTRA_TODO_ID, todoId)
        }
        return PendingIntent.getActivity(
            context,
            notificationId * 10 + 1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildReceiverAction(
        context: Context,
        action: String,
        todoId: String,
        requestCode: Int,
        labelRes: Int
    ): NotificationCompat.Action {
        val intent = Intent(context, ButlerReminderActionReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_TODO_ID, todoId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(
            R.drawable.ic_stat_roxterm,
            context.getString(labelRes),
            pendingIntent
        ).build()
    }

    private fun buildNotificationBody(item: ButlerTodoItem): String {
        val parts = mutableListOf<String>()
        if (item.notes.isNotBlank()) {
            parts.add(item.notes.trim())
        }
        if (!item.linkedAgent.isNullOrBlank()) {
            parts.add("Agen tertaut: ${item.linkedAgent}")
        }
        if (parts.isEmpty()) {
            parts.add("Ratatoskr menanti arahan Tuan. Ketuk untuk membuka papan To-Do.")
        }
        return parts.joinToString(" • ")
    }
}
