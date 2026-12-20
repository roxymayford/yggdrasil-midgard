package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.tile.BoothSlot
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Fase rutinitas Ratatoskr menyalakan obor Bumi secara bergantian pada sore hari (`17:00–18:00`).
 */
enum class RatatoskrTorchTaskPhase {
    AT_HOME,
    WALKING_TO_TORCH,
    LIGHTING_TORCH,
    RETURNING_HOME
}

/**
 * Penampung event umpan balik satu langkah simulasi [TorchLighterController] tanpa alokasi objek
 * di jalur 60 Hz (digunakan untuk memancarkan percikan api pemantik & ledakan nyala obor).
 */
class TorchLighterStepFeedback {
    var justIgnited: Boolean = false
    var ignitedTorchX: Float = 0f
    var ignitedTorchY: Float = 0f
    var emitIgniterSpark: Boolean = false
    var sparkX: Float = 0f
    var sparkY: Float = 0f
    var justExtinguishedMorning: Boolean = false

    fun clear() {
        justIgnited = false
        ignitedTorchX = 0f
        ignitedTorchY = 0f
        emitIgniterSpark = false
        sparkX = 0f
        sparkY = 0f
        justExtinguishedMorning = false
    }
}

/**
 * Fungsi matematika & jadwal murni (tanpa dependensi Android) untuk siklus nyala/padam obor
 * zona Bumi dan pembagian slot waktu penyalaan bergantian oleh Ratatoskr pukul `17:00–18:00`:
 * - **Pagi & Siang (`06:00:00 ..< 17:00:00`):** seluruh obor Bumi **padam**.
 * - **Sore (`17:00:00 ..< 18:00:00`):** 60 menit dibagi rata untuk seluruh `N` obor Bumi
 *   (mis. `8` obor = `7 menit 30 detik` per obor). Di tiap awal slot, Ratatoskr berjalan menuju
 *   obor giliran tersebut, memainkan animasi `light_torch`, lalu menyalakannya.
 * - **Malam (`18:00:00 .. 24:00:00` & `00:00:00 ..< 06:00:00`):** seluruh obor Bumi **menyala**.
 * - Zona **Neraka** dan **Surga** selalu menyala sepanjang waktu.
 */
object EarthTorchSchedule {

    const val SECONDS_PER_DAY = 86_400f
    const val MORNING_EXTINGUISH_SEC = 6f * 3_600f
    const val EVENING_START_SEC = 17f * 3_600f
    const val EVENING_END_SEC = 18f * 3_600f
    const val EVENING_WINDOW_SEC = EVENING_END_SEC - EVENING_START_SEC

    /**
     * Jendela aktif awal slot (detik): jika aplikasi baru dibuka dalam 40 detik pertama sejak
     * jadwal suatu obor dimulai, Ratatoskr akan langsung berjalan dan menyalakannya secara live.
     */
    const val ACTIVE_SLOT_LIVE_WINDOW_SEC = 40f

    fun wrapDaySeconds(daySeconds: Float): Float {
        val rem = daySeconds % SECONDS_PER_DAY
        return if (rem < 0f) rem + SECONDS_PER_DAY else rem
    }

    /** Bernilai `true` pada pagi hingga menjelang sore (`06:00 ..< 17:00`) ketika obor Bumi padam. */
    fun isDaytimeExtinguished(daySeconds: Float): Boolean {
        val t = wrapDaySeconds(daySeconds)
        return t >= MORNING_EXTINGUISH_SEC && t < EVENING_START_SEC
    }

    /** Bernilai `true` pada sore hari (`17:00 ..< 18:00`) saat Ratatoskr menyalakan obor bergantian. */
    fun isEveningLightingWindow(daySeconds: Float): Boolean {
        val t = wrapDaySeconds(daySeconds)
        return t >= EVENING_START_SEC && t < EVENING_END_SEC
    }

    /** Bernilai `true` pada malam hingga dini hari (`18:00 .. 06:00`) saat semua obor Bumi menyala. */
    fun isNightAllLit(daySeconds: Float): Boolean {
        val t = wrapDaySeconds(daySeconds)
        return t >= EVENING_END_SEC || t < MORNING_EXTINGUISH_SEC
    }

    /** Durasi timer per obor (detik) dalam jendela 17:00–18:00 (mis. 8 obor -> 450 detik = 7,5 menit). */
    fun slotDurationSec(earthTorchCount: Int): Float {
        return EVENING_WINDOW_SEC / earthTorchCount.coerceAtLeast(1).toFloat()
    }

