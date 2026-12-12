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

    /** Jumlah partikel yang sedang aktif pada frame saat ini (selalu `0..capacity`). */
    fun activeCount(): Int = totalActive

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
        lavaRow: Int = RealmLayout.GROUND_SURFACE_ROW
    ) {
        ambientAccumMs += dtMs
        if (ambientAccumMs < AMBIENT_TICK_MS) return
        ambientAccumMs -= AMBIENT_TICK_MS
        if (ambientAccumMs > AMBIENT_TICK_MS) {
            ambientAccumMs = 0f
        }

        if (torches.isNotEmpty()) {
            val torch = torches[nextPositiveInt() % torches.size]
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

        // Percikan panas dari kolam lava di perbatasan Neraka.
        if (lavaWidthTiles > 0 && nextPositiveInt() % 2 == 0) {
            val lavaCenterMinX = lavaStartTileX * RealmLayout.TILE_SIZE.toFloat()
            val lavaWidthPx = lavaWidthTiles * RealmLayout.TILE_SIZE.toFloat()
            val lavaTopY = lavaRow * RealmLayout.TILE_SIZE.toFloat() + 6f
            spawn(
                particleKind = KIND_LAVA_SPARK,
                startX = lavaCenterMinX + nextUnitFloat() * lavaWidthPx,
                startY = lavaTopY,
                velocityX = nextSignedFloat() * 5f,
                velocityY = -16f - nextUnitFloat() * 18f,
                lifetimeMs = 520f + nextUnitFloat() * 340f,
                pixelSize = if (nextPositiveInt() % 3 == 0) 2f else 1f,
                argb = if (nextPositiveInt() % 2 == 0) 0xFFFFC82E.toInt() else 0xFFFF6A1A.toInt()
            )
        }

        // Kilau Excalibur & bulu jatuh dari Devil pemain.
        if (nextPositiveInt() % 4 == 0) {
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
        const val KIND_TORCH_FLAME = 0
        const val KIND_EMBER = 1
        const val KIND_EXCALIBUR_SPARKLE = 2
        const val KIND_FEATHER = 3
        const val KIND_ZZ_SMOKE = 4
        const val KIND_COIN_GEAR = 5
        const val KIND_DUST = 6
        const val KIND_LAVA_SPARK = 7
        const val KIND_DOOR_POOF = 8
        const val BOT_AMBIENT_TICK_MS = 65f

        private const val AMBIENT_TICK_MS = 65f
    }
}
