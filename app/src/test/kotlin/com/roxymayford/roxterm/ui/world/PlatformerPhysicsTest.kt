package com.roxymayford.roxterm.ui.world

import com.roxymayford.roxterm.ui.world.input.InputState
import com.roxymayford.roxterm.ui.world.physics.PlatformerPhysics
import com.roxymayford.roxterm.ui.world.physics.PlatformerTuning
import com.roxymayford.roxterm.ui.world.physics.PlayerBody
import com.roxymayford.roxterm.ui.world.tile.TileMap
import com.roxymayford.roxterm.ui.world.tile.TileMapBuilder
import com.roxymayford.roxterm.ui.world.tile.TileType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Unit test JUnit 5 untuk mesin fisika platformer [PlatformerPhysics] (murni JVM):
 * verifikasi puncak lompatan `~2.8` ubin, coyote time 6 tick, jump buffer 7 tick,
 * pemotongan lompatan variabel, platform satu arah, koreksi sudut langit-langit, dan bebas *tunnelling*.
 */
class PlatformerPhysicsTest {

    @Test
    fun `full jump matches jump_tuner baseline apex of 2_8 tiles`() {
        val map = flatArenaMap(width = 20, height = 16, floorRow = 12)
        val tuning = PlatformerTuning(apexHangGravityMult = 1.0f)
        val startY = 12f * 32f
        val body = PlayerBody(posX = 160f, posY = startY, grounded = true)

        // Stabilkan di lantai 1 tick, lalu lompat penuh.
        PlatformerPhysics.step(body, InputState.IDLE, map, tuning)
        assertTrue(body.grounded)

        var apexPx = 0f
        var apexTick = 0
        for (tick in 1..120) {
            val input = InputState(jumpPressed = (tick == 1), jumpHeld = true)
            PlatformerPhysics.step(body, input, map, tuning)
            val rise = startY - body.posY
            if (rise > apexPx) {
                apexPx = rise
                apexTick = tick
            }
            if (tick > 2 && body.grounded) break
        }

        // jump_tuner.py target: 2.80 ubin (89.6 px) pada 0.35s (21 tick).
        assertEquals(89.6f, apexPx, 0.5f)
        assertEquals(2.8f, apexPx / 32f, 0.02f)
        assertEquals(21, apexTick)
    }

    @Test
    fun `coyote time allows jump at 6 ticks after leaving ledge and rejects at 7 ticks`() {
        val builder = TileMapBuilder(width = 24, height = 16)
        builder.fillRect(0, 12, 5, 12, TileType.OBSIDIAN_TOP)
        builder.fillRect(0, 15, 23, 15, TileType.BEDROCK)
        val map = builder.build()
        val tuning = PlatformerTuning(coyoteTicks = 6, maxAirJumps = 0)

        // Kasus 1: berjalan jatuh dari tepi blok (kolom 5 berakhir di x = 192) dan lompat tepat pada tick ke-6.
        val passBody = walkOffLedge(map, tuning, airborneTicksBeforeJump = 6)
        assertTrue(passBody.justJumped, "Lompatan pada tick coyote ke-6 harus berhasil")
        assertTrue(passBody.vy < 0f)

        // Kasus 2: menunggu hingga tick ke-7 di udara harus gagal lompat.
        val failBody = walkOffLedge(map, tuning, airborneTicksBeforeJump = 7)
        assertFalse(failBody.justJumped, "Lompatan pada tick coyote ke-7 harus gagal")
        assertTrue(failBody.vy > 0f)
    }

