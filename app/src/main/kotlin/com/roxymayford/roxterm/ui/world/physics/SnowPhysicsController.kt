package com.roxymayford.roxterm.ui.world.physics

import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

/**
 * Mesin fisika **Heightfield Tumpukan Salju Deformabel (*Deformable Snowdrift Physics*)** 1D murni Kotlin
 * bebas alokasi objek pada 60 Hz.
 *
 * Fitur fisika nyata:
 * 1. **Profil Gumpalan Angin (*Wind-Sculpted Drifts*):** salju menumpuk tidak rata secara organik
 *    (lebih tinggi di sisi luar dinding gubuk kayu & pangkal pohon Yggdrasil, dan **0.0** di dalam
 *    ruang terlindung atap kayu Gubuk Sarang NPC serta di atas Danau es).
 * 2. **Kompresi & Pemadatan Jejak (*Footprint Compression + Compaction*):** saat Devil atau NPC
 *    melangkah/mendarat, salju tertekan turun dan menjadi lebih padat (*compacted*), meninggalkan jejak
 *    kaki tahan lama yang perlahan terisi kembali saat hujan salju turun.
 * 3. **Konservasi Massa Samping (*Lateral Berm Displacement*):** sebagian salju yang terinjak terdorong
 *    ke sisi kiri & kanan jejak (dengan bias searah kecepatan gerak) membentuk gundukan pinggir jejak.
 * 4. **Sudut Lereng Granular (*Angle-of-Repose Relaxation*):** tebing salju yang terlalu curam perlahan
 *    melongsor alami agar kontur tumpukan salju tetap realistis secara fisika.
 */
class SnowPhysicsController {

    val depthPx = FloatArray(MAX_COLUMNS)
    val compaction = FloatArray(MAX_COLUMNS)
    val driftTargetPx = FloatArray(MAX_COLUMNS)
    val validColumn = BooleanArray(MAX_COLUMNS)

    var earthStartWorldX: Float = 0f
        private set
    var earthEndWorldX: Float = 0f
        private set
    var columnCount: Int = 0
        private set

    private var initializedWorldWidth: Int = -1
    private var initializedCenterTile: Int = -1
    private var hasSeededWinterBaseline: Boolean = false
    private var relaxFrameToggle: Boolean = false

    /** Menginisialisasi grid heightfield salju sepanjang zona Bumi berdasarkan tata letak [world]. */
    fun ensureInitialized(world: RealmWorld) {
        val width = world.tileMap.width
        val center = world.zoneBounds.centerTileX
        if (width == initializedWorldWidth && center == initializedCenterTile && columnCount > 0) {
            return
        }
        initializedWorldWidth = width
        initializedCenterTile = center

        val tileSize = RealmLayout.TILE_SIZE.toFloat()
        earthStartWorldX = (world.zoneBounds.hellEndTileX + 1) * tileSize
        earthEndWorldX = world.zoneBounds.heavenStartTileX * tileSize
        val spanWorld = (earthEndWorldX - earthStartWorldX).coerceAtLeast(COLUMN_WIDTH_WORLD)
        columnCount = (spanWorld / COLUMN_WIDTH_WORLD).toInt().coerceIn(1, MAX_COLUMNS)

        val lakeLeft = world.lakeLeftWorldX - 2f
        val lakeRight = world.lakeRightWorldX + 2f
        val shelterLeft = world.nestShelter.leftWallX
        val shelterRight = world.nestShelter.rightWallX
        val yggX = world.yggdrasilX

        for (i in 0 until columnCount) {
            val wx = columnCenterWorldX(i)
            val insideLake = wx in lakeLeft..lakeRight
            val insideShelter = wx in shelterLeft..shelterRight
            val valid = !insideLake && !insideShelter
            validColumn[i] = valid
            depthPx[i] = 0f
            compaction[i] = 0f

            if (!valid) {
                driftTargetPx[i] = 0f
            } else {
                // Kontur gundukan alami bergelombang (tumpukan lembut 5.0..11.5 px).
                val waveA = sin((wx * 0.017).toDouble()).toFloat() * 1.85f
                val waveB = sin((wx * 0.043 + 1.3).toDouble()).toFloat() * 1.15f
                val waveC = sin((wx * 0.091 + 2.7).toDouble()).toFloat() * 0.55f

                // Tumpukan ekstra di luar dinding samping gubuk kayu & sekitar akar Yggdrasil (efek tertahan angin).
                val distShelterLeft = abs(wx - (shelterLeft - 14f))
                val distShelterRight = abs(wx - (shelterRight + 14f))
                val distYgg = abs(wx - yggX)
                val wallDrift = (exp((-distShelterLeft / 28f).toDouble()).toFloat() +
                    exp((-distShelterRight / 28f).toDouble()).toFloat()) * 3.1f
                val treeDrift = exp((-distYgg / 52f).toDouble()).toFloat() * 2.2f

                // Mereda halus tepat di tepi danau & tepi zona agar tidak terpotong kasar.
                val edgeLeftFade = ((wx - earthStartWorldX) / 24f).coerceIn(0.30f, 1f)
                val edgeRightFade = ((earthEndWorldX - wx) / 24f).coerceIn(0.30f, 1f)
                val lakeDist = minOf(abs(wx - lakeLeft), abs(wx - lakeRight))
                val lakeEdgeFade = (lakeDist / 16f).coerceIn(0.35f, 1f)
                val edgeFactor = minOf(edgeLeftFade, minOf(edgeRightFade, lakeEdgeFade))

                driftTargetPx[i] = ((BASE_DRIFT_DEPTH_PX + waveA + waveB + waveC + wallDrift + treeDrift) * edgeFactor)
                    .coerceIn(2.6f, MAX_SNOW_DEPTH_PX)
            }
        }
        hasSeededWinterBaseline = false
    }

