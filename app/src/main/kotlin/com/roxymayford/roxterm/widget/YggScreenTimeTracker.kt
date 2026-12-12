package com.roxymayford.roxterm.widget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Abstraksi penyimpanan persisten harian untuk pelacakan screen time aplikasi YGG.
 */
interface ScreenTimeStorage {
    fun readDateIso(): String

    fun readAccumulatedMs(): Long

    fun write(dateIso: String, accumulatedMs: Long)
}

/**
 * Implementasi [ScreenTimeStorage] di memori untuk pengujian unit JVM deterministik.
 */
class InMemoryScreenTimeStorage(
    private var dateIso: String = "",
    private var accumulatedMs: Long = 0L
) : ScreenTimeStorage {

    override fun readDateIso(): String = dateIso

    override fun readAccumulatedMs(): Long = accumulatedMs

    override fun write(dateIso: String, accumulatedMs: Long) {
        this.dateIso = dateIso
        this.accumulatedMs = accumulatedMs.coerceAtLeast(0L)
    }
}

/**
 * Pelacak waktu aktif layar depan (*foreground screen time*) khusus aplikasi YGG per hari kalender,
 * tanpa memerlukan izin khusus sistem Android (`PACKAGE_USAGE_STATS`).
 */
class YggScreenTimeTracker(
    private val storage: ScreenTimeStorage,
    private val wallClockMs: () -> Long = System::currentTimeMillis,
    private val elapsedClockMs: () -> Long = System::currentTimeMillis,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault
) {
    private val lock = Any()
    private var isForeground: Boolean = false
    private var sessionStartElapsedMs: Long = 0L
    private var sessionStartWallMs: Long = 0L

    /**
     * Menandai aplikasi memasuki foreground dan memastikan bucket tanggal hari ini siap diakumulasikan.
     */
    fun onForeground() {
        synchronized(lock) {
            val nowWall = wallClockMs()
            val nowElapsed = elapsedClockMs()
            val zone = zoneIdProvider()
            val todayIso = dateIsoFor(nowWall, zone)
            ensureDateRolledLocked(todayIso)
            if (!isForeground) {
                isForeground = true
                sessionStartElapsedMs = nowElapsed
                sessionStartWallMs = nowWall
            }
        }
    }

    /**
     * Menghentikan sesi foreground saat ini, menyimpan akumulasi durasi ke penyimpanan,
     * dan mengembalikan total screen time YGG hari ini dalam milidetik.
     */
    fun onBackground(): Long {
        synchronized(lock) {
            val total = flushLocked()
            isForeground = false
            return total
        }
    }

    /**
     * Mem-flush sesi foreground yang masih berjalan (jika ada) dan mengembalikan total durasi hari ini.
     */
    fun flushAndReadTodayMs(): Long {
        synchronized(lock) {
            return flushLocked()
        }
    }

    private fun flushLocked(): Long {
        val nowWall = wallClockMs()
        val nowElapsed = elapsedClockMs()
        val zone = zoneIdProvider()
        val today = Instant.ofEpochMilli(nowWall).atZone(zone).toLocalDate()
        val todayIso = today.toString()

        if (!isForeground) {
            return ensureDateRolledLocked(todayIso)
        }

        val rawElapsedDelta = (nowElapsed - sessionStartElapsedMs).coerceIn(0L, MAX_SINGLE_FLUSH_MS)
        val startDate = Instant.ofEpochMilli(sessionStartWallMs).atZone(zone).toLocalDate()
        val deltaForToday = if (startDate == today) {
            rawElapsedDelta
        } else {
            val midnightEpochMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val sinceMidnightMs = (nowWall - midnightEpochMs).coerceAtLeast(0L)
            minOf(rawElapsedDelta, sinceMidnightMs)
        }

        val currentBase = ensureDateRolledLocked(todayIso)
        val updatedTotal = (currentBase + deltaForToday).coerceAtMost(MAX_DAILY_SCREEN_TIME_MS)
        storage.write(todayIso, updatedTotal)
        sessionStartElapsedMs = nowElapsed
        sessionStartWallMs = nowWall
        return updatedTotal
    }

    private fun ensureDateRolledLocked(todayIso: String): Long {
        val storedDate = storage.readDateIso()
        if (storedDate != todayIso) {
            storage.write(todayIso, 0L)
            return 0L
        }
        return storage.readAccumulatedMs().coerceIn(0L, MAX_DAILY_SCREEN_TIME_MS)
    }

    private fun dateIsoFor(epochMs: Long, zone: ZoneId): String {
        val localDate: LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        return localDate.toString()
    }

    companion object {
        private const val MAX_SINGLE_FLUSH_MS = 12L * 60L * 60L * 1000L
        private const val MAX_DAILY_SCREEN_TIME_MS = 24L * 60L * 60L * 1000L
    }
}