    @Test
    fun `jump buffer fires on landing within 7 ticks and expires at 8 ticks`() {
        val map = flatArenaMap(width = 20, height = 18, floorRow = 14)
        val tuning = PlatformerTuning(jumpBufferTicks = 7, maxAirJumps = 0)
        val floorY = 14f * 32f

        // Ukur jumlah tick jatuh dari ketinggian tertentu dengan simulasi deterministik.
        val probe = PlayerBody(posX = 160f, posY = floorY - 120f, grounded = false)
        var ticksToLand = 0
        while (!probe.grounded && ticksToLand < 100) {
            ticksToLand++
            PlatformerPhysics.step(probe, InputState.IDLE, map, tuning)
        }
        assertTrue(ticksToLand > 10)

        // Tekan lompat tepat 7 tick sebelum mendarat -> harus otomatis melompat saat menyentuh lantai.
        val bodyPass = PlayerBody(posX = 160f, posY = floorY - 120f, grounded = false)
        val pressTickPass = ticksToLand - 7
        var jumpedOnLanding = false
        for (t in 1..ticksToLand + 2) {
            val pressed = (t == pressTickPass)
            PlatformerPhysics.step(bodyPass, InputState(jumpPressed = pressed, jumpHeld = pressed), map, tuning)
            if (bodyPass.justJumped) {
                jumpedOnLanding = true
                break
            }
        }
        assertTrue(jumpedOnLanding, "Jump buffer 7 tick sebelum mendarat harus memicu lompatan")

        // Tekan lompat 8 tick sebelum mendarat -> buffer kedaluwarsa, tidak melompat saat mendarat.
        val bodyFail = PlayerBody(posX = 160f, posY = floorY - 120f, grounded = false)
        val pressTickFail = ticksToLand - 8
        var jumpedExpired = false
        for (t in 1..ticksToLand + 2) {
            val pressed = (t == pressTickFail)
            PlatformerPhysics.step(bodyFail, InputState(jumpPressed = pressed, jumpHeld = pressed), map, tuning)
            if (bodyFail.justJumped) {
                jumpedExpired = true
                break
            }
        }
        assertFalse(jumpedExpired, "Jump buffer 8 tick sebelum mendarat harus kedaluwarsa")
        assertTrue(bodyFail.grounded)
    }

    @Test
    fun `variable jump cut produces much lower hop than held jump`() {
        val map = flatArenaMap(width = 20, height = 16, floorRow = 12)
        val tuning = PlatformerTuning()
        val startY = 12f * 32f

        val tapBody = PlayerBody(posX = 160f, posY = startY, grounded = true)
        var tapApex = 0f
        for (t in 1..80) {
            val input = InputState(jumpPressed = (t == 1), jumpHeld = (t == 1))
            PlatformerPhysics.step(tapBody, input, map, tuning)
            tapApex = maxOf(tapApex, startY - tapBody.posY)
            if (t > 2 && tapBody.grounded) break
        }

        val fullBody = PlayerBody(posX = 160f, posY = startY, grounded = true)
        var fullApex = 0f
        for (t in 1..120) {
            val input = InputState(jumpPressed = (t == 1), jumpHeld = true)
            PlatformerPhysics.step(fullBody, input, map, tuning)
            fullApex = maxOf(fullApex, startY - fullBody.posY)
            if (t > 2 && fullBody.grounded) break
        }

        assertTrue(tapApex < fullApex * 0.45f, "Tap hop ($tapApex) harus jauh lebih rendah dari full jump ($fullApex)")
        assertTrue(tapApex in 20f..48f)
        assertTrue(fullApex >= 88f)
    }

    @Test
    fun `one-way platform lets player jump up through bottom, land on top, and drop through with down`() {
        val builder = TileMapBuilder(width = 20, height = 16)
        builder.fillRect(0, 14, 19, 14, TileType.OBSIDIAN_TOP)
        builder.fillRect(4, 12, 10, 12, TileType.ONE_WAY_PLATFORM)
        val map = builder.build()
        val tuning = PlatformerTuning()

        val floorY = 14f * 32f
        val platformTopY = 12f * 32f
        val body = PlayerBody(posX = 7f * 32f, posY = floorY, grounded = true)

        // Lompat dari bawah menembus platform satu arah di baris 12 lalu mendarat di atasnya.
        var passedAbovePlatform = false
        for (t in 1..90) {
            PlatformerPhysics.step(body, InputState(jumpPressed = (t == 1), jumpHeld = true), map, tuning)
            if (body.posY < platformTopY) {
                passedAbovePlatform = true
            }
            if (passedAbovePlatform && body.grounded) {
                break
            }
        }
        assertTrue(passedAbovePlatform)
        assertTrue(body.grounded)
        assertEquals(platformTopY, body.posY, 0.01f)

        // Menahan tombol turun (down) di atas platform satu arah menjatuhkan pemain ke lantai utama.
        PlatformerPhysics.step(body, InputState(down = true), map, tuning)
        assertFalse(body.grounded)
        for (t in 1..60) {
            PlatformerPhysics.step(body, InputState.IDLE, map, tuning)
            if (body.grounded) break
        }
        assertTrue(body.grounded)
        assertEquals(floorY, body.posY, 0.01f)
    }

