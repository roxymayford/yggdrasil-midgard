package com.roxymayford.roxterm.ui.world

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.TorchAnchor
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Kolam partikel berkapasitas tetap tanpa alokasi objek memori baru di jalur 60 fps.
 *
 * Seluruh data partikel disimpan pada array primitif terpra-alokasi (`FloatArray`, `IntArray`,
 * `BooleanArray`) untuk menjaga `0` tekanan Garbage Collector di dalam `withFrameNanos` dan `onDraw`.
 */
class ParticlePool(
    val capacity: Int = MAX_PARTICLES
) {
    private val active = BooleanArray(capacity)
    private val kind = IntArray(capacity)
    private val x = FloatArray(capacity)
    private val y = FloatArray(capacity)
    private val vx = FloatArray(capacity)
    private val vy = FloatArray(capacity)
    private val ageMs = FloatArray(capacity)
    private val ttlMs = FloatArray(capacity)
    private val sizePx = FloatArray(capacity)
    private val colorArgb = IntArray(capacity)

    private var writeCursor = 0
    private var totalActive = 0
    private var rngState = 0x5A17C0DE
    private var ambientAccumMs = 0f
    private var hdAmbientAccumMs = 0f

    /** Jumlah partikel yang sedang aktif pada frame saat ini (selalu `0..capacity`). */
    fun activeCount(): Int = totalActive

    /** Jumlah partikel ambien khusus HD Shader (`Hell ember`, `Heaven dust`, `Earth firefly`) yang aktif. */
    fun activeHdAmbientCount(): Int {
        var count = 0
        for (i in 0 until capacity) {
            if (active[i] && isHdAmbientKind(kind[i])) {
                count++
            }
        }
        return count
    }

    /** Menghapus seluruh partikel ambien HD Shader (misalnya saat mode shader dimatikan ke `OFF`). */
    fun clearHdAmbientParticles() {
        for (i in 0 until capacity) {
            if (active[i] && isHdAmbientKind(kind[i])) {
                active[i] = false
                totalActive = (totalActive - 1).coerceAtLeast(0)
            }
        }
        hdAmbientAccumMs = 0f
    }

    /** Menghitung partikel aktif berdasarkan jenis [particleKind] tanpa alokasi koleksi baru. */
    fun countByKind(particleKind: Int): Int {
        var count = 0
        for (i in 0 until capacity) {
            if (active[i] && kind[i] == particleKind) {
                count++
            }
        }
        return count
    }

    /** Mengosongkan seluruh slot partikel aktif di dalam kolam. */
    fun clear() {
        for (i in 0 until capacity) {
            active[i] = false
        }
        writeCursor = 0
        totalActive = 0
        ambientAccumMs = 0f
        hdAmbientAccumMs = 0f
    }

    /** Memunculkan satu partikel baru atau mendaur ulang slot berikutnya ketika kapasitas penuh. */
    fun spawn(
        particleKind: Int,
        startX: Float,
        startY: Float,
        velocityX: Float,
        velocityY: Float,
        lifetimeMs: Float,
        pixelSize: Float,
        argb: Int
    ): Int {
        var targetIndex = -1
        for (offset in 0 until capacity) {
            val probe = (writeCursor + offset) % capacity
            if (!active[probe]) {
                targetIndex = probe
                break
            }
        }
        val overwroteActive = targetIndex == -1
        if (overwroteActive) {
            targetIndex = writeCursor
        }
        writeCursor = (targetIndex + 1) % capacity

        if (!overwroteActive) {
            totalActive++
        }
        active[targetIndex] = true
        kind[targetIndex] = particleKind
        x[targetIndex] = startX
        y[targetIndex] = startY
        vx[targetIndex] = velocityX
        vy[targetIndex] = velocityY
        ageMs[targetIndex] = 0f
        ttlMs[targetIndex] = if (lifetimeMs < 16f) 16f else lifetimeMs
        sizePx[targetIndex] = pixelSize
        colorArgb[targetIndex] = argb
        return targetIndex
    }

    /** Memperbarui seluruh posisi, kecepatan, dan umur partikel secara *in-place* tanpa alokasi memori. */
    fun step(dtMs: Float) {
        if (dtMs <= 0f) return
        val dtSec = dtMs / 1_000f
        for (i in 0 until capacity) {
            if (!active[i]) continue
            val nextAge = ageMs[i] + dtMs
            if (nextAge >= ttlMs[i]) {
                active[i] = false
                totalActive--
                continue
            }
            ageMs[i] = nextAge

            when (kind[i]) {
                KIND_TORCH_FLAME -> {
                    val sway = sin((nextAge * 0.015f + i).toDouble()).toFloat() * 5f
                    x[i] += (vx[i] + sway) * dtSec
                    y[i] += vy[i] * dtSec
                }
                KIND_FEATHER -> {
                    val sway = sin((nextAge * 0.008f + i * 0.7f).toDouble()).toFloat() * 9f
                    x[i] += (vx[i] + sway) * dtSec
                    y[i] += vy[i] * dtSec
                }
                KIND_COIN_GEAR -> {
                    vy[i] += 28f * dtSec
                    x[i] += vx[i] * dtSec
                    y[i] += vy[i] * dtSec
                }
                KIND_DUST -> {
                    vx[i] *= 0.94f
                    vy[i] -= 10f * dtSec
                    x[i] += vx[i] * dtSec
                    y[i] += vy[i] * dtSec
                }
                KIND_LAVA_SPARK -> {
                    val sway = sin((nextAge * 0.012f + i).toDouble()).toFloat() * 6f
                    x[i] += (vx[i] + sway) * dtSec
                    y[i] += vy[i] * dtSec
                }
                KIND_HD_HELL_EMBER -> {
                    val drift = sin((nextAge * 0.0045f + i * 1.1f).toDouble()).toFloat() * 10f
                    x[i] += (vx[i] + drift) * dtSec
                    y[i] += vy[i] * dtSec
                }
                KIND_HD_HEAVEN_DUST -> {
                    val driftX = sin((nextAge * 0.0028f + i * 0.9f).toDouble()).toFloat() * 6f
                    val driftY = sin((nextAge * 0.0036f + i * 1.7f).toDouble()).toFloat() * 3f
                    x[i] += (vx[i] + driftX) * dtSec
                    y[i] += (vy[i] + driftY) * dtSec
                }
                KIND_HD_EARTH_FIREFLY -> {
                    val wanderX = sin((nextAge * 0.0032f + i * 1.3f).toDouble()).toFloat() * 11f
                    val wanderY = sin((nextAge * 0.0048f + i * 0.7f).toDouble()).toFloat() * 7f
                    x[i] += (vx[i] + wanderX) * dtSec
                    y[i] += (vy[i] + wanderY) * dtSec
                }
                else -> {
                    x[i] += vx[i] * dtSec
                    y[i] += vy[i] * dtSec
                }
            }
        }
    }

    /** Memancarkan kepulan debu piksel saat Devil melompat dari lantai atau platform. */
    fun emitJumpDust(originX: Float, originY: Float) {
        for (i in 0 until 6) {
            val dir = if (i % 2 == 0) -1f else 1f
            spawn(
                particleKind = KIND_DUST,
                startX = originX + nextSignedFloat() * 6f,
                startY = originY - 1f,
                velocityX = dir * (14f + nextUnitFloat() * 18f),
                velocityY = -6f - nextUnitFloat() * 12f,
                lifetimeMs = 240f + nextUnitFloat() * 140f,
                pixelSize = 2f,
                argb = if (i % 2 == 0) 0xFFAAB6C8.toInt() else 0xFF584E6E.toInt()
            )
        }
    }

    /** Memancarkan bintang kilau eksternal di sekitar Angel Wing saat diam maupun melompat. */
    fun emitAngelWingSparkles(
        originX: Float,
        originY: Float,
        facingRight: Boolean,
        isJumpBurst: Boolean = false
    ) {
        val wingDir = if (facingRight) -1f else 1f
        val count = if (isJumpBurst) 8 else 2
        val spreadXRange = if (isJumpBurst) 36f else 22f
        for (i in 0 until count) {
            val argb = when (i % 3) {
                0 -> 0xFFFFF394.toInt()
                1 -> 0xFFFFC82E.toInt()
                else -> 0xFFF7F8FC.toInt()
            }
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = originX + wingDir * (14f + nextUnitFloat() * spreadXRange),
                startY = originY - 22f - nextUnitFloat() * 24f,
                velocityX = wingDir * (6f + nextUnitFloat() * 16f) + nextSignedFloat() * 4f,
                velocityY = -10f - nextUnitFloat() * 18f,
                lifetimeMs = 300f + nextUnitFloat() * 240f,
                pixelSize = if (i % 2 == 0) 2f else 1f,
                argb = argb
            )
        }
    }

    /** Memancarkan percikan bulu emas-putih & bara crimson saat Devil melakukan double jump di udara. */
    fun emitDoubleJumpWingsBurst(originX: Float, originY: Float) {
        for (i in 0 until 8) {
            val isAngelSide = i < 4
            val spread = (i % 4) - 1.5f
            val dirX = if (isAngelSide) -1f else 1f
            val tint = if (isAngelSide) {
                if (i % 2 == 0) 0xFFF7F8FC.toInt() else 0xFFFFC82E.toInt()
            } else {
                if (i % 2 == 0) 0xFFE6253A.toInt() else 0xFFFF6A1A.toInt()
            }
            spawn(
                particleKind = KIND_DUST,
                startX = originX + dirX * (8f + nextUnitFloat() * 6f) + spread * 2f,
                startY = originY - 14f + nextSignedFloat() * 4f,
                velocityX = dirX * (22f + nextUnitFloat() * 24f),
                velocityY = 18f + nextUnitFloat() * 24f,
                lifetimeMs = 220f + nextUnitFloat() * 130f,
                pixelSize = 2f,
                argb = tint
            )
        }
    }

    /** Memancarkan debu pendaratan yang skalanya mengikuti kecepatan jatuh pemain. */
    fun emitLandingDust(originX: Float, originY: Float, impactSpeed: Float) {
        val count = if (impactSpeed > 300f) 9 else 5
        for (i in 0 until count) {
            val dir = if (i % 2 == 0) -1f else 1f
            spawn(
                particleKind = KIND_DUST,
                startX = originX + nextSignedFloat() * 8f,
                startY = originY - 1f,
                velocityX = dir * (18f + nextUnitFloat() * 24f),
                velocityY = -4f - nextUnitFloat() * 10f,
                lifetimeMs = 220f + nextUnitFloat() * 160f,
                pixelSize = if (impactSpeed > 300f) 2f else 1f,
                argb = if (i % 3 == 0) 0xFFF7F8FC.toInt() else 0xFFAAB6C8.toInt()
            )
        }
    }

    /** Memancarkan percikan portal emas-ungu ketika pemain berinteraksi di depan Pintu Gerbang. */
    fun emitDoorPoof(originX: Float, originY: Float) {
        for (i in 0 until 12) {
            val isGold = i % 2 == 0
            spawn(
                particleKind = KIND_DOOR_POOF,
                startX = originX + nextSignedFloat() * 10f,
                startY = originY - 18f + nextSignedFloat() * 12f,
                velocityX = nextSignedFloat() * 34f,
                velocityY = -12f - nextUnitFloat() * 28f,
                lifetimeMs = 340f + nextUnitFloat() * 220f,
                pixelSize = 2f,
                argb = if (isGold) 0xFFFFC82E.toInt() else 0xFF8F5CE6.toInt()
            )
        }
    }

    /** Memancarkan ledakan kilau hijau Bumi & emas saat pemain teleport pulang ke *White Door*. */
    fun emitRespawnSparkles(originX: Float, originY: Float) {
        for (i in 0 until 14) {
            val isEarthGreen = i % 2 == 0
            val spreadX = (i - 6.5f) * 5.2f
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = originX + nextSignedFloat() * 8f,
                startY = originY - 14f + nextSignedFloat() * 10f,
                velocityX = spreadX,
                velocityY = -20f - nextUnitFloat() * 24f,
                lifetimeMs = 380f + nextUnitFloat() * 260f,
                pixelSize = if (i % 3 == 0) 2f else 1f,
                argb = if (isEarthGreen) 0xFF7BF08C.toInt() else 0xFFFFC82E.toInt()
            )
        }
    }

    /** Memancarkan kilau emas & cyan saat berkas Outbox selesai diunduh atau terdeteksi di server. */
    fun emitOutboxReactionSparkles(originX: Float, originY: Float) {
        for (i in 0 until 10) {
            val spreadX = (i - 4.5f) * 3.8f
            val isGold = i % 2 == 0
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = originX + nextSignedFloat() * 7f,
                startY = originY - 18f + nextSignedFloat() * 7f,
                velocityX = spreadX,
                velocityY = -22f - nextUnitFloat() * 20f,
                lifetimeMs = 420f + nextUnitFloat() * 260f,
                pixelSize = if (isGold) 2f else 1f,
                argb = if (isGold) 0xFFFFC82E.toInt() else 0xFF5CE6FF.toInt()
            )
        }
    }

    /** Memancarkan ledakan kilau Excalibur & bara ketika tombol `ACT` ditekan. */
    fun emitInteractBurst(originX: Float, originY: Float) {
        for (i in 0 until 12) {
            val spreadX = (i - 5.5f) * 4.5f
            val isGold = i % 2 == 0
            spawn(
                particleKind = if (isGold) KIND_EXCALIBUR_SPARKLE else KIND_EMBER,
                startX = originX + nextSignedFloat() * 6f,
                startY = originY - 16f + nextSignedFloat() * 6f,
                velocityX = spreadX,
                velocityY = -18f - nextUnitFloat() * 22f,
                lifetimeMs = 360f + nextUnitFloat() * 280f,
                pixelSize = if (isGold) 2f else 1f,
                argb = if (isGold) 0xFFFFF394.toInt() else 0xFFFF6A1A.toInt()
            )
        }
    }

    /** Memancarkan percikan tetes kuning komik di dekat sepatu saat `cat_bot` usil. */
    fun emitPeeSplash(originX: Float, originY: Float) {
        for (i in 0 until 6) {
            spawn(
                particleKind = KIND_DUST,
                startX = originX + nextSignedFloat() * 10f,
                startY = originY - 3f,
                velocityX = nextSignedFloat() * 22f,
                velocityY = -14f - nextUnitFloat() * 16f,
                lifetimeMs = 280f + nextUnitFloat() * 160f,
                pixelSize = 2f,
                argb = if (i % 2 == 0) 0xFFFFC82E.toInt() else 0xFFFFF394.toInt()
            )
        }
    }

    /** Memancarkan partikel hati hangat merah-emas saat NPC menyapa ramah Devil. */
    fun emitHeartBurst(originX: Float, originY: Float) {
        for (i in 0 until 5) {
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = originX + nextSignedFloat() * 12f,
                startY = originY - 46f - nextUnitFloat() * 12f,
                velocityX = nextSignedFloat() * 10f,
                velocityY = -16f - nextUnitFloat() * 12f,
                lifetimeMs = 420f + nextUnitFloat() * 200f,
                pixelSize = 2f,
                argb = if (i % 2 == 0) 0xFFE6253A.toInt() else 0xFFFFA834.toInt()
            )
        }
    }

    /** Memancarkan percikan bulu putih/merah saat Devil meronta lepas dari gigitan naga. */
    fun emitWingStruggleBurst(originX: Float, originY: Float, escaped: Boolean) {
        val count = if (escaped) 12 else 5
        for (i in 0 until count) {
            val isAngel = i % 2 == 0
            spawn(
                particleKind = if (isAngel) KIND_FEATHER else KIND_EMBER,
                startX = originX + nextSignedFloat() * 12f,
                startY = originY - 24f + nextSignedFloat() * 8f,
                velocityX = nextSignedFloat() * (if (escaped) 48f else 24f),
                velocityY = -18f - nextUnitFloat() * (if (escaped) 32f else 14f),
                lifetimeMs = if (escaped) 480f else 320f,
                pixelSize = 2f,
                argb = if (isAngel) 0xFFF7F8FC.toInt() else 0xFFE6253A.toInt()
            )
        }
    }

    /**
     * Memancarkan bara hangat, uap cerobong, dan kilau kehangatan dari Hearth Bot saat badai salju;
     * menguat dengan partikel hangat mengelilingi pemain saat Devil berdiri di dekatnya.
     */
    fun emitHearthWarmthParticles(
        hearthX: Float,
        hearthY: Float,
        playerX: Float,
        playerY: Float,
        isWarmingPlayer: Boolean
    ) {
        // Uap hangat naik dari cerobong kecil Hearth Bot.
        spawn(
            particleKind = KIND_ZZ_SMOKE,
            startX = hearthX - 6f + nextSignedFloat() * 2f,
            startY = hearthY - 40f,
            velocityX = -3f + nextSignedFloat() * 3f,
            velocityY = -11f - nextUnitFloat() * 8f,
            lifetimeMs = 680f + nextUnitFloat() * 320f,
            pixelSize = 2f,
            argb = if (nextPositiveInt() % 2 == 0) 0xFFF7F8FC.toInt() else 0xFFFFF2CE.toInt()
        )
        // Bara emas dari tungku Hearth Bot.
        spawn(
            particleKind = KIND_TORCH_FLAME,
            startX = hearthX + nextSignedFloat() * 9f,
            startY = hearthY - 14f + nextSignedFloat() * 5f,
            velocityX = nextSignedFloat() * 8f,
            velocityY = -14f - nextUnitFloat() * 12f,
            lifetimeMs = 460f + nextUnitFloat() * 280f,
            pixelSize = if (isWarmingPlayer) 2f else 1.5f,
            argb = when (nextPositiveInt() % 3) {
                0 -> 0xFFFFF394.toInt()
                1 -> 0xFFFFC82E.toInt()
                else -> 0xFFFF6A1A.toInt()
            }
        )
        // Saat pemain mendekat: gelombang kehangatan mengalir menyelimuti Devil!
        if (isWarmingPlayer) {
            val dx = playerX - hearthX
            val towardsPlayerVx = (dx * 0.45f).coerceIn(-36f, 36f)
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = hearthX + nextSignedFloat() * 8f,
                startY = hearthY - 22f + nextSignedFloat() * 8f,
                velocityX = towardsPlayerVx + nextSignedFloat() * 6f,
                velocityY = -12f - nextUnitFloat() * 14f,
                lifetimeMs = 560f + nextUnitFloat() * 260f,
                pixelSize = 2f,
                argb = if (nextPositiveInt() % 3 == 0) 0xFFE6253A.toInt() else 0xFFFFC82E.toInt()
            )
            spawn(
                particleKind = KIND_EMBER,
                startX = playerX + nextSignedFloat() * 16f,
                startY = playerY - 10f - nextUnitFloat() * 28f,
                velocityX = nextSignedFloat() * 6f,
                velocityY = -16f - nextUnitFloat() * 14f,
                lifetimeMs = 520f + nextUnitFloat() * 240f,
                pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1.5f,
                argb = if (nextPositiveInt() % 2 == 0) 0xFFFF6A1A.toInt() else 0xFFFFF394.toInt()
            )
        }
    }

    /** Memancarkan cipratan tetes air piksel dari Danau Bumi saat melempar kail, sambaran ikan, atau nyebur. */
    fun emitWaterSplash(originX: Float, originY: Float, isBig: Boolean = false) {
        val count = if (isBig) 12 else 7
        for (i in 0 until count) {
            val dir = if (i % 2 == 0) -1f else 1f
            val speedX = dir * ((if (isBig) 16f else 10f) + nextUnitFloat() * (if (isBig) 32f else 20f))
            val speedY = -((if (isBig) 28f else 18f) + nextUnitFloat() * (if (isBig) 34f else 22f))
            val argb = when (i % 3) {
                0 -> 0xFFD9F5FF.toInt()
                1 -> 0xFF6DD4FF.toInt()
                else -> 0xFF2F8DF0.toInt()
            }
            spawn(
                particleKind = KIND_COIN_GEAR,
                startX = originX + nextSignedFloat() * 6f,
                startY = originY - 2f,
                velocityX = speedX,
                velocityY = speedY,
                lifetimeMs = (if (isBig) 420f else 310f) + nextUnitFloat() * 160f,
                pixelSize = if (i % 2 == 0) 2f else 1.5f,
                argb = argb
            )
        }
    }

    /** Memancarkan percikan perayaan berwarna kelangkaan ikan saat ikan berhasil dipancing. */
    fun emitFishCatchBurst(originX: Float, originY: Float, rarityArgb: Int) {
        for (i in 0 until 14) {
            val spreadX = (i - 6.5f) * 5.0f
            val argb = if (i % 2 == 0) rarityArgb else 0xFFFFF394.toInt()
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = originX + nextSignedFloat() * 8f,
                startY = originY - 26f + nextSignedFloat() * 8f,
                velocityX = spreadX,
                velocityY = -20f - nextUnitFloat() * 24f,
                lifetimeMs = 460f + nextUnitFloat() * 260f,
                pixelSize = if (i % 3 == 0) 2f else 1.5f,
                argb = argb
            )
        }
    }

    /** Memancarkan remah & kilau hangat di Tempat Makan NPC saat hewan roaming menyantap ikan. */
    fun emitDiningFeastCrumbs(originX: Float, originY: Float) {
        for (i in 0 until 6) {
            val isHeart = i % 3 == 0
            spawn(
                particleKind = if (isHeart) KIND_EXCALIBUR_SPARKLE else KIND_COIN_GEAR,
                startX = originX + nextSignedFloat() * 6f,
                startY = originY - 4f,
                velocityX = nextSignedFloat() * 18f,
                velocityY = -16f - nextUnitFloat() * 16f,
                lifetimeMs = 340f + nextUnitFloat() * 180f,
                pixelSize = if (isHeart) 2f else 1.5f,
                argb = when (i % 3) {
                    0 -> 0xFFFF7AA8.toInt()
                    1 -> 0xFFFFF2CE.toInt()
                    else -> 0xFFFFC82E.toInt()
                }
            )
        }
    }

    /** Memancarkan percikan api kecil dari ujung tongkat pemantik Ratatoskr saat bertugas sore hari. */
    fun emitTorchIgniterSpark(originX: Float, originY: Float) {
        for (i in 0 until 2) {
            spawn(
                particleKind = KIND_TORCH_FLAME,
                startX = originX + nextSignedFloat() * 2.5f,
                startY = originY + nextSignedFloat() * 2f,
                velocityX = nextSignedFloat() * 8f,
                velocityY = -12f - nextUnitFloat() * 14f,
                lifetimeMs = 260f + nextUnitFloat() * 180f,
                pixelSize = if (i == 0) 2f else 1f,
                argb = if (i == 0) 0xFFFFF394.toInt() else 0xFFFF6A1A.toInt()
            )
        }
    }

    /** Memancarkan kobaran percikan hangat saat Ratatoskr berhasil menyalakan sebuah obor Bumi. */
    fun emitTorchIgniteBurst(originX: Float, originY: Float) {
        for (i in 0 until 12) {
            val spreadX = (i - 5.5f) * 3.2f
            val argb = when (i % 3) {
                0 -> 0xFFFFF394.toInt()
                1 -> 0xFFFFC82E.toInt()
                else -> 0xFFFF6A1A.toInt()
            }
            spawn(
                particleKind = if (i % 2 == 0) KIND_TORCH_FLAME else KIND_EMBER,
                startX = originX + nextSignedFloat() * 4f,
                startY = originY + nextSignedFloat() * 3f,
                velocityX = spreadX + nextSignedFloat() * 5f,
                velocityY = -16f - nextUnitFloat() * 24f,
                lifetimeMs = 380f + nextUnitFloat() * 280f,
                pixelSize = if (i % 3 == 0) 2f else 1.5f,
                argb = argb
            )
        }
    }

    /**
     * Memancarkan partikel ambien dunia *Seven Sins Realm* (obor Neraka, kilau lentera Surga,
     * percikan lava, bulu jatuh, kilau Excalibur, uap Sloth, koin Greed) tanpa alokasi objek.
     */
    fun emitAmbient(
        dtMs: Float,
        torches: List<TorchAnchor>,
        playerX: Float,
        playerY: Float,
        playerFacingRight: Boolean,
        slothActive: Boolean,
        slothX: Float,
        slothY: Float,
        hasSloth: Boolean,
        greedActive: Boolean,
        greedX: Float,
        greedY: Float,
        hasGreed: Boolean,
        lavaStartTileX: Int = 30,
        lavaWidthTiles: Int = RealmLayout.LAVA_PIT_WIDTH_TILES,
        lavaRow: Int = RealmLayout.GROUND_SURFACE_ROW,
        emitSwordSparkles: Boolean = true,
        torchLitStates: BooleanArray? = null
    ) {
        ambientAccumMs += dtMs
        if (ambientAccumMs < AMBIENT_TICK_MS) return
        ambientAccumMs -= AMBIENT_TICK_MS
        if (ambientAccumMs > AMBIENT_TICK_MS) {
            ambientAccumMs = 0f
        }

        if (torches.isNotEmpty()) {
            val torchIdx = nextPositiveInt() % torches.size
            val torch = torches[torchIdx]
            val isLit = torchLitStates == null || torchIdx !in torchLitStates.indices || torchLitStates[torchIdx]
            if (isLit) {
                if (torch.zone == WorldZone.HEAVEN) {
                    val holyColor = when (nextPositiveInt() % 3) {
                        0 -> 0xFFFFF2CE.toInt()
                        1 -> 0xFFFFF394.toInt()
                        else -> 0xFFFFC82E.toInt()
                    }
                    spawn(
                        particleKind = KIND_EXCALIBUR_SPARKLE,
                        startX = torch.x + nextSignedFloat() * 4f,
                        startY = torch.y - 4f,
                        velocityX = nextSignedFloat() * 3f,
                        velocityY = -8f - nextUnitFloat() * 10f,
                        lifetimeMs = 520f + nextUnitFloat() * 380f,
                        pixelSize = if (nextPositiveInt() % 3 == 0) 2f else 1f,
                        argb = holyColor
                    )
                } else {
                    val flameColor = when (nextPositiveInt() % 3) {
                        0 -> 0xFFFFF394.toInt()
                        1 -> 0xFFFFC82E.toInt()
                        else -> 0xFFFF6A1A.toInt()
                    }
                    spawn(
                        particleKind = KIND_TORCH_FLAME,
                        startX = torch.x + nextSignedFloat() * 2.5f,
                        startY = torch.y - 2f,
                        velocityX = nextSignedFloat() * 3.5f,
                        velocityY = -14f - nextUnitFloat() * 14f,
                        lifetimeMs = 420f + nextUnitFloat() * 320f,
                        pixelSize = if (nextPositiveInt() % 3 == 0) 2f else 1f,
                        argb = flameColor
                    )
                    if (nextPositiveInt() % 3 == 0) {
                        spawn(
                            particleKind = KIND_EMBER,
                            startX = torch.x + nextSignedFloat() * 4f,
                            startY = torch.y - 4f,
                            velocityX = nextSignedFloat() * 6f,
                            velocityY = -10f - nextUnitFloat() * 10f,
                            lifetimeMs = 850f + nextUnitFloat() * 550f,
                            pixelSize = 1f,
                            argb = if (nextPositiveInt() % 2 == 0) 0xFFFF6A1A.toInt() else 0xFFE6253A.toInt()
                        )
                    }
                }
            }
        }

        // Percikan hangat koral & cahaya bintang dari cekungan bramble Stringstar Fields.
        if (lavaWidthTiles > 0 && nextPositiveInt() % 2 == 0) {
            val lavaCenterMinX = lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
            val lavaWidthPx = lavaWidthTiles * RealmLayout.TILE_SIZE.toFloat()
            val lavaTopY = lavaRow * RealmLayout.TILE_SIZE.toFloat() + 6f
            spawn(
                particleKind = KIND_LAVA_SPARK,
                startX = lavaCenterMinX + nextUnitFloat() * lavaWidthPx,
                startY = lavaTopY,
                velocityX = nextSignedFloat() * 5f,
                velocityY = -12f - nextUnitFloat() * 14f,
                lifetimeMs = 560f + nextUnitFloat() * 340f,
                pixelSize = if (nextPositiveInt() % 3 == 0) 2f else 1f,
                argb = if (nextPositiveInt() % 2 == 0) 0xFFFFE58F.toInt() else 0xFFFFA872.toInt()
            )
        }

        // Kilau Excalibur & bulu jatuh dari Devil pemain.
        if (emitSwordSparkles && nextPositiveInt() % 4 == 0) {
            val swordOffsetX = if (playerFacingRight) 14f else -14f
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = playerX + swordOffsetX + nextSignedFloat() * 4f,
                startY = playerY - 12f + nextSignedFloat() * 6f,
                velocityX = nextSignedFloat() * 2f,
                velocityY = -6f - nextUnitFloat() * 6f,
                lifetimeMs = 320f + nextUnitFloat() * 240f,
                pixelSize = 1f,
                argb = if (nextPositiveInt() % 2 == 0) 0xFFFFF394.toInt() else 0xFFFFC82E.toInt()
            )
        }
        if (nextPositiveInt() % 2 == 0) {
            val wingDir = if (playerFacingRight) -1f else 1f
            spawn(
                particleKind = KIND_EXCALIBUR_SPARKLE,
                startX = playerX + wingDir * (14f + nextUnitFloat() * 22f),
                startY = playerY - 20f - nextUnitFloat() * 20f,
                velocityX = wingDir * (4f + nextUnitFloat() * 10f),
                velocityY = -8f - nextUnitFloat() * 12f,
                lifetimeMs = 340f + nextUnitFloat() * 220f,
                pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                argb = if (nextPositiveInt() % 2 == 0) 0xFFFFF394.toInt() else 0xFFFFC82E.toInt()
            )
        }
        if (nextPositiveInt() % 6 == 0) {
            val wingOffsetX = if (playerFacingRight) -13f else 13f
            spawn(
                particleKind = KIND_FEATHER,
                startX = playerX + wingOffsetX + nextSignedFloat() * 4f,
                startY = playerY - 22f,
                velocityX = nextSignedFloat() * 3f,
                velocityY = 10f + nextUnitFloat() * 8f,
                lifetimeMs = 1_100f + nextUnitFloat() * 800f,
                pixelSize = 2f,
                argb = if (nextPositiveInt() % 2 == 0) 0xFFF7F8FC.toInt() else 0xFFFFF394.toInt()
            )
        }

        // Uap fosfor Sloth Bot & koin Greed Bot.
        if (hasSloth && (slothActive || nextPositiveInt() % 3 == 0)) {
            spawn(
                particleKind = KIND_ZZ_SMOKE,
                startX = slothX - 10f + nextSignedFloat() * 2f,
                startY = slothY - 36f,
                velocityX = -2f + nextSignedFloat() * 3f,
                velocityY = -8f - nextUnitFloat() * 6f,
                lifetimeMs = 900f + nextUnitFloat() * 450f,
                pixelSize = if (slothActive) 2f else 1f,
                argb = if (slothActive) 0xFF7BF08C.toInt() else 0xFF52999B.toInt()
            )
        }
        if (hasGreed && (greedActive || nextPositiveInt() % 4 == 0)) {
            spawn(
                particleKind = KIND_COIN_GEAR,
                startX = greedX + nextSignedFloat() * 10f,
                startY = greedY - 18f,
                velocityX = nextSignedFloat() * 14f,
                velocityY = -18f - nextUnitFloat() * 10f,
                lifetimeMs = 680f + nextUnitFloat() * 360f,
                pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                argb = if (greedActive) 0xFFFFC82E.toInt() else 0xFF966246.toInt()
            )
        }
    }

    /**
     * Memancarkan partikel status kontekstual untuk satu bot individu agar seluruh bot aktif
     * (`WORKING`, `WAITING_APPROVAL`, `ERROR`) menyala konsisten tanpa membatasi jumlah bot.
     */
    fun emitBotStatusParticle(
        botX: Float,
        botY: Float,
        skin: CharacterSkin,
        status: AgentStatus,
        isSessionMissing: Boolean
    ) {
        if (isSessionMissing || status == AgentStatus.OFFLINE) return

        when (status) {
            AgentStatus.WAITING_APPROVAL -> {
                spawn(
                    particleKind = KIND_EXCALIBUR_SPARKLE,
                    startX = botX + nextSignedFloat() * 12f,
                    startY = botY - 34f + nextSignedFloat() * 6f,
                    velocityX = nextSignedFloat() * 5f,
                    velocityY = -12f - nextUnitFloat() * 8f,
                    lifetimeMs = 480f + nextUnitFloat() * 240f,
                    pixelSize = 2f,
                    argb = if (nextPositiveInt() % 2 == 0) 0xFFFFC82E.toInt() else 0xFFFFF394.toInt()
                )
            }
            AgentStatus.ERROR -> {
                spawn(
                    particleKind = KIND_EMBER,
                    startX = botX + nextSignedFloat() * 12f,
                    startY = botY - 26f + nextSignedFloat() * 8f,
                    velocityX = nextSignedFloat() * 14f,
                    velocityY = -16f - nextUnitFloat() * 12f,
                    lifetimeMs = 420f + nextUnitFloat() * 220f,
                    pixelSize = 2f,
                    argb = if (nextPositiveInt() % 2 == 0) 0xFFE6253A.toInt() else 0xFFFF6A1A.toInt()
                )
            }
            AgentStatus.WORKING -> {
                when (skin) {
                    CharacterSkin.CYBORG -> {
                        spawn(
                            particleKind = KIND_COIN_GEAR,
                            startX = botX + nextSignedFloat() * 10f,
                            startY = botY - 20f,
                            velocityX = nextSignedFloat() * 14f,
                            velocityY = -18f - nextUnitFloat() * 10f,
                            lifetimeMs = 620f + nextUnitFloat() * 320f,
                            pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                            argb = if (nextPositiveInt() % 3 == 0) 0xFFFFF394.toInt() else 0xFFFFC82E.toInt()
                        )
                    }
                    CharacterSkin.ENGINEER -> {
                        spawn(
                            particleKind = KIND_ZZ_SMOKE,
                            startX = botX - 10f + nextSignedFloat() * 3f,
                            startY = botY - 36f,
                            velocityX = -2f + nextSignedFloat() * 4f,
                            velocityY = -10f - nextUnitFloat() * 6f,
                            lifetimeMs = 820f + nextUnitFloat() * 360f,
                            pixelSize = 2f,
                            argb = 0xFF7BF08C.toInt()
                        )
                    }
                    CharacterSkin.GLUTTONY -> {
                        spawn(
                            particleKind = KIND_EXCALIBUR_SPARKLE,
                            startX = botX + nextSignedFloat() * 10f,
                            startY = botY - 22f + nextSignedFloat() * 4f,
                            velocityX = nextSignedFloat() * 10f,
                            velocityY = -16f - nextUnitFloat() * 8f,
                            lifetimeMs = 560f + nextUnitFloat() * 280f,
                            pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                            argb = if (nextPositiveInt() % 3 == 0) 0xFFFFC82E.toInt() else 0xFFFF6A1A.toInt()
                        )
                    }
                    CharacterSkin.WRATH -> {
                        spawn(
                            particleKind = KIND_EXCALIBUR_SPARKLE,
                            startX = botX + nextSignedFloat() * 12f,
                            startY = botY - 28f + nextSignedFloat() * 6f,
                            velocityX = nextSignedFloat() * 12f,
                            velocityY = -20f - nextUnitFloat() * 12f,
                            lifetimeMs = 420f + nextUnitFloat() * 220f,
                            pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                            argb = if (nextPositiveInt() % 3 == 0) 0xFFFFC82E.toInt() else 0xFFFF6A1A.toInt()
                        )
                    }
                    CharacterSkin.ENVY -> {
                        spawn(
                            particleKind = KIND_ZZ_SMOKE,
                            startX = botX - 12f + nextSignedFloat() * 3f,
                            startY = botY - 34f + nextSignedFloat() * 4f,
                            velocityX = -3f + nextSignedFloat() * 5f,
                            velocityY = -12f - nextUnitFloat() * 8f,
                            lifetimeMs = 760f + nextUnitFloat() * 320f,
                            pixelSize = 2f,
                            argb = if (nextPositiveInt() % 2 == 0) 0xFF9AE04B.toInt() else 0xFF7BF08C.toInt()
                        )
                    }
                    CharacterSkin.LUST -> {
                        spawn(
                            particleKind = KIND_EXCALIBUR_SPARKLE,
                            startX = botX + nextSignedFloat() * 12f,
                            startY = botY - 26f + nextSignedFloat() * 8f,
                            velocityX = nextSignedFloat() * 8f,
                            velocityY = -14f - nextUnitFloat() * 10f,
                            lifetimeMs = 520f + nextUnitFloat() * 240f,
                            pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                            argb = if (nextPositiveInt() % 2 == 0) 0xFFFF5CA8.toInt() else 0xFFFFB6DC.toInt()
                        )
                    }
                    CharacterSkin.PRIDE -> {
                        spawn(
                            particleKind = KIND_EXCALIBUR_SPARKLE,
                            startX = botX + nextSignedFloat() * 14f,
                            startY = botY - 30f + nextSignedFloat() * 8f,
                            velocityX = nextSignedFloat() * 6f,
                            velocityY = -14f - nextUnitFloat() * 10f,
                            lifetimeMs = 520f + nextUnitFloat() * 260f,
                            pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                            argb = if (nextPositiveInt() % 2 == 0) 0xFFFFF394.toInt() else 0xFFFFC82E.toInt()
                        )
                    }
                    CharacterSkin.COMMANDER,
                    CharacterSkin.DEVIL -> {
                        spawn(
                            particleKind = KIND_EXCALIBUR_SPARKLE,
                            startX = botX + nextSignedFloat() * 11f,
                            startY = botY - 30f + nextSignedFloat() * 6f,
                            velocityX = nextSignedFloat() * 4f,
                            velocityY = -10f - nextUnitFloat() * 8f,
                            lifetimeMs = 460f + nextUnitFloat() * 240f,
                            pixelSize = if (nextPositiveInt() % 2 == 0) 2f else 1f,
                            argb = if (nextPositiveInt() % 2 == 0) 0xFF7BF08C.toInt() else 0xFF54A8FF.toInt()
                        )
                    }
                }
            }
            AgentStatus.IDLE -> {
                if (skin == CharacterSkin.ENGINEER && nextPositiveInt() % 4 == 0) {
                    spawn(
                        particleKind = KIND_ZZ_SMOKE,
                        startX = botX - 10f + nextSignedFloat() * 2f,
                        startY = botY - 36f,
                        velocityX = -2f + nextSignedFloat() * 3f,
                        velocityY = -8f - nextUnitFloat() * 6f,
                        lifetimeMs = 900f + nextUnitFloat() * 450f,
                        pixelSize = 1f,
                        argb = 0xFF52999B.toInt()
                    )
                } else if (skin == CharacterSkin.CYBORG && nextPositiveInt() % 5 == 0) {
                    spawn(
                        particleKind = KIND_COIN_GEAR,
                        startX = botX + nextSignedFloat() * 8f,
                        startY = botY - 18f,
                        velocityX = nextSignedFloat() * 10f,
                        velocityY = -14f - nextUnitFloat() * 8f,
                        lifetimeMs = 640f + nextUnitFloat() * 300f,
                        pixelSize = 1f,
                        argb = 0xFF966246.toInt()
                    )
                } else if (skin == CharacterSkin.GLUTTONY && nextPositiveInt() % 5 == 0) {
                    spawn(
                        particleKind = KIND_ZZ_SMOKE,
                        startX = botX + (if (nextPositiveInt() % 2 == 0) -9f else 9f),
                        startY = botY - 36f,
                        velocityX = nextSignedFloat() * 4f,
                        velocityY = -10f - nextUnitFloat() * 6f,
                        lifetimeMs = 740f + nextUnitFloat() * 280f,
                        pixelSize = 1f,
                        argb = 0xFFAAB6C8.toInt()
                    )
                } else if (skin == CharacterSkin.WRATH && nextPositiveInt() % 5 == 0) {
                    spawn(
                        particleKind = KIND_EXCALIBUR_SPARKLE,
                        startX = botX + nextSignedFloat() * 10f,
                        startY = botY - 30f,
                        velocityX = nextSignedFloat() * 6f,
                        velocityY = -12f - nextUnitFloat() * 6f,
                        lifetimeMs = 520f + nextUnitFloat() * 220f,
                        pixelSize = 1f,
                        argb = 0xFFE6253A.toInt()
                    )
                } else if (skin == CharacterSkin.ENVY && nextPositiveInt() % 5 == 0) {
                    spawn(
                        particleKind = KIND_ZZ_SMOKE,
                        startX = botX - 11f + nextSignedFloat() * 2f,
                        startY = botY - 34f,
                        velocityX = -2f + nextSignedFloat() * 4f,
                        velocityY = -9f - nextUnitFloat() * 5f,
                        lifetimeMs = 760f + nextUnitFloat() * 280f,
                        pixelSize = 1f,
                        argb = 0xFF499E3D.toInt()
                    )
                } else if (skin == CharacterSkin.LUST && nextPositiveInt() % 5 == 0) {
                    spawn(
                        particleKind = KIND_EXCALIBUR_SPARKLE,
                        startX = botX + nextSignedFloat() * 10f,
                        startY = botY - 26f,
                        velocityX = nextSignedFloat() * 5f,
                        velocityY = -10f - nextUnitFloat() * 6f,
                        lifetimeMs = 540f + nextUnitFloat() * 220f,
                        pixelSize = 1f,
                        argb = 0xFFFF5CA8.toInt()
                    )
                } else if (skin == CharacterSkin.PRIDE && nextPositiveInt() % 5 == 0) {
                    spawn(
                        particleKind = KIND_EXCALIBUR_SPARKLE,
                        startX = botX + nextSignedFloat() * 12f,
                        startY = botY - 32f,
                        velocityX = nextSignedFloat() * 4f,
                        velocityY = -10f - nextUnitFloat() * 6f,
                        lifetimeMs = 540f + nextUnitFloat() * 240f,
                        pixelSize = 1f,
                        argb = 0xFFFFF394.toInt()
                    )
                }
            }
            AgentStatus.OFFLINE -> Unit
        }
    }

    /**
     * Memancarkan partikel cahaya melayang khusus HD Shader sesuai zona aktif:
     * bara melayang di Neraka, debu cahaya emas di Surga, dan kunang-kunang/serbuk hangat di Bumi.
     *
     * Ketat mematuhi kuota [maxHdParticles] (`0` untuk Off, `48` untuk Balanced, `96` untuk Ultra)
     * tanpa alokasi objek baru.
     */
    fun emitHdAmbient(
        dtMs: Float,
        maxHdParticles: Int,
        currentZone: WorldZone,
        cameraOriginX: Float,
        cameraOriginY: Float,
        visibleWorldW: Float,
        visibleWorldH: Float,
        isNightOrDusk: Boolean
    ) {
        if (maxHdParticles <= 0) {
            if (activeHdAmbientCount() > 0) {
                clearHdAmbientParticles()
            }
            return
        }
        if (visibleWorldW <= 1f || visibleWorldH <= 1f) return

        // Jika kuota menyusut (mis. Ultra -> Balanced), pangkas kelebihan partikel HD aktif.
        var activeHd = activeHdAmbientCount()
        if (activeHd > maxHdParticles) {
            var excess = activeHd - maxHdParticles
            for (i in 0 until capacity) {
                if (excess <= 0) break
                if (active[i] && isHdAmbientKind(kind[i])) {
                    active[i] = false
                    totalActive = (totalActive - 1).coerceAtLeast(0)
                    excess--
                    activeHd--
                }
            }
        }

        val tickMs = when {
            maxHdParticles > 96 -> HD_AMBIENT_TICK_MAX_MS
            maxHdParticles > 48 -> HD_AMBIENT_TICK_ULTRA_MS
            else -> HD_AMBIENT_TICK_BALANCED_MS
        }
        hdAmbientAccumMs += dtMs
        if (hdAmbientAccumMs < tickMs) return
        hdAmbientAccumMs -= tickMs
        if (hdAmbientAccumMs > tickMs) {
            hdAmbientAccumMs = 0f
        }

        val spawnBatch = when {
            maxHdParticles > 96 -> 3
            maxHdParticles > 48 -> 2
            else -> 1
        }
        var spawned = 0
        while (spawned < spawnBatch && activeHd < maxHdParticles) {
            val startX = cameraOriginX + nextUnitFloat() * visibleWorldW
            when (currentZone) {
                WorldZone.HELL -> {
                    // Debu cahaya bintang keemasan & kunang-kunang biru langit lembut di Stringstar Fields.
                    val startY = cameraOriginY + visibleWorldH * (0.20f + nextUnitFloat() * 0.72f)
                    val starlightColor = when (nextPositiveInt() % 4) {
                        0 -> 0xFFFFE58F.toInt()
                        1 -> 0xFF9ADBF8.toInt()
                        2 -> 0xFFC8EFFF.toInt()
                        else -> 0xFFFFA872.toInt()
                    }
                    spawn(
                        particleKind = KIND_HD_HELL_EMBER,
                        startX = startX,
                        startY = startY,
                        velocityX = nextSignedFloat() * 5f,
                        velocityY = -5f - nextUnitFloat() * 7f,
                        lifetimeMs = 2_000f + nextUnitFloat() * 1_600f,
                        pixelSize = if (nextPositiveInt() % 3 == 0) 2f else 1f,
                        argb = starlightColor
                    )
                }
                WorldZone.HEAVEN -> {
                    val startY = cameraOriginY + nextUnitFloat() * visibleWorldH * 0.85f
                    val dustColor = when (nextPositiveInt() % 3) {
                        0 -> 0xFFFFF8D6.toInt()
                        1 -> 0xFFFFE28A.toInt()
                        else -> 0xFFB8F4FF.toInt()
                    }
                    spawn(
                        particleKind = KIND_HD_HEAVEN_DUST,
                        startX = startX,
                        startY = startY,
                        velocityX = nextSignedFloat() * 4f,
                        velocityY = -4f - nextUnitFloat() * 6f,
                        lifetimeMs = 2_200f + nextUnitFloat() * 1_800f,
                        pixelSize = if (nextPositiveInt() % 4 == 0) 2f else 1f,
                        argb = dustColor
                    )
                }
                WorldZone.EARTH -> {
                    val startY = cameraOriginY + visibleWorldH * (0.28f + nextUnitFloat() * 0.62f)
                    val fireflyColor = if (isNightOrDusk) {
                        when (nextPositiveInt() % 3) {
                            0 -> 0xFFD9FF6E.toInt()
                            1 -> 0xFFFFE57A.toInt()
                            else -> 0xFF8CFF9E.toInt()
                        }
                    } else {
                        when (nextPositiveInt() % 2) {
                            0 -> 0xFFFFF4C8.toInt()
                            else -> 0xFFE5FFBF.toInt()
                        }
                    }
                    spawn(
                        particleKind = KIND_HD_EARTH_FIREFLY,
                        startX = startX,
                        startY = startY,
                        velocityX = nextSignedFloat() * 5f,
                        velocityY = -3f + nextSignedFloat() * 5f,
                        lifetimeMs = 2_000f + nextUnitFloat() * 1_800f,
                        pixelSize = if (isNightOrDusk && nextPositiveInt() % 2 == 0) 2f else 1f,
                        argb = fireflyColor
                    )
                }
            }
            activeHd++
            spawned++
        }
    }

    /** Memancarkan percikan air genangan hujan saat pemain/NPC melangkah atau mendarat di genangan (`EXTREME`/`MAX`). */
    fun emitPuddleSplash(
        originX: Float,
        originY: Float,
        moveVx: Float,
        intensity: Float = 0.65f
    ) {
        val clamped = intensity.coerceIn(0.25f, 1f)
        val count = (4 + (clamped * 6f).roundToInt()).coerceIn(4, 10)
        val kickDir = when {
            moveVx > 16f -> -1f
            moveVx < -16f -> 1f
            else -> 0f
        }
        for (i in 0 until count) {
            val spread = if (kickDir != 0f) {
                kickDir * (14f + nextUnitFloat() * 34f * clamped) + nextSignedFloat() * 14f
            } else {
                nextSignedFloat() * (22f + clamped * 28f)
            }
            val color = when (i % 3) {
                0 -> 0xFFE6FAFF.toInt()
                1 -> 0xFF9AD6FF.toInt()
                else -> 0xFFC4EAFF.toInt()
            }
            spawn(
                particleKind = KIND_COIN_GEAR,
                startX = originX + nextSignedFloat() * 6f,
                startY = originY - 1f,
                velocityX = spread,
                velocityY = -(24f + nextUnitFloat() * 38f * clamped),
                lifetimeMs = 200f + nextUnitFloat() * 180f,
                pixelSize = if (i % 3 == 0) 2f else 1.5f,
                argb = color
            )
        }
    }

    /** Memancarkan kepulan bubuk salju halus saat sepatu/cakar menginjak & menggeser tumpukan salju. */
    fun emitSnowStepPuff(
        originX: Float,
        originY: Float,
        moveVx: Float,
        intensity: Float = 0.6f
    ) {
        val clamped = intensity.coerceIn(0.2f, 1f)
        val count = (3 + (clamped * 4f).roundToInt()).coerceIn(3, 7)
        val backDir = when {
            moveVx > 16f -> -1f
            moveVx < -16f -> 1f
            else -> 0f
        }
        for (i in 0 until count) {
            val vxOut = if (backDir != 0f) {
                backDir * (10f + nextUnitFloat() * 22f * clamped) + nextSignedFloat() * 8f
            } else {
                nextSignedFloat() * (14f + clamped * 16f)
            }
            val color = when (i % 3) {
                0 -> 0xFFFFFFFF.toInt()
                1 -> 0xFFDFF4FF.toInt()
                else -> 0xFFB8E0FA.toInt()
            }
            spawn(
                particleKind = KIND_DUST,
                startX = originX + nextSignedFloat() * 5f,
                startY = originY - 2f,
                velocityX = vxOut,
                velocityY = -(10f + nextUnitFloat() * 18f * clamped),
                lifetimeMs = 220f + nextUnitFloat() * 160f,
                pixelSize = if (i % 2 == 0) 2f else 1.5f,
                argb = color
            )
        }
    }

    /** Memancarkan ledakan kawah bubuk salju saat mendarat dari lompatan ke atas tumpukan salju. */
    fun emitSnowLandBurst(originX: Float, originY: Float, impactSpeed: Float) {
        val norm = (impactSpeed / 360f).coerceIn(0.35f, 1f)
        val count = (7 + (norm * 6f).roundToInt()).coerceIn(7, 13)
        for (i in 0 until count) {
            val side = if (i % 2 == 0) -1f else 1f
            val color = when (i % 3) {
                0 -> 0xFFFFFFFF.toInt()
                1 -> 0xFFE6F6FF.toInt()
                else -> 0xFFADD8FA.toInt()
            }
            spawn(
                particleKind = KIND_COIN_GEAR,
                startX = originX + side * (2f + nextUnitFloat() * 8f),
                startY = originY - 2f,
                velocityX = side * (16f + nextUnitFloat() * 38f * norm),
                velocityY = -(18f + nextUnitFloat() * 34f * norm),
                lifetimeMs = 260f + nextUnitFloat() * 220f,
                pixelSize = if (i % 2 == 0) 2f else 1.5f,
                argb = color
            )
        }
    }

    /** Memancarkan kepulan salju & kilau perayaan saat NPC membangun atau menyenggol Snowman. */
    fun emitSnowmanBuildPuff(originX: Float, originY: Float, celebration: Boolean) {
        val count = if (celebration) 12 else 5
        for (i in 0 until count) {
            val isSparkle = celebration && i % 3 == 0
            val color = when {
                isSparkle -> 0xFFFFF394.toInt()
                i % 2 == 0 -> 0xFFFFFFFF.toInt()
                else -> 0xFFCBEBFF.toInt()
            }
            spawn(
                particleKind = if (isSparkle) KIND_EXCALIBUR_SPARKLE else KIND_DUST,
                startX = originX + nextSignedFloat() * (if (celebration) 14f else 8f),
                startY = originY + nextSignedFloat() * 6f,
                velocityX = nextSignedFloat() * (if (celebration) 36f else 18f),
                velocityY = -(14f + nextUnitFloat() * (if (celebration) 34f else 18f)),
                lifetimeMs = if (celebration) 420f + nextUnitFloat() * 260f else 240f + nextUnitFloat() * 140f,
                pixelSize = if (isSparkle || i % 2 == 0) 2f else 1.5f,
                argb = color
            )
        }
    }

    /** Menggambar seluruh partikel aktif dengan pembulatan piksel integer dan nol alokasi objek. */
    fun draw(
        drawScope: DrawScope,
        cameraOriginX: Float,
        cameraOriginY: Float,
        worldScale: Float,
        reduceFlashing: Boolean
    ) {
        val alphaFloor = if (reduceFlashing) 0.58f else 0.92f
        for (i in 0 until capacity) {
            if (!active[i]) continue
            val lifeProgress = (ageMs[i] / ttlMs[i]).coerceIn(0f, 1f)
            val fadeAlpha = ((1f - lifeProgress) * alphaFloor).coerceIn(0f, 1f)
            if (fadeAlpha <= 0.02f) continue

            val sx = ((x[i] - cameraOriginX) * worldScale).roundToInt().toFloat()
            val sy = ((y[i] - cameraOriginY) * worldScale).roundToInt().toFloat()
            val pixelSide = maxOf(1, (sizePx[i] * worldScale).roundToInt()).toFloat()
            val color = Color(colorArgb[i])

            if (kind[i] == KIND_EXCALIBUR_SPARKLE || kind[i] == KIND_DOOR_POOF) {
                val arm = pixelSide * 2f
                drawScope.drawRect(
                    color = color,
                    topLeft = Offset(sx - arm * 0.5f, sy),
                    size = Size(arm + pixelSide, pixelSide),
                    alpha = fadeAlpha
                )
                drawScope.drawRect(
                    color = color,
                    topLeft = Offset(sx, sy - arm * 0.5f),
                    size = Size(pixelSide, arm + pixelSide),
                    alpha = fadeAlpha
                )
            } else if (isHdAmbientKind(kind[i])) {
                val envelope = (sin(lifeProgress * kotlin.math.PI)).toFloat().coerceIn(0f, 1f)
                val pulse = if (reduceFlashing) {
                    0.82f
                } else {
                    0.58f + 0.42f * (sin((ageMs[i] * 0.0085f + i * 1.3f).toDouble()).toFloat() * 0.5f + 0.5f)
                }
                val hdAlpha = (envelope * pulse * alphaFloor).coerceIn(0f, 1f)
                if (hdAlpha > 0.02f) {
                    val haloSize = pixelSide * 2.4f
                    val haloOffset = (haloSize - pixelSide) * 0.5f
                    drawScope.drawRect(
                        color = color,
                        topLeft = Offset(sx - haloOffset, sy - haloOffset),
                        size = Size(haloSize, haloSize),
                        alpha = (hdAlpha * 0.30f).coerceIn(0f, 1f)
                    )
                    drawScope.drawRect(
                        color = color,
                        topLeft = Offset(sx, sy),
                        size = Size(pixelSide, pixelSide),
                        alpha = hdAlpha
                    )
                }
            } else {
                drawScope.drawRect(
                    color = color,
                    topLeft = Offset(sx, sy),
                    size = Size(pixelSide, pixelSide),
                    alpha = fadeAlpha
                )
            }
        }
    }

    private fun nextPositiveInt(): Int {
        var s = rngState
        s = s xor (s shl 13)
        s = s xor (s ushr 17)
        s = s xor (s shl 5)
        rngState = s
        return s and 0x7FFFFFFF
    }

    private fun nextUnitFloat(): Float = (nextPositiveInt() % 10_000) / 10_000f

    private fun nextSignedFloat(): Float = (nextUnitFloat() * 2f) - 1f

    companion object {
        const val MAX_PARTICLES = 160
        const val HD_WORLD_CAPACITY = 280
        const val KIND_TORCH_FLAME = 0
        const val KIND_EMBER = 1
        const val KIND_EXCALIBUR_SPARKLE = 2
        const val KIND_FEATHER = 3
        const val KIND_ZZ_SMOKE = 4
        const val KIND_COIN_GEAR = 5
        const val KIND_DUST = 6
        const val KIND_LAVA_SPARK = 7
        const val KIND_DOOR_POOF = 8
        const val KIND_HD_HELL_EMBER = 9
        const val KIND_HD_HEAVEN_DUST = 10
        const val KIND_HD_EARTH_FIREFLY = 11
        const val BOT_AMBIENT_TICK_MS = 65f

        private const val AMBIENT_TICK_MS = 65f
        private const val HD_AMBIENT_TICK_BALANCED_MS = 95f
        private const val HD_AMBIENT_TICK_ULTRA_MS = 55f
        private const val HD_AMBIENT_TICK_MAX_MS = 42f

        fun isHdAmbientKind(particleKind: Int): Boolean =
            particleKind == KIND_HD_HELL_EMBER ||
                particleKind == KIND_HD_HEAVEN_DUST ||
                particleKind == KIND_HD_EARTH_FIREFLY
    }
}