    /** Menghapus seluruh salju & pemadatan (dipakai saat reset/pengujian). */
    fun clear() {
        for (i in 0 until columnCount) {
            depthPx[i] = 0f
            compaction[i] = 0f
        }
        hasSeededWinterBaseline = false
    }

    /** Mengisi lapisan awal salju musim dingin (mis. ~55% target) agar gundukan langsung terasa saat masuk Winter. */
    fun seedWinterBaseline(world: RealmWorld, fraction: Float = 0.58f) {
        ensureInitialized(world)
        val clamped = fraction.coerceIn(0f, 1f)
        for (i in 0 until columnCount) {
            if (validColumn[i]) {
                depthPx[i] = driftTargetPx[i] * clamped
                compaction[i] = 0f
            } else {
                depthPx[i] = 0f
                compaction[i] = 0f
            }
        }
        hasSeededWinterBaseline = true
    }

    /** Memajukan akumulasi salju, pemulihan jejak, pelelehan, serta relaksasi sudut lereng granular. */
    fun step(
        dtSec: Float,
        world: RealmWorld,
        activeSeason: WorldSeason,
        snowstormIntensity: Float,
        autoSeedOnWinterEnter: Boolean = true
    ) {
        if (dtSec <= 0f) return
        ensureInitialized(world)
        val clampedDt = dtSec.coerceAtMost(0.1f)

        if (activeSeason == WorldSeason.WINTER) {
            if (autoSeedOnWinterEnter && !hasSeededWinterBaseline && maxSnowDepthPx() < 0.25f) {
                seedWinterBaseline(world, fraction = 0.52f)
            }
            val storm = snowstormIntensity.coerceIn(0f, 1f)
            val targetMult = 0.84f + 0.24f * storm
            for (i in 0 until columnCount) {
                if (!validColumn[i]) {
                    depthPx[i] = 0f
                    compaction[i] = 0f
                    continue
                }
                val target = (driftTargetPx[i] * targetMult).coerceAtMost(MAX_SNOW_DEPTH_PX)
                val cur = depthPx[i]
                val comp = compaction[i]

                if (cur < target) {
                    // Salju baru cepat menumpuk, sedangkan jejak kaki padat terisi perlahan agar jejak terlihat tahan lama!
                    val baseRate = if (comp > 0.22f) {
                        FOOTPRINT_REFILL_RATE_PX_PER_SEC * (1f + storm * 1.85f)
                    } else {
                        FRESH_ACCUM_RATE_PX_PER_SEC * (1f + storm * 1.45f)
                    }
                    depthPx[i] = (cur + baseRate * clampedDt).coerceAtMost(target)
                } else if (cur > target + 1.8f) {
                    // Gundukan tepi jejak yang menonjol tinggi perlahan merata kembali oleh angin.
                    depthPx[i] = (cur - WIND_SETTLE_RATE_PX_PER_SEC * (1f + storm) * clampedDt).coerceAtLeast(target)
                }

                // Pemadatan perlahan melembut saat tertimbun salju baru.
                if (comp > 0f) {
                    val softenRate = (0.022f + storm * 0.045f)
                    compaction[i] = (comp - softenRate * clampedDt).coerceAtLeast(0f)
                }
            }

            // Relaksasi sudut lereng granular (bergantian arah tiap frame agar simetris tanpa alokasi buffer kedua).
            relaxAngleOfRepose(clampedDt)
        } else {
            hasSeededWinterBaseline = false
            for (i in 0 until columnCount) {
                val cur = depthPx[i]
                if (cur > 0f) {
                    depthPx[i] = (cur - MELT_RATE_PX_PER_SEC * clampedDt).coerceAtLeast(0f)
                }
                if (compaction[i] > 0f) {
                    compaction[i] = (compaction[i] - MELT_COMPACTION_DECAY * clampedDt).coerceAtLeast(0f)
                }
            }
        }
    }