    @Test
    fun `ceiling corner correction nudges player past small ledge corner without killing upward momentum`() {
        val builder = TileMapBuilder(width = 20, height = 16)
        builder.fillRect(0, 12, 19, 12, TileType.OBSIDIAN_TOP)
        // Blok langit-langit berakhir di kolom 5 (x = 192). Pemain berpusat di x = 198 memiliki sisi kiri x = 188 (overlap 4 px <= 8 px).
        builder.fillRect(0, 10, 5, 10, TileType.OBSIDIAN_BRICK)
        val map = builder.build()
        val tuning = PlatformerTuning(cornerCorrectionPx = 8f)

        val body = PlayerBody(posX = 198f, posY = 12f * 32f, grounded = true)
        PlatformerPhysics.step(body, InputState(jumpPressed = true, jumpHeld = true), map, tuning)
        for (t in 1..15) {
            PlatformerPhysics.step(body, InputState(jumpHeld = true), map, tuning)
        }

        // Pemain harus terdorong keluar ke kanan (posX >= 192 + 10 = 202) dan terus naik melewati baris 10!
        assertTrue(body.posX >= 202f, "Corner correction harus menggeser posX (${body.posX}) keluar dari sudut")
        assertTrue(body.posY - tuning.bodyHeight < 10f * 32f, "Pemain harus terus naik menembus celah sudut")
    }

    @Test
    fun `large dt does not tunnel through thin floor or solid walls`() {
        val builder = TileMapBuilder(width = 20, height = 16)
        builder.fillRect(0, 10, 19, 10, TileType.OBSIDIAN_TOP)
        builder.fillRect(12, 0, 12, 9, TileType.OBSIDIAN_BRICK)
        val map = builder.build()
        val tuning = PlatformerTuning()

        // Jatuh cepat dengan dt besar 0.25s (step > 1 tile) tidak boleh menembus lantai baris 10.
        val falling = PlayerBody(posX = 160f, posY = 10f * 32f - 20f, vy = 480f, grounded = false)
        PlatformerPhysics.step(falling, InputState.IDLE, map, tuning, dt = 0.25f)
        assertTrue(falling.grounded)
        assertEquals(10f * 32f, falling.posY, 0.01f)

        // Lari kanan menabrak dinding di kolom 12 (x = 384) dengan dt besar tidak boleh menembus dinding.
        val runner = PlayerBody(posX = 360f, posY = 10f * 32f, vx = 600f, grounded = true)
        PlatformerPhysics.step(runner, InputState(right = true), map, tuning, dt = 0.25f)
        assertEquals(12f * 32f - tuning.bodyWidth * 0.5f, runner.posX, 0.01f)
        assertEquals(0f, runner.vx, 0.001f)
    }

    @Test
    fun `double jump gives one mid-air boost after coyote expires and resets upon landing`() {
        val map = flatArenaMap(width = 20, height = 20, floorRow = 16)
        val tuning = PlatformerTuning(maxAirJumps = 1, doubleJumpVelocity = -480f)
        val floorY = 16f * 32f
        val body = PlayerBody(posX = 160f, posY = floorY, grounded = true)

        // Stabilkan lalu lompat pertama; menahan tombol jump melewati coyote tidak boleh membakar double jump.
        PlatformerPhysics.step(body, InputState.IDLE, map, tuning)
        PlatformerPhysics.step(body, InputState(jumpPressed = true, jumpHeld = true), map, tuning)
        assertTrue(body.justJumped)
        assertFalse(body.justDoubleJumped)
        assertEquals(1, body.airJumpsRemaining)

        repeat(10) {
            PlatformerPhysics.step(body, InputState(jumpPressed = false, jumpHeld = true), map, tuning)
            assertFalse(body.justDoubleJumped)
        }
        assertEquals(1, body.airJumpsRemaining)

        // Lepas tombol jump 1 tick lalu tekan lagi di udara -> memicu tepat satu kali double jump.
        PlatformerPhysics.step(body, InputState(jumpPressed = false, jumpHeld = false), map, tuning)
        PlatformerPhysics.step(body, InputState(jumpPressed = true, jumpHeld = true), map, tuning)
        assertTrue(body.justDoubleJumped)
        assertFalse(body.justJumped)
        assertEquals(0, body.airJumpsRemaining)
        assertEquals(tuning.doubleJumpVelocity + tuning.riseGravity * tuning.fixedDt, body.vy, 1f)

        // Tekanan ketiga di udara harus ditolak selama kuota habis.
        PlatformerPhysics.step(body, InputState(jumpPressed = false, jumpHeld = false), map, tuning)
        PlatformerPhysics.step(body, InputState(jumpPressed = true, jumpHeld = true), map, tuning)
        assertFalse(body.justDoubleJumped)

        // Simulasikan sampai mendarat; kuota double jump wajib pulih kembali ke 1.
        for (t in 1..120) {
            PlatformerPhysics.step(body, InputState.IDLE, map, tuning)
            if (body.grounded) break
        }
        assertTrue(body.grounded)
        assertEquals(1, body.airJumpsRemaining)
    }