    /** Waktu mulai penyalaan (detik dari tengah malam) untuk obor urutan [routeIndex]. */
    fun slotStartSec(routeIndex: Int, earthTorchCount: Int): Float {
        val safeCount = earthTorchCount.coerceAtLeast(1)
        val clampedIdx = routeIndex.coerceIn(0, safeCount - 1)
        return EVENING_START_SEC + clampedIdx * slotDurationSec(safeCount)
    }

    /** Indeks slot aktif (`0 ..< earthTorchCount`) pada sore hari, atau `-1` di luar jam 17:00–18:00. */
    fun activeEveningSlotIndex(daySeconds: Float, earthTorchCount: Int): Int {
        if (earthTorchCount <= 0) return -1
        val t = wrapDaySeconds(daySeconds)
        if (t < EVENING_START_SEC || t >= EVENING_END_SEC) return -1
        val idx = ((t - EVENING_START_SEC) / slotDurationSec(earthTorchCount)).toInt()
        return idx.coerceIn(0, earthTorchCount - 1)
    }

    /**
     * Menentukan apakah satu obor statis seharusnya menyala menurut jam lokal saat ini
     * (dipakai untuk sinkronisasi awal & referensi deterministik tanpa state berjalan).
     */
    fun isTorchLitAt(
        zone: WorldZone,
        routeIndex: Int,
        earthTorchCount: Int,
        daySeconds: Float
    ): Boolean {
        if (zone != WorldZone.EARTH) return true
        val t = wrapDaySeconds(daySeconds)
        if (t >= EVENING_END_SEC || t < MORNING_EXTINGUISH_SEC) return true
        if (t < EVENING_START_SEC) return false
        if (earthTorchCount <= 0 || routeIndex < 0) return true
        val startSec = slotStartSec(routeIndex, earthTorchCount)
        return t >= startSec + ACTIVE_SLOT_LIVE_WINDOW_SEC
    }

    /**
     * Menyusun rute urutan indeks obor Bumi di `world.torches` agar Ratatoskr memulai dari obor
     * terdekat di samping pos Yggdrasil ke arah kanan (termasuk bilik Bumi), lalu menyapu ke kiri
     * menuju sanctuary, dermaga, dan tepi kiri danau.
     */
    fun buildEarthTorchRoute(world: RealmWorld): IntArray {
        val torches = world.torches
        val rightSide = ArrayList<Int>(8)
        val leftSide = ArrayList<Int>(8)
        val splitX = world.butlerX - 48f
        for (i in torches.indices) {
            val t = torches[i]
            if (t.zone != WorldZone.EARTH) continue
            if (t.x >= splitX) {
                rightSide.add(i)
            } else {
                leftSide.add(i)
            }
        }
        rightSide.sortBy { torches[it].x }
        leftSide.sortByDescending { torches[it].x }

        val route = IntArray(rightSide.size + leftSide.size)
        var cursor = 0
        for (idx in rightSide) {
            route[cursor++] = idx
        }
        for (idx in leftSide) {
            route[cursor++] = idx
        }
        return route
    }

    /**
     * Menentukan ketinggian permukaan lantai pijakan di bawah sebuah obor Bumi (tanah permukaan
     * atau lantai platform bilik Bumi bila obor berada di atas bilik).
     */
    fun resolveTorchStandSurfaceY(world: RealmWorld, torch: TorchAnchor): Float {
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        var bestY = groundY
        val booths = world.booths
        for (i in booths.indices) {
            val booth = booths[i]
            if (booth.zone != WorldZone.EARTH) continue
            val halfSpan = RealmLayout.BOOTH_FLOOR_WIDTH_TILES * RealmLayout.TILE_SIZE * 0.5f + 24f
            if (abs(torch.x - booth.x) <= halfSpan && booth.y < groundY && torch.y <= booth.y) {
                if (abs(booth.y - torch.y) < abs(bestY - torch.y)) {
                    bestY = booth.y
                }
            }
        }
        return bestY
    }
}

/**
 * Pengendali simulasi real-time (60 Hz, 0 alokasi) untuk siklus nyala/padam obor Bumi dan
 * perjalanan Ratatoskr menyalakan setiap obor satu per satu pada pukul `17:00–18:00`.
 */