    /**
     * Menerapkan tekanan jejak kaki/cakar pada posisi [worldX] dengan radius [footHalfWidthWorld],
     * menekan kedalaman salju, menaikkan pemadatan, dan mendorong massa salju ke sisi kiri/kanan jejak.
     * Mengembalikan total kedalaman salju yang tergeser (untuk memicu kepulan bubuk salju).
     */
    fun applyFootprintCompression(
        worldX: Float,
        worldY: Float,
        groundSurfaceWorldY: Float,
        footHalfWidthWorld: Float,
        velocityX: Float,
        pressure: Float
    ): Float {
        if (columnCount <= 0 || abs(worldY - groundSurfaceWorldY) > 7f) return 0f
        val clampedPressure = pressure.coerceIn(0.05f, 1f)
        val centerCol = worldXToColumn(worldX)
        if (centerCol !in 0 until columnCount) return 0f

        val radiusCols = (footHalfWidthWorld / COLUMN_WIDTH_WORLD).toInt().coerceIn(1, 5)
        val leftCol = (centerCol - radiusCols).coerceAtLeast(0)
        val rightCol = (centerCol + radiusCols).coerceAtMost(columnCount - 1)

        var totalDisplaced = 0f
        for (c in leftCol..rightCol) {
            if (!validColumn[c]) continue
            val current = depthPx[c]
            if (current <= MIN_COMPRESSIBLE_DEPTH_PX) continue

            val distFrac = abs(c - centerCol).toFloat() / (radiusCols + 0.5f)
            val profile = (1f - distFrac * distFrac).coerceIn(0.15f, 1f)
            val resistance = 1f - compaction[c] * 0.42f
            val floorDepth = (current * (0.18f + compaction[c] * 0.14f)).coerceAtLeast(0.45f)
            val delta = ((current - floorDepth) * clampedPressure * profile * resistance).coerceAtLeast(0f)

            if (delta > 0.01f) {
                depthPx[c] = (current - delta).coerceAtLeast(0.45f)
                compaction[c] = (compaction[c] + clampedPressure * profile * 0.55f).coerceIn(0f, 1f)
                totalDisplaced += delta
            }
        }

        // Konservasi massa samping: dorong ~42% salju yang terinjak menjadi pinggiran gundukan kiri & kanan!
        if (totalDisplaced > 0.02f) {
            val lateralMass = totalDisplaced * LATERAL_DISPLACEMENT_RATIO
            val forwardBias = when {
                velocityX > 18f -> 0.64f
                velocityX < -18f -> 0.36f
                else -> 0.50f
            }
            val rightMass = lateralMass * forwardBias
            val leftMass = lateralMass * (1f - forwardBias)
            distributeBermMass(leftCol - 1, -1, leftMass)
            distributeBermMass(rightCol + 1, 1, rightMass)
        }

        return totalDisplaced
    }