    @Test
    fun `liquid lake allows swimming while frozen winter lake becomes solid walkable ice and lifts submerged player`() {
        val builder = TileMapBuilder(width = 24, height = 18)
        builder.fillRect(0, 14, 23, 14, TileType.GRASS_TOP)
        builder.fillRect(0, 15, 23, 15, TileType.DIRT)
        builder.fillRect(0, 16, 23, 17, TileType.BEDROCK)
        // Buat cekungan danau di kolom 8..14 baris 14..15.
        builder.fillRect(8, 14, 14, 14, TileType.WATER)
        builder.fillRect(8, 15, 14, 15, TileType.WATER_DEEP)
        val map = builder.build()
        val tuning = PlatformerTuning()
        val surfaceY = 14f * 32f

        // 1. Danau cair (isWaterFrozen = false): pemain tenggelam lembut ke dalam air & bisa berenang naik.
        val swimmer = PlayerBody(posX = 11f * 32f + 16f, posY = surfaceY, grounded = false)
        var enteredWater = false
        repeat(25) {
            PlatformerPhysics.step(swimmer, InputState.IDLE, map, tuning, isWaterFrozen = false)
            if (swimmer.justEnteredWater) enteredWater = true
        }
        assertTrue(enteredWater, "Pemain harus terdeteksi memasuki air danau")
        assertTrue(swimmer.inWater)
        assertTrue(swimmer.posY > surfaceY + 8f, "Pemain harus masuk ke dalam danau cair")
        assertTrue(swimmer.posY <= 16f * 32f, "Dasar bedrock harus menahan pemain di bawah danau")

        // 2. Transisi mendadak ke musim Salju (isWaterFrozen = true) saat terendam -> otomatis terangkat ke permukaan es!
        PlatformerPhysics.step(swimmer, InputState.IDLE, map, tuning, isWaterFrozen = true)
        assertFalse(swimmer.inWater, "Saat membeku, pemain tidak boleh terjebak di dalam es")
        assertTrue(swimmer.grounded)
        assertTrue(swimmer.onIce, "Pemain harus berdiri di atas permukaan es danau beku")
        assertEquals(surfaceY, swimmer.posY, 0.5f)

        // 3. Berjalan melintasi danau beku tetap menapak solid di surfaceY tanpa jatuh ke dalam air.
        val skater = PlayerBody(posX = 7f * 32f, posY = surfaceY, grounded = true)
        repeat(70) {
            PlatformerPhysics.step(skater, InputState(right = true), map, tuning, isWaterFrozen = true)
            assertEquals(surfaceY, skater.posY, 0.5f)
        }
        assertTrue(skater.posX > 10f * 32f)
        assertTrue(skater.onIce)
    }

    private fun walkOffLedge(
        map: TileMap,
        tuning: PlatformerTuning,
        airborneTicksBeforeJump: Int
    ): PlayerBody {
        // Blok berakhir di x = 192. Dengan posX = 198.0, halfW = 10 -> masih menapak 4.0 px (> 2.53 px/tick).
        val body = PlayerBody(posX = 198.0f, posY = 12f * 32f, vx = tuning.runSpeed, grounded = true)
        PlatformerPhysics.step(body, InputState(right = true), map, tuning)
        assertTrue(body.grounded)

        // Berjalan keluar dari tepi hingga tidak lagi menapak.
        var safety = 0
        while (body.grounded && safety < 20) {
            safety++
            PlatformerPhysics.step(body, InputState(right = true), map, tuning)
        }
        assertFalse(body.grounded)

        // Saat langkah keluar dari tepi selesai, `lastGroundTick` bertanda awal tick tsb (`tick - lastGroundTick == 0`).
        // Tambah `airborneTicksBeforeJump - 1` tick udara lalu lompat -> menghasilkan tepat `airborneTicksBeforeJump`.
        val remainingAirTicks = airborneTicksBeforeJump
        for (i in 1 until remainingAirTicks) {
            PlatformerPhysics.step(body, InputState.IDLE, map, tuning)
            assertFalse(body.justJumped)
        }
        PlatformerPhysics.step(body, InputState(jumpPressed = true, jumpHeld = true), map, tuning)
        return body
    }

    private fun flatArenaMap(width: Int, height: Int, floorRow: Int): TileMap {
        val builder = TileMapBuilder(width = width, height = height)
        builder.fillRect(0, floorRow, width - 1, floorRow, TileType.OBSIDIAN_TOP)
        builder.fillRect(0, floorRow + 1, width - 1, height - 1, TileType.BEDROCK)
        return builder.build()
    }
}