class TorchLighterController(
    private var world: RealmWorld
) {
    var torchLitStates: BooleanArray = BooleanArray(world.torches.size)
        private set

    private var earthRoute: IntArray = EarthTorchSchedule.buildEarthTorchRoute(world)
    private var initialized: Boolean = false
    private var lastDaySeconds: Float = -1f

    var x: Float = world.butlerX
        private set
    var y: Float = world.butlerY
        private set
    var facingRight: Boolean = true
        private set
    var phase: RatatoskrTorchTaskPhase = RatatoskrTorchTaskPhase.AT_HOME
        private set
    var animElapsedMs: Long = 0L
        private set
    var activeRouteSlot: Int = -1
        private set

    private var lightingTimerSec: Float = 0f
    private var sparkAccumSec: Float = 0f
    private var activeTargetTorchIndex: Int = -1
    private var ignitedCurrentTarget: Boolean = false

    // Buffer waypoint pre-allocated (maks 6 titik) untuk navigasi tanah & platform bilik tanpa alokasi heap.
    private val wpX = FloatArray(MAX_WAYPOINTS)
    private val wpY = FloatArray(MAX_WAYPOINTS)
    private var wpCount: Int = 0
    private var wpIndex: Int = 0
    private var segStartX: Float = world.butlerX
    private var segStartY: Float = world.butlerY
    private var segProgress: Float = 0f

    val isBusyLightingTorches: Boolean
        get() = phase != RatatoskrTorchTaskPhase.AT_HOME

    fun totalEarthTorchCount(): Int = earthRoute.size

    fun litEarthTorchCount(): Int {
        var count = 0
        for (i in earthRoute.indices) {
            val idx = earthRoute[i]
            if (idx in torchLitStates.indices && torchLitStates[idx]) {
                count++
            }
        }
        return count
    }

    fun isTorchLit(torchIndex: Int): Boolean {
        if (torchIndex !in torchLitStates.indices) return true
        return torchLitStates[torchIndex]
    }

    /** Nama klip animasi override saat Ratatoskr sedang berjalan (`walk`) atau menyalakan obor (`light_torch`). */
    fun activeAnimOverride(): String? = when (phase) {
        RatatoskrTorchTaskPhase.WALKING_TO_TORCH,
        RatatoskrTorchTaskPhase.RETURNING_HOME -> "walk"
        RatatoskrTorchTaskPhase.LIGHTING_TORCH -> "light_torch"
        RatatoskrTorchTaskPhase.AT_HOME -> null
    }

    /** Mengubah layout dunia bila jumlah agen berubah; menyinkronkan ulang rute & status obor. */
    fun syncWorld(newWorld: RealmWorld, daySeconds: Float) {
        if (newWorld === world) return
        world = newWorld
        torchLitStates = BooleanArray(newWorld.torches.size)
        earthRoute = EarthTorchSchedule.buildEarthTorchRoute(newWorld)
        initialized = false
        syncStateToClock(daySeconds)
    }

    /**
     * Memajukan simulasi jadwal obor & gerakan Ratatoskr satu frame ([dtSec]).
     * Seluruh hasil efek visual ditulis in-place ke [outFeedback] tanpa alokasi objek.
     */
    fun step(
        dtSec: Float,
        daySeconds: Float,
        isLakeFrozen: Boolean,
        outFeedback: TorchLighterStepFeedback
    ) {
        outFeedback.clear()
        val wrappedDay = EarthTorchSchedule.wrapDaySeconds(daySeconds)
        if (!initialized) {
            syncStateToClock(wrappedDay)
            return
        }

        // Deteksi lompatan waktu besar (mis. HP sleep / bangun di jam berbeda).
        val deltaClock = clockDeltaSec(lastDaySeconds, wrappedDay)
        if (abs(deltaClock) > RESYNC_JUMP_THRESHOLD_SEC) {
            val wasAnyEarthLit = litEarthTorchCount() > 0
            syncStateToClock(wrappedDay)
            if (wasAnyEarthLit && EarthTorchSchedule.isDaytimeExtinguished(wrappedDay)) {
                outFeedback.justExtinguishedMorning = true
            }
            return
        }
        lastDaySeconds = wrappedDay

        if (dtSec <= 0f) return
        val clampedDt = dtSec.coerceAtMost(0.1f)
        animElapsedMs += (clampedDt * 1_000f).toLong().coerceAtLeast(1L)

        // 1. Pukul 06:00 pagi tiba -> seluruh obor Bumi padam & Ratatoskr pulang bila masih di jalan.
        if (EarthTorchSchedule.isDaytimeExtinguished(wrappedDay)) {
            var extinguishedAny = false
            for (i in earthRoute.indices) {
                val idx = earthRoute[i]
                if (torchLitStates[idx]) {
                    torchLitStates[idx] = false
                    extinguishedAny = true
                }
            }
            if (extinguishedAny) {
                outFeedback.justExtinguishedMorning = true
            }
            if (phase == RatatoskrTorchTaskPhase.WALKING_TO_TORCH ||
                phase == RatatoskrTorchTaskPhase.LIGHTING_TORCH
            ) {
                startReturnHome()
            }
            if (phase == RatatoskrTorchTaskPhase.RETURNING_HOME) {
                advanceWaypoints(clampedDt, isLakeFrozen, outFeedback, emitCarrySparks = false)
            } else {
                snapAtHome()
            }
            return
        }

        // 2. Malam hari (>= 18:00 atau < 06:00): biarkan tugas obor terakhir selesai dengan mulus bila sedang berjalan.
        if (EarthTorchSchedule.isNightAllLit(wrappedDay)) {
            if (phase == RatatoskrTorchTaskPhase.AT_HOME) {
                setAllTorchesLit(true)
                snapAtHome()
                return
            }
            // Pastikan obor lain selain target aktif sudah menyala.
            for (i in earthRoute.indices) {
                val idx = earthRoute[i]
                if (idx != activeTargetTorchIndex) {
                    torchLitStates[idx] = true
                }
            }
        }

        // 3. Jendela sore (17:00 ..< 18:00): cek apakah ada obor yang jadwalnya sudah tiba dan belum menyala.
        if (EarthTorchSchedule.isEveningLightingWindow(wrappedDay) && earthRoute.isNotEmpty()) {
            val currentSlot = EarthTorchSchedule.activeEveningSlotIndex(wrappedDay, earthRoute.size)
            // Obor dari slot sebelumnya yang tertinggal langsung dipastikan menyala.
            for (slot in 0 until currentSlot) {
                val idx = earthRoute[slot]
                if (idx != activeTargetTorchIndex) {
                    torchLitStates[idx] = true
                }
            }
            if (currentSlot in earthRoute.indices) {
                val dueTorchIdx = earthRoute[currentSlot]
                if (!torchLitStates[dueTorchIdx] &&
                    (phase == RatatoskrTorchTaskPhase.AT_HOME || phase == RatatoskrTorchTaskPhase.RETURNING_HOME)
                ) {
                    startWalkToTorch(routeSlot = currentSlot, torchIndex = dueTorchIdx)
                }
            }
        }

        // 4. Jalankan state machine gerakan & animasi menyalakan obor Ratatoskr.
        when (phase) {
            RatatoskrTorchTaskPhase.AT_HOME -> {
                snapAtHome()
            }
            RatatoskrTorchTaskPhase.WALKING_TO_TORCH -> {
                val arrived = advanceWaypoints(clampedDt, isLakeFrozen, outFeedback, emitCarrySparks = true)
                if (arrived) {
                    beginLightingCurrentTorch()
                }
            }
            RatatoskrTorchTaskPhase.LIGHTING_TORCH -> {
                advanceLightingTorch(clampedDt, outFeedback)
            }
            RatatoskrTorchTaskPhase.RETURNING_HOME -> {
                val arrived = advanceWaypoints(clampedDt, isLakeFrozen, outFeedback, emitCarrySparks = false)
                if (arrived) {
                    snapAtHome()
                }
            }
        }
    }

    /** Menyelaraskan seluruh status obor & posisi Ratatoskr langsung ke waktu [daySeconds] saat init/resync. */
    fun syncStateToClock(daySeconds: Float) {
        val wrapped = EarthTorchSchedule.wrapDaySeconds(daySeconds)
        initialized = true
        lastDaySeconds = wrapped
        lightingTimerSec = 0f
        sparkAccumSec = 0f
        activeRouteSlot = -1
        activeTargetTorchIndex = -1
        ignitedCurrentTarget = false

        // Neraka & Surga selalu menyala.
        for (i in world.torches.indices) {
            torchLitStates[i] = world.torches[i].zone != WorldZone.EARTH
        }

        if (EarthTorchSchedule.isNightAllLit(wrapped)) {
            setAllTorchesLit(true)
            snapAtHome()
            return
        }

        if (EarthTorchSchedule.isDaytimeExtinguished(wrapped) || earthRoute.isEmpty()) {
            snapAtHome()
            return
        }

        // Jendela sore 17:00 ..< 18:00:
        val currentSlot = EarthTorchSchedule.activeEveningSlotIndex(wrapped, earthRoute.size)
        for (slot in 0 until currentSlot) {
            torchLitStates[earthRoute[slot]] = true
        }
        val slotStart = EarthTorchSchedule.slotStartSec(currentSlot, earthRoute.size)
        val elapsedInSlot = wrapped - slotStart
        val currentTorchIdx = earthRoute[currentSlot]

        if (elapsedInSlot <= EarthTorchSchedule.ACTIVE_SLOT_LIVE_WINDOW_SEC) {
            // Baru masuk awal slot -> langsung jalankan Ratatoskr untuk menyalakan obor ini secara live!
            torchLitStates[currentTorchIdx] = false
            snapAtHome()
            startWalkToTorch(routeSlot = currentSlot, torchIndex = currentTorchIdx)
        } else {
            // Sudah melewati jendela penyalaan slot ini -> obor sudah menyala, Ratatoskr kembali di pos.
            torchLitStates[currentTorchIdx] = true
            snapAtHome()
        }
    }

    private fun setAllTorchesLit(lit: Boolean) {
        for (i in world.torches.indices) {
            torchLitStates[i] = if (world.torches[i].zone == WorldZone.EARTH) lit else true
        }
    }

    private fun snapAtHome() {
        phase = RatatoskrTorchTaskPhase.AT_HOME
        x = world.butlerX
        y = world.butlerY
        activeRouteSlot = -1
        activeTargetTorchIndex = -1
        ignitedCurrentTarget = false
        wpCount = 0
        wpIndex = 0
    }

    private fun startWalkToTorch(routeSlot: Int, torchIndex: Int) {
        val torch = world.torches.getOrNull(torchIndex) ?: return
        activeRouteSlot = routeSlot
        activeTargetTorchIndex = torchIndex
        ignitedCurrentTarget = false
        lightingTimerSec = 0f
        sparkAccumSec = 0f
        animElapsedMs = 0L

        val standY = EarthTorchSchedule.resolveTorchStandSurfaceY(world, torch)
        val approachOffset = if (x <= torch.x) -TORCH_STAND_OFFSET_X else TORCH_STAND_OFFSET_X
        val standX = torch.x + approachOffset

        buildWaypoints(fromX = x, fromY = y, toX = standX, toY = standY)
        phase = RatatoskrTorchTaskPhase.WALKING_TO_TORCH
    }

    private fun beginLightingCurrentTorch() {
        val torch = world.torches.getOrNull(activeTargetTorchIndex)
        if (torch != null) {
            facingRight = torch.x >= x
        }
        phase = RatatoskrTorchTaskPhase.LIGHTING_TORCH
        lightingTimerSec = 0f
        sparkAccumSec = 0f
        ignitedCurrentTarget = false
        animElapsedMs = 0L
    }

    private fun advanceLightingTorch(dtSec: Float, outFeedback: TorchLighterStepFeedback) {
        val torch = world.torches.getOrNull(activeTargetTorchIndex)
        if (torch == null) {
            startReturnHome()
            return
        }
        facingRight = torch.x >= x
        lightingTimerSec += dtSec
        sparkAccumSec += dtSec

        // Percikan api kecil dari ujung tongkat pemantik Ratatoskr selama menyulut obor.
        if (sparkAccumSec >= LIGHTING_SPARK_INTERVAL_SEC) {
            sparkAccumSec -= LIGHTING_SPARK_INTERVAL_SEC
            val dir = if (facingRight) 1f else -1f
            outFeedback.emitIgniterSpark = true
            outFeedback.sparkX = x + dir * 16f
            outFeedback.sparkY = y - 28f
        }

        // Pada detik ke-2.15 animasi `light_torch`, obor langsung menyala!
        if (!ignitedCurrentTarget && lightingTimerSec >= IGNITE_TRIGGER_SEC) {
            ignitedCurrentTarget = true
            if (activeTargetTorchIndex in torchLitStates.indices) {
                torchLitStates[activeTargetTorchIndex] = true
            }
            outFeedback.justIgnited = true
            outFeedback.ignitedTorchX = torch.x
            outFeedback.ignitedTorchY = torch.y - 10f
        }

        if (lightingTimerSec >= LIGHTING_DURATION_SEC) {
            // Pastikan obor pasti menyala sebelum Ratatoskr beranjak pulang.
            if (!ignitedCurrentTarget && activeTargetTorchIndex in torchLitStates.indices) {
                ignitedCurrentTarget = true
                torchLitStates[activeTargetTorchIndex] = true
                outFeedback.justIgnited = true
                outFeedback.ignitedTorchX = torch.x
                outFeedback.ignitedTorchY = torch.y - 10f
            }
            startReturnHome()
        }
    }

    private fun startReturnHome() {
        activeRouteSlot = -1
        activeTargetTorchIndex = -1
        ignitedCurrentTarget = false
        lightingTimerSec = 0f
        sparkAccumSec = 0f
        animElapsedMs = 0L
        buildWaypoints(fromX = x, fromY = y, toX = world.butlerX, toY = world.butlerY)
        phase = RatatoskrTorchTaskPhase.RETURNING_HOME
    }

    /**
     * Membangun jalur waypoint ringan (0 alokasi) untuk berpindah antar permukaan tanah Bumi
     * dan platform bilik Bumi (`LOWER_BOOTH_ROW` / `UPPER_BOOTH_ROW`).
     */
    private fun buildWaypoints(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        wpCount = 0
        wpIndex = 0
        segStartX = fromX
        segStartY = fromY
        segProgress = 0f

        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        val booth0 = findEarthBoothAtRow(RealmLayout.LOWER_BOOTH_ROW)
        val booth1 = findEarthBoothAtRow(RealmLayout.UPPER_BOOTH_ROW)

        val startOnUpper = booth1 != null && abs(fromY - booth1.y) <= 8f
        val startOnLower = booth0 != null && abs(fromY - booth0.y) <= 8f
        val endOnUpper = booth1 != null && abs(toY - booth1.y) <= 8f
        val endOnLower = booth0 != null && abs(toY - booth0.y) <= 8f

        val lowerLeftX = booth0?.let { it.doorX - 36f } ?: (toX - 32f)
        val lowerRightX = booth0?.let { it.x + 28f } ?: (toX + 32f)
        val upperLeftX = booth1?.let { it.doorX - 36f } ?: (toX - 32f)

        // Turun dari platform atas/bawah bila tujuan lebih rendah.
        if (startOnUpper && !endOnUpper && booth0 != null && booth1 != null) {
            appendWaypoint(upperLeftX, booth1.y)
            appendWaypoint(lowerRightX, booth0.y)
            if (!endOnLower) {
                appendWaypoint(lowerLeftX, booth0.y)
                appendWaypoint(lowerLeftX - 18f, groundY)
            }
        } else if (startOnLower && !endOnLower && !endOnUpper && booth0 != null) {
            appendWaypoint(lowerLeftX, booth0.y)
            appendWaypoint(lowerLeftX - 18f, groundY)
        } else if (!startOnLower && !startOnUpper && endOnLower && booth0 != null) {
            // Naik dari tanah ke Bilik 0 (row 18).
            appendWaypoint(lowerLeftX - 18f, groundY)
            appendWaypoint(lowerLeftX + 8f, booth0.y)
        } else if (!startOnUpper && endOnUpper && booth0 != null && booth1 != null) {
            // Naik ke Bilik 1 (row 16) lewat Bilik 0 (row 18).
            if (!startOnLower) {
                appendWaypoint(lowerLeftX - 18f, groundY)
                appendWaypoint(lowerLeftX + 8f, booth0.y)
            }
            appendWaypoint(lowerRightX, booth0.y)
            appendWaypoint(upperLeftX + 8f, booth1.y)
        }

        appendWaypoint(toX, toY)
    }

    private fun appendWaypoint(wx: Float, wy: Float) {
        if (wpCount >= MAX_WAYPOINTS) return
        if (wpCount > 0 && abs(wpX[wpCount - 1] - wx) < 1f && abs(wpY[wpCount - 1] - wy) < 1f) {
            return
        }
        wpX[wpCount] = wx
        wpY[wpCount] = wy
        wpCount++
    }

    private fun findEarthBoothAtRow(row: Int): BoothSlot? {
        val targetY = row * RealmLayout.TILE_SIZE.toFloat()
        val booths = world.booths
        for (i in booths.indices) {
            val b = booths[i]
            if (b.zone == WorldZone.EARTH && abs(b.y - targetY) <= 4f) {
                return b
            }
        }
        return null
    }

    private fun advanceWaypoints(
        dtSec: Float,
        isLakeFrozen: Boolean,
        outFeedback: TorchLighterStepFeedback,
        emitCarrySparks: Boolean
    ): Boolean {
        if (wpIndex >= wpCount) return true

        val targetX = wpX[wpIndex]
        val targetY = wpY[wpIndex]
        val dx = targetX - segStartX
        val dy = targetY - segStartY
        val segLen = kotlin.math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()

        if (abs(targetX - x) > 0.5f) {
            facingRight = targetX >= x
        }

        if (segLen <= 1.5f) {
            x = targetX
            y = targetY
            wpIndex++
            segStartX = x
            segStartY = y
            segProgress = 0f
            return wpIndex >= wpCount
        }

        val isPlatformJump = abs(dy) > 8f
        val speed = if (isPlatformJump) JUMP_TRAVEL_SPEED_PX_PER_SEC else WALK_SPEED_PX_PER_SEC
        segProgress = (segProgress + (speed * dtSec) / segLen).coerceAtMost(1f)

        val linearX = segStartX + dx * segProgress
        val linearY = segStartY + dy * segProgress

        // Busur lompatan parabola halus saat naik/turun platform bilik atau melompati danau cair.
        val jumpArc = if (isPlatformJump) {
            sin(segProgress * PI).toFloat() * PLATFORM_JUMP_ARC_PX
        } else {
            computeLakeHopArcPx(linearX, linearY, isLakeFrozen)
        }

        x = linearX
        y = linearY - jumpArc

        if (emitCarrySparks) {
            sparkAccumSec += dtSec
            if (sparkAccumSec >= CARRY_SPARK_INTERVAL_SEC) {
                sparkAccumSec -= CARRY_SPARK_INTERVAL_SEC
                val dir = if (facingRight) 1f else -1f
                outFeedback.emitIgniterSpark = true
                outFeedback.sparkX = x + dir * 15f
                outFeedback.sparkY = y - 24f
            }
        }

        if (segProgress >= 1f) {
            x = targetX
            y = targetY
            wpIndex++
            segStartX = x
            segStartY = y
            segProgress = 0f
            return wpIndex >= wpCount
        }
        return false
    }

    private fun computeLakeHopArcPx(worldX: Float, baseY: Float, isLakeFrozen: Boolean): Float {
        if (isLakeFrozen || world.lakeWidthTiles <= 0) return 0f
        val groundY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        if (abs(baseY - groundY) > 6f) return 0f
        val left = world.lakeLeftWorldX - 8f
        val right = world.lakeRightWorldX + 8f
        if (worldX <= left || worldX >= right) return 0f
        val span = (right - left).coerceAtLeast(1f)
        val norm = ((worldX - left) / span).coerceIn(0f, 1f)
        // 3 lompatan tupai lincah menyeberangi permukaan danau cair tanpa tenggelam.
        return abs(sin(norm * PI * 3.0).toFloat()) * LAKE_HOP_ARC_PX
    }

    private fun clockDeltaSec(prevSec: Float, currentSec: Float): Float {
        if (prevSec < 0f) return 0f
        var diff = currentSec - prevSec
        if (diff < -EarthTorchSchedule.SECONDS_PER_DAY * 0.5f) {
            diff += EarthTorchSchedule.SECONDS_PER_DAY
        } else if (diff > EarthTorchSchedule.SECONDS_PER_DAY * 0.5f) {
            diff -= EarthTorchSchedule.SECONDS_PER_DAY
        }
        return diff
    }

    companion object {
        private const val MAX_WAYPOINTS = 6
        private const val TORCH_STAND_OFFSET_X = 20f
        private const val WALK_SPEED_PX_PER_SEC = 58f
        private const val JUMP_TRAVEL_SPEED_PX_PER_SEC = 92f
        private const val PLATFORM_JUMP_ARC_PX = 26f
        private const val LAKE_HOP_ARC_PX = 20f
        const val LIGHTING_DURATION_SEC = 3.6f
        const val IGNITE_TRIGGER_SEC = 2.15f
        private const val CARRY_SPARK_INTERVAL_SEC = 0.52f
        private const val LIGHTING_SPARK_INTERVAL_SEC = 0.24f
        private const val RESYNC_JUMP_THRESHOLD_SEC = 90f
    }
}