    /**
     * Menerapkan tumbukan pendaratan lompatan ke tumpukan salju: membentuk kawah lebih lebar & dalam
     * dengan pinggiran salju terangkat di kedua sisi.
     */
    fun applyLandingImpact(
        worldX: Float,
        worldY: Float,
        groundSurfaceWorldY: Float,
        impactSpeed: Float,
        velocityX: Float
    ): Float {
        val normImpact = (impactSpeed / 380f).coerceIn(0.35f, 1f)
        return applyFootprintCompression(
            worldX = worldX,
            worldY = worldY,
            groundSurfaceWorldY = groundSurfaceWorldY,
            footHalfWidthWorld = 10f + normImpact * 5f,
            velocityX = velocityX,
            pressure = (0.55f + normImpact * 0.45f).coerceIn(0.45f, 1f)
        )
    }

    /**
     * Mengeruk sebagian salju saat NPC roaming menggulung bola salju untuk membangun Snowman,
     * meninggalkan jalur kerukan nyata di hamparan salju.
     */
    fun scoopSnowForSnowball(worldX: Float, radiusWorld: Float = 8f, amount: Float = 1.6f): Float {
        if (columnCount <= 0) return 0f
        val centerCol = worldXToColumn(worldX)
        if (centerCol !in 0 until columnCount) return 0f
        val radiusCols = (radiusWorld / COLUMN_WIDTH_WORLD).toInt().coerceIn(1, 4)
        val leftCol = (centerCol - radiusCols).coerceAtLeast(0)
        val rightCol = (centerCol + radiusCols).coerceAtMost(columnCount - 1)
        var scooped = 0f
        for (c in leftCol..rightCol) {
            if (!validColumn[c]) continue
            val available = (depthPx[c] - 0.5f).coerceAtLeast(0f)
            val take = minOf(available, amount * 0.45f)
            if (take > 0.01f) {
                depthPx[c] -= take
                compaction[c] = (compaction[c] + 0.35f).coerceAtMost(1f)
                scooped += take
            }
        }
        return scooped
    }

    /** Mengembalikan kedalaman salju interpolasi linier pada posisi [worldX] dalam piksel dunia. */
    fun sampleDepthAt(worldX: Float): Float {
        if (columnCount <= 0 || worldX < earthStartWorldX || worldX > earthEndWorldX) return 0f
        val fCol = (worldX - earthStartWorldX) / COLUMN_WIDTH_WORLD
        val c0 = floor(fCol.toDouble()).toInt().coerceIn(0, columnCount - 1)
        val c1 = (c0 + 1).coerceAtMost(columnCount - 1)
        val frac = (fCol - c0).coerceIn(0f, 1f)
        return depthPx[c0] * (1f - frac) + depthPx[c1] * frac
    }

    /** Mengembalikan tingkat pemadatan salju (`0f..1f`) pada posisi [worldX]. */
    fun sampleCompactionAt(worldX: Float): Float {
        if (columnCount <= 0 || worldX < earthStartWorldX || worldX > earthEndWorldX) return 0f
        val col = worldXToColumn(worldX).coerceIn(0, columnCount - 1)
        return compaction[col]
    }

    /**
     * Menghitung seberapa dalam sepatu/telapak kaki masuk ke tumpukan salju secara visual (`0f..4.6f` px dunia)
     * agar bibir salju depan menutupi bagian bawah sepatu saat melangkah di salju tebal.
     */
    fun computeFootSinkWorldPx(worldX: Float): Float {
        val d = sampleDepthAt(worldX)
        if (d <= 0.8f) return 0f
        val comp = sampleCompactionAt(worldX)
        return (d * (0.46f - 0.16f * comp)).coerceIn(0f, 4.6f)
    }

    /**
     * Menghitung faktor hambatan lembut (*powder drag*, `0f..1f`) di salju tebal yang belum padat
     * untuk dimasukkan ke [PlatformerPhysics.step] tanpa merusak jangkauan lompatan.
     */
    fun computeSnowDragFactor(worldX: Float): Float {
        val d = sampleDepthAt(worldX)
        if (d <= 2.2f) return 0f
        val comp = sampleCompactionAt(worldX)
        val depthNorm = ((d - 2.2f) / 8.0f).coerceIn(0f, 1f)
        return (depthNorm * (1f - 0.58f * comp)).coerceIn(0f, 1f)
    }

    fun columnCenterWorldX(col: Int): Float =
        earthStartWorldX + (col + 0.5f) * COLUMN_WIDTH_WORLD

    fun worldXToColumn(worldX: Float): Int =
        floor(((worldX - earthStartWorldX) / COLUMN_WIDTH_WORLD).toDouble()).toInt()

    fun maxSnowDepthPx(): Float {
        var maxVal = 0f
        for (i in 0 until columnCount) {
            if (depthPx[i] > maxVal) maxVal = depthPx[i]
        }
        return maxVal
    }

    fun averageValidSnowDepthPx(): Float {
        var sum = 0f
        var validCount = 0
        for (i in 0 until columnCount) {
            if (validColumn[i]) {
                sum += depthPx[i]
                validCount++
            }
        }
        return if (validCount > 0) sum / validCount else 0f
    }

    fun hasVisibleSnow(): Boolean {
        for (i in 0 until columnCount) {
            if (depthPx[i] > 0.2f) return true
        }
        return false
    }

    private fun distributeBermMass(startCol: Int, stepDir: Int, totalMass: Float) {
        if (totalMass <= 0.01f) return
        val c1 = startCol
        val c2 = startCol + stepDir
        if (c1 in 0 until columnCount && validColumn[c1]) {
            depthPx[c1] = (depthPx[c1] + totalMass * 0.68f).coerceAtMost(MAX_SNOW_DEPTH_PX)
            compaction[c1] = (compaction[c1] * 0.85f).coerceAtLeast(0f)
        }
        if (c2 in 0 until columnCount && validColumn[c2]) {
            depthPx[c2] = (depthPx[c2] + totalMass * 0.32f).coerceAtMost(MAX_SNOW_DEPTH_PX)
            compaction[c2] = (compaction[c2] * 0.90f).coerceAtLeast(0f)
        }
    }

    private fun relaxAngleOfRepose(dtSec: Float) {
        if (columnCount < 2) return
        val transferFactor = (4.5f * dtSec).coerceIn(0.02f, 0.35f)
        relaxFrameToggle = !relaxFrameToggle
        if (relaxFrameToggle) {
            for (i in 0 until columnCount - 1) {
                relaxPair(i, i + 1, transferFactor)
            }
        } else {
            for (i in columnCount - 2 downTo 0) {
                relaxPair(i, i + 1, transferFactor)
            }
        }
    }

    private fun relaxPair(a: Int, b: Int, transferFactor: Float) {
        if (!validColumn[a] || !validColumn[b]) return
        val diff = depthPx[a] - depthPx[b]
        if (diff > MAX_SLOPE_DIFF_PX) {
            val flow = (diff - MAX_SLOPE_DIFF_PX) * 0.5f * transferFactor
            depthPx[a] -= flow
            depthPx[b] = (depthPx[b] + flow).coerceAtMost(MAX_SNOW_DEPTH_PX)
        } else if (diff < -MAX_SLOPE_DIFF_PX) {
            val flow = (-diff - MAX_SLOPE_DIFF_PX) * 0.5f * transferFactor
            depthPx[b] -= flow
            depthPx[a] = (depthPx[a] + flow).coerceAtMost(MAX_SNOW_DEPTH_PX)
        }
    }

    companion object {
        const val COLUMN_WIDTH_WORLD = 4f
        const val MAX_COLUMNS = 640
        const val BASE_DRIFT_DEPTH_PX = 6.2f
        const val MAX_SNOW_DEPTH_PX = 13.5f
        private const val MIN_COMPRESSIBLE_DEPTH_PX = 0.55f
        private const val LATERAL_DISPLACEMENT_RATIO = 0.42f
        private const val MAX_SLOPE_DIFF_PX = 3.0f
        private const val FRESH_ACCUM_RATE_PX_PER_SEC = 1.15f
        private const val FOOTPRINT_REFILL_RATE_PX_PER_SEC = 0.22f
        private const val WIND_SETTLE_RATE_PX_PER_SEC = 0.28f
        private const val MELT_RATE_PX_PER_SEC = 0.90f
        private const val MELT_COMPACTION_DECAY = 0.35f
    }
}
