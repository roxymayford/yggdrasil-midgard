package com.roxymayford.roxterm.ui.world

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.BaitShopSchedule
import com.roxymayford.roxterm.domain.model.ButlerMood
import com.roxymayford.roxterm.domain.model.ButlerSummary
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.FishRarity
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingBaitType
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.RoxBgVoid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.world.camera.CameraController
import com.roxymayford.roxterm.ui.world.camera.WorldZoomMath
import com.roxymayford.roxterm.ui.world.hell.HellBattleHudSnapshot
import com.roxymayford.roxterm.ui.world.hell.HellBattlegroundController
import com.roxymayford.roxterm.ui.world.hell.HellBattlegroundHudOverlay
import com.roxymayford.roxterm.ui.world.hell.HellBattlegroundRenderer
import com.roxymayford.roxterm.ui.world.hell.HellHeroForm
import com.roxymayford.roxterm.ui.world.hell.HellOverworldStatusOverlay
import com.roxymayford.roxterm.ui.world.hell.HellStepEvents
import com.roxymayford.roxterm.ui.world.hell.HellSwitchModeTransitionOverlay
import com.roxymayford.roxterm.ui.world.hud.AgentRosterDialog
import com.roxymayford.roxterm.ui.world.hud.BaitShopDialog
import com.roxymayford.roxterm.ui.world.hud.BotInteractModalDialog
import com.roxymayford.roxterm.ui.world.hud.CreateAgentSessionDialog
import com.roxymayford.roxterm.ui.world.hud.DrivePixelIcon
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaBannerStrip
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaCollapsedHeaderBar
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaHeaderPopupMenu
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaInventoryBar
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaTopHudBar
import com.roxymayford.roxterm.ui.world.hud.InventoryBarMode
import com.roxymayford.roxterm.ui.world.hud.QuickReplyOverlayBar
import com.roxymayford.roxterm.ui.world.hud.RealmZoneTransitionBanner
import com.roxymayford.roxterm.ui.world.hud.RodRackDialog
import com.roxymayford.roxterm.ui.world.hud.WorldHostKeyDialogs
import com.roxymayford.roxterm.ui.world.hud.rememberDriveUiIconAtlas
import com.roxymayford.roxterm.ui.world.input.GameAction
import com.roxymayford.roxterm.ui.world.input.GrowtopiaControlsOverlay
import com.roxymayford.roxterm.ui.world.input.PlatformerInputController
import com.roxymayford.roxterm.ui.world.physics.PlatformerPhysics
import com.roxymayford.roxterm.ui.world.physics.PlatformerTuning
import com.roxymayford.roxterm.ui.world.physics.PlayerBody
import com.roxymayford.roxterm.ui.world.physics.SnowPhysicsController
import com.roxymayford.roxterm.ui.world.render.BakedTileMap
import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.render.CharacterRenderer
import com.roxymayford.roxterm.ui.world.render.ParallaxBackgroundRenderer
import com.roxymayford.roxterm.ui.world.render.SpriteAtlasLoader
import com.roxymayford.roxterm.ui.world.render.StringstarBiomeRenderer
import com.roxymayford.roxterm.ui.world.render.TileMapRenderer
import com.roxymayford.roxterm.ui.world.render.WorldSpriteBundle
import com.roxymayford.roxterm.ui.world.render.hd.BotStatusFxMath
import com.roxymayford.roxterm.ui.world.render.hd.HdShaderPipeline
import com.roxymayford.roxterm.ui.world.render.hd.KrakenBossRenderer
import com.roxymayford.roxterm.ui.world.render.hd.LakeWaterRenderer
import com.roxymayford.roxterm.ui.world.render.hd.MaxFpsWatchdog
import com.roxymayford.roxterm.ui.world.render.hd.RainPuddlePhysicsController
import com.roxymayford.roxterm.ui.world.render.hd.SnowSurfaceRenderer
import com.roxymayford.roxterm.ui.world.render.hd.SnowmanRenderer
import com.roxymayford.roxterm.ui.world.render.hd.WorldSeasonController
import com.roxymayford.roxterm.ui.world.render.hd.WorldSeasonRenderer
import com.roxymayford.roxterm.ui.world.render.hd.WorldWeatherController
import com.roxymayford.roxterm.ui.world.tile.BoothSlot
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val WORLD_SCREEN_TAG = "WorldScreen"
private const val IDLE_THROTTLE_AFTER_MS = 120_000L

/**
 * Penerima event audio frame-by-frame dari loop fisika [WorldSimulationState] tanpa alokasi objek.
 */
interface WorldSfxSink {
    fun onJump()

    fun onDoubleJump() = onJump()

    fun onLand(impactSpeed: Float)

    fun onFootstep()

    fun onBossEmerge(isSaga: Boolean = false) = Unit

    fun onBossBite() = Unit

    fun onBossSplash() = Unit

    fun onBossSurge() = Unit

    fun onBossCatch(isSaga: Boolean = false) = Unit

    fun onGodRodCast() = Unit

    fun onBossBattleMusicChanged(active: Boolean) = Unit

    fun onTickBossMusicDucking() = Unit

    fun onHellAttack(isShadow: Boolean) = Unit

    fun onHellCritHit() = Unit

    fun onHellDash() = Unit

    fun onHellSkill(isShadow: Boolean) = Unit

    fun onHellMagicSpell() = Unit

    fun onHellUlt() = Unit

    fun onHellMorph() = Unit

    fun onHellBossSlam() = Unit

    fun onHellHeroHurt() = Unit

    fun onHellBuff() = Unit

    fun onHellDebuff() = Unit

    fun onHellEnergySurge() = Unit

    companion object {
        val None: WorldSfxSink = object : WorldSfxSink {
            override fun onJump() = Unit

            override fun onLand(impactSpeed: Float) = Unit

            override fun onFootstep() = Unit
        }
    }
}

/**
 * Penampung state simulasi platformer 60 Hz di luar pohon state Compose untuk menjaga nol rekomposisi
 * pada loop `withFrameNanos` dan fase `Canvas` `onDraw`.
 */
@Stable
class WorldSimulationState {
    val playerBody = PlayerBody(
        posX = RealmLayout.DEFAULT_SPAWN_X,
        posY = RealmLayout.DEFAULT_SPAWN_Y
    )
    val playerPose = WorldPlayerPose()
    val cameraController = CameraController(
        initialTargetX = RealmLayout.DEFAULT_SPAWN_X,
        initialTargetY = RealmLayout.DEFAULT_SPAWN_Y - CAMERA_TARGET_OFFSET_Y
    )
    val cameraSnapshot = WorldCameraSnapshot()
    val particlePool = ParticlePool(ParticlePool.HD_WORLD_CAPACITY)
    val weatherController = WorldWeatherController()
    val rainPuddleController = RainPuddlePhysicsController()
    val snowPhysicsController = SnowPhysicsController()
    val snowmanController = SnowmanPhysicsController()
    val seasonController = WorldSeasonController()
    val fpsWatchdog = MaxFpsWatchdog()
    val animalNpcController = AmbientAnimalNpcController()
    val livingInteraction = LivingWorldInteractionController()
    val fishingController = FishingController()
    val diningFeastController = DiningFeastController()
    val hellBattleController = HellBattlegroundController()
    val hellHudState = mutableStateOf(HellBattleHudSnapshot())
    var lastHellEvents: HellStepEvents = HellStepEvents()
    var lastStepPortalNotice: String? = null
    private var thronePortalCooldownSec: Float = 0f
    var lastStepWallJumped: Boolean = false
    private var hellHudSyncAccumMs: Float = 0f

    /**
     * Mencoba memakai **Royal Throne Portal** antara Reaper Citadel (`world.fallenThronePortalEntryX/Y`) dan
     * Ruang Tahta 1v1 Fallen King (`world.fallenThronePortalExitX/Y`). Mengembalikan pesan notifikasi bila berhasil teleportasi.
     */
    fun tryUseFallenThronePortal(world: RealmWorld, reduceCameraShake: Boolean = false): String? {
        if (thronePortalCooldownSec > 0f) return null
        val target = hellBattleController.findThronePortalTarget(playerBody.posX, playerBody.posY, world) ?: return null
        val enteringThrone = abs(playerBody.posX - world.fallenThronePortalEntryX) <=
            abs(playerBody.posX - world.fallenThronePortalExitX)
        thronePortalCooldownSec = 0.6f
        playerBody.posX = target.first
        playerBody.posY = target.second
        playerBody.vx = 0f
        playerBody.vy = 0f
        playerBody.grounded = true
        playerPose.x = target.first
        playerPose.y = target.second
        cameraSnapped = false
        lastUserActivityWallMs = System.currentTimeMillis()
        particlePool.emitDoorPoof(target.first, target.second)
        addTrauma(0.28f, reduceCameraShake)
        hellHudState.value = hellBattleController.buildHudSnapshot()
        return if (enteringThrone) {
            "Memasuki Ruang Tahta 1v1 Fallen King!"
        } else {
            "Kembali ke Reaper Citadel"
        }
    }
    val torchLighterController = TorchLighterController(RealmLayout.build()).apply {
        syncStateToClock(CelestialOrbitMath.currentLocalSecondsOfDay())
    }
    private val torchLighterFeedback = TorchLighterStepFeedback()
    var lastReportedButlerX = RealmLayout.DEFAULT_SPAWN_X - 48f
    var lastReportedButlerY = RealmLayout.DEFAULT_SPAWN_Y
    val inputController = PlatformerInputController()
    val tuning = PlatformerTuning()
    private val chargingTuning = tuning.copy(runSpeed = tuning.runSpeed * 0.45f)
    val frameTick = mutableLongStateOf(0L)
    val isPlayerGrabbedState = mutableStateOf(false)
    val isFishSurgingState = mutableStateOf(false)
    val zoomBadgeState = mutableFloatStateOf(WorldZoomMath.DEFAULT_ZOOM_FACTOR)

    var targetZoomFactor = WorldZoomMath.DEFAULT_ZOOM_FACTOR
    var currentZoomFactor = WorldZoomMath.DEFAULT_ZOOM_FACTOR
    var isLandscapeViewport = false
    val isZoomAnimating: Boolean
        get() = abs(currentZoomFactor - targetZoomFactor) > 0.002f

    var accumulatorSec = 0f
    var elapsedMs = 0L
    var actionAnimRemainingMs = 0L
    var squashProgressMs = SQUASH_DURATION_MS
    var playerIdleSec = 0f
    var lastReportedPlayerX = RealmLayout.DEFAULT_SPAWN_X
    var lastReportedPlayerY = RealmLayout.DEFAULT_SPAWN_Y
    var lastSyncedWorldSpawnX = RealmLayout.DEFAULT_SPAWN_X
    var lastUserActivityWallMs = System.currentTimeMillis()
    var throttleSkipFrame = false
    var cameraSnapped = false
    var footstepDustAccumMs = 0f
    var footstepSfxCounter = 0
    var npcSurfaceStepAccumMs = 0f
    var botParticleAccumMs = 0f
    var hearthParticleAccumMs = 0f
    var playerWarmthLevel = 0f
    var isPlayerNearHearthBot = false
    var lastStepFishingPhase: FishingPhase = FishingPhase.IDLE
    var lastStepCaughtFish: FishSpecies? = null
    var lastStepCaughtCount: Int = 1
    var lastStepBonusCoins: Int = 0
    var lastStepFishingNotice: String? = null
    var lastStepBiteTriggered: Boolean = false
    var lastStepDiningFishCount: Int = 0
    private var fishingPausedAtWallMs: Long = 0L

    /** Mencatat waktu saat layar keluar/berhenti agar waktu tunggu pancing (`WAITING`) tetap berjalan tanpa membatalkan pancing! */
    fun markFishingPaused() {
        if (fishingController.isActive && fishingPausedAtWallMs == 0L) {
            fishingPausedAtWallMs = System.currentTimeMillis()
        }
    }

    /** Memulihkan progres tunggu pancing (`WAITING`) saat kembali dari Bot Terminal atau background. */
    fun resumeFishingIfPaused() {
        val pausedAt = fishingPausedAtWallMs
        if (pausedAt <= 0L) return
        fishingPausedAtWallMs = 0L
        if (fishingController.phase == FishingPhase.WAITING) {
            val elapsedSec = ((System.currentTimeMillis() - pausedAt).coerceAtLeast(0L) / 1_000f)
            fishingController.advanceBackgroundWaiting(elapsedSec)
        }
    }
    var sfxSink: WorldSfxSink = WorldSfxSink.None
    private val botSpawnElapsedMs = HashMap<String, Long>(16)
    private var lastLightningBoltSeed: Int = 1

    /** Mengembalikan progres pixel dissolve spawn bot (`0f..1f`); mereset ketika sesi sempat hilang. */
    fun resolveBotSpawnDissolve(sessionName: String, isSessionMissing: Boolean): Float {
        if (isSessionMissing) {
            botSpawnElapsedMs.remove(sessionName)
            return 1f
        }
        val spawnAt = botSpawnElapsedMs[sessionName]
        if (spawnAt == null) {
            botSpawnElapsedMs[sessionName] = elapsedMs
            return 0f
        }
        return BotStatusFxMath.computeSpawnDissolveProgress(
            currentElapsedMs = elapsedMs,
            spawnElapsedMs = spawnAt
        )
    }

    /**
     * Menerapkan perubahan pinch-to-zoom dua jari berfokus langsung ke karakter pemain (Devil),
     * dengan batas zoom-out 3× default dan batas zoom-in maksimal memenuhi layar oleh karakter.
     */
    fun applyPinchZoom(zoomChange: Float, world: RealmWorld, isLandscape: Boolean) {
        if (!zoomChange.isFinite() || zoomChange <= 0f) return
        isLandscapeViewport = isLandscape
        val vw = cameraSnapshot.viewportWidthPx
        val vh = cameraSnapshot.viewportHeightPx
        val worldW = world.tileMap.worldWidthPx
        val worldH = world.tileMap.worldHeightPx
        if (vw <= 1f || vh <= 1f || worldH <= 1f) return

        val baseScale = WorldZoomMath.computeBaseIntegerWorldScale(vw, vh, worldH, isLandscape)
        val clamped = WorldZoomMath.clampZoomFactor(targetZoomFactor * zoomChange, vw, vh, baseScale)
        targetZoomFactor = clamped
        currentZoomFactor = clamped

        val maxZoom = WorldZoomMath.computeMaxZoomFactor(vw, vh, baseScale)
        val effectiveScale = (baseScale * clamped).coerceAtLeast(WorldZoomMath.MIN_SAFE_WORLD_SCALE)
        cameraSnapshot.worldScale = effectiveScale
        cameraSnapshot.zoomFactor = clamped

        val viewW = (vw / effectiveScale).coerceAtLeast(64f)
        val viewH = (vh / effectiveScale).coerceAtLeast(64f)
        val tightness = WorldZoomMath.computeZoomInTightness(clamped, maxZoom)
        val targetOffsetY = WorldZoomMath.computeCharacterFocusOffsetY(tightness)
        cameraController.recenterOnTargetForZoom(
            targetX = playerBody.posX,
            targetY = playerBody.posY - targetOffsetY,
            facingRight = playerBody.facingRight,
            zoomInTightness = tightness,
            viewportWorldW = viewW,
            viewportWorldH = viewH,
            worldWidthPx = worldW,
            worldHeightPx = worldH
        )
        cameraSnapshot.cameraOriginX = cameraController.originX
        cameraSnapshot.cameraOriginY = cameraController.originY
        cameraSnapped = true

        if (abs(zoomBadgeState.floatValue - clamped) >= 0.03f ||
            abs(clamped - WorldZoomMath.DEFAULT_ZOOM_FACTOR) < 0.02f
        ) {
            zoomBadgeState.floatValue = clamped
        }
        lastUserActivityWallMs = System.currentTimeMillis()
        frameTick.longValue = frameTick.longValue + 1L
    }

    /** Mengembalikan zoom kamera secara halus ke skala default `1.0×`. */
    fun resetZoomToDefault() {
        targetZoomFactor = WorldZoomMath.DEFAULT_ZOOM_FACTOR
        lastUserActivityWallMs = System.currentTimeMillis()
        frameTick.longValue = frameTick.longValue + 1L
    }

    /** Memicu animasi aksi singkat, efek squash, dan ledakan partikel saat `ACT` ditekan. */
    fun triggerActionFeedback(atDoor: Boolean, emitSwordBurst: Boolean = true) {
        actionAnimRemainingMs = RealmLayout.INTERACT_DURATION_MS
        playerPose.animName = "action"
        playerPose.animElapsedMs = 0L
        squashProgressMs = 0f
        lastUserActivityWallMs = System.currentTimeMillis()
        if (atDoor) {
            particlePool.emitDoorPoof(playerBody.posX, playerBody.posY)
        } else if (emitSwordBurst) {
            particlePool.emitInteractBurst(playerBody.posX, playerBody.posY)
        }
    }

    /** Menambahkan guncangan trauma kamera dengan menghormati preferensi [reduceCameraShake]. */
    fun addTrauma(amount: Float, reduceCameraShake: Boolean) {
        cameraController.addTrauma(amount, reduceCameraShake)
    }

    /**
     * Membersihkan input yang masih tertahan dan menghentikan momentum mendatar saat layar
     * meninggalkan komposisi (mis. masuk Terminal Bot), sambil menjaga pancing tetap aktif!
     */
    fun pauseForRouteExit() {
        inputController.clearAll()
        livingInteraction.clear(animalNpcController.npcs)
        snowmanController.releaseBuildersOnly(animalNpcController.npcs)
        if (fishingController.isActive) {
            markFishingPaused()
        }
        isPlayerGrabbedState.value = false
        playerIdleSec = 0f
        actionAnimRemainingMs = 0L
        playerBody.vx = 0f
        if (playerBody.grounded) {
            playerBody.vy = 0f
            playerBody.animName = "idle"
        }
        playerPose.x = playerBody.posX
        playerPose.y = playerBody.posY
        playerPose.vx = 0f
        playerPose.vy = playerBody.vy
        playerPose.facingRight = playerBody.facingRight
        playerPose.grounded = playerBody.grounded
        if (playerPose.animName != playerBody.animName) {
            playerPose.animName = playerBody.animName
            playerPose.animElapsedMs = 0L
        }
        lastReportedPlayerX = playerBody.posX
        lastReportedPlayerY = playerBody.posY
        cameraSnapped = false
    }

    /**
     * Mengembalikan posisi pemain seketika ke *White Door* di pusat Bumi dengan efek kilau hijau-emas.
     */
    fun respawnToSpawn(world: RealmWorld) {
        inputController.clearAll()
        livingInteraction.clear(animalNpcController.npcs)
        snowmanController.releaseBuildersOnly(animalNpcController.npcs)
        fishingController.reset()
        lastStepFishingPhase = FishingPhase.IDLE
        lastStepCaughtFish = null
        lastStepCaughtCount = 1
        lastStepBonusCoins = 0
        lastStepFishingNotice = null
        lastStepBiteTriggered = false
        isPlayerGrabbedState.value = false
        isFishSurgingState.value = false
        playerIdleSec = 0f
        actionAnimRemainingMs = RealmLayout.INTERACT_DURATION_MS
        playerBody.reset(world.spawnX, world.spawnY)
        playerBody.grounded = true
        playerPose.x = world.spawnX
        playerPose.y = world.spawnY
        playerPose.vx = 0f
        playerPose.vy = 0f
        playerPose.facingRight = true
        playerPose.grounded = true
        playerPose.animName = "action"
        playerPose.animElapsedMs = 0L
        lastReportedPlayerX = world.spawnX
        lastReportedPlayerY = world.spawnY
        lastSyncedWorldSpawnX = world.spawnX
        cameraSnapped = false
        lastUserActivityWallMs = System.currentTimeMillis()
        particlePool.emitRespawnSparkles(world.spawnX, world.spawnY)
        frameTick.longValue = frameTick.longValue + 1L
    }

    /**
     * Memajukan simulasi fixed-timestep `60 Hz` memakai akumulator (`maxStepsPerFrame = 4`),
     * menyinkronkan [cameraController] ke [cameraSnapshot], serta menggerakkan kolam partikel.
     */
    fun stepFrame(
        rawDtMs: Float,
        world: RealmWorld,
        nodes: List<WorldAgentNode>,
        reduceCameraShake: Boolean,
        daySeconds: Float = AmbientSchedule.DEFAULT_DAYTIME_SECONDS,
        effectiveHdShaderLevel: HdShaderLevel = HdShaderLevel.OFF,
        weatherOverrideMode: WeatherOverrideMode = WeatherOverrideMode.DEFAULT,
        reduceFlashing: Boolean = false,
        activeSeason: WorldSeason = WorldSeason.DEFAULT,
        isHoldingFishingRod: Boolean = false,
        isHoldingDefaultSwords: Boolean = true,
        heldFishSpecies: FishSpecies? = null,
        activeChibiPets: Set<FishSpecies> = emptySet(),
        isFishingOverlayOpen: Boolean = false
    ) {
        val clampedDtMs = rawDtMs.coerceIn(1f, MAX_FRAME_DT_MS)
        val stepDtMs = clampedDtMs.roundToInt().toLong()
        val dtSec = clampedDtMs / 1_000f
        val isLakeFrozen = activeSeason == WorldSeason.WINTER
        elapsedMs += stepDtMs

        if (actionAnimRemainingMs > 0L) {
            actionAnimRemainingMs = (actionAnimRemainingMs - stepDtMs).coerceAtLeast(0L)
        }
        if (squashProgressMs < SQUASH_DURATION_MS) {
            squashProgressMs = (squashProgressMs + clampedDtMs).coerceAtMost(SQUASH_DURATION_MS)
        }
        if (inputController.hasActiveMovementInput()) {
            lastUserActivityWallMs = System.currentTimeMillis()
        }

        val groundSurfaceWorldY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
        snowPhysicsController.ensureInitialized(world)
        torchLighterController.syncWorld(world, daySeconds)
        torchLighterController.step(
            dtSec = dtSec,
            daySeconds = daySeconds,
            isLakeFrozen = isLakeFrozen,
            outFeedback = torchLighterFeedback
        )
        if (torchLighterFeedback.emitIgniterSpark) {
            particlePool.emitTorchIgniterSpark(
                originX = torchLighterFeedback.sparkX,
                originY = torchLighterFeedback.sparkY
            )
        }
        if (torchLighterFeedback.justIgnited) {
            particlePool.emitTorchIgniteBurst(
                originX = torchLighterFeedback.ignitedTorchX,
                originY = torchLighterFeedback.ignitedTorchY
            )
        }
        val rainPuddlesEnabled = effectiveHdShaderLevel.isExtremeOrMax && activeSeason != WorldSeason.WINTER
        var playerLandedThisFrame = false
        var playerLandedSpeedThisFrame = 0f

        accumulatorSec += minOf(dtSec, PlatformerPhysics.FIXED_DT * MAX_STEPS_PER_FRAME)
        var steps = 0
        var doubleJumpedThisFrame = false
        var jumpPressedInFrame = false
        var actionPressedInFrame = false
        var justWallJumpedInFrame = false
        var blockedClimbWallInFrame = false
        var justAirJumpedInFrame = false
        var justTurnedAroundInFrame = false
        var wallJumpDirInFrame = 0
        lastStepWallJumped = false
        lastStepPortalNotice = null
        if (thronePortalCooldownSec > 0f) {
            thronePortalCooldownSec = (thronePortalCooldownSec - dtSec).coerceAtLeast(0f)
        }
        while (accumulatorSec >= PlatformerPhysics.FIXED_DT && steps < MAX_STEPS_PER_FRAME) {
            if (hellBattleController.isBattleModeActive &&
                !hellBattleController.isPaused &&
                hellBattleController.isHitStopActive
            ) {
                // Jeda integrasi pemain saat freeze 40–65ms; hellBattleController.step() tetap berjalan.
                accumulatorSec -= PlatformerPhysics.FIXED_DT
                steps++
                continue
            }
            val tickInput = inputController.consumePhysicsTickInput()
            jumpPressedInFrame = jumpPressedInFrame || tickInput.jumpPressed
            actionPressedInFrame = actionPressedInFrame || tickInput.actionPressed
            if (!livingInteraction.isPlayerGrabbed) {
                val snowDrag = if (playerBody.grounded && abs(playerBody.posY - groundSurfaceWorldY) <= 6f) {
                    snowPhysicsController.computeSnowDragFactor(playerBody.posX)
                } else {
                    0f
                }
                val prevPlayerX = playerBody.posX
                val isHellBattleActive = hellBattleController.isBattleModeActive && !hellBattleController.isPaused
                val isHeroKnockbackActive =
                    isHellBattleActive &&
                        hellBattleController.heroKnockbackTimeSec > 0f &&
                        hellBattleController.heroDashTimeSec <= 0f
                val isHeroChargingWalk =
                    isHellBattleActive &&
                        hellBattleController.isChargingAttack &&
                        hellBattleController.heroDashTimeSec <= 0f &&
                        !isHeroKnockbackActive
                val canWallClimb =
                    isHellBattleActive &&
                        hellBattleController.activeForm == HellHeroForm.HELL_KNIGHT &&
                        !isHeroKnockbackActive &&
                        !isHeroChargingWalk
                val stepInput = if (isHeroKnockbackActive) {
                    playerBody.vx = 0f
                    if (tickInput.left || tickInput.right) tickInput.copy(left = false, right = false) else tickInput
                } else {
                    tickInput
                }
                PlatformerPhysics.step(
                    body = playerBody,
                    input = stepInput,
                    tileMap = world.tileMap,
                    tuning = if (isHeroChargingWalk) chargingTuning else tuning,
                    dt = PlatformerPhysics.FIXED_DT,
                    isWaterFrozen = isLakeFrozen,
                    snowDragFactor = snowDrag,
                    canWallClimb = canWallClimb
                )
                blockedClimbWallInFrame = blockedClimbWallInFrame || playerBody.blockedClimbWallThisTick
                justAirJumpedInFrame = justAirJumpedInFrame || playerBody.justAirJumped
                justTurnedAroundInFrame = justTurnedAroundInFrame || playerBody.justTurnedAround
                // Terapkan bonus kecepatan Shadow/Knight, knockback terpental, & dash burst di Neraka!
                if (isHellBattleActive) {
                    hellBattleController.applyHeroKnockbackToBody(playerBody, PlatformerPhysics.FIXED_DT)
                    if (hellBattleController.heroDashTimeSec > 0f) {
                        playerBody.vx = hellBattleController.heroDashVelocityX
                        playerBody.posX = (playerBody.posX + playerBody.vx * PlatformerPhysics.FIXED_DT)
                            .coerceIn(RealmLayout.TILE_SIZE * 2f, world.zoneBounds.hellEndWorldX + 48f)
                    } else if (hellBattleController.heroKnockbackTimeSec > 0f) {
                        // Kecepatan terpental diterapkan oleh applyHeroKnockbackToBody; jangan ditimpa.
                    } else if (hellBattleController.isChargingAttack) {
                        // Sikap charge memakai 0.45f dari chargingTuning tanpa tambahan moveSpeedMult.
                    } else if (abs(playerBody.vx) > 4f) {
                        val speedMult = hellBattleController.heroMoveSpeedMultiplier
                        val speedDelta = speedMult - 1f
                        if (abs(speedDelta) > 0.01f) {
                            playerBody.posX = (
                                playerBody.posX + playerBody.vx * speedDelta * PlatformerPhysics.FIXED_DT
                                ).coerceIn(RealmLayout.TILE_SIZE * 2f, world.zoneBounds.hellEndWorldX + 48f)
                        }
                    }
                    val blinkX = hellBattleController.consumePendingHeroTeleportX()
                    val blinkFacing = hellBattleController.consumePendingHeroBlinkFacing()
                    if (blinkX != null) {
                        playerBody.posX = blinkX.coerceIn(
                            RealmLayout.TILE_SIZE * 2f,
                            world.zoneBounds.hellEndWorldX - 12f
                        )
                        playerBody.vx = 0f
                        playerBody.facingRight = blinkFacing ?: when {
                            blinkX > prevPlayerX -> false
                            blinkX < prevPlayerX -> true
                            else -> playerBody.facingRight
                        }
                    }
                    hellBattleController.resolvePlayerBodyCollision(playerBody, prevPlayerX)
                    // Selama duel 1v1 Fallen King aktif, kunci posisi X pemain di dalam Ruang Tahta tersegel!
                    if (hellBattleController.isFallenThroneDuelActive) {
                        val minThroneX = world.fallenThroneLeftX + 16f
                        val maxThroneX = world.fallenThroneRightX - 24f
                        if (playerBody.posX < minThroneX) {
                            playerBody.posX = minThroneX
                            if (playerBody.vx < 0f) playerBody.vx = 0f
                        } else if (playerBody.posX > maxThroneX) {
                            playerBody.posX = maxThroneX
                            if (playerBody.vx > 0f) playerBody.vx = 0f
                        }
                    }
                    if (actionPressedInFrame) {
                        val portalMsg = tryUseFallenThronePortal(world, reduceCameraShake)
                        if (portalMsg != null) {
                            lastStepPortalNotice = portalMsg
                            break
                        }
                    }
                }
                // Segel Gerbang Neraka saat pemain masih dalam Timeout Kematian 180 detik!
                if (hellBattleController.deathTimeoutRemainingSec > 0f &&
                    playerBody.posX < world.zoneBounds.hellEndWorldX + 10f
                ) {
                    playerBody.posX = world.zoneBounds.hellEndWorldX + 10f
                    if (playerBody.vx < 0f) playerBody.vx = 0f
                }
                if (playerBody.justEnteredWater) {
                    fishingController.triggerWaterRipple(playerBody.posX)
                    particlePool.emitWaterSplash(playerBody.posX, world.lakeSurfaceWorldY + 4f, isBig = true)
                    sfxSink.onLand(220f)
                } else if (playerBody.justExitedWater) {
                    fishingController.triggerWaterRipple(playerBody.posX)
                    particlePool.emitWaterSplash(playerBody.posX, world.lakeSurfaceWorldY + 4f, isBig = false)
                }
                if (playerBody.justJumped) {
                    squashProgressMs = 0f
                    if (playerBody.inWater) {
                        fishingController.triggerWaterRipple(playerBody.posX)
                        particlePool.emitWaterSplash(playerBody.posX, world.lakeSurfaceWorldY + 4f, isBig = false)
                    } else {
                        val puddleSplash = if (rainPuddlesEnabled) {
                            rainPuddleController.onEntityImpact(
                                worldX = playerBody.posX,
                                worldY = playerBody.posY,
                                groundSurfaceWorldY = groundSurfaceWorldY,
                                impactSpeed = 220f
                            )
                        } else {
                            0f
                        }
                        val snowKick = snowPhysicsController.applyFootprintCompression(
                            worldX = playerBody.posX,
                            worldY = playerBody.posY,
                            groundSurfaceWorldY = groundSurfaceWorldY,
                            footHalfWidthWorld = 10f,
                            velocityX = playerBody.vx,
                            pressure = 0.65f
                        )
                        when {
                            puddleSplash > 0.05f -> particlePool.emitPuddleSplash(
                                originX = playerBody.posX,
                                originY = groundSurfaceWorldY,
                                moveVx = playerBody.vx,
                                intensity = puddleSplash
                            )
                            snowKick > 0.4f -> particlePool.emitSnowStepPuff(
                                originX = playerBody.posX,
                                originY = groundSurfaceWorldY,
                                moveVx = playerBody.vx,
                                intensity = (snowKick / 3.5f).coerceIn(0.35f, 1f)
                            )
                            else -> particlePool.emitJumpDust(playerBody.posX, playerBody.posY)
                        }
                    }
                    particlePool.emitAngelWingSparkles(
                        originX = playerBody.posX,
                        originY = playerBody.posY,
                        facingRight = playerBody.facingRight,
                        isJumpBurst = true
                    )
                    sfxSink.onJump()
                }
                if (playerBody.justDoubleJumped) {
                    doubleJumpedThisFrame = true
                    squashProgressMs = 0f
                    particlePool.emitDoubleJumpWingsBurst(playerBody.posX, playerBody.posY)
                    particlePool.emitAngelWingSparkles(
                        originX = playerBody.posX,
                        originY = playerBody.posY,
                        facingRight = playerBody.facingRight,
                        isJumpBurst = true
                    )
                    sfxSink.onDoubleJump()
                }
                if (playerBody.justWallJumped) {
                    justWallJumpedInFrame = true
                    wallJumpDirInFrame = if (playerBody.facingRight) -1 else 1
                    squashProgressMs = 0f
                    particlePool.emitJumpDust(playerBody.posX, playerBody.posY)
                    sfxSink.onJump()
                }
                if (playerBody.justLanded) {
                    playerLandedThisFrame = true
                    playerLandedSpeedThisFrame = maxOf(playerLandedSpeedThisFrame, playerBody.landedSpeed)
                    squashProgressMs = 0f
                    val puddleSplash = if (rainPuddlesEnabled) {
                        rainPuddleController.onEntityImpact(
                            worldX = playerBody.posX,
                            worldY = playerBody.posY,
                            groundSurfaceWorldY = groundSurfaceWorldY,
                            impactSpeed = playerBody.landedSpeed
                        )
                    } else {
                        0f
                    }
                    val snowDisplaced = snowPhysicsController.applyLandingImpact(
                        worldX = playerBody.posX,
                        worldY = playerBody.posY,
                        groundSurfaceWorldY = groundSurfaceWorldY,
                        impactSpeed = playerBody.landedSpeed,
                        velocityX = playerBody.vx
                    )
                    when {
                        puddleSplash > 0.05f -> particlePool.emitPuddleSplash(
                            originX = playerBody.posX,
                            originY = groundSurfaceWorldY,
                            moveVx = 0f,
                            intensity = maxOf(puddleSplash, 0.55f)
                        )
                        snowDisplaced > 0.5f -> particlePool.emitSnowLandBurst(
                            originX = playerBody.posX,
                            originY = groundSurfaceWorldY,
                            impactSpeed = playerBody.landedSpeed
                        )
                        else -> particlePool.emitLandingDust(playerBody.posX, playerBody.posY, playerBody.landedSpeed)
                    }
                    if (playerBody.landedSpeed >= MIN_LANDING_SFX_SPEED) {
                        sfxSink.onLand(playerBody.landedSpeed)
                    }
                }
            } else {
                playerBody.vx = 0f
            }
            accumulatorSec -= PlatformerPhysics.FIXED_DT
            steps++
        }
        lastStepWallJumped = justWallJumpedInFrame

        val hasActiveMove = inputController.hasActiveMovementInput()
        if (playerBody.grounded &&
            !playerBody.inWater &&
            !hasActiveMove &&
            abs(playerBody.vx) < 4f &&
            actionAnimRemainingMs == 0L &&
            !livingInteraction.isPlayerGrabbed &&
            !fishingController.isActive
        ) {
            playerIdleSec += dtSec
        } else {
            playerIdleSec = 0f
        }

        val isSnowstormNow = seasonController.isSnowstormActive
        animalNpcController.update(
            world = world,
            dtSec = dtSec,
            elapsedMs = elapsedMs,
            daySeconds = daySeconds,
            isSnowstormActive = isSnowstormNow,
            hasPlayerFoodAtDining = diningFeastController.hasFish,
            activeChibiPets = activeChibiPets
        )
        if (livingInteraction.activeNpcIndex >= animalNpcController.npcs.size) {
            livingInteraction.clear(animalNpcController.npcs)
        }

        val diningBite = diningFeastController.step(
            dtSec = dtSec,
            settledEaterCount = animalNpcController.countSettledDiningEaters()
        )
        if (diningBite != null) {
            val biteX = world.diningX + diningBite.offsetX
            val biteY = world.diningY - 18f
            particlePool.emitDiningFeastCrumbs(biteX, biteY)
            if (diningBite.finishedFish) {
                particlePool.emitHeartBurst(world.diningX, world.diningY)
            }
            sfxSink.onFootstep()
        }
        lastStepDiningFishCount = diningFeastController.fishCount

        val playerMovedOrJumped = hasActiveMove ||
            jumpPressedInFrame ||
            (!fishingController.isFighting && (abs(playerBody.vx) > 20f || !playerBody.grounded || playerBody.inWater))
        val isNightOrWeather = daySeconds >= 18f * 3_600f ||
            daySeconds < 6f * 3_600f ||
            weatherController.rainIntensity > 0.1f ||
            activeSeason == WorldSeason.WINTER
        val fishingRes = fishingController.step(
            dtSec = dtSec,
            playerX = playerBody.posX,
            playerY = playerBody.posY,
            playerMovedOrJumped = playerMovedOrJumped,
            isHoldingRod = isHoldingFishingRod,
            isLakeFrozen = isLakeFrozen,
            world = world,
            elapsedMs = elapsedMs,
            reduceFlashing = reduceFlashing,
            reelHeld = inputController.actionHeld,
            isNightOrWeather = isNightOrWeather,
            isOverlayPaused = isFishingOverlayOpen
        )
        val surgingNow = fishingController.isFighting && fishingController.isFishSurging
        if (isFishSurgingState.value != surgingNow) {
            isFishSurgingState.value = surgingNow
        }
        if (fishingRes.overrideFacingRight != null) {
            playerBody.facingRight = fishingRes.overrideFacingRight
        }
        if (fishingRes.splashWorldX != null && fishingRes.splashWorldY != null) {
            particlePool.emitWaterSplash(
                originX = fishingRes.splashWorldX,
                originY = fishingRes.splashWorldY,
                isBig = fishingRes.bigSplash || fishingRes.biteTriggered
            )
        }
        if (fishingRes.cameraTrauma > 0f) {
            addTrauma(fishingRes.cameraTrauma, reduceCameraShake)
        }
        if (fishingRes.godCastTriggered) {
            sfxSink.onGodRodCast()
        }
        val fishingBossMusicActive = (fishingController.phase == FishingPhase.BITE ||
            fishingController.phase == FishingPhase.FIGHTING ||
            fishingController.phase == FishingPhase.REELING) &&
            (fishingController.liveFishSpecies?.rarity?.ordinal ?: -1) >= FishRarity.MYTHIC.ordinal
        if (fishingRes.bossBiteTriggered) {
            sfxSink.onBossBite()
        }
        if (fishingRes.bossEmergeTriggered) {
            sfxSink.onBossEmerge(isSaga = fishingRes.bossEmergeIsSaga)
        } else if (fishingRes.biteTriggered) {
            sfxSink.onJump()
        }
        if (fishingRes.bossSurgeTriggered) {
            sfxSink.onBossSurge()
        }
        if (fishingRes.bossSplashTriggered) {
            sfxSink.onBossSplash()
        }
        if (fishingRes.caughtFish != null) {
            if (fishingRes.caughtFish.rarity.ordinal >= FishRarity.MYTHIC.ordinal) {
                sfxSink.onBossCatch(isSaga = fishingRes.caughtFish.rarity == FishRarity.SAGA)
            }
            particlePool.emitFishCatchBurst(
                originX = playerBody.posX,
                originY = playerBody.posY,
                rarityArgb = fishingRes.caughtFish.rarity.borderColorArgb.toInt()
            )
            squashProgressMs = 0f
        }
        lastStepFishingPhase = fishingController.phase
        lastStepCaughtFish = fishingRes.caughtFish
        lastStepCaughtCount = fishingRes.caughtCount
        lastStepBonusCoins = fishingRes.bonusCoins
        lastStepFishingNotice = fishingRes.noticeMessage
        lastStepBiteTriggered = fishingRes.biteTriggered

        val interactionRes = livingInteraction.step(
            dtSec = dtSec,
            playerX = playerBody.posX,
            playerY = playerBody.posY,
            playerGrounded = playerBody.grounded,
            playerIdleSec = playerIdleSec,
            leftHeld = inputController.leftHeld,
            rightHeld = inputController.rightHeld,
            jumpHeld = inputController.jumpHeld,
            actionHeld = inputController.actionHeld,
            jumpPressedEdge = jumpPressedInFrame,
            actionPressedEdge = actionPressedInFrame,
            playerHasMoveInput = hasActiveMove || actionAnimRemainingMs > 0L,
            schedulePhase = AmbientSchedule.resolvePhase(daySeconds, isSnowstormNow),
            world = world,
            npcs = animalNpcController.npcs,
            isPlayerFishing = fishingController.isActive,
            isLakeFrozen = isLakeFrozen
        )
        if (interactionRes.overridePlayerX != null) {
            playerBody.posX = interactionRes.overridePlayerX
            playerBody.vx = 0f
        }
        if (interactionRes.overridePlayerY != null) {
            playerBody.posY = interactionRes.overridePlayerY
            playerBody.vy = 0f
            playerBody.grounded = true
        }
        if (interactionRes.overridePlayerFacingRight != null) {
            playerBody.facingRight = interactionRes.overridePlayerFacingRight
        }
        if (interactionRes.impulsePlayerVx != null) {
            playerBody.vx = interactionRes.impulsePlayerVx
        }
        if (interactionRes.impulsePlayerVy != null) {
            playerBody.vy = interactionRes.impulsePlayerVy
            playerBody.grounded = false
        }
        if (interactionRes.cameraTrauma > 0f) {
            addTrauma(interactionRes.cameraTrauma, reduceCameraShake)
        }
        if (interactionRes.emitPeeDroplet) {
            particlePool.emitPeeSplash(playerBody.posX, playerBody.posY)
        }
        if (interactionRes.emitHeartParticle) {
            particlePool.emitHeartBurst(playerBody.posX, playerBody.posY)
        }
        if (interactionRes.emitStruggleFeathers) {
            particlePool.emitWingStruggleBurst(playerBody.posX, playerBody.posY, escaped = false)
        }
        if (interactionRes.emitEscapeBurst) {
            squashProgressMs = 0f
            particlePool.emitWingStruggleBurst(playerBody.posX, playerBody.posY, escaped = true)
        }
        when (interactionRes.soundCue) {
            LivingInteractionSfx.PRANK_START,
            LivingInteractionSfx.FRIENDLY_CHIRP -> sfxSink.onFootstep()
            LivingInteractionSfx.ESCAPE_FREE -> sfxSink.onJump()
            null -> Unit
        }
        val grabbedNow = livingInteraction.isPlayerGrabbed
        if (isPlayerGrabbedState.value != grabbedNow) {
            isPlayerGrabbedState.value = grabbedNow
        }

        if (playerBody.grounded && !playerBody.inWater && abs(playerBody.vx) > 28f) {
            // Kompresi halus berkelanjutan saat Devil menginjak tumpukan salju.
            val displacedSnow = snowPhysicsController.applyFootprintCompression(
                worldX = playerBody.posX,
                worldY = playerBody.posY,
                groundSurfaceWorldY = groundSurfaceWorldY,
                footHalfWidthWorld = 8.5f,
                velocityX = playerBody.vx,
                pressure = (0.34f * (dtSec * 60f)).coerceIn(0.12f, 0.55f)
            )
            if (rainPuddlesEnabled) {
                val splashed = rainPuddleController.onEntityFootstep(
                    worldX = playerBody.posX,
                    worldY = playerBody.posY,
                    groundSurfaceWorldY = groundSurfaceWorldY,
                    moveSpeedAbs = abs(playerBody.vx),
                    isPlayer = true
                )
                if (splashed) {
                    particlePool.emitPuddleSplash(
                        originX = playerBody.posX,
                        originY = groundSurfaceWorldY,
                        moveVx = playerBody.vx,
                        intensity = (abs(playerBody.vx) / 160f).coerceIn(0.32f, 0.85f)
                    )
                }
            }

            if (abs(playerBody.vx) > 75f) {
                footstepDustAccumMs += clampedDtMs
                if (footstepDustAccumMs >= FOOTSTEP_DUST_INTERVAL_MS) {
                    footstepDustAccumMs = 0f
                    if (displacedSnow > 0.25f) {
                        particlePool.emitSnowStepPuff(
                            originX = playerBody.posX,
                            originY = groundSurfaceWorldY,
                            moveVx = playerBody.vx,
                            intensity = (displacedSnow / 2.2f).coerceIn(0.35f, 0.90f)
                        )
                    } else {
                        particlePool.spawn(
                            particleKind = ParticlePool.KIND_DUST,
                            startX = playerBody.posX,
                            startY = playerBody.posY - 1f,
                            velocityX = if (playerBody.facingRight) -18f else 18f,
                            velocityY = -8f,
                            lifetimeMs = 190f,
                            pixelSize = 1f,
                            argb = if (playerBody.onIce) 0xFFC8EEFF.toInt() else 0xFFAAB6C8.toInt()
                        )
                    }
                    footstepSfxCounter = (footstepSfxCounter + 1) and 1
                    if (footstepSfxCounter == 1) {
                        sfxSink.onFootstep()
                    }
                }
            }
        } else {
            if (playerBody.grounded && !playerBody.inWater && snowPhysicsController.sampleDepthAt(playerBody.posX) > 2.2f) {
                // Bahkan saat diam berdiri di salju tebal, bobot Devil sedikit memadatkan salju di bawah sepatu.
                snowPhysicsController.applyFootprintCompression(
                    worldX = playerBody.posX,
                    worldY = playerBody.posY,
                    groundSurfaceWorldY = groundSurfaceWorldY,
                    footHalfWidthWorld = 7.5f,
                    velocityX = 0f,
                    pressure = (0.08f * (dtSec * 60f)).coerceIn(0.03f, 0.18f)
                )
            }
            footstepDustAccumMs = 0f
            footstepSfxCounter = 0
        }

        playerPose.x = playerBody.posX
        playerPose.y = playerBody.posY
        playerPose.vx = playerBody.vx
        playerPose.vy = playerBody.vy
        playerPose.facingRight = playerBody.facingRight
        playerPose.grounded = playerBody.grounded
        val fishAnimOverride = fishingController.devilFishingAnimName
        val nextAnim = when {
            livingInteraction.isPlayerGrabbed -> PlayerReactionKind.SHOCKED.clipName
            fishAnimOverride != null -> fishAnimOverride
            actionAnimRemainingMs > 0L -> "action"
            interactionRes.activeClipOverride != null -> interactionRes.activeClipOverride
            isHoldingFishingRod -> when (playerBody.animName) {
                "walk" -> "rod_walk"
                "jump_up", "fall" -> "rod_jump"
                else -> "rod_idle"
            }
            heldFishSpecies != null -> {
                val style = heldFishSpecies.holdStyle
                if (playerBody.animName == "walk") style.walkClipName else style.idleClipName
            }
            else -> playerBody.animName
        }
        if (nextAnim != playerPose.animName || (doubleJumpedThisFrame && nextAnim == "jump_up")) {
            playerPose.animName = nextAnim
            playerPose.animElapsedMs = 0L
        } else {
            playerPose.animElapsedMs += stepDtMs
        }

        val vw = cameraSnapshot.viewportWidthPx
        val vh = cameraSnapshot.viewportHeightPx
        val worldW = world.tileMap.worldWidthPx
        val worldH = world.tileMap.worldHeightPx
        val baseScale = WorldZoomMath.computeBaseIntegerWorldScale(vw, vh, worldH, isLandscapeViewport)
        val maxZoom = WorldZoomMath.computeMaxZoomFactor(vw, vh, baseScale)
        targetZoomFactor = WorldZoomMath.clampZoomFactor(targetZoomFactor, vw, vh, baseScale)
        if (abs(currentZoomFactor - targetZoomFactor) > 0.002f) {
            val zoomAlpha = 1f - exp((-12f * dtSec).toDouble()).toFloat()
            currentZoomFactor += (targetZoomFactor - currentZoomFactor) * zoomAlpha
            if (abs(currentZoomFactor - targetZoomFactor) <= 0.003f) {
                currentZoomFactor = targetZoomFactor
            }
            if (abs(zoomBadgeState.floatValue - currentZoomFactor) >= 0.03f ||
                currentZoomFactor == WorldZoomMath.DEFAULT_ZOOM_FACTOR
            ) {
                zoomBadgeState.floatValue = currentZoomFactor
            }
        } else {
            currentZoomFactor = WorldZoomMath.clampZoomFactor(currentZoomFactor, vw, vh, baseScale)
        }
        val scale = (baseScale * currentZoomFactor).coerceAtLeast(WorldZoomMath.MIN_SAFE_WORLD_SCALE)
        cameraSnapshot.worldScale = scale
        cameraSnapshot.zoomFactor = currentZoomFactor
        val viewW = (vw / scale).coerceAtLeast(64f)
        val viewH = (vh / scale).coerceAtLeast(64f)
        val zoomTightness = WorldZoomMath.computeZoomInTightness(currentZoomFactor, maxZoom)
        val skyLookUpOffsetY = if (
            hellBattleController.isBattleModeActive &&
            !hellBattleController.isPaused &&
            (playerBody.isWallClimbing ||
                playerBody.isWallClinging ||
                playerBody.posY <= (RealmLayout.SKY_ISLAND_ROW + 2) * RealmLayout.TILE_SIZE.toFloat())
        ) {
            28f * (1f - zoomTightness)
        } else {
            0f
        }
        val targetOffsetY = WorldZoomMath.computeCharacterFocusOffsetY(zoomTightness) + skyLookUpOffsetY

        if (!cameraSnapped) {
            cameraController.snapTo(
                targetX = playerBody.posX,
                targetY = playerBody.posY - targetOffsetY,
                facingRight = playerBody.facingRight,
                viewportWorldW = viewW,
                viewportWorldH = viewH,
                worldWidthPx = worldW,
                worldHeightPx = worldH
            )
            cameraSnapped = true
        } else {
            val fishingCamLeadX = if (fishingController.isActive) {
                val maxLead = (viewW * 0.30f).coerceIn(56f, 165f)
                ((fishingController.bobberX - playerBody.posX) * 0.44f).coerceIn(-maxLead, maxLead)
            } else {
                0f
            }
            cameraController.update(
                targetX = playerBody.posX + fishingCamLeadX,
                targetY = playerBody.posY - targetOffsetY,
                facingRight = playerBody.facingRight,
                dtSec = dtSec,
                viewportWorldW = viewW,
                viewportWorldH = viewH,
                worldWidthPx = worldW,
                worldHeightPx = worldH,
                reduceCameraShake = reduceCameraShake,
                zoomInTightness = zoomTightness
            )
        }

        cameraSnapshot.cameraOriginX = cameraController.originX
        cameraSnapshot.cameraOriginY = cameraController.originY
        cameraSnapshot.shakeOffsetX = cameraController.shakeOffsetX
        cameraSnapshot.shakeOffsetY = cameraController.shakeOffsetY

        particlePool.emitAmbient(
            dtMs = clampedDtMs,
            torches = world.torches,
            playerX = playerBody.posX,
            playerY = playerBody.posY,
            playerFacingRight = playerBody.facingRight,
            slothActive = false,
            slothX = 0f,
            slothY = 0f,
            hasSloth = false,
            greedActive = false,
            greedX = 0f,
            greedY = 0f,
            hasGreed = false,
            lavaStartTileX = world.lavaStartTileX,
            lavaWidthTiles = world.lavaWidthTiles,
            emitSwordSparkles = isHoldingDefaultSwords,
            torchLitStates = torchLighterController.torchLitStates
        )

        val maxHdParticles = when (effectiveHdShaderLevel) {
            HdShaderLevel.OFF -> HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_OFF
            HdShaderLevel.BALANCED -> HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_BALANCED
            HdShaderLevel.ULTRA -> HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_ULTRA
            HdShaderLevel.EXTREME -> HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_EXTREME
            HdShaderLevel.MAX -> HdShaderFeatureResolver.MAX_AMBIENT_PARTICLES_MAX
        }
        val sunAngleNow = CelestialOrbitMath.sunAngleRad(daySeconds)
        val sunElevNow = sin(sunAngleNow.toDouble()).toFloat()
        val currentZoneNow = world.zoneBounds.zoneAtWorldX(playerBody.posX)
        particlePool.emitHdAmbient(
            dtMs = clampedDtMs,
            maxHdParticles = maxHdParticles,
            currentZone = currentZoneNow,
            cameraOriginX = cameraSnapshot.cameraOriginX,
            cameraOriginY = cameraSnapshot.cameraOriginY,
            visibleWorldW = viewW,
            visibleWorldH = viewH,
            isNightOrDusk = sunElevNow <= 0.16f
        )

        val isUltraOrHigher = effectiveHdShaderLevel.isUltraOrHigher

        // Musim & Badai Salju Musim Dingin berjalan di SEMUA tingkat grafik (Off..Max),
        // dengan kolisi salju langsung pada atap & dinding kayu gubuk Sarang NPC.
        seasonController.step(
            dtMs = clampedDtMs,
            season = activeSeason,
            currentZone = currentZoneNow,
            cameraOriginX = cameraSnapshot.cameraOriginX,
            cameraOriginY = cameraSnapshot.cameraOriginY,
            visibleWorldW = viewW,
            visibleWorldH = viewH,
            groundSurfaceWorldY = groundSurfaceWorldY,
            blizzardBoost = activeSeason == WorldSeason.WINTER && weatherOverrideMode == WeatherOverrideMode.RAIN,
            weatherOverrideMode = weatherOverrideMode,
            shelterBounds = world.nestShelter
        )

        // Fisika tumpukan salju deformabel & proyek pembangunan Snowman oleh beberapa NPC roaming.
        snowPhysicsController.step(
            dtSec = dtSec,
            world = world,
            activeSeason = activeSeason,
            snowstormIntensity = seasonController.snowstormIntensity
        )
        val snowmanFeedback = snowmanController.step(
            dtSec = dtSec,
            world = world,
            activeSeason = activeSeason,
            schedulePhase = AmbientSchedule.resolvePhase(daySeconds, seasonController.isSnowstormActive),
            snowstormIntensity = seasonController.snowstormIntensity,
            snowPhysics = snowPhysicsController,
            npcs = animalNpcController.npcs,
            playerX = playerBody.posX,
            playerY = playerBody.posY,
            playerVx = playerBody.vx,
            playerJustLanded = playerLandedThisFrame,
            playerLandedSpeed = playerLandedSpeedThisFrame
        )
        if (snowmanFeedback.emitPuff) {
            particlePool.emitSnowmanBuildPuff(
                originX = snowmanFeedback.puffX,
                originY = snowmanFeedback.puffY,
                celebration = snowmanFeedback.puffCelebration
            )
            if (snowmanFeedback.puffCelebration) {
                sfxSink.onJump()
            }
        }

        // Jejak kaki hewan NPC roaming di tumpukan salju dan cipratan di genangan air hujan.
        npcSurfaceStepAccumMs += clampedDtMs
        if (npcSurfaceStepAccumMs >= NPC_SURFACE_STEP_INTERVAL_MS) {
            npcSurfaceStepAccumMs = 0f
            val npcs = animalNpcController.npcs
            for (i in npcs.indices) {
                val npc = npcs[i]
                if (!npc.isEarthResident || npc.isAirborne) continue
                if (npc.behavior == AmbientAnimalState.WALK ||
                    npc.behavior == AmbientAnimalState.RUN ||
                    npc.controlledBySnowmanBuild
                ) {
                    val npcVx = if (npc.facingRight) npc.moveSpeedPxPerSec else -npc.moveSpeedPxPerSec
                    if (snowPhysicsController.hasVisibleSnow()) {
                        snowPhysicsController.applyFootprintCompression(
                            worldX = npc.x,
                            worldY = npc.y,
                            groundSurfaceWorldY = groundSurfaceWorldY,
                            footHalfWidthWorld = 6.5f,
                            velocityX = npcVx,
                            pressure = 0.28f
                        )
                    }
                    if (rainPuddlesEnabled && rainPuddleController.hasVisiblePuddles()) {
                        val npcSplashed = rainPuddleController.onEntityFootstep(
                            worldX = npc.x,
                            worldY = npc.y,
                            groundSurfaceWorldY = groundSurfaceWorldY,
                            moveSpeedAbs = npc.moveSpeedPxPerSec,
                            isPlayer = false
                        )
                        if (npcSplashed) {
                            particlePool.emitPuddleSplash(
                                originX = npc.x,
                                originY = groundSurfaceWorldY,
                                moveVx = npcVx,
                                intensity = 0.35f
                            )
                        }
                    }
                }
            }
        }

        // Interaksi Hearth Bot (Bot Penghangat) saat badai salju aktif:
        // menyala terang & memancarkan kehangatan saat pemain mendekat.
        val stormActiveAfterStep = seasonController.snowstormIntensity > 0.05f
        val nearHearth = stormActiveAfterStep &&
            abs(playerBody.posX - world.hearthBotX) <= HEARTH_WARMTH_RADIUS_X &&
            abs(playerBody.posY - world.hearthBotY) <= HEARTH_WARMTH_RADIUS_Y
        isPlayerNearHearthBot = nearHearth
        playerWarmthLevel = if (nearHearth) {
            (playerWarmthLevel + 1.65f * dtSec).coerceAtMost(1f)
        } else {
            (playerWarmthLevel - 0.75f * dtSec).coerceAtLeast(0f)
        }
        if (stormActiveAfterStep) {
            hearthParticleAccumMs += clampedDtMs
            val intervalMs = if (nearHearth) HEARTH_PARTICLE_WARMING_MS else HEARTH_PARTICLE_IDLE_MS
            if (hearthParticleAccumMs >= intervalMs) {
                hearthParticleAccumMs = 0f
                particlePool.emitHearthWarmthParticles(
                    hearthX = world.hearthBotX,
                    hearthY = world.hearthBotY,
                    playerX = playerBody.posX,
                    playerY = playerBody.posY,
                    isWarmingPlayer = nearHearth
                )
            }
        } else {
            hearthParticleAccumMs = 0f
        }

        // Cuaca dinamis (hujan cair, lantai basah, kabut subuh, petir global) aktif di ULTRA, EXTREME & MAX;
        // di BALANCED angin tetap berembus halus untuk animasi rumput & kain.
        if (isUltraOrHigher) {
            val dawnFactorNow = CelestialOrbitMath.earthDawnFactor(sunAngleNow)
            weatherController.step(
                dtMs = clampedDtMs,
                currentZone = currentZoneNow,
                dawnFactor = dawnFactorNow,
                overrideMode = weatherOverrideMode,
                reduceFlashing = reduceFlashing,
                cameraOriginX = cameraSnapshot.cameraOriginX,
                cameraOriginY = cameraSnapshot.cameraOriginY,
                visibleWorldW = viewW,
                visibleWorldH = viewH,
                groundSurfaceWorldY = groundSurfaceWorldY,
                activeSeason = activeSeason,
                snowstormIntensity = seasonController.snowstormIntensity,
                onRaindropLanded = if (rainPuddlesEnabled) {
                    { impactX -> rainPuddleController.onRaindropImpact(impactX) }
                } else {
                    null
                }
            )
            val boltSeedNow = weatherController.lightningBoltSeed
            if (boltSeedNow != lastLightningBoltSeed) {
                lastLightningBoltSeed = boltSeedNow
                if (!reduceFlashing && weatherController.globalLightningFlash > 0.2f) {
                    addTrauma(0.14f, reduceCameraShake)
                }
            }
        } else {
            if (weatherController.rainIntensity > 0f || weatherController.wetness > 0f || weatherController.activeRainCount() > 0) {
                weatherController.clear()
            }
            if (effectiveHdShaderLevel != HdShaderLevel.OFF) {
                weatherController.stepWind(
                    dtMs = clampedDtMs,
                    snowstormIntensity = seasonController.snowstormIntensity
                )
            }
        }

        // Genangan air hujan interaktif khusus EXTREME & MAX saat hujan di zona Bumi.
        rainPuddleController.step(
            dtSec = dtSec,
            world = world,
            enabled = rainPuddlesEnabled,
            rainIntensity = weatherController.rainIntensity,
            activeSeason = activeSeason
        )

        botParticleAccumMs += clampedDtMs
        if (botParticleAccumMs >= ParticlePool.BOT_AMBIENT_TICK_MS) {
            botParticleAccumMs -= ParticlePool.BOT_AMBIENT_TICK_MS
            if (botParticleAccumMs > ParticlePool.BOT_AMBIENT_TICK_MS) {
                botParticleAccumMs = 0f
            }
            for (i in nodes.indices) {
                val n = nodes[i]
                particlePool.emitBotStatusParticle(
                    botX = n.pedestalX,
                    botY = n.pedestalY,
                    skin = n.assignedSkin,
                    status = n.status,
                    isSessionMissing = n.isSessionMissing
                )
            }
        }
        val nearYggdrasilForHeal = WorldMovementMath.isWithinYggdrasilRange(
            playerX = playerBody.posX,
            playerY = playerBody.posY,
            world = world,
            radiusX = 96f,
            toleranceY = 64f
        )
        val effectiveWallDir = when {
            playerBody.wallContactDir != 0 -> playerBody.wallContactDir
            justWallJumpedInFrame -> wallJumpDirInFrame
            else -> 0
        }
        val hellEvents = hellBattleController.step(
            dtSec = dtSec,
            world = world,
            playerX = playerBody.posX,
            playerY = playerBody.posY,
            playerVx = playerBody.vx,
            playerVy = playerBody.vy,
            playerGrounded = playerBody.grounded,
            isNearYggdrasil = nearYggdrasilForHeal,
            playerWallClinging = playerBody.isWallClinging,
            playerWallClimbing = playerBody.isWallClimbing,
            playerWallDir = effectiveWallDir,
            playerJustWallJumped = justWallJumpedInFrame,
            playerBlockedClimbWall = blockedClimbWallInFrame,
            playerJustAirJumped = justAirJumpedInFrame,
            playerJustTurnedAround = justTurnedAroundInFrame
        )
        lastHellEvents = hellEvents
        val hellCues = hellEvents.audioCues
        val anyBossMusicActive = fishingBossMusicActive || hellCues.bossBgmActive
        sfxSink.onBossBattleMusicChanged(anyBossMusicActive)
        if (anyBossMusicActive) {
            sfxSink.onTickBossMusicDucking()
        }
        if (hellCues.bossRoar) sfxSink.onBossEmerge(isSaga = true)
        if (hellCues.bossSlam) sfxSink.onHellBossSlam()
        if (hellCues.bossDefeated) sfxSink.onBossCatch(isSaga = true)
        if (hellCues.heroHurt) sfxSink.onHellHeroHurt()
        if (hellCues.morphBurst) sfxSink.onHellMorph()
        if (hellCues.buffApplied) sfxSink.onHellBuff()
        if (hellCues.debuffApplied) sfxSink.onHellDebuff()
        if (hellCues.energySurge) sfxSink.onHellEnergySurge()
        if (hellEvents.cameraTrauma > 0f) {
            addTrauma(hellEvents.cameraTrauma, reduceCameraShake)
        }
        if (hellEvents.heroDiedNow) {
            // Kembalikan Devil ke Bumi (dekat Pohon Yggdrasil) saat kalah di Neraka!
            inputController.clearAll()
            playerBody.posX = world.spawnX
            playerBody.posY = world.spawnY
            playerBody.vx = 0f
            playerBody.vy = 0f
            playerPose.x = world.spawnX
            playerPose.y = world.spawnY
            cameraSnapped = false
        }
        hellHudSyncAccumMs += clampedDtMs
        val urgentHellSync = hellEvents.enteredBattleModeNow ||
            hellEvents.exitedBattleModeNow ||
            hellEvents.heroDiedNow ||
            hellEvents.goldAwarded > 0 ||
            hellEvents.yggdrasilHealedFullNow
        val syncIntervalMs = if (hellBattleController.isChargingAttack) 32f else 65f
        if (urgentHellSync || hellHudSyncAccumMs >= syncIntervalMs) {
            hellHudSyncAccumMs = 0f
            val nextSnap = hellBattleController.buildHudSnapshot()
            if (hellHudState.value != nextSnap) {
                hellHudState.value = nextSnap
            }
        }
        particlePool.step(clampedDtMs)
    }

    fun computeSquashScaleX(): Float {
        if (squashProgressMs >= SQUASH_DURATION_MS) return 1f
        val t = (squashProgressMs / SQUASH_DURATION_MS).coerceIn(0f, 1f)
        val damped = sin(t * PI).toFloat() * (1f - t * 0.5f)
        return 1f + 0.14f * damped
    }

    fun computeSquashScaleY(): Float {
        if (squashProgressMs >= SQUASH_DURATION_MS) return 1f
        val t = (squashProgressMs / SQUASH_DURATION_MS).coerceIn(0f, 1f)
        val damped = sin(t * PI).toFloat() * (1f - t * 0.5f)
        return 1f - 0.12f * damped
    }

    companion object {
        const val MAX_STEPS_PER_FRAME = 4
        private const val MAX_FRAME_DT_MS = 66.7f
        private const val SQUASH_DURATION_MS = 180f
        private const val FOOTSTEP_DUST_INTERVAL_MS = 160f
        private const val NPC_SURFACE_STEP_INTERVAL_MS = 140f
        private const val MIN_LANDING_SFX_SPEED = 60f
        private const val CAMERA_TARGET_OFFSET_Y = 26f
        internal const val HEARTH_WARMTH_RADIUS_X = 92f
        internal const val HEARTH_WARMTH_RADIUS_Y = 72f
        private const val HEARTH_PARTICLE_IDLE_MS = 220f
        private const val HEARTH_PARTICLE_WARMING_MS = 105f
    }
}

/**
 * Rute utama ber-state untuk dunia platformer *Hell Kingdom* yang menghubungkan [WorldViewModel],
 * pemuatan atlas sprite & pemanggangan chunk `16 × 16`, polling `tmux 1.8s`, haptik, dan navigasi.
 */
@Composable
fun WorldRoute(
    viewModel: WorldViewModel,
    onOpenTerminal: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSettingsHub: () -> Unit = {},
    hapticFeedback: (WorldFeedbackCue) -> Unit = {},
    worldSfxSink: WorldSfxSink = WorldSfxSink.None,
    onOpenSingleUpload: (preferredAgent: String?, availableAgents: List<String>, statuses: Map<String, AgentStatus>) -> Unit = { _, _, _ -> },
    onOpenOutbox: (preferredAgent: String?, availableAgents: List<String>) -> Unit = { _, _ -> },
    onAgentSnapshotUpdated: (availableAgents: List<String>, statuses: Map<String, AgentStatus>) -> Unit = { _, _ -> },
    activeUploadCount: Int = 0,
    onOpenBrowser: () -> Unit = {},
    activeTunnelCount: Int = 0,
    butlerSummary: ButlerSummary = ButlerSummary(),
    onOpenButler: () -> Unit = {},
    onOpenYggdrasil: () -> Unit = {},
    onOpenHomeDirectory: () -> Unit = {},
    outboxHighlightAgents: Set<String> = emptySet(),
    outboxReactionPulse: Pair<String, Long>? = null,
    isRatatoskrBubbleHidden: Boolean = false,
    onHideRatatoskrBubble: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val latestOpenTerminal by rememberUpdatedState(onOpenTerminal)
    val latestOnOpenButler by rememberUpdatedState(onOpenButler)
    val latestOnOpenYggdrasil by rememberUpdatedState(onOpenYggdrasil)
    val latestOnOpenOutbox by rememberUpdatedState(onOpenOutbox)
    val latestHaptic by rememberUpdatedState(hapticFeedback)

    DisposableEffect(viewModel, worldSfxSink) {
        viewModel.simulationState.sfxSink = worldSfxSink
        onDispose {
            worldSfxSink.onBossBattleMusicChanged(false)
            if (viewModel.simulationState.sfxSink === worldSfxSink) {
                viewModel.simulationState.sfxSink = WorldSfxSink.None
            }
        }
    }

    var spriteBundle by remember { mutableStateOf<WorldSpriteBundle?>(null) }
    var bakedTileMap by remember { mutableStateOf<BakedTileMap?>(null) }

    val requiredCapacity = maxOf(
        RealmLayout.BASE_BOOTH_CAPACITY,
        maxOf(uiState.agentNodes.size + 1, uiState.allRosterEntries.size)
    )
    val worldLayout = remember(requiredCapacity) {
        RealmLayout.build(requiredCapacity)
    }
    LaunchedEffect(worldLayout.spawnX) {
        val sim = viewModel.simulationState
        val deltaX = worldLayout.spawnX - sim.lastSyncedWorldSpawnX
        if (abs(deltaX) > 0.5f) {
            sim.fishingController.cancel()
            sim.playerBody.posX += deltaX
            sim.playerPose.x = sim.playerBody.posX
            sim.lastReportedPlayerX = sim.playerBody.posX
            sim.cameraSnapped = false
            sim.lastSyncedWorldSpawnX = worldLayout.spawnX
            viewModel.onPlayerPositionUpdated(sim.playerBody.posX, sim.playerBody.posY)
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    viewModel.setForegroundActive(true)
                    viewModel.refreshSeasonCalendar()
                }
                Lifecycle.Event.ON_STOP -> viewModel.setForegroundActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val alreadyStarted = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        viewModel.setForegroundActive(alreadyStarted)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setForegroundActive(false)
        }
    }

    val availableAgentsSnapshot = remember(uiState.agentNodes, uiState.allRosterEntries) {
        (uiState.agentNodes.map { it.sessionName } +
            uiState.allRosterEntries.map { it.sessionName })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    val agentStatusesSnapshot = remember(uiState.agentNodes) {
        uiState.agentNodes.associate { it.sessionName to it.status }
    }
    val latestAvailableAgents by rememberUpdatedState(availableAgentsSnapshot)
    LaunchedEffect(availableAgentsSnapshot, agentStatusesSnapshot) {
        onAgentSnapshotUpdated(availableAgentsSnapshot, agentStatusesSnapshot)
    }

    LaunchedEffect(context) {
        try {
            val loader = SpriteAtlasLoader(DefaultAppDispatchers)
            spriteBundle = loader.loadWorldBundle(context)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.e(WORLD_SCREEN_TAG, "Gagal memuat bundel atlas sprite dunia: ${ex.message}", ex)
        }
    }

    LaunchedEffect(worldLayout, spriteBundle) {
        try {
            bakedTileMap = withContext(DefaultAppDispatchers.default) {
                TileMapRenderer.bake(
                    tileMap = worldLayout.tileMap,
                    tileset = spriteBundle?.tileset
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ex: Exception) {
            SafeLogger.e(WORLD_SCREEN_TAG, "Gagal memanggang chunk tilemap Seven Sins Realm: ${ex.message}", ex)
        }
    }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.feedbackCues.collect { cue ->
                latestHaptic(cue)
            }
        }
    }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.openTerminalEvents.collect { sessionName ->
                latestOpenTerminal(sessionName)
            }
        }
    }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.openButlerEvents.collect {
                latestOnOpenButler()
            }
        }
    }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.openYggdrasilEvents.collect {
                latestOnOpenYggdrasil()
            }
        }
    }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.openErebusEvents.collect {
                latestOnOpenOutbox(null, latestAvailableAgents)
            }
        }
    }

    WorldScreen(
        uiState = uiState,
        worldLayout = worldLayout,
        spriteBundle = spriteBundle,
        bakedTileMap = bakedTileMap,
        onPlayerPositionChanged = viewModel::onPlayerPositionUpdated,
        onActionPressed = viewModel::onActionPressed,
        onBotTapped = viewModel::onBotTapped,
        onEmptyBoothTapped = viewModel::onEmptyBoothTapped,
        onOpenTerminalConfirmed = viewModel::onOpenTerminalConfirmed,
        onDismissBotModal = viewModel::onDismissBotModal,
        onQuickReplyDraftChanged = viewModel::onQuickReplyDraftChanged,
        onQuickReply = viewModel::onQuickReply,
        onOpenCreateSessionDialog = { suggested -> viewModel.onOpenCreateSessionDialog(suggested) },
        onDismissCreateSessionDialog = viewModel::onDismissCreateSessionDialog,
        onCreateAgentSession = { name, workdir, skin, variant ->
            viewModel.onCreateAgentSession(name, workdir, skin, variant)
        },
        onReviveMissingSession = viewModel::onReviveMissingSession,
        onRemoveMissingSession = viewModel::onRemoveMissingSession,
        onDeleteAgent = viewModel::onDeleteAgent,
        onChangeAgentAppearance = viewModel::onChangeAgentAppearance,
        onOpenRosterSheet = viewModel::onOpenRosterSheet,
        onDismissRosterSheet = viewModel::onDismissRosterSheet,
        onRetryNow = viewModel::onRetryNow,
        onTrustHostKey = viewModel::onTrustHostKey,
        onResetHostKeyPin = viewModel::onResetHostKeyPin,
        onDismissHostKeyDialogs = viewModel::onDismissHostKeyDialogs,
        onDismissBanner = viewModel::onDismissBanner,
        onMaxLowFpsWarning = viewModel::onMaxLowFpsWarning,
        onControlHaptic = { latestHaptic(WorldFeedbackCue.CONTROL_TICK) },
        onOpenSettings = onOpenSettings,
        onOpenSettingsHub = onOpenSettingsHub,
        onRefreshProjectDirectories = viewModel::onRefreshProjectDirectories,
        onRespawnToHome = {
            viewModel.simulationState.respawnToSpawn(worldLayout)
            viewModel.onRespawnToHome()
            viewModel.onPlayerPositionUpdated(worldLayout.spawnX, worldLayout.spawnY)
        },
        simulation = viewModel.simulationState,
        activeUploadCount = activeUploadCount,
        onOpenSingleUpload = { preferredAgent ->
            val target = preferredAgent ?: uiState.activeBotSessionName ?: uiState.modalBotSessionName
            onOpenSingleUpload(target, availableAgentsSnapshot, agentStatusesSnapshot)
        },
        onOpenBrowser = onOpenBrowser,
        activeTunnelCount = activeTunnelCount,
        butlerSummary = butlerSummary,
        onOpenButler = onOpenButler,
        onOpenYggdrasil = onOpenYggdrasil,
        onOpenOutbox = { preferredAgent ->
            onOpenOutbox(preferredAgent, availableAgentsSnapshot)
        },
        onOpenHomeDirectory = onOpenHomeDirectory,
        onCreateProjectDirectory = viewModel::onCreateProjectDirectory,
        onClearCreateProjectDirectoryError = viewModel::clearCreateProjectDirectoryError,
        outboxHighlightAgents = outboxHighlightAgents,
        outboxReactionPulse = outboxReactionPulse,
        isRatatoskrBubbleHidden = isRatatoskrBubbleHidden,
        onHideRatatoskrBubble = onHideRatatoskrBubble,
        onEquipInventoryItem = viewModel::onEquipInventoryItem,
        onPlaceFishAtDining = viewModel::onPlaceFishAtDining,
        onFishCaught = viewModel::onFishCaught,
        onFishingRuntimeSync = viewModel::onFishingRuntimeSync,
        onDiningFishCountChanged = viewModel::onDiningFishCountChanged,
        onHellBattleCoinsEarned = viewModel::onHellBattleCoinsEarned,
        onHellBattleNotice = viewModel::onHellBattleNotice,
        onFishingRackTapped = {
            viewModel.onFishingRackTapped(
                viewModel.simulationState.playerBody.posX,
                viewModel.simulationState.playerBody.posY
            )
        },
        onDiningTableTapped = {
            viewModel.onDiningTableTapped(
                viewModel.simulationState.playerBody.posX,
                viewModel.simulationState.playerBody.posY
            )
        },
        onLakeTapped = {
            viewModel.onLakeTapped(
                viewModel.simulationState.playerBody.posX,
                viewModel.simulationState.playerBody.posY
            )
        },
        onBaitShopTapped = { viewModel.onBaitShopTapped() },
        onDismissBaitShop = viewModel::onDismissBaitShop,
        onSellFish = viewModel::onSellFish,
        onSellCommonRareFish = viewModel::onSellCommonRareFish,
        onBuyBait = viewModel::onBuyBait,
        onSelectBait = viewModel::onSelectBait,
        onClaimDailyFreeBait = { viewModel.onClaimDailyFreeBait() },
        onBuyFishingRod = viewModel::onBuyFishingRod,
        onEquipFishingRod = viewModel::onEquipFishingRod,
        onConvertFishToChibiPet = viewModel::onConvertFishToChibiPet,
        onToggleChibiPetActive = viewModel::onToggleChibiPetActive,
        onTakeRodFromRack = viewModel::onTakeRodFromRack,
        onStowRodToRack = viewModel::onStowRodToRack,
        onDismissRodRack = viewModel::onDismissRodRack
    )
}

/**
 * Layar stateless & preview-friendly *Seven Sins Realm* lengkap dengan engine platformer fixed-timestep `60 Hz`,
 * latar parallax 3-zona (*Neraka / Bumi / Surga*), tilemap chunked `16 × 16`, wearables karakter,
 * *Speech Bubble*, kontrol multitouch, serta dialog agen.
 */
@Composable
fun WorldScreen(
    uiState: WorldUiState,
    worldLayout: RealmWorld,
    spriteBundle: WorldSpriteBundle?,
    bakedTileMap: BakedTileMap?,
    onPlayerPositionChanged: (Float, Float) -> Unit,
    onActionPressed: (Float, Float) -> Unit,
    onBotTapped: (String) -> Unit,
    onEmptyBoothTapped: (BoothSlot) -> Unit,
    onOpenTerminalConfirmed: (String) -> Unit,
    onDismissBotModal: () -> Unit,
    onQuickReplyDraftChanged: (String) -> Unit,
    onQuickReply: (sessionName: String, text: String, pressEnter: Boolean) -> Unit,
    onOpenCreateSessionDialog: (String) -> Unit,
    onDismissCreateSessionDialog: () -> Unit,
    onCreateAgentSession: (name: String, workdir: String, skin: CharacterSkin, variant: PaletteVariant) -> Unit,
    onReviveMissingSession: (sessionName: String, workdir: String) -> Unit,
    onRemoveMissingSession: (String) -> Unit,
    onChangeAgentAppearance: (sessionName: String, skin: CharacterSkin?, variant: PaletteVariant?, visible: Boolean?) -> Unit,
    onOpenRosterSheet: () -> Unit,
    onDismissRosterSheet: () -> Unit,
    onRetryNow: () -> Unit,
    onTrustHostKey: (HostKeyPin) -> Unit,
    onResetHostKeyPin: (host: String, port: Int) -> Unit,
    onDismissHostKeyDialogs: () -> Unit,
    onDismissBanner: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSettingsHub: () -> Unit = {},
    modifier: Modifier = Modifier,
    onMaxLowFpsWarning: (Int) -> Unit = {},
    onControlHaptic: () -> Unit = {},
    onDeleteAgent: (String) -> Unit = onRemoveMissingSession,
    onRefreshProjectDirectories: () -> Unit = {},
    onRespawnToHome: (() -> Unit)? = null,
    simulation: WorldSimulationState = remember { WorldSimulationState() },
    activeUploadCount: Int = 0,
    onOpenSingleUpload: (String?) -> Unit = {},
    onOpenBrowser: () -> Unit = {},
    activeTunnelCount: Int = 0,
    butlerSummary: ButlerSummary = ButlerSummary(),
    onOpenButler: () -> Unit = {},
    onOpenYggdrasil: () -> Unit = {},
    onOpenOutbox: (String?) -> Unit = {},
    onOpenHomeDirectory: () -> Unit = {},
    onCreateProjectDirectory: ((parentPath: String, folderName: String, onSuccess: (String) -> Unit) -> Unit)? = null,
    onClearCreateProjectDirectoryError: () -> Unit = {},
    outboxHighlightAgents: Set<String> = emptySet(),
    outboxReactionPulse: Pair<String, Long>? = null,
    isRatatoskrBubbleHidden: Boolean = false,
    onHideRatatoskrBubble: () -> Unit = {},
    onEquipInventoryItem: (String) -> Unit = {},
    onPlaceFishAtDining: (FishSpecies) -> Unit = {},
    onFishCaught: (FishSpecies, Int, Int, String?) -> Unit = { _, _, _, _ -> },
    onFishingRuntimeSync: (FishingPhase, String?, Boolean) -> Unit = { _, _, _ -> },
    onDiningFishCountChanged: (Int) -> Unit = {},
    onHellBattleCoinsEarned: (Int, String?) -> Unit = { _, _ -> },
    onHellBattleNotice: (String, Boolean) -> Unit = { _, _ -> },
    onFishingRackTapped: () -> Unit = {},
    onDiningTableTapped: () -> Unit = {},
    onLakeTapped: () -> Unit = {},
    onBaitShopTapped: () -> Unit = {},
    onDismissBaitShop: () -> Unit = {},
    onSellFish: (FishSpecies, Int) -> Unit = { _, _ -> },
    onSellCommonRareFish: () -> Unit = {},
    onBuyBait: (FishingBaitType, Boolean) -> Unit = { _, _ -> },
    onSelectBait: (FishingBaitType) -> Unit = {},
    onClaimDailyFreeBait: () -> Unit = {},
    onBuyFishingRod: (FishingRodTier) -> Unit = {},
    onEquipFishingRod: (FishingRodTier) -> Unit = {},
    onConvertFishToChibiPet: (FishSpecies) -> Unit = {},
    onToggleChibiPetActive: (FishSpecies) -> Unit = {},
    onTakeRodFromRack: (FishingRodTier) -> Unit = {},
    onStowRodToRack: (FishingRodTier) -> Unit = {},
    onDismissRodRack: () -> Unit = {}
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    var isHeaderHidden by rememberSaveable { mutableStateOf(uiState.worldHeaderHiddenByDefault) }
    var previousHeaderDefault by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(uiState.worldHeaderHiddenByDefault) {
        val prev = previousHeaderDefault
        previousHeaderDefault = uiState.worldHeaderHiddenByDefault
        if (prev != null && prev != uiState.worldHeaderHiddenByDefault) {
            isHeaderHidden = uiState.worldHeaderHiddenByDefault
        }
    }

    var isHeaderMenuOpen by rememberSaveable { mutableStateOf(false) }

    var inventoryModeName by rememberSaveable {
        mutableStateOf(
            if (uiState.worldInventoryHiddenByDefault) {
                InventoryBarMode.HIDDEN.name
            } else {
                InventoryBarMode.HOTBAR.name
            }
        )
    }
    var previousInventoryDefault by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(uiState.worldInventoryHiddenByDefault) {
        val prev = previousInventoryDefault
        previousInventoryDefault = uiState.worldInventoryHiddenByDefault
        if (prev != null && prev != uiState.worldInventoryHiddenByDefault) {
            inventoryModeName = if (uiState.worldInventoryHiddenByDefault) {
                InventoryBarMode.HIDDEN.name
            } else {
                InventoryBarMode.HOTBAR.name
            }
        }
    }
    val inventoryMode = InventoryBarMode.fromStoredName(inventoryModeName)
    val lifecycleOwner = LocalLifecycleOwner.current

    val effectiveRespawnToHome: () -> Unit = onRespawnToHome ?: {
        simulation.respawnToSpawn(worldLayout)
        onPlayerPositionChanged(worldLayout.spawnX, worldLayout.spawnY)
    }

    var previousZone by remember { mutableStateOf<WorldZone?>(null) }
    var bannerZone by remember { mutableStateOf(uiState.currentZone) }
    var showZoneBanner by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.currentZone) {
        val prev = previousZone
        previousZone = uiState.currentZone
        if (prev != null && prev != uiState.currentZone) {
            bannerZone = uiState.currentZone
            showZoneBanner = true
            delay(1_250L)
            showZoneBanner = false
        }
    }

    var isLifecycleStarted by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner, simulation) {
        simulation.resumeFishingIfPaused()
        if (simulation.fishingController.isActive) {
            onFishingRuntimeSync(simulation.fishingController.phase, null, false)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isLifecycleStarted = true
                    simulation.resumeFishingIfPaused()
                }
                Lifecycle.Event.ON_STOP -> {
                    isLifecycleStarted = false
                    simulation.inputController.clearAll()
                    simulation.markFishingPaused()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            simulation.pauseForRouteExit()
        }
    }

    val latestWorld by rememberUpdatedState(worldLayout)
    val latestIsLandscape by rememberUpdatedState(isLandscape)
    val latestNodes by rememberUpdatedState(uiState.agentNodes)
    LaunchedEffect(isLandscape) {
        simulation.isLandscapeViewport = isLandscape
    }
    val latestPositionCallback by rememberUpdatedState(onPlayerPositionChanged)
    val latestActionCallback by rememberUpdatedState(onActionPressed)
    val latestReduceShake by rememberUpdatedState(uiState.reduceCameraShake)
    val latestReduceFlashing by rememberUpdatedState(uiState.reduceFlashing)
    val latestEffectiveHdShader by rememberUpdatedState(uiState.effectiveHdShaderLevel)
    val latestWeatherOverride by rememberUpdatedState(uiState.weatherOverrideMode)
    val latestActiveSeason by rememberUpdatedState(uiState.activeSeason)
    val latestMaxLowFpsWarning by rememberUpdatedState(onMaxLowFpsWarning)
    val latestInventoryState by rememberUpdatedState(uiState.inventoryState)
    val latestFishingPhase by rememberUpdatedState(uiState.fishingPhase)
    val latestFishingOverlayOpen by rememberUpdatedState(
        uiState.showBaitShopDialog ||
            uiState.modalBotSessionName != null ||
            uiState.showRodRackDialog ||
            uiState.showRosterSheet
    )
    val latestDiningFishCount by rememberUpdatedState(uiState.diningFishCount)
    val latestOnFishCaught by rememberUpdatedState(onFishCaught)
    val latestOnFishingRuntimeSync by rememberUpdatedState(onFishingRuntimeSync)
    val latestOnDiningFishCountChanged by rememberUpdatedState(onDiningFishCountChanged)
    val latestOnHellBattleCoinsEarned by rememberUpdatedState(onHellBattleCoinsEarned)
    val latestOnHellBattleNotice by rememberUpdatedState(onHellBattleNotice)
    val latestOnControlHaptic by rememberUpdatedState(onControlHaptic)

    val hellHud = simulation.hellHudState.value
    val screenContext = LocalContext.current
    // Otomatis pindah ke Landscape saat masuk Hell Battle Mode, dan kembalikan ke orientasi normal saat keluar!
    DisposableEffect(hellHud.isBattleModeActive) {
        val hostActivity = screenContext.findHostActivity()
        if (hellHud.isBattleModeActive) {
            hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            if (hellHud.isBattleModeActive) {
                hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    LaunchedEffect(simulation, uiState.agentNodes) {
        latestPositionCallback(simulation.playerBody.posX, simulation.playerBody.posY)
    }

    var previousErrorCount by remember { mutableIntStateOf(0) }
    val currentErrorCount = uiState.agentNodes.count { it.status == AgentStatus.ERROR }
    LaunchedEffect(currentErrorCount, uiState.reduceCameraShake) {
        if (currentErrorCount > previousErrorCount) {
            simulation.addTrauma(0.45f, uiState.reduceCameraShake)
        }
        previousErrorCount = currentErrorCount
    }

    LaunchedEffect(outboxReactionPulse) {
        val pulse = outboxReactionPulse ?: return@LaunchedEffect
        val targetNode = latestNodes.firstOrNull { it.sessionName == pulse.first }
        if (targetNode != null) {
            simulation.particlePool.emitOutboxReactionSparkles(
                originX = targetNode.pedestalX,
                originY = targetNode.pedestalY
            )
        } else {
            simulation.particlePool.emitOutboxReactionSparkles(
                originX = simulation.playerBody.posX,
                originY = simulation.playerBody.posY
            )
        }
    }

    // Loop simulasi 60 Hz via withFrameNanos; berhenti seketika saat ON_STOP untuk hemat baterai.
    LaunchedEffect(isLifecycleStarted) {
        if (!isLifecycleStarted) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val rawDtMs = (frameNanos - lastNanos) / 1_000_000f
                lastNanos = frameNanos

                val nodes = latestNodes
                val allIdle = nodes.all { it.status == AgentStatus.IDLE || it.status == AgentStatus.OFFLINE }
                val idleMillis = System.currentTimeMillis() - simulation.lastUserActivityWallMs
                val hasActiveInput = simulation.inputController.hasActiveMovementInput()
                val shouldThrottle30Fps = allIdle &&
                    simulation.playerBody.grounded &&
                    !simulation.playerBody.inWater &&
                    !hasActiveInput &&
                    !simulation.livingInteraction.isAnyInteractionActive &&
                    !simulation.seasonController.isSnowstormActive &&
                    !simulation.fishingController.isActive &&
                    simulation.fishingController.catchCelebrateRemainingSec <= 0f &&
                    !simulation.fishingController.isKrakenVisible &&
                    !simulation.diningFeastController.hasFish &&
                    !simulation.torchLighterController.isBusyLightingTorches &&
                    !simulation.hellBattleController.isBattleModeActive &&
                    !simulation.hellBattleController.isHealingAtYggdrasil &&
                    simulation.hellBattleController.deathTimeoutRemainingSec <= 0f &&
                    !simulation.isZoomAnimating &&
                    idleMillis >= IDLE_THROTTLE_AFTER_MS

                if (shouldThrottle30Fps) {
                    simulation.throttleSkipFrame = !simulation.throttleSkipFrame
                    if (simulation.throttleSkipFrame) {
                        return@withFrameNanos
                    }
                }

                val invNow = latestInventoryState
                simulation.stepFrame(
                    rawDtMs = rawDtMs,
                    world = latestWorld,
                    nodes = nodes,
                    reduceCameraShake = latestReduceShake,
                    daySeconds = CelestialOrbitMath.currentLocalSecondsOfDay(),
                    effectiveHdShaderLevel = latestEffectiveHdShader,
                    weatherOverrideMode = latestWeatherOverride,
                    reduceFlashing = latestReduceFlashing,
                    activeSeason = latestActiveSeason,
                    isHoldingFishingRod = invNow.isHoldingFishingRod,
                    isHoldingDefaultSwords = invNow.isHoldingDefaultSwords,
                    heldFishSpecies = invNow.heldFishSpecies,
                    activeChibiPets = invNow.activeChibiPets,
                    isFishingOverlayOpen = latestFishingOverlayOpen
                )
                if (simulation.lastStepWallJumped) {
                    latestOnControlHaptic()
                }
                val caughtNow = simulation.lastStepCaughtFish
                if (caughtNow != null) {
                    latestOnFishCaught(
                        caughtNow,
                        simulation.lastStepCaughtCount,
                        simulation.lastStepBonusCoins,
                        simulation.lastStepFishingNotice
                    )
                } else if (simulation.lastStepFishingPhase != latestFishingPhase ||
                    simulation.lastStepFishingNotice != null ||
                    simulation.lastStepBiteTriggered
                ) {
                    latestOnFishingRuntimeSync(
                        simulation.lastStepFishingPhase,
                        simulation.lastStepFishingNotice,
                        simulation.lastStepBiteTriggered
                    )
                }
                if (simulation.lastStepDiningFishCount != latestDiningFishCount) {
                    latestOnDiningFishCountChanged(simulation.lastStepDiningFishCount)
                }
                val hellEv = simulation.lastHellEvents
                if (hellEv.goldAwarded > 0) {
                    latestOnHellBattleCoinsEarned(hellEv.goldAwarded, hellEv.defeatedEnemyLabel)
                }
                if (hellEv.heroDiedNow) {
                    latestOnHellBattleNotice(
                        "Kamu gugur di Hell Battleground! Timeout 180 detik aktif — dekati Pohon Yggdrasil untuk Heal.",
                        true
                    )
                } else if (hellEv.blockedByDeathTimeoutSec > 0) {
                    val m = hellEv.blockedByDeathTimeoutSec / 60
                    val s = hellEv.blockedByDeathTimeoutSec % 60
                    val mmss = String.format(java.util.Locale.US, "%02d:%02d", m, s)
                    latestOnHellBattleNotice(
                        "Gerbang Neraka terkunci ($mmss)! Pulihkan HP di Pohon Yggdrasil.",
                        true
                    )
                } else if (hellEv.yggdrasilHealedFullNow) {
                    latestOnHellBattleNotice("Pohon Yggdrasil memulihkan HP & SP kamu hingga 100%!", false)
                }
                val portalNotice = simulation.lastStepPortalNotice
                if (portalNotice != null) {
                    latestOnHellBattleNotice(portalNotice, false)
                    simulation.lastStepPortalNotice = null
                }
                val lowFps = simulation.fpsWatchdog.recordFrame(
                    dtMs = rawDtMs,
                    isMaxModeActive = latestEffectiveHdShader == HdShaderLevel.MAX,
                    isThrottledIdle = shouldThrottle30Fps
                )
                if (lowFps != null) {
                    latestMaxLowFpsWarning(lowFps)
                }
                simulation.frameTick.longValue = simulation.frameTick.longValue + 1L

                val dx = simulation.playerBody.posX - simulation.lastReportedPlayerX
                val dy = simulation.playerBody.posY - simulation.lastReportedPlayerY
                val bdx = simulation.torchLighterController.x - simulation.lastReportedButlerX
                val bdy = simulation.torchLighterController.y - simulation.lastReportedButlerY
                if (dx * dx + dy * dy >= 2.25f || bdx * bdx + bdy * bdy >= 16f) {
                    simulation.lastReportedPlayerX = simulation.playerBody.posX
                    simulation.lastReportedPlayerY = simulation.playerBody.posY
                    simulation.lastReportedButlerX = simulation.torchLighterController.x
                    simulation.lastReportedButlerY = simulation.torchLighterController.y
                    latestPositionCallback(simulation.playerBody.posX, simulation.playerBody.posY)
                }
            }
        }
    }

    val activeBot = remember(uiState.agentNodes, uiState.activeBotSessionName) {
        uiState.agentNodes.firstOrNull { it.sessionName == uiState.activeBotSessionName }
    }
    val characterIcons = spriteBundle?.characterIcons ?: emptyMap()
    val isLakeFrozenNow = uiState.activeSeason == WorldSeason.WINTER &&
        !(uiState.inventoryState.equippedRodTier?.canFishFrozenLake ?: false)
    val handleActionPress: () -> Unit = {
        if (simulation.livingInteraction.isPlayerGrabbed) {
            simulation.livingInteraction.registerEscapeTap()
            onControlHaptic()
        } else if (simulation.hellBattleController.isBattleModeActive) {
            val portalMsg = simulation.tryUseFallenThronePortal(worldLayout, uiState.reduceCameraShake)
            if (portalMsg != null) {
                onHellBattleNotice(portalMsg, false)
                onPlayerPositionChanged(simulation.playerBody.posX, simulation.playerBody.posY)
                onControlHaptic()
            } else {
                latestActionCallback(simulation.playerBody.posX, simulation.playerBody.posY)
            }
        } else {
            val isFishingOrSanctuaryAction = simulation.fishingController.isActive ||
                uiState.isNearFishingRack ||
                (uiState.isNearDining && uiState.inventoryState.heldFishSpecies != null) ||
                (uiState.isNearLakeShore && uiState.inventoryState.isHoldingFishingRod)
            if (!isFishingOrSanctuaryAction) {
                simulation.triggerActionFeedback(
                    atDoor = uiState.isPlayerAtDoor,
                    emitSwordBurst = uiState.inventoryState.isHoldingDefaultSwords
                )
            }
            latestActionCallback(simulation.playerBody.posX, simulation.playerBody.posY)
        }
    }

    val handleFallenThronePortalTap: (Boolean) -> Unit = { isExitPortal ->
        if (isExitPortal && simulation.hellBattleController.isFallenThroneDuelActive) {
            latestOnHellBattleNotice("Portal tersegel! Kalahkan Fallen King untuk keluar!", true)
        } else {
            val portalMsg = simulation.tryUseFallenThronePortal(worldLayout, latestReduceShake)
            if (portalMsg != null) {
                latestOnHellBattleNotice(portalMsg, false)
                latestPositionCallback(simulation.playerBody.posX, simulation.playerBody.posY)
                latestOnControlHaptic()
            } else {
                latestOnHellBattleNotice("Dekati portal untuk berpindah ruangan!", false)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RoxBgVoid)
            .then(
                if (isLandscape || hellHud.isBattleModeActive) {
                    Modifier.imePadding()
                } else {
                    Modifier
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .imePadding()
                }
            )
    ) {
        if (hellHud.isBattleModeActive) {
            // ── BATTLE MODE (OTOMATIS LANDSCAPE + UI MINIMALIS ARPG!) ──
            Box(modifier = Modifier.fillMaxSize()) {
                WorldPlatformerViewport(
                    uiState = uiState,
                    worldLayout = worldLayout,
                    spriteBundle = spriteBundle,
                    bakedTileMap = bakedTileMap,
                    simulation = simulation,
                    isLandscape = true,
                    onBotTapped = onBotTapped,
                    onEmptyBoothTapped = onEmptyBoothTapped,
                    onDoorTapped = { sessionName ->
                        simulation.triggerActionFeedback(atDoor = true)
                        onOpenTerminalConfirmed(sessionName)
                    },
                    onHardwareAction = handleActionPress,
                    onWhiteDoorTapped = effectiveRespawnToHome,
                    butlerSummary = butlerSummary,
                    isButlerBubbleHidden = true,
                    onButlerTapped = onOpenButler,
                    onHideButlerBubble = onHideRatatoskrBubble,
                    onYggdrasilTapped = onOpenYggdrasil,
                    activeUploadCount = activeUploadCount,
                    onErebusTapped = { onOpenOutbox(null) },
                    outboxHighlightAgents = outboxHighlightAgents,
                    onFishingRackTapped = onFishingRackTapped,
                    onDiningTableTapped = onDiningTableTapped,
                    onLakeTapped = onLakeTapped,
                    onBaitShopTapped = onBaitShopTapped,
                    onFallenThronePortalTapped = handleFallenThronePortalTap,
                    modifier = Modifier.fillMaxSize()
                )

                HellBattlegroundHudOverlay(
                    hud = hellHud,
                    hellActors = spriteBundle?.hellActors,
                    onMoveLeftChanged = { held ->
                        simulation.inputController.setActionHeld(GameAction.MOVE_LEFT, held)
                    },
                    onMoveRightChanged = { held ->
                        simulation.inputController.setActionHeld(GameAction.MOVE_RIGHT, held)
                    },
                    onJumpHeldChanged = { held ->
                        simulation.inputController.setActionHeld(GameAction.JUMP, held)
                        if (held) onControlHaptic()
                    },
                    onAttackPressed = {
                        val isShadow = simulation.hellBattleController.activeForm == HellHeroForm.NIGHTBORNE
                        val res = simulation.hellBattleController.triggerBasicAttack(
                            playerX = simulation.playerBody.posX,
                            playerY = simulation.playerBody.posY,
                            facingRight = simulation.playerBody.facingRight
                        )
                        if (res.triggered) {
                            simulation.sfxSink.onHellAttack(isShadow = isShadow)
                            if (res.landedCrit) simulation.sfxSink.onHellCritHit()
                            if (res.cameraTrauma > 0f) simulation.addTrauma(res.cameraTrauma, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    onAttackHeldChanged = { held ->
                        val isShadow = simulation.hellBattleController.activeForm == HellHeroForm.NIGHTBORNE
                        val res = simulation.hellBattleController.setAttackHeld(
                            held = held,
                            playerX = simulation.playerBody.posX,
                            playerY = simulation.playerBody.posY,
                            facingRight = simulation.playerBody.facingRight
                        )
                        if (res.triggered) {
                            simulation.sfxSink.onHellAttack(isShadow = isShadow)
                            if (res.wasChargedAttack) {
                                simulation.sfxSink.onHellCritHit()
                                simulation.sfxSink.onHellSkill(isShadow = isShadow)
                            } else if (res.landedCrit) {
                                simulation.sfxSink.onHellCritHit()
                            }
                            if (res.cameraTrauma > 0f) simulation.addTrauma(res.cameraTrauma, uiState.reduceCameraShake)
                            onControlHaptic()
                        }
                        simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                    },
                    onDashPressed = {
                        val res = simulation.hellBattleController.triggerDash(
                            playerX = simulation.playerBody.posX,
                            playerY = simulation.playerBody.posY,
                            facingRight = simulation.playerBody.facingRight
                        )
                        if (res.triggered) {
                            simulation.sfxSink.onHellDash()
                            if (res.wasPerfectDodge) {
                                simulation.sfxSink.onHellCritHit()
                                simulation.sfxSink.onHellMagicSpell()
                            } else if (res.landedCrit) {
                                simulation.sfxSink.onHellCritHit()
                            }
                            if (res.cameraTrauma > 0f) simulation.addTrauma(res.cameraTrauma, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    onSkillPressed = {
                        val isShadow = simulation.hellBattleController.activeForm == HellHeroForm.NIGHTBORNE
                        val res = simulation.hellBattleController.triggerSkill(
                            playerX = simulation.playerBody.posX,
                            playerY = simulation.playerBody.posY,
                            facingRight = simulation.playerBody.facingRight
                        )
                        if (res.triggered) {
                            simulation.sfxSink.onHellSkill(isShadow = isShadow)
                            if (res.landedCrit) simulation.sfxSink.onHellCritHit()
                            if (res.cameraTrauma > 0f) simulation.addTrauma(res.cameraTrauma, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    onMagicPressed = {
                        val res = simulation.hellBattleController.triggerMagicSpell(
                            playerX = simulation.playerBody.posX,
                            playerY = simulation.playerBody.posY,
                            facingRight = simulation.playerBody.facingRight
                        )
                        if (res.triggered) {
                            simulation.sfxSink.onHellMagicSpell()
                            if (res.landedCrit) simulation.sfxSink.onHellCritHit()
                            if (res.cameraTrauma > 0f) simulation.addTrauma(res.cameraTrauma, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    onUltPressed = {
                        val res = simulation.hellBattleController.triggerUltimate(
                            playerX = simulation.playerBody.posX,
                            playerY = simulation.playerBody.posY,
                            facingRight = simulation.playerBody.facingRight
                        )
                        if (res.triggered) {
                            simulation.sfxSink.onHellUlt()
                            if (res.landedCrit) simulation.sfxSink.onHellCritHit()
                            if (res.cameraTrauma > 0f) simulation.addTrauma(res.cameraTrauma, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    onSwapFormPressed = {
                        if (simulation.hellBattleController.requestSwapForm(
                                playerX = simulation.playerBody.posX,
                                playerY = simulation.playerBody.posY
                            )
                        ) {
                            simulation.sfxSink.onHellMorph()
                            simulation.addTrauma(0.24f, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    onSelectHeroForm = { form ->
                        if (simulation.hellBattleController.selectHeroForm(form)) {
                            simulation.sfxSink.onHellMorph()
                            simulation.addTrauma(0.24f, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    onTogglePause = {
                        simulation.hellBattleController.setPaused(!simulation.hellBattleController.isPaused)
                        simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                    },
                    onSelectDifficulty = { newDiff ->
                        simulation.hellBattleController.setDifficulty(newDiff, worldLayout)
                        simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                        onControlHaptic()
                    },
                    onExitHellToEarth = {
                        // Keluar Hell -> Morph kembali ke Devil biasa di tepi Bumi + orientasi normal!
                        val exitX = worldLayout.zoneBounds.hellEndWorldX + 48f
                        val exitY = worldLayout.spawnY
                        simulation.inputController.clearAll()
                        simulation.playerBody.posX = exitX
                        simulation.playerBody.posY = exitY
                        simulation.playerBody.vx = 0f
                        simulation.playerBody.vy = 0f
                        simulation.playerPose.x = exitX
                        simulation.playerPose.y = exitY
                        simulation.cameraSnapped = false
                        simulation.hellBattleController.exitBattleMode(exitX, exitY)
                        simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                        onPlayerPositionChanged(exitX, exitY)
                    },
                    onEnergySurgePressed = {
                        val res = simulation.hellBattleController.triggerEnergyOverdrive(
                            playerX = simulation.playerBody.posX,
                            playerY = simulation.playerBody.posY,
                            facingRight = simulation.playerBody.facingRight
                        )
                        if (res.triggered) {
                            simulation.sfxSink.onHellEnergySurge()
                            if (res.landedCrit) simulation.sfxSink.onHellCritHit()
                            if (res.cameraTrauma > 0f) simulation.addTrauma(res.cameraTrauma, uiState.reduceCameraShake)
                            simulation.hellHudState.value = simulation.hellBattleController.buildHudSnapshot()
                            onControlHaptic()
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else if (!isLandscape) {
            Column(modifier = Modifier.fillMaxSize()) {
                WorldHudAnimatedTopBar(
                    uiState = uiState,
                    isLandscape = false,
                    isHeaderHidden = isHeaderHidden,
                    isMenuOpen = isHeaderMenuOpen,
                    onToggleMenu = { isHeaderMenuOpen = !isHeaderMenuOpen },
                    onHideHeader = { isHeaderHidden = true },
                    onRetryNow = onRetryNow,
                    onOpenSettings = onOpenSettings
                )

                GrowtopiaBannerStrip(
                    message = uiState.bannerMessage,
                    isError = uiState.isBannerError,
                    hasConfiguredProfile = uiState.hasConfiguredProfile,
                    onOpenSettings = onOpenSettings,
                    onDismiss = onDismissBanner
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                ) {
                    WorldPlatformerViewport(
                        uiState = uiState,
                        worldLayout = worldLayout,
                        spriteBundle = spriteBundle,
                        bakedTileMap = bakedTileMap,
                        simulation = simulation,
                        isLandscape = false,
                        onBotTapped = onBotTapped,
                        onEmptyBoothTapped = onEmptyBoothTapped,
                        onDoorTapped = { sessionName ->
                            simulation.triggerActionFeedback(atDoor = true)
                            onOpenTerminalConfirmed(sessionName)
                        },
                        onHardwareAction = handleActionPress,
                        onWhiteDoorTapped = effectiveRespawnToHome,
                        butlerSummary = butlerSummary,
                        isButlerBubbleHidden = isRatatoskrBubbleHidden,
                        onButlerTapped = onOpenButler,
                        onHideButlerBubble = onHideRatatoskrBubble,
                        onYggdrasilTapped = onOpenYggdrasil,
                        activeUploadCount = activeUploadCount,
                        onErebusTapped = { onOpenOutbox(null) },
                        outboxHighlightAgents = outboxHighlightAgents,
                        onFishingRackTapped = onFishingRackTapped,
                        onDiningTableTapped = onDiningTableTapped,
                        onLakeTapped = onLakeTapped,
                        onBaitShopTapped = onBaitShopTapped,
                        onFallenThronePortalTapped = handleFallenThronePortalTap,
                        modifier = Modifier.fillMaxSize()
                    )

                    RealmZoneTransitionBanner(
                        zone = bannerZone,
                        visible = showZoneBanner,
                        reduceFlashing = uiState.reduceFlashing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = if (isHeaderHidden) 56.dp else 8.dp, start = 8.dp, end = 8.dp)
                    )

                    if (isHeaderHidden) {
                        GrowtopiaCollapsedHeaderBar(
                            uiState = uiState,
                            isMenuOpen = isHeaderMenuOpen,
                            onShowHeader = { isHeaderHidden = false },
                            onToggleMenu = { isHeaderMenuOpen = !isHeaderMenuOpen },
                            butlerSummary = butlerSummary,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 6.dp)
                        )
                    }

                    GrowtopiaInventoryBar(
                        inventoryState = uiState.inventoryState,
                        inventoryItems = spriteBundle?.inventoryItems,
                        mode = inventoryMode,
                        isLandscape = false,
                        isNearDining = uiState.isNearDining,
                        onModeChanged = { inventoryModeName = it.name },
                        onSelectItem = onEquipInventoryItem,
                        onPlaceHeldFishAtDining = onPlaceFishAtDining,
                        onSelectBait = onSelectBait,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                horizontal = 8.dp,
                                vertical = if (inventoryMode == InventoryBarMode.HIDDEN) 0.dp else 4.dp
                            )
                    )
                }

                if (activeBot != null) {
                    QuickReplyOverlayBar(
                        agent = activeBot,
                        draftText = uiState.quickReplyDraft,
                        isSending = uiState.isQuickReplySending,
                        onDraftChanged = onQuickReplyDraftChanged,
                        onSendQuickReply = onQuickReply,
                        onOpenModal = onBotTapped,
                        onAttachFile = { sessionName -> onOpenSingleUpload(sessionName) },
                        onOpenOutbox = { sessionName -> onOpenOutbox(sessionName) }
                    )
                }

                GrowtopiaControlsOverlay(
                    inputController = simulation.inputController,
                    nearbyBot = activeBot,
                    nearbyEmptyBooth = uiState.focusedEmptyBooth,
                    isPlayerAtDoor = uiState.isPlayerAtDoor,
                    activeDoorSessionName = uiState.activeDoorSessionName,
                    leftHandedDpad = uiState.leftHandedDpad,
                    isLandscape = false,
                    uiAtlas = spriteBundle?.ui,
                    onActionTriggered = handleActionPress,
                    onHapticTick = onControlHaptic,
                    isNearButler = uiState.isNearButler,
                    isNearYggdrasil = uiState.isNearYggdrasil,
                    isNearErebus = uiState.isNearErebus,
                    isPlayerGrabbed = simulation.isPlayerGrabbedState.value,
                    fishingPhase = uiState.fishingPhase,
                    isFishSurging = simulation.isFishSurgingState.value,
                    isNearFishingRack = uiState.isNearFishingRack,
                    hasFishingRod = uiState.inventoryState.hasFishingRod,
                    isHoldingFishingRod = uiState.inventoryState.isHoldingFishingRod,
                    heldFishName = uiState.inventoryState.heldFishSpecies?.displayName,
                    isNearDining = uiState.isNearDining,
                    isNearLakeShore = uiState.isNearLakeShore,
                    isLakeFrozen = isLakeFrozenNow
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                WorldPlatformerViewport(
                    uiState = uiState,
                    worldLayout = worldLayout,
                    spriteBundle = spriteBundle,
                    bakedTileMap = bakedTileMap,
                    simulation = simulation,
                    isLandscape = true,
                    onBotTapped = onBotTapped,
                    onEmptyBoothTapped = onEmptyBoothTapped,
                    onDoorTapped = { sessionName ->
                        simulation.triggerActionFeedback(atDoor = true)
                        onOpenTerminalConfirmed(sessionName)
                    },
                    onHardwareAction = handleActionPress,
                    onWhiteDoorTapped = effectiveRespawnToHome,
                    butlerSummary = butlerSummary,
                    isButlerBubbleHidden = isRatatoskrBubbleHidden,
                    onButlerTapped = onOpenButler,
                    onHideButlerBubble = onHideRatatoskrBubble,
                    onYggdrasilTapped = onOpenYggdrasil,
                    activeUploadCount = activeUploadCount,
                    onErebusTapped = { onOpenOutbox(null) },
                    outboxHighlightAgents = outboxHighlightAgents,
                    onFishingRackTapped = onFishingRackTapped,
                    onDiningTableTapped = onDiningTableTapped,
                    onLakeTapped = onLakeTapped,
                    onBaitShopTapped = onBaitShopTapped,
                    onFallenThronePortalTapped = handleFallenThronePortalTap,
                    modifier = Modifier.fillMaxSize()
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                ) {
                    WorldHudAnimatedTopBar(
                        uiState = uiState,
                        isLandscape = true,
                        isHeaderHidden = isHeaderHidden,
                        isMenuOpen = isHeaderMenuOpen,
                        onToggleMenu = { isHeaderMenuOpen = !isHeaderMenuOpen },
                        onHideHeader = { isHeaderHidden = true },
                        onRetryNow = onRetryNow,
                        onOpenSettings = onOpenSettings
                    )
                    if (isHeaderHidden) {
                        GrowtopiaCollapsedHeaderBar(
                            uiState = uiState,
                            isMenuOpen = isHeaderMenuOpen,
                            onShowHeader = { isHeaderHidden = false },
                            onToggleMenu = { isHeaderMenuOpen = !isHeaderMenuOpen },
                            butlerSummary = butlerSummary,
                            modifier = Modifier
                                .align(Alignment.End)
                                .padding(top = 6.dp, end = 6.dp)
                        )
                    }
                    GrowtopiaBannerStrip(
                        message = uiState.bannerMessage,
                        isError = uiState.isBannerError,
                        hasConfiguredProfile = uiState.hasConfiguredProfile,
                        onOpenSettings = onOpenSettings,
                        onDismiss = onDismissBanner
                    )
                    RealmZoneTransitionBanner(
                        zone = bannerZone,
                        visible = showZoneBanner,
                        reduceFlashing = uiState.reduceFlashing,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 6.dp)
                    )
                }

                if (activeBot != null) {
                    QuickReplyOverlayBar(
                        agent = activeBot,
                        draftText = uiState.quickReplyDraft,
                        isSending = uiState.isQuickReplySending,
                        onDraftChanged = onQuickReplyDraftChanged,
                        onSendQuickReply = onQuickReply,
                        onOpenModal = onBotTapped,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 390.dp)
                            .padding(bottom = 12.dp),
                        onAttachFile = { sessionName -> onOpenSingleUpload(sessionName) },
                        onOpenOutbox = { sessionName -> onOpenOutbox(sessionName) }
                    )
                }

                GrowtopiaControlsOverlay(
                    inputController = simulation.inputController,
                    nearbyBot = activeBot,
                    nearbyEmptyBooth = uiState.focusedEmptyBooth,
                    isPlayerAtDoor = uiState.isPlayerAtDoor,
                    activeDoorSessionName = uiState.activeDoorSessionName,
                    leftHandedDpad = uiState.leftHandedDpad,
                    isLandscape = true,
                    uiAtlas = spriteBundle?.ui,
                    onActionTriggered = handleActionPress,
                    onHapticTick = onControlHaptic,
                    isNearButler = uiState.isNearButler,
                    isNearYggdrasil = uiState.isNearYggdrasil,
                    isNearErebus = uiState.isNearErebus,
                    isPlayerGrabbed = simulation.isPlayerGrabbedState.value,
                    fishingPhase = uiState.fishingPhase,
                    isFishSurging = simulation.isFishSurgingState.value,
                    isNearFishingRack = uiState.isNearFishingRack,
                    hasFishingRod = uiState.inventoryState.hasFishingRod,
                    isHoldingFishingRod = uiState.inventoryState.isHoldingFishingRod,
                    heldFishName = uiState.inventoryState.heldFishSpecies?.displayName,
                    isNearDining = uiState.isNearDining,
                    isNearLakeShore = uiState.isNearLakeShore,
                    isLakeFrozen = isLakeFrozenNow,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )

                GrowtopiaInventoryBar(
                    inventoryState = uiState.inventoryState,
                    inventoryItems = spriteBundle?.inventoryItems,
                    mode = inventoryMode,
                    isLandscape = true,
                    isNearDining = uiState.isNearDining,
                    onModeChanged = { inventoryModeName = it.name },
                    onSelectItem = onEquipInventoryItem,
                    onPlaceHeldFishAtDining = onPlaceFishAtDining,
                    onSelectBait = onSelectBait,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            bottom = when {
                                activeBot != null -> 70.dp
                                inventoryMode == InventoryBarMode.HIDDEN -> 0.dp
                                else -> 8.dp
                            }
                        )
                )
            }
        }

        // Status ringan Overworld (Timeout Kematian 180s / Yggdrasil Healing bar — tanpa tombol attack/skill!)
        HellOverworldStatusOverlay(
            hud = hellHud,
            modifier = Modifier.align(Alignment.TopStart)
        )

        // Animasi transisi sinematik saat Switch Mode Overworld <-> Battle Mode!
        HellSwitchModeTransitionOverlay(
            hud = hellHud,
            modifier = Modifier.fillMaxSize()
        )
    }

    if (isHeaderMenuOpen) {
        GrowtopiaHeaderPopupMenu(
            uiState = uiState,
            isLandscape = isLandscape,
            isHeaderHidden = isHeaderHidden,
            onDismiss = { isHeaderMenuOpen = false },
            onRetryNow = {
                isHeaderMenuOpen = false
                onRetryNow()
            },
            onSelectAgentQuickly = { sessionName ->
                isHeaderMenuOpen = false
                onBotTapped(sessionName)
            },
            onOpenCreateSession = {
                isHeaderMenuOpen = false
                onOpenCreateSessionDialog("")
            },
            onOpenRoster = {
                isHeaderMenuOpen = false
                onOpenRosterSheet()
            },
            onOpenSettingsHub = {
                isHeaderMenuOpen = false
                onOpenSettingsHub()
            },
            onOpenSettings = {
                isHeaderMenuOpen = false
                onOpenSettings()
            },
            onRespawnToHome = {
                isHeaderMenuOpen = false
                effectiveRespawnToHome()
            },
            onOpenSingleUpload = {
                isHeaderMenuOpen = false
                onOpenSingleUpload(null)
            },
            activeUploadCount = activeUploadCount,
            onOpenOutbox = {
                isHeaderMenuOpen = false
                onOpenOutbox(null)
            },
            onOpenBrowser = {
                isHeaderMenuOpen = false
                onOpenBrowser()
            },
            activeTunnelCount = activeTunnelCount,
            onOpenButler = {
                isHeaderMenuOpen = false
                onOpenButler()
            },
            butlerSummary = butlerSummary,
            onOpenYggdrasil = {
                isHeaderMenuOpen = false
                onOpenYggdrasil()
            },
            onOpenHomeDirectory = {
                isHeaderMenuOpen = false
                onOpenHomeDirectory()
            }
        )
    }

    val isSshConnected = uiState.connectionState is ConnectionState.Connected
    val existingSessionNames = remember(uiState.agentNodes, uiState.allRosterEntries) {
        (uiState.agentNodes.map { it.sessionName } + uiState.allRosterEntries.map { it.sessionName }).distinct()
    }

    val modalBot = remember(uiState.agentNodes, uiState.modalBotSessionName) {
        uiState.agentNodes.firstOrNull { it.sessionName == uiState.modalBotSessionName }
    }
    if (modalBot != null) {
        BotInteractModalDialog(
            agent = modalBot,
            draftText = uiState.quickReplyDraft,
            isSending = uiState.isQuickReplySending,
            onDraftChanged = onQuickReplyDraftChanged,
            onDismiss = onDismissBotModal,
            onOpenTerminal = onOpenTerminalConfirmed,
            onQuickReply = onQuickReply,
            onReviveSession = onReviveMissingSession,
            onRemoveMissingSession = onRemoveMissingSession,
            onDeleteAgent = onDeleteAgent,
            onChangeAppearance = onChangeAgentAppearance,
            projectDirectories = uiState.projectDirectories,
            isLoadingProjectDirectories = uiState.isLoadingProjectDirectories,
            projectDirectoriesError = uiState.projectDirectoriesError,
            isConnected = isSshConnected,
            onRefreshProjectDirectories = onRefreshProjectDirectories,
            onAttachFile = { sessionName -> onOpenSingleUpload(sessionName) },
            onOpenOutbox = { sessionName -> onOpenOutbox(sessionName) }
        )
    }

    if (uiState.showCreateSessionDialog) {
        CreateAgentSessionDialog(
            suggestedName = uiState.createDialogSuggestedName,
            suggestedSkin = uiState.createDialogSuggestedSkin,
            suggestedVariant = uiState.createDialogSuggestedVariant,
            dialogNonce = uiState.createDialogNonce,
            initialWorkdir = uiState.createDialogInitialWorkdir,
            onDismiss = onDismissCreateSessionDialog,
            onCreateSession = onCreateAgentSession,
            projectDirectories = uiState.projectDirectories,
            isLoadingProjectDirectories = uiState.isLoadingProjectDirectories,
            projectDirectoriesError = uiState.projectDirectoriesError,
            isConnected = isSshConnected,
            existingSessionNames = existingSessionNames,
            onRefreshProjectDirectories = onRefreshProjectDirectories,
            isCreatingDirectory = uiState.isCreatingProjectDirectory,
            createDirectoryError = uiState.createProjectDirectoryError,
            onCreateDirectory = onCreateProjectDirectory,
            onClearCreateDirectoryError = onClearCreateProjectDirectoryError
        )
    }

    if (uiState.showRosterSheet) {
        AgentRosterDialog(
            entries = uiState.allRosterEntries,
            onDismiss = onDismissRosterSheet,
            onOpenTerminal = onOpenTerminalConfirmed,
            onCreateNewClicked = { onOpenCreateSessionDialog("") },
            onReviveMissing = { name ->
                val rememberedDir = uiState.allRosterEntries
                    .firstOrNull { it.sessionName == name }
                    ?.workdir
                    ?.takeIf { it.isNotBlank() }
                    ?: "~"
                onReviveMissingSession(name, rememberedDir)
            },
            onRemoveEntry = onRemoveMissingSession,
            onDeleteAgent = onDeleteAgent,
            onChangeAppearance = onChangeAgentAppearance,
            characterIcons = characterIcons
        )
    }

    if (uiState.showBaitShopDialog) {
        BaitShopDialog(
            inventoryState = uiState.inventoryState,
            inventoryItems = spriteBundle?.inventoryItems,
            fishermanPortrait = spriteBundle?.fishermanAtlas?.iconBitmap,
            onSellFish = onSellFish,
            onSellCommonRareFish = onSellCommonRareFish,
            onBuyBait = onBuyBait,
            onSelectBait = onSelectBait,
            onClaimDailyFreeBait = onClaimDailyFreeBait,
            onBuyRod = onBuyFishingRod,
            onEquipRod = onEquipFishingRod,
            onDismiss = onDismissBaitShop,
            chibiPetIcons = spriteBundle?.chibiPetIcons.orEmpty(),
            onConvertFishToChibiPet = onConvertFishToChibiPet,
            onToggleChibiPetActive = onToggleChibiPetActive,
            reduceFlashing = uiState.reduceFlashing,
            onEvolutionRitualCue = { isReveal, isSaga ->
                if (isReveal) {
                    simulation.sfxSink.onBossCatch(isSaga = isSaga)
                } else {
                    simulation.sfxSink.onGodRodCast()
                }
            }
        )
    }

    if (uiState.showRodRackDialog) {
        RodRackDialog(
            inventoryState = uiState.inventoryState,
            inventoryItems = spriteBundle?.inventoryItems,
            onTakeRod = onTakeRodFromRack,
            onStowRod = onStowRodToRack,
            onDismiss = onDismissRodRack
        )
    }

    WorldHostKeyDialogs(
        pendingPin = uiState.pendingHostKeyPin,
        mismatchInfo = uiState.hostKeyMismatchInfo,
        onTrustPin = onTrustHostKey,
        onResetMismatchPin = onResetHostKeyPin,
        onDismiss = onDismissHostKeyDialogs
    )
}

@Composable
private fun WorldHudAnimatedTopBar(
    uiState: WorldUiState,
    isLandscape: Boolean,
    isHeaderHidden: Boolean,
    isMenuOpen: Boolean,
    onToggleMenu: () -> Unit,
    onHideHeader: () -> Unit,
    onRetryNow: () -> Unit,
    onOpenSettings: () -> Unit
) {
    AnimatedVisibility(
        visible = !isHeaderHidden,
        enter = fadeIn(tween(durationMillis = 150)) + expandVertically(tween(durationMillis = 150)),
        exit = fadeOut(tween(durationMillis = 150)) + shrinkVertically(tween(durationMillis = 150))
    ) {
        GrowtopiaTopHudBar(
            uiState = uiState,
            isLandscape = isLandscape,
            isMenuOpen = isMenuOpen,
            onToggleMenu = onToggleMenu,
            onHideHeader = onHideHeader,
            onRetryNow = onRetryNow,
            onOpenSettings = onOpenSettings
        )
    }
}

@Composable
private fun WorldPlatformerViewport(
    uiState: WorldUiState,
    worldLayout: RealmWorld,
    spriteBundle: WorldSpriteBundle?,
    bakedTileMap: BakedTileMap?,
    simulation: WorldSimulationState,
    isLandscape: Boolean,
    onBotTapped: (String) -> Unit,
    onEmptyBoothTapped: (BoothSlot) -> Unit,
    onDoorTapped: (String) -> Unit,
    onHardwareAction: () -> Unit,
    onWhiteDoorTapped: () -> Unit = {},
    butlerSummary: ButlerSummary = ButlerSummary(),
    isButlerBubbleHidden: Boolean = false,
    onButlerTapped: () -> Unit = {},
    onHideButlerBubble: () -> Unit = {},
    onYggdrasilTapped: () -> Unit = {},
    activeUploadCount: Int = 0,
    onErebusTapped: () -> Unit = {},
    outboxHighlightAgents: Set<String> = emptySet(),
    onFishingRackTapped: () -> Unit = {},
    onDiningTableTapped: () -> Unit = {},
    onLakeTapped: () -> Unit = {},
    onBaitShopTapped: () -> Unit = {},
    onFallenThronePortalTapped: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val latestWorld by rememberUpdatedState(worldLayout)
    val latestIsLandscape by rememberUpdatedState(isLandscape)
    val latestNodes by rememberUpdatedState(uiState.agentNodes)
    LaunchedEffect(isLandscape) {
        simulation.isLandscapeViewport = isLandscape
    }
    val latestBooths by rememberUpdatedState(worldLayout.booths)
    val latestOnBotTapped by rememberUpdatedState(onBotTapped)
    val latestOnEmptyBoothTapped by rememberUpdatedState(onEmptyBoothTapped)
    val latestOnDoorTapped by rememberUpdatedState(onDoorTapped)
    val latestHardwareAction by rememberUpdatedState(onHardwareAction)
    val latestOnWhiteDoorTapped by rememberUpdatedState(onWhiteDoorTapped)
    val latestOnButlerTapped by rememberUpdatedState(onButlerTapped)
    val latestOnYggdrasilTapped by rememberUpdatedState(onYggdrasilTapped)
    val latestOnErebusTapped by rememberUpdatedState(onErebusTapped)
    val latestOnFishingRackTapped by rememberUpdatedState(onFishingRackTapped)
    val latestOnDiningTableTapped by rememberUpdatedState(onDiningTableTapped)
    val latestOnLakeTapped by rememberUpdatedState(onLakeTapped)
    val latestOnBaitShopTapped by rememberUpdatedState(onBaitShopTapped)
    val latestOnFallenThronePortalTapped by rememberUpdatedState(onFallenThronePortalTapped)
    val hardwareActionDown = remember { booleanArrayOf(false) }
    val hdShaderPipeline = remember { HdShaderPipeline() }
    val lakeWaterRenderer = remember { LakeWaterRenderer() }
    val isMaxNormalMapActive = uiState.effectiveHdShaderLevel.isExtremeOrMax &&
        hdShaderPipeline.supportsMaxRenderEffects
    LaunchedEffect(isMaxNormalMapActive, spriteBundle) {
        if (isMaxNormalMapActive && spriteBundle != null) {
            hdShaderPipeline.normalMapCache.ensureBuiltForBundle(spriteBundle)
        } else {
            hdShaderPipeline.releaseMaxCaches()
        }
    }
    DisposableEffect(hdShaderPipeline) {
        onDispose {
            hdShaderPipeline.releaseMaxCaches()
        }
    }
    val textMeasurer = rememberTextMeasurer()
    val playerNameTextStyle = remember {
        TextStyle(
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
    }
    val playerNameLayout = remember(uiState.playerDisplayName, playerNameTextStyle, textMeasurer) {
        textMeasurer.measure(
            text = uiState.playerDisplayName,
            style = playerNameTextStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
    val escapePromptLayout = remember(playerNameTextStyle, textMeasurer) {
        textMeasurer.measure(
            text = "SAYAP DIGIGIT! TAP / TAHAN!",
            style = playerNameTextStyle,
            maxLines = 1,
            softWrap = false
        )
    }
    val hearthWarmthBadgeLayout = remember(playerNameTextStyle, textMeasurer) {
        textMeasurer.measure(
            text = "HANGAT +",
            style = playerNameTextStyle,
            maxLines = 1,
            softWrap = false
        )
    }
    val fishPopupLayouts = remember(playerNameTextStyle, textMeasurer) {
        FishSpecies.entries.associateWith { fish ->
            textMeasurer.measure(
                text = "+1 ${fish.displayName} (${fish.dropRateLabel})",
                style = playerNameTextStyle,
                maxLines = 1,
                softWrap = false
            )
        }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { size ->
                val vw = size.width.toFloat()
                val vh = size.height.toFloat()
                if (vw > 1f && vh > 1f) {
                    simulation.isLandscapeViewport = isLandscape
                    val baseScale = WorldZoomMath.computeBaseIntegerWorldScale(
                        viewportW = vw,
                        viewportH = vh,
                        worldHeightPx = worldLayout.tileMap.worldHeightPx,
                        isLandscape = isLandscape
                    )
                    val clampedZoom = WorldZoomMath.clampZoomFactor(
                        rawZoom = simulation.currentZoomFactor,
                        viewportW = vw,
                        viewportH = vh,
                        baseScale = baseScale
                    )
                    simulation.currentZoomFactor = clampedZoom
                    simulation.targetZoomFactor = WorldZoomMath.clampZoomFactor(
                        rawZoom = simulation.targetZoomFactor,
                        viewportW = vw,
                        viewportH = vh,
                        baseScale = baseScale
                    )
                    val effectiveScale = (baseScale * clampedZoom).coerceAtLeast(WorldZoomMath.MIN_SAFE_WORLD_SCALE)
                    simulation.cameraSnapshot.viewportWidthPx = vw
                    simulation.cameraSnapshot.viewportHeightPx = vh
                    simulation.cameraSnapshot.worldScale = effectiveScale
                    simulation.cameraSnapshot.zoomFactor = clampedZoom
                    val viewW = (vw / effectiveScale).coerceAtLeast(64f)
                    val viewH = (vh / effectiveScale).coerceAtLeast(64f)
                    val maxZoom = WorldZoomMath.computeMaxZoomFactor(vw, vh, baseScale)
                    val tightness = WorldZoomMath.computeZoomInTightness(clampedZoom, maxZoom)
                    val targetOffsetY = WorldZoomMath.computeCharacterFocusOffsetY(tightness)
                    if (!simulation.cameraSnapped) {
                        simulation.cameraController.snapTo(
                            targetX = simulation.playerBody.posX,
                            targetY = simulation.playerBody.posY - targetOffsetY,
                            facingRight = simulation.playerBody.facingRight,
                            viewportWorldW = viewW,
                            viewportWorldH = viewH,
                            worldWidthPx = worldLayout.tileMap.worldWidthPx,
                            worldHeightPx = worldLayout.tileMap.worldHeightPx
                        )
                        simulation.cameraSnapshot.cameraOriginX = simulation.cameraController.originX
                        simulation.cameraSnapshot.cameraOriginY = simulation.cameraController.originY
                        simulation.cameraSnapped = true
                    } else {
                        simulation.cameraController.recenterOnTargetForZoom(
                            targetX = simulation.playerBody.posX,
                            targetY = simulation.playerBody.posY - targetOffsetY,
                            facingRight = simulation.playerBody.facingRight,
                            zoomInTightness = tightness,
                            viewportWorldW = viewW,
                            viewportWorldH = viewH,
                            worldWidthPx = worldLayout.tileMap.worldWidthPx,
                            worldHeightPx = worldLayout.tileMap.worldHeightPx
                        )
                        simulation.cameraSnapshot.cameraOriginX = simulation.cameraController.originX
                        simulation.cameraSnapshot.cameraOriginY = simulation.cameraController.originY
                    }
                }
            }
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val isDown = keyEvent.type == KeyEventType.KeyDown
                val isUp = keyEvent.type == KeyEventType.KeyUp
                if (!isDown && !isUp) return@onPreviewKeyEvent false
                when (keyEvent.key) {
                    Key.DirectionLeft, Key.A -> {
                        simulation.inputController.setActionHeld(GameAction.MOVE_LEFT, isDown)
                        true
                    }
                    Key.DirectionRight, Key.D -> {
                        simulation.inputController.setActionHeld(GameAction.MOVE_RIGHT, isDown)
                        true
                    }
                    Key.DirectionDown, Key.S -> {
                        simulation.inputController.setActionHeld(GameAction.MOVE_DOWN, isDown)
                        true
                    }
                    Key.Spacebar, Key.W, Key.DirectionUp -> {
                        simulation.inputController.setActionHeld(GameAction.JUMP, isDown)
                        true
                    }
                    Key.E, Key.Enter -> {
                        simulation.inputController.setActionHeld(GameAction.ACTION, isDown)
                        if (isDown && !hardwareActionDown[0]) {
                            hardwareActionDown[0] = true
                            latestHardwareAction()
                        } else if (isUp) {
                            hardwareActionDown[0] = false
                        }
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                fun handleWorldTap(offset: Offset) {
                    val snap = simulation.cameraSnapshot
                    val scale = snap.worldScale.coerceAtLeast(WorldZoomMath.MIN_SAFE_WORLD_SCALE)
                    val worldX = ((offset.x - snap.shakeOffsetX) / scale) + snap.cameraOriginX
                    val worldY = ((offset.y - snap.shakeOffsetY) / scale) + snap.cameraOriginY

                    val nodes = latestNodes
                    for (i in nodes.indices) {
                        val n = nodes[i]
                        if (abs(worldX - n.pedestalX) <= 28f &&
                            worldY in (n.pedestalY - 52f)..(n.pedestalY + 8f)
                        ) {
                            simulation.lastUserActivityWallMs = System.currentTimeMillis()
                            latestOnBotTapped(n.sessionName)
                            return
                        }
                        if (abs(worldX - n.doorX) <= 20f &&
                            worldY in (n.doorY - 52f)..(n.doorY + 6f)
                        ) {
                            simulation.lastUserActivityWallMs = System.currentTimeMillis()
                            if (n.isSessionMissing) {
                                latestOnBotTapped(n.sessionName)
                            } else {
                                latestOnDoorTapped(n.sessionName)
                            }
                            return
                        }
                    }

                    val booths = latestBooths
                    for (i in booths.indices) {
                        val booth = booths[i]
                        val occupied = nodes.any { it.slotIndex == booth.slotIndex }
                        if (!occupied &&
                            ((abs(worldX - booth.x) <= 28f && worldY in (booth.y - 48f)..(booth.y + 10f)) ||
                                (abs(worldX - booth.doorX) <= 22f && worldY in (booth.doorY - 50f)..(booth.doorY + 10f)))
                        ) {
                            simulation.lastUserActivityWallMs = System.currentTimeMillis()
                            latestOnEmptyBoothTapped(booth)
                            return
                        }
                    }

                    if (abs(worldX - latestWorld.whiteDoorX) <= 20f &&
                        worldY in (latestWorld.whiteDoorY - 38f)..(latestWorld.whiteDoorY + 8f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnWhiteDoorTapped()
                        return
                    }

                    // Ketuk langsung pada Royal Throne Portal (Entry Reaper Citadel <-> Exit Ruang Tahta 1v1)
                    if (simulation.hellBattleController.isBattleModeActive) {
                        val hitEntryPortal = abs(worldX - latestWorld.fallenThronePortalEntryX) <= 38f &&
                            worldY in (latestWorld.fallenThronePortalEntryY - 88f)..(latestWorld.fallenThronePortalEntryY + 12f)
                        val hitExitPortal = abs(worldX - latestWorld.fallenThronePortalExitX) <= 38f &&
                            worldY in (latestWorld.fallenThronePortalExitY - 88f)..(latestWorld.fallenThronePortalExitY + 12f)
                        if (hitEntryPortal || hitExitPortal) {
                            simulation.lastUserActivityWallMs = System.currentTimeMillis()
                            latestOnFallenThronePortalTapped(hitExitPortal)
                            return
                        }
                    }

                    val tapButlerX = if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.x
                    } else {
                        latestWorld.butlerX
                    }
                    val tapButlerY = if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.y
                    } else {
                        latestWorld.butlerY
                    }
                    if (abs(worldX - tapButlerX) <= 30f &&
                        worldY in (tapButlerY - 52f)..(tapButlerY + 10f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnButlerTapped()
                        return
                    }

                    if (abs(worldX - latestWorld.yggdrasilX) <= 84f &&
                        worldY in (latestWorld.yggdrasilY - 216f)..(latestWorld.yggdrasilY + 8f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnYggdrasilTapped()
                        return
                    }

                    if (abs(worldX - latestWorld.erebusX) <= 30f &&
                        worldY in (latestWorld.erebusY - 52f)..(latestWorld.erebusY + 10f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnErebusTapped()
                        return
                    }

                    // Ketuk langsung pada Mimir Shop diprioritaskan DI ATAS hitbox danau aktif agar
                    // membuka Mimir Shop saat memancing TIDAK pernah membatalkan pancing!
                    if (abs(worldX - latestWorld.baitShopX) <= 56f &&
                        worldY in (latestWorld.baitShopY - 76f)..(latestWorld.baitShopY + 8f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnBaitShopTapped()
                        return
                    }

                    if (simulation.fishingController.isActive &&
                        worldX in (latestWorld.lakeLeftWorldX - 24f)..(latestWorld.lakeRightWorldX + 24f) &&
                        worldY in (latestWorld.lakeSurfaceWorldY - 72f)..(latestWorld.lakeBottomWorldY + 16f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnLakeTapped()
                        return
                    }

                    if (abs(worldX - latestWorld.fishingRackX) <= 44f &&
                        worldY in (latestWorld.fishingRackY - 64f)..(latestWorld.fishingRackY + 10f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnFishingRackTapped()
                        return
                    }

                    if (abs(worldX - latestWorld.diningX) <= 78f &&
                        worldY in (latestWorld.diningY - 58f)..(latestWorld.diningY + 10f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnDiningTableTapped()
                        return
                    }

                    if (worldX in (latestWorld.lakeLeftWorldX - 12f)..(latestWorld.lakeRightWorldX + 24f) &&
                        worldY in (latestWorld.lakeSurfaceWorldY - 36f)..(latestWorld.lakeBottomWorldY + 12f)
                    ) {
                        simulation.lastUserActivityWallMs = System.currentTimeMillis()
                        latestOnLakeTapped()
                        return
                    }
                }

                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = true)
                    val downId = firstDown.id
                    val downPos = firstDown.position
                    var lastTapPos = downPos
                    var hadMultiTouch = false
                    var exceededSlop = false
                    var wasConsumed = firstDown.isConsumed

                    do {
                        val event = awaitPointerEvent()
                        var pressedCount = 0
                        for (i in event.changes.indices) {
                            if (event.changes[i].pressed) {
                                pressedCount++
                            }
                        }
                        if (pressedCount >= 2) {
                            hadMultiTouch = true
                            val zoomChange = event.calculateZoom()
                            if (zoomChange.isFinite() && abs(zoomChange - 1f) > 0.002f) {
                                simulation.applyPinchZoom(
                                    zoomChange = zoomChange,
                                    world = latestWorld,
                                    isLandscape = latestIsLandscape
                                )
                            }
                            for (i in event.changes.indices) {
                                val change = event.changes[i]
                                if (change.positionChanged()) {
                                    change.consume()
                                }
                            }
                        } else {
                            for (i in event.changes.indices) {
                                val change = event.changes[i]
                                if (change.id == downId) {
                                    lastTapPos = change.position
                                    if (change.isConsumed) {
                                        wasConsumed = true
                                    }
                                    if ((change.position - downPos).getDistance() > touchSlop) {
                                        exceededSlop = true
                                    }
                                }
                            }
                        }
                    } while (pressedCount > 0)

                    if (!hadMultiTouch && !exceededSlop && !wasConsumed) {
                        handleWorldTap(lastTapPos)
                    }
                }
            }
    ) {
        val useMaxRenderEffectLayers = uiState.effectiveHdShaderLevel.isExtremeOrMax &&
            hdShaderPipeline.supportsMaxRenderEffects

        fun DrawScope.drawForegroundWorldPass(
            worldScale: Float,
            visibleWorldW: Float,
            visibleWorldH: Float,
            effectiveCamX: Float,
            effectiveCamY: Float,
            currentDaySeconds: Float,
            hdShaderEnabled: Boolean,
            skipColorGradeAndVignette: Boolean
        ) {
            if (hdShaderEnabled) {
                hdShaderPipeline.drawPlanarReflections(
                    drawScope = this,
                    world = worldLayout,
                    spriteBundle = spriteBundle,
                    playerPose = simulation.playerPose,
                    agentNodes = uiState.agentNodes,
                    elapsedMs = simulation.elapsedMs
                )
            }

            // Latar katedral obsidian-emas Ruang Tahta 1v1 Fallen King (di belakang tile & aktor)
            HellBattlegroundRenderer.drawFallenThroneBackdrop(
                drawScope = this,
                controller = simulation.hellBattleController,
                world = worldLayout,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                worldScale = worldScale,
                elapsedMs = simulation.elapsedMs,
                reduceFlashing = uiState.reduceFlashing
            )

            if (bakedTileMap != null) {
                TileMapRenderer.drawVisibleWorld(
                    drawScope = this,
                    baked = bakedTileMap,
                    torches = worldLayout.torches,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    visibleWorldW = visibleWorldW,
                    visibleWorldH = visibleWorldH,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing,
                    windStrength = simulation.weatherController.windStrength,
                    windPhaseSec = simulation.weatherController.windPhaseSec,
                    enableWindSway = hdShaderEnabled && hdShaderPipeline.frameContext.features.windSwayFoliage,
                    torchLitStates = simulation.torchLighterController.torchLitStates
                )
            }

            StringstarBiomeRenderer.drawStringstarProps(
                drawScope = this,
                propsBundle = spriteBundle?.stringstarProps,
                world = worldLayout,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                visibleWorldW = visibleWorldW,
                visibleWorldH = visibleWorldH,
                worldScale = worldScale,
                elapsedMs = simulation.elapsedMs,
                reduceFlashing = uiState.reduceFlashing
            )

            val isSnowstormActiveNow = simulation.seasonController.isSnowstormActive
            val isWinterNow = uiState.activeSeason == WorldSeason.WINTER
            val schedulePhase = AmbientSchedule.resolvePhase(currentDaySeconds, isSnowstormActiveNow)

            // Lapisan belakang Danau Bumi (dasar cekungan + ikan ambien, atau lapisan Es Beku penuh saat musim Salju).
            lakeWaterRenderer.drawLakeBack(
                drawScope = this,
                world = worldLayout,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                worldScale = worldScale,
                daySeconds = currentDaySeconds,
                elapsedMs = simulation.elapsedMs,
                isFrozen = isWinterNow,
                stormIntensity = simulation.seasonController.snowstormIntensity,
                reduceFlashing = uiState.reduceFlashing,
                hdShaderLevel = uiState.effectiveHdShaderLevel,
                animatedFish = spriteBundle?.animatedFish ?: emptyMap()
            )

            val booths = worldLayout.booths
            val nodes = uiState.agentNodes
            val tileset = spriteBundle?.tileset
            val sunAngleDraw = CelestialOrbitMath.sunAngleRad(currentDaySeconds)
            val sunElevDraw = sin(sunAngleDraw.toDouble()).toFloat()

            // Genangan air hujan reflektif, pantulan planar, mahkota cipratan, & jejak sepatu basah (khusus EXTREME & MAX).
            if (hdShaderEnabled) {
                hdShaderPipeline.drawRainPuddles(
                    drawScope = this,
                    puddles = simulation.rainPuddleController,
                    weather = simulation.weatherController,
                    world = worldLayout,
                    spriteBundle = spriteBundle,
                    playerPose = simulation.playerPose,
                    isHoldingDefaultSwords = uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive,
                    animalNpcs = simulation.animalNpcController.npcs,
                    elapsedMs = simulation.elapsedMs
                )
            }

            // Lapisan belakang tumpukan salju deformabel (sebelum bayangan & karakter agar bayangan jatuh di atas salju!).
            val hasDynamicSnow = simulation.snowPhysicsController.hasVisibleSnow()
            if (hasDynamicSnow) {
                SnowSurfaceRenderer.drawSnowBack(
                    drawScope = this,
                    snow = simulation.snowPhysicsController,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    sunAngleRad = sunAngleDraw,
                    sunElev = sunElevDraw
                )
            }

            // Bayangan Pass 1 (sebelum prop latar): platform bilik, World Lock, Yggdrasil, Gubuk, Meja, Dermaga, Pintu.
            if (hdShaderEnabled) {
                hdShaderPipeline.drawEnvironmentAndPropShadows(
                    drawScope = this,
                    world = worldLayout,
                    spriteBundle = spriteBundle,
                    isSnowstormActive = isSnowstormActiveNow,
                    isWinterSnow = isWinterNow || hasDynamicSnow,
                    elapsedMs = simulation.elapsedMs
                )
            }

            // Prop dermaga kayu + lentera di tepi kanan Danau Bumi (sisi kiri Tempat Makan).
            if (worldLayout.lakeDockX + 64f >= effectiveCamX &&
                worldLayout.lakeDockX - 64f <= effectiveCamX + visibleWorldW
            ) {
                CharacterRenderer.drawSanctuaryProp(
                    drawScope = this,
                    loaded = spriteBundle?.lakeDockAtlas,
                    worldX = worldLayout.lakeDockX,
                    worldY = worldLayout.lakeDockY,
                    animName = "idle",
                    fallbackWidthPx = 64f,
                    fallbackHeightPx = 48f,
                    isNestFallback = false,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs
                )
            }

            // Gambar prop White Door di pusat Bumi (tepat di bawah blok solid Dirt Lock).
            if (worldLayout.whiteDoorX + 32f >= effectiveCamX &&
                worldLayout.whiteDoorX - 32f <= effectiveCamX + visibleWorldW
            ) {
                val atWhiteDoor = abs(simulation.playerPose.x - worldLayout.whiteDoorX) <= 20f &&
                    abs(simulation.playerPose.y - worldLayout.whiteDoorY) <= 24f
                CharacterRenderer.drawWhiteDoorProp(
                    drawScope = this,
                    tileset = tileset,
                    doorX = worldLayout.whiteDoorX,
                    doorY = worldLayout.whiteDoorY,
                    isHighlighted = atWhiteDoor,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
            }

            // Gambar seluruh prop Pintu Gerbang bilik (Hell Gate / Pearly Gate) dan hitbox bilik kosong.
            for (i in booths.indices) {
                val booth = booths[i]
                var occupyingNode: WorldAgentNode? = null
                for (j in nodes.indices) {
                    if (nodes[j].slotIndex == booth.slotIndex) {
                        occupyingNode = nodes[j]
                        break
                    }
                }
                if (booth.doorX + 32f >= effectiveCamX && booth.doorX - 32f <= effectiveCamX + visibleWorldW) {
                    val isDoorHot = occupyingNode != null &&
                        uiState.isPlayerAtDoor &&
                        uiState.activeDoorSessionName == occupyingNode.sessionName
                    val doorPropKey = when (booth.zone) {
                        WorldZone.HEAVEN -> "pearly_door"
                        WorldZone.EARTH -> "earth_door"
                        WorldZone.HELL -> "door"
                    }
                    CharacterRenderer.drawDoorProp(
                        drawScope = this,
                        tileset = tileset,
                        doorX = booth.doorX,
                        doorY = booth.doorY,
                        isHighlighted = isDoorHot,
                        isMissing = occupyingNode?.isSessionMissing == true,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing,
                        doorPropKey = doorPropKey
                    )
                }
                if (occupyingNode == null &&
                    booth.x + 40f >= effectiveCamX &&
                    booth.x - 40f <= effectiveCamX + visibleWorldW
                ) {
                    CharacterRenderer.drawEmptyBoothHitbox(
                        drawScope = this,
                        boothX = booth.x,
                        boothY = booth.y,
                        isFocused = uiState.focusedEmptyBooth?.slotIndex == booth.slotIndex,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing
                    )
                }
            }

            // Gambar Pohon Dunia Raksasa Yggdrasil di zona Bumi sisi kiri White Door (di belakang karakter).
            if (worldLayout.yggdrasilX + 112f >= effectiveCamX &&
                worldLayout.yggdrasilX - 112f <= effectiveCamX + visibleWorldW
            ) {
                val yggAtlas = spriteBundle?.yggdrasilAtlas
                val yggClip = CharacterRenderer.resolveYggdrasilAnimName(
                    season = uiState.activeSeason,
                    isHighlighted = uiState.isNearYggdrasil,
                    availableAnimations = yggAtlas?.atlas?.animations
                )
                val drewNormalYgg = yggAtlas != null &&
                    !uiState.isNearYggdrasil &&
                    hdShaderEnabled &&
                    hdShaderPipeline.tryDrawNormalLitSprite(
                        drawScope = this,
                        normalCacheKey = "yggdrasil",
                        loaded = yggAtlas,
                        worldX = worldLayout.yggdrasilX,
                        worldY = worldLayout.yggdrasilY,
                        facingRight = true,
                        animName = yggClip,
                        animElapsedMs = simulation.elapsedMs,
                        torches = worldLayout.torches,
                        world = worldLayout,
                        isSnowstormActive = isSnowstormActiveNow
                    )
                if (!drewNormalYgg) {
                    CharacterRenderer.drawYggdrasilTreeProp(
                        drawScope = this,
                        loaded = yggAtlas,
                        worldX = worldLayout.yggdrasilX,
                        worldY = worldLayout.yggdrasilY,
                        isHighlighted = uiState.isNearYggdrasil,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing,
                        season = uiState.activeSeason
                    )
                }
            }

            // Gambar lapisan belakang gubuk kayu pelindung & Sarang NPC di padang rumput sebelah kiri Yggdrasil.
            if (worldLayout.nestX + 136f >= effectiveCamX &&
                worldLayout.nestX - 136f <= effectiveCamX + visibleWorldW
            ) {
                val shelterBackAnim = if (isWinterNow || isSnowstormActiveNow) "back_snow" else "back_normal"
                spriteBundle?.npcNestShelterAtlas?.let { shelterAtlas ->
                    CharacterRenderer.drawSanctuaryProp(
                        drawScope = this,
                        loaded = shelterAtlas,
                        worldX = worldLayout.nestX,
                        worldY = worldLayout.nestY,
                        animName = shelterBackAnim,
                        fallbackWidthPx = 240f,
                        fallbackHeightPx = 120f,
                        isNestFallback = true,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs
                    )
                }
                val nestAnim = if (schedulePhase == AmbientSchedulePhase.NEST_SLEEP || isSnowstormActiveNow) {
                    "night"
                } else {
                    "idle"
                }
                CharacterRenderer.drawSanctuaryProp(
                    drawScope = this,
                    loaded = spriteBundle?.npcNestAtlas,
                    worldX = worldLayout.nestX,
                    worldY = worldLayout.nestY,
                    animName = nestAnim,
                    fallbackWidthPx = 192f,
                    fallbackHeightPx = 72f,
                    isNestFallback = true,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs
                )
                // Rak Pancingan di sisi kiri dalam Sarang NPC (berisi pancingan atau kosong bila sudah diambil).
                if (uiState.isNearFishingRack) {
                    CharacterRenderer.drawPropProximityHighlight(
                        drawScope = this,
                        worldX = worldLayout.fishingRackX,
                        worldY = worldLayout.fishingRackY,
                        widthWorldPx = 68f,
                        accentColor = androidx.compose.ui.graphics.Color(0xFFFFC82E),
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing
                    )
                }
                CharacterRenderer.drawSanctuaryProp(
                    drawScope = this,
                    loaded = spriteBundle?.fishingRackAtlas,
                    worldX = worldLayout.fishingRackX,
                    worldY = worldLayout.fishingRackY,
                    animName = if (uiState.inventoryState.hasAnyRodOnRack) "with_rod" else "empty",
                    fallbackWidthPx = 80f,
                    fallbackHeightPx = 64f,
                    isNestFallback = false,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs
                )
            }
            // Bait Shop + NPC Pak Nelayan di antara Obor tepi dermaga dan Tempat Makan (tanpa tombol/prompt apa pun!).
            if (worldLayout.baitShopX + 72f >= effectiveCamX &&
                worldLayout.baitShopX - 72f <= effectiveCamX + visibleWorldW
            ) {
                val isBaitShopOpen = BaitShopSchedule.isOpen(currentDaySeconds)
                val isPlayerNearShop = abs(simulation.playerPose.x - worldLayout.baitShopX) <= 84f
                val fishermanAnim = when {
                    uiState.showBaitShopDialog -> "offer_bait"
                    isPlayerNearShop -> "greet"
                    else -> "idle"
                }
                CharacterRenderer.drawBaitShopWithFisherman(
                    drawScope = this,
                    shopAtlas = spriteBundle?.baitShopAtlas,
                    shopFrontSheet = spriteBundle?.baitShopFrontSheet,
                    fishermanAtlas = spriteBundle?.fishermanAtlas,
                    worldX = worldLayout.baitShopX,
                    worldY = worldLayout.baitShopY,
                    isOpen = isBaitShopOpen,
                    fishermanAnimName = fishermanAnim,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs
                )
            }

            if (worldLayout.diningX + 96f >= effectiveCamX &&
                worldLayout.diningX - 96f <= effectiveCamX + visibleWorldW
            ) {
                val diningAnim = if (schedulePhase == AmbientSchedulePhase.MORNING_MEAL ||
                    simulation.diningFeastController.hasFish
                ) {
                    "meal"
                } else {
                    "idle"
                }
                if (uiState.isNearDining && uiState.inventoryState.heldFishSpecies != null) {
                    CharacterRenderer.drawPropProximityHighlight(
                        drawScope = this,
                        worldX = worldLayout.diningX,
                        worldY = worldLayout.diningY,
                        widthWorldPx = 128f,
                        accentColor = androidx.compose.ui.graphics.Color(0xFF7BF08C),
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing
                    )
                }
                CharacterRenderer.drawSanctuaryProp(
                    drawScope = this,
                    loaded = spriteBundle?.npcDiningAtlas,
                    worldX = worldLayout.diningX,
                    worldY = worldLayout.diningY,
                    animName = diningAnim,
                    fallbackWidthPx = 160f,
                    fallbackHeightPx = 64f,
                    isNestFallback = false,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs
                )
                CharacterRenderer.drawPlacedDiningFish(
                    drawScope = this,
                    diningFeast = simulation.diningFeastController,
                    inventoryItems = spriteBundle?.inventoryItems,
                    animatedFish = spriteBundle?.animatedFish ?: emptyMap(),
                    diningX = worldLayout.diningX,
                    diningY = worldLayout.diningY,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
            }

            val butlerBusyNow = simulation.torchLighterController.isBusyLightingTorches
            val butlerLiveX = if (butlerBusyNow) simulation.torchLighterController.x else worldLayout.butlerX
            val butlerLiveY = if (butlerBusyNow) simulation.torchLighterController.y else worldLayout.butlerY
            val butlerLiveFacingRight = if (butlerBusyNow) {
                simulation.torchLighterController.facingRight
            } else {
                simulation.playerPose.x >= butlerLiveX
            }
            val butlerLiveAnim = simulation.torchLighterController.activeAnimOverride() ?: butlerSummary.mood.animName
            val butlerLiveAnimElapsedMs = if (butlerBusyNow) {
                simulation.torchLighterController.animElapsedMs
            } else {
                simulation.elapsedMs
            }

            // Bayangan Pass 2 (SETELAH prop latar Yggdrasil, dinding kayu Gubuk, Nest, Meja Makan, & Pintu;
            // SEBELUM karakter & NPC): agar bayangan Devil, Naga, Butler, Erebus, & Bot jatuh nyata ke dinding & batang!
            if (hdShaderEnabled) {
                hdShaderPipeline.drawCharacterAndEntityShadows(
                    drawScope = this,
                    world = worldLayout,
                    spriteBundle = spriteBundle,
                    playerPose = simulation.playerPose,
                    isHoldingDefaultSwords = uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive,
                    agentNodes = nodes,
                    animalNpcs = simulation.animalNpcController.npcs,
                    snowmen = simulation.snowmanController.snowmen,
                    isSnowstormActive = isSnowstormActiveNow,
                    isWinterSnow = isWinterNow || hasDynamicSnow,
                    elapsedMs = simulation.elapsedMs,
                    butlerWorldX = butlerLiveX,
                    butlerWorldY = butlerLiveY,
                    butlerFacingRight = butlerLiveFacingRight,
                    butlerAnimName = butlerLiveAnim,
                    butlerAnimElapsedMs = butlerLiveAnimElapsedMs
                )
            }

            // Gambar seluruh Snowman kolaboratif buatan NPC roaming & bola salju yang sedang digulung.
            if (simulation.snowmanController.activeSnowmanCount() > 0 || simulation.snowmanController.isBuildInProgress) {
                SnowmanRenderer.drawSnowmenAndSnowballs(
                    drawScope = this,
                    controller = simulation.snowmanController,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    sunAngleRad = sunAngleDraw,
                    elapsedMs = simulation.elapsedMs,
                    windPhaseSec = simulation.weatherController.windPhaseSec,
                    windStrength = simulation.weatherController.windStrength
                )
            }

            if (spriteBundle != null) {
                val animalNpcs = simulation.animalNpcController.npcs
                val perchedBatIdx = simulation.livingInteraction.perchedBatIndex
                for (i in animalNpcs.indices) {
                    if (i == perchedBatIdx) continue
                    val npc = animalNpcs[i]
                    if (npc.x + 144f < effectiveCamX ||
                        npc.x - 144f > effectiveCamX + visibleWorldW
                    ) {
                        continue
                    }
                    val npcAtlas = spriteBundle.ambientAnimalAtlas(npc.spriteId) ?: continue
                    CharacterRenderer.drawCharacter(
                        drawScope = this,
                        loaded = npcAtlas,
                        worldX = npc.x,
                        worldY = npc.y,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        facingRight = npc.facingRight,
                        animName = npc.animName,
                        animElapsedMs = npc.animElapsedMs,
                        status = AgentStatus.IDLE,
                        skin = CharacterSkin.DEVIL,
                        paletteVariant = PaletteVariant.DEFAULT,
                        isHighlighted = false,
                        reduceFlashing = uiState.reduceFlashing,
                        drawShadow = !npc.isAirborne && !hdShaderPipeline.frameContext.features.dynamicCastShadows
                    )
                }

                // Gambar seluruh Bot agen pada bilik masing-masing (di belakang Devil pemain).
                for (i in nodes.indices) {
                    val node = nodes[i]
                    if (node.pedestalX + 48f < effectiveCamX ||
                        node.pedestalX - 48f > effectiveCamX + visibleWorldW
                    ) {
                        continue
                    }
                    val charAtlas = spriteBundle.characterForSkin(node.assignedSkin) ?: continue
                    val isHighlighted = node.sessionName == uiState.activeBotSessionName
                    val botAnim = CharacterRenderer.resolveAgentAnimationName(node.status, node.isSessionMissing)
                    val dissolveProgress = simulation.resolveBotSpawnDissolve(
                        sessionName = node.sessionName,
                        isSessionMissing = node.isSessionMissing
                    )
                    val useBotStatusFx = hdShaderEnabled &&
                        hdShaderPipeline.frameContext.features.botStatusShaders &&
                        node.paletteVariant == PaletteVariant.DEFAULT &&
                        charAtlas.backWearables.isEmpty() &&
                        charAtlas.frontWearables.isEmpty() &&
                        (node.status == AgentStatus.ERROR || isHighlighted || dissolveProgress < 0.995f)
                    if (useBotStatusFx) {
                        hdShaderPipeline.botStatusRenderer.drawBotWithStatusFx(
                            drawScope = this,
                            loaded = charAtlas,
                            worldX = node.pedestalX,
                            worldY = node.pedestalY,
                            cameraOriginX = effectiveCamX,
                            cameraOriginY = effectiveCamY,
                            worldScale = worldScale,
                            facingRight = simulation.playerPose.x >= node.pedestalX,
                            animName = botAnim,
                            animElapsedMs = simulation.elapsedMs,
                            status = node.status,
                            skin = node.assignedSkin,
                            isHighlighted = isHighlighted,
                            dissolveProgress = dissolveProgress,
                            reduceFlashing = uiState.reduceFlashing,
                            drawShadow = !hdShaderPipeline.frameContext.features.dynamicCastShadows
                        )
                    } else {
                        val canUseNormalBot = hdShaderEnabled &&
                            node.paletteVariant == PaletteVariant.DEFAULT &&
                            node.status != AgentStatus.ERROR &&
                            charAtlas.backWearables.isEmpty() &&
                            charAtlas.frontWearables.isEmpty()
                        val drewNormalBot = canUseNormalBot && hdShaderPipeline.tryDrawNormalLitSprite(
                            drawScope = this,
                            normalCacheKey = charAtlas.atlas.id,
                            loaded = charAtlas,
                            worldX = node.pedestalX,
                            worldY = node.pedestalY,
                            facingRight = simulation.playerPose.x >= node.pedestalX,
                            animName = botAnim,
                            animElapsedMs = simulation.elapsedMs,
                            torches = worldLayout.torches,
                            world = worldLayout,
                            isSnowstormActive = isSnowstormActiveNow
                        )
                        if (!drewNormalBot) {
                            CharacterRenderer.drawCharacter(
                                drawScope = this,
                                loaded = charAtlas,
                                worldX = node.pedestalX,
                                worldY = node.pedestalY,
                                cameraOriginX = effectiveCamX,
                                cameraOriginY = effectiveCamY,
                                worldScale = worldScale,
                                facingRight = simulation.playerPose.x >= node.pedestalX,
                                animName = botAnim,
                                animElapsedMs = simulation.elapsedMs,
                                status = node.status,
                                skin = node.assignedSkin,
                                paletteVariant = node.paletteVariant,
                                isHighlighted = isHighlighted,
                                reduceFlashing = uiState.reduceFlashing,
                                drawShadow = !hdShaderPipeline.frameContext.features.dynamicCastShadows
                            )
                        }
                    }
                }

                // Gambar NPC Butler Ratatoskr (di sebelah Yggdrasil atau berjalan menyalakan obor sore 17:00–18:00).
                val butlerAtlas = spriteBundle.butlerAtlas
                if (butlerAtlas != null) {
                    val butlerStatus = when {
                        butlerBusyNow -> AgentStatus.WORKING
                        butlerSummary.mood == ButlerMood.DISAPPOINTED -> AgentStatus.ERROR
                        butlerSummary.mood == ButlerMood.ALERT -> AgentStatus.WAITING_APPROVAL
                        butlerSummary.mood == ButlerMood.BUSY -> AgentStatus.WORKING
                        else -> AgentStatus.IDLE
                    }
                    val drewNormalButler = hdShaderEnabled &&
                        butlerStatus != AgentStatus.ERROR &&
                        butlerAtlas.backWearables.isEmpty() &&
                        butlerAtlas.frontWearables.isEmpty() &&
                        hdShaderPipeline.tryDrawNormalLitSprite(
                            drawScope = this,
                            normalCacheKey = "butler_npc",
                            loaded = butlerAtlas,
                            worldX = butlerLiveX,
                            worldY = butlerLiveY,
                            facingRight = butlerLiveFacingRight,
                            animName = butlerLiveAnim,
                            animElapsedMs = butlerLiveAnimElapsedMs,
                            torches = worldLayout.torches,
                            world = worldLayout,
                            isSnowstormActive = isSnowstormActiveNow
                        )
                    if (!drewNormalButler) {
                        CharacterRenderer.drawCharacter(
                            drawScope = this,
                            loaded = butlerAtlas,
                            worldX = butlerLiveX,
                            worldY = butlerLiveY,
                            cameraOriginX = effectiveCamX,
                            cameraOriginY = effectiveCamY,
                            worldScale = worldScale,
                            facingRight = butlerLiveFacingRight,
                            animName = butlerLiveAnim,
                            animElapsedMs = butlerLiveAnimElapsedMs,
                            status = butlerStatus,
                            skin = CharacterSkin.DEVIL,
                            paletteVariant = PaletteVariant.DEFAULT,
                            isHighlighted = uiState.isNearButler || butlerSummary.mood == ButlerMood.PROUD,
                            reduceFlashing = uiState.reduceFlashing,
                            drawShadow = !hdShaderPipeline.frameContext.features.dynamicCastShadows
                        )
                    }
                }

                // Gambar NPC Erebus (pilar ungu bermata putih) sebagai Penjaga Brankas Outbox di sisi kanan.
                val erebusAtlas = spriteBundle.erebusAtlas
                if (erebusAtlas != null) {
                    val isErebusAlert = uiState.connectionState is ConnectionState.Failed ||
                        uiState.connectionState is ConnectionState.HostKeyMismatch
                    val isErebusWorking = activeUploadCount > 0
                    val isErebusReady = outboxHighlightAgents.isNotEmpty()
                    val isErebusOffline = uiState.connectionState is ConnectionState.Disconnected
                    val erebusAnim = when {
                        isErebusWorking -> "working"
                        isErebusAlert -> "alert"
                        uiState.isNearErebus -> "greet"
                        isErebusReady -> "ready"
                        isErebusOffline -> "offline"
                        else -> "idle"
                    }
                    val erebusStatus = when {
                        isErebusWorking -> AgentStatus.WORKING
                        isErebusAlert -> AgentStatus.ERROR
                        isErebusOffline -> AgentStatus.OFFLINE
                        else -> AgentStatus.IDLE
                    }
                    val drewNormalErebus = hdShaderEnabled &&
                        erebusStatus != AgentStatus.ERROR &&
                        erebusAtlas.backWearables.isEmpty() &&
                        erebusAtlas.frontWearables.isEmpty() &&
                        hdShaderPipeline.tryDrawNormalLitSprite(
                            drawScope = this,
                            normalCacheKey = "erebus_npc",
                            loaded = erebusAtlas,
                            worldX = worldLayout.erebusX,
                            worldY = worldLayout.erebusY,
                            facingRight = simulation.playerPose.x >= worldLayout.erebusX,
                            animName = erebusAnim,
                            animElapsedMs = simulation.elapsedMs,
                            torches = worldLayout.torches,
                            world = worldLayout,
                            isSnowstormActive = isSnowstormActiveNow
                        )
                    if (!drewNormalErebus) {
                        CharacterRenderer.drawCharacter(
                            drawScope = this,
                            loaded = erebusAtlas,
                            worldX = worldLayout.erebusX,
                            worldY = worldLayout.erebusY,
                            cameraOriginX = effectiveCamX,
                            cameraOriginY = effectiveCamY,
                            worldScale = worldScale,
                            facingRight = simulation.playerPose.x >= worldLayout.erebusX,
                            animName = erebusAnim,
                            animElapsedMs = simulation.elapsedMs,
                            status = erebusStatus,
                            skin = CharacterSkin.DEVIL,
                            paletteVariant = PaletteVariant.DEFAULT,
                            isHighlighted = uiState.isNearErebus || isErebusReady,
                            reduceFlashing = uiState.reduceFlashing,
                            drawShadow = !hdShaderPipeline.frameContext.features.dynamicCastShadows
                        )
                    }
                }

                // Gambar Hearth Bot (Bot Penghangat Musim Dingin) di dalam gubuk kayu saat Badai Salju aktif!
                val hearthAtlas = spriteBundle.hearthBotAtlas
                if (hearthAtlas != null &&
                    simulation.seasonController.snowstormIntensity > 0.05f &&
                    worldLayout.hearthBotX + 48f >= effectiveCamX &&
                    worldLayout.hearthBotX - 48f <= effectiveCamX + visibleWorldW
                ) {
                    val hearthAnim = if (simulation.isPlayerNearHearthBot) "warming" else "idle"
                    val hearthFacingRight = simulation.playerPose.x >= worldLayout.hearthBotX
                    val drewNormalHearth = hdShaderEnabled &&
                        hearthAtlas.backWearables.isEmpty() &&
                        hearthAtlas.frontWearables.isEmpty() &&
                        hdShaderPipeline.tryDrawNormalLitSprite(
                            drawScope = this,
                            normalCacheKey = "hearth_bot",
                            loaded = hearthAtlas,
                            worldX = worldLayout.hearthBotX,
                            worldY = worldLayout.hearthBotY,
                            facingRight = hearthFacingRight,
                            animName = hearthAnim,
                            animElapsedMs = simulation.elapsedMs,
                            torches = worldLayout.torches,
                            world = worldLayout,
                            isSnowstormActive = isSnowstormActiveNow
                        )
                    if (!drewNormalHearth) {
                        CharacterRenderer.drawCharacter(
                            drawScope = this,
                            loaded = hearthAtlas,
                            worldX = worldLayout.hearthBotX,
                            worldY = worldLayout.hearthBotY,
                            cameraOriginX = effectiveCamX,
                            cameraOriginY = effectiveCamY,
                            worldScale = worldScale,
                            facingRight = hearthFacingRight,
                            animName = hearthAnim,
                            animElapsedMs = simulation.elapsedMs,
                            status = if (simulation.isPlayerNearHearthBot) AgentStatus.WORKING else AgentStatus.IDLE,
                            skin = CharacterSkin.DEVIL,
                            paletteVariant = PaletteVariant.DEFAULT,
                            isHighlighted = simulation.isPlayerNearHearthBot,
                            reduceFlashing = uiState.reduceFlashing,
                            drawShadow = !hdShaderPipeline.frameContext.features.dynamicCastShadows
                        )
                    }
                }

                // Gambar karakter pemain The 7 Great Sins Devil di lapisan terdepan.
                // Otomatis memilih sprite `devil` (Pedang Ganda Default) atau `devil_unarmed` saat memegang Pancingan / Ikan.
                val devilKey = if (uiState.inventoryState.isHoldingDefaultSwords) "devil" else "devil_unarmed"
                val devilAtlas = spriteBundle.characters[devilKey] ?: spriteBundle.characters["devil"]
                // Gambar pemain: saat Battle Mode Hell -> wujud NightBorne/Hell Knight, di luar Hell -> Devil biasa!
                if (simulation.hellBattleController.isBattleModeActive) {
                    HellBattlegroundRenderer.drawHellBattleHero(
                        drawScope = this,
                        controller = simulation.hellBattleController,
                        hellActors = spriteBundle.hellActors,
                        playerX = simulation.playerPose.x,
                        playerY = simulation.playerPose.y,
                        facingRight = simulation.playerPose.facingRight,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale
                    )
                } else if (devilAtlas != null) {
                    val squashX = simulation.computeSquashScaleX()
                    val squashY = simulation.computeSquashScaleY()
                    val groundRowY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
                    val devilSnowSinkY = if (simulation.playerPose.grounded &&
                        !simulation.playerBody.inWater &&
                        abs(simulation.playerPose.y - groundRowY) <= 5f
                    ) {
                        simulation.snowPhysicsController.computeFootSinkWorldPx(simulation.playerPose.x) * 0.55f
                    } else {
                        0f
                    }
                    val devilDrawY = simulation.playerPose.y + devilSnowSinkY
                    val drewNormalDevil = hdShaderEnabled &&
                        devilAtlas.backWearables.isEmpty() &&
                        devilAtlas.frontWearables.isEmpty() &&
                        hdShaderPipeline.tryDrawNormalLitSprite(
                            drawScope = this,
                            normalCacheKey = devilKey,
                            loaded = devilAtlas,
                            worldX = simulation.playerPose.x,
                            worldY = devilDrawY,
                            facingRight = simulation.playerPose.facingRight,
                            animName = simulation.playerPose.animName,
                            animElapsedMs = simulation.playerPose.animElapsedMs,
                            torches = worldLayout.torches,
                            squashScaleX = squashX,
                            squashScaleY = squashY,
                            world = worldLayout,
                            isSnowstormActive = isSnowstormActiveNow
                        )
                    if (!drewNormalDevil) {
                        CharacterRenderer.drawCharacter(
                            drawScope = this,
                            loaded = devilAtlas,
                            worldX = simulation.playerPose.x,
                            worldY = devilDrawY,
                            cameraOriginX = effectiveCamX,
                            cameraOriginY = effectiveCamY,
                            worldScale = worldScale,
                            facingRight = simulation.playerPose.facingRight,
                            animName = simulation.playerPose.animName,
                            animElapsedMs = simulation.playerPose.animElapsedMs,
                            status = AgentStatus.IDLE,
                            skin = CharacterSkin.DEVIL,
                            paletteVariant = PaletteVariant.DEFAULT,
                            isHighlighted = false,
                            squashScaleX = squashX,
                            squashScaleY = squashY,
                            reduceFlashing = uiState.reduceFlashing,
                            drawShadow = simulation.playerPose.grounded && !simulation.playerBody.inWater && !hdShaderPipeline.frameContext.features.dynamicCastShadows
                        )
                    }
                    CharacterRenderer.drawHeldItemForDevil(
                        drawScope = this,
                        equippedItem = uiState.inventoryState.equippedItem,
                        inventoryItems = spriteBundle.inventoryItems,
                        animatedFish = spriteBundle.animatedFish,
                        krakenBoss = spriteBundle.krakenBoss,
                        umibozuBoss = spriteBundle.umibozuBoss,
                        hydraBoss = spriteBundle.hydraBoss,
                        leviathanBoss = spriteBundle.leviathanBoss,
                        aspidocheloneBoss = spriteBundle.aspidocheloneBoss,
                        umibozuFull = spriteBundle.umibozuFull,
                        hydraFull = spriteBundle.hydraFull,
                        leviathanFull = spriteBundle.leviathanFull,
                        aspidocheloneFull = spriteBundle.aspidocheloneFull,
                        playerX = simulation.playerPose.x,
                        playerY = devilDrawY,
                        facingRight = simulation.playerPose.facingRight,
                        fishingPhase = simulation.fishingController.phase,
                        isCatchCelebrating = simulation.fishingController.catchCelebrateRemainingSec > 0f,
                        isFailRecovering = simulation.fishingController.failRecoverRemainingSec > 0f,
                        fishingAnimElapsedMs = simulation.fishingController.fishingAnimElapsedMs,
                        playerAnimName = simulation.playerPose.animName,
                        playerAnimElapsedMs = simulation.playerPose.animElapsedMs,
                        isFishSurging = simulation.fishingController.isFishSurging,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing
                    )
                }

                // Hell Battleground: portal tahta 1v1 + dinding segel, segel timeout kematian 180s, musuh/boss/PVFX, & aura Yggdrasil!
                HellBattlegroundRenderer.drawFallenThronePortalsAndSeal(
                    drawScope = this,
                    controller = simulation.hellBattleController,
                    world = worldLayout,
                    playerX = simulation.playerPose.x,
                    playerY = simulation.playerPose.y,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
                HellBattlegroundRenderer.drawHellDeathBarrier(
                    drawScope = this,
                    controller = simulation.hellBattleController,
                    world = worldLayout,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs
                )
                HellBattlegroundRenderer.drawHellEnemiesAndVfx(
                    drawScope = this,
                    controller = simulation.hellBattleController,
                    hellActors = spriteBundle.hellActors,
                    pvfx = spriteBundle.pvfx,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
                HellBattlegroundRenderer.drawYggdrasilHealingAura(
                    drawScope = this,
                    controller = simulation.hellBattleController,
                    playerX = simulation.playerPose.x,
                    playerY = simulation.playerPose.y,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs
                )

                // Gambar senar pancing, pelampung, ikan hidup makan umpan/melawan, tanda `!`, atau ikan melompat.
                if (simulation.fishingController.isActive) {
                    CharacterRenderer.drawFishingLineAndBobber(
                        drawScope = this,
                        fishing = simulation.fishingController,
                        inventoryItems = spriteBundle.inventoryItems,
                        animatedFish = spriteBundle.animatedFish,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing
                    )
                }

                // Gambar bat_bot di atas mahkota Devil saat sedang bertengger manja.
                if (perchedBatIdx in animalNpcs.indices) {
                    val perchedBat = animalNpcs[perchedBatIdx]
                    val batAtlas = spriteBundle.ambientAnimalAtlas(perchedBat.spriteId)
                    if (batAtlas != null) {
                        CharacterRenderer.drawCharacter(
                            drawScope = this,
                            loaded = batAtlas,
                            worldX = perchedBat.x,
                            worldY = perchedBat.y,
                            cameraOriginX = effectiveCamX,
                            cameraOriginY = effectiveCamY,
                            worldScale = worldScale,
                            facingRight = perchedBat.facingRight,
                            animName = perchedBat.animName,
                            animElapsedMs = perchedBat.animElapsedMs,
                            status = AgentStatus.IDLE,
                            skin = CharacterSkin.DEVIL,
                            paletteVariant = PaletteVariant.DEFAULT,
                            isHighlighted = false,
                            reduceFlashing = uiState.reduceFlashing,
                            drawShadow = false
                        )
                    }
                }
            }

            // Bibir salju depan tipis menimpa bagian bawah sepatu & cakar saat berjalan menembus tumpukan salju.
            if (hasDynamicSnow) {
                SnowSurfaceRenderer.drawSnowForegroundLip(
                    drawScope = this,
                    snow = simulation.snowPhysicsController,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale
                )
            }

            // Boss Danau Kolosal (Umibozu / Hydra / Leviathan / Kraken) muncul megah dari balik air danau!
            if (simulation.fishingController.isKrakenVisible) {
                KrakenBossRenderer.drawKrakenBossInLake(
                    drawScope = this,
                    krakenAtlas = spriteBundle?.krakenBoss,
                    fishing = simulation.fishingController,
                    world = worldLayout,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    umibozuAtlas = spriteBundle?.umibozuBoss,
                    hydraAtlas = spriteBundle?.hydraBoss,
                    leviathanAtlas = spriteBundle?.leviathanBoss,
                    umibozuIntroAtlas = spriteBundle?.umibozuIntro,
                    hydraIntroAtlas = spriteBundle?.hydraIntro,
                    leviathanIntroAtlas = spriteBundle?.leviathanIntro,
                    aspidocheloneAtlas = spriteBundle?.aspidocheloneBoss,
                    aspidocheloneIntroAtlas = spriteBundle?.aspidocheloneIntro,
                    bossVfx = spriteBundle?.bossVfx,
                    pvfx = spriteBundle?.pvfx,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
            }

            // Lapisan depan shader air Danau Bumi (translucent di atas kaki pemain yang berenang & pelampung pancing).
            lakeWaterRenderer.drawLakeWaterFront(
                drawScope = this,
                world = worldLayout,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                worldScale = worldScale,
                daySeconds = currentDaySeconds,
                elapsedMs = simulation.elapsedMs,
                isFrozen = isWinterNow,
                reduceFlashing = uiState.reduceFlashing,
                rippleWorldX = simulation.fishingController.lastRippleWorldX,
                rippleAgeSec = simulation.fishingController.lastRippleAgeSec,
                hdShaderLevel = uiState.effectiveHdShaderLevel,
                playerWorldX = simulation.playerPose.x,
                playerWorldY = simulation.playerPose.y,
                playerInWater = simulation.playerBody.inWater
            )

            // 5 Tentakel Kraken raksasa menerobos keluar dari danau ke dermaga, tanah kiri & tanah kanan!
            if (simulation.fishingController.isKrakenVisible) {
                KrakenBossRenderer.drawKrakenShoreTentacles(
                    drawScope = this,
                    fishing = simulation.fishingController,
                    world = worldLayout,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing,
                    bossVfx = spriteBundle?.bossVfx,
                    pvfx = spriteBundle?.pvfx
                )
            }
            // PVFX dinamis Jörmungandr (SAGA) mengikuti posisi renang, selam, surge, & lompat breaching!
            if (simulation.fishingController.isActive) {
                KrakenBossRenderer.drawJormungandrDynamicVfx(
                    drawScope = this,
                    pvfx = spriteBundle?.pvfx,
                    fishing = simulation.fishingController,
                    world = worldLayout,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
            }
            if (!isWinterNow && uiState.effectiveHdShaderLevel.isUltraOrHigher) {
                lakeWaterRenderer.drawLakeSurfaceReflections(
                    drawScope = this,
                    world = worldLayout,
                    spriteBundle = spriteBundle,
                    playerPose = simulation.playerPose,
                    playerInWater = simulation.playerBody.inWater,
                    isHoldingDefaultSwords = uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive,
                    animalNpcs = simulation.animalNpcController.npcs,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing,
                    hdShaderLevel = uiState.effectiveHdShaderLevel
                )
            }

            // Gambar naungan interior atap kayu fisik tepat di dalam gubuk + lapisan depan atap sirap kayu
            // agar pemain & seluruh hewan NPC benar-benar berteduh di bawah naungan atap kayu!
            if (worldLayout.nestX + 136f >= effectiveCamX &&
                worldLayout.nestX - 136f <= effectiveCamX + visibleWorldW
            ) {
                if (hdShaderEnabled) {
                    hdShaderPipeline.drawShelterInteriorShade(
                        drawScope = this,
                        world = worldLayout,
                        isSnowstormActive = isSnowstormActiveNow,
                        isWinterSnow = isWinterNow || hasDynamicSnow
                    )
                }
                val shelterRoofAnim = if (isWinterNow || isSnowstormActiveNow) "roof_snow" else "roof_normal"
                spriteBundle?.npcNestShelterAtlas?.let { shelterAtlas ->
                    CharacterRenderer.drawSanctuaryProp(
                        drawScope = this,
                        loaded = shelterAtlas,
                        worldX = worldLayout.nestX,
                        worldY = worldLayout.nestY,
                        animName = shelterRoofAnim,
                        fallbackWidthPx = 240f,
                        fallbackHeightPx = 120f,
                        isNestFallback = true,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        elapsedMs = simulation.elapsedMs
                    )
                }
            }

            ParallaxBackgroundRenderer.drawWorldNightAndTorchLighting(
                drawScope = this,
                zoneBounds = worldLayout.zoneBounds,
                torches = worldLayout.torches,
                whiteDoorX = worldLayout.whiteDoorX,
                whiteDoorY = worldLayout.whiteDoorY,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                worldScale = worldScale,
                daySeconds = currentDaySeconds,
                elapsedMs = simulation.elapsedMs,
                reduceFlashing = uiState.reduceFlashing,
                playerWorldX = simulation.playerPose.x,
                playerWorldY = simulation.playerPose.y,
                torchLitStates = simulation.torchLighterController.torchLitStates,
                isUltraOrHigher = uiState.effectiveHdShaderLevel.isUltraOrHigher
            )

            // Oklusi kerucut bayangan radial pasca-cahaya obor agar pendaran jingga obor malam/senja/Neraka
            // tidak menghapus bayangan Pohon Yggdrasil, Gubuk, Devil, Ratatoskr, Bot, maupun hewan NPC!
            if (hdShaderEnabled) {
                hdShaderPipeline.drawPostLightShadowOcclusion(
                    drawScope = this,
                    world = worldLayout,
                    playerPose = simulation.playerPose,
                    animalNpcs = simulation.animalNpcController.npcs,
                    isSnowstormActive = isSnowstormActiveNow,
                    isWinterSnow = isWinterNow || hasDynamicSnow,
                    spriteBundle = spriteBundle,
                    isHoldingDefaultSwords = uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive,
                    agentNodes = nodes,
                    elapsedMs = simulation.elapsedMs,
                    butlerWorldX = butlerLiveX,
                    butlerWorldY = butlerLiveY,
                    butlerFacingRight = butlerLiveFacingRight,
                    butlerAnimName = butlerLiveAnim,
                    butlerAnimElapsedMs = butlerLiveAnimElapsedMs
                )
            }

            // Pendaran bilah Demon Sword sejati pasca-selubung malam (nonaktif di Hell Battleground karena hero punya pedang sendiri!).
            if (uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive) {
                val devilSwordAtlas = spriteBundle?.characters?.get("devil")
                if (devilSwordAtlas != null) {
                    val groundRowY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
                    val devilSnowSinkY = if (simulation.playerPose.grounded &&
                        !simulation.playerBody.inWater &&
                        abs(simulation.playerPose.y - groundRowY) <= 5f
                    ) {
                        simulation.snowPhysicsController.computeFootSinkWorldPx(simulation.playerPose.x) * 0.55f
                    } else {
                        0f
                    }
                    val nightFactorSword = CelestialOrbitMath.earthNightFactor(sunElevDraw).coerceIn(0f, 1f)
                    hdShaderPipeline.drawDemonSwordGlow(
                        drawScope = this,
                        devilAtlas = devilSwordAtlas,
                        worldX = simulation.playerPose.x,
                        worldY = simulation.playerPose.y + devilSnowSinkY,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale,
                        facingRight = simulation.playerPose.facingRight,
                        animName = simulation.playerPose.animName,
                        animElapsedMs = simulation.playerPose.animElapsedMs,
                        squashScaleX = simulation.computeSquashScaleX(),
                        squashScaleY = simulation.computeSquashScaleY(),
                        nightFactor = nightFactorSword,
                        isHellZone = uiState.currentZone == WorldZone.HELL,
                        elapsedMs = simulation.elapsedMs,
                        reduceFlashing = uiState.reduceFlashing
                    )
                }
            }

            // Pendaran cahaya surgawi God Rod di atas lapisan malam (menyala terang menerangi malam hari!).
            if (uiState.inventoryState.equippedRodTier?.glowsAtNight == true) {
                val groundRowY = RealmLayout.GROUND_SURFACE_ROW * RealmLayout.TILE_SIZE.toFloat()
                val devilSnowSinkY = if (simulation.playerPose.grounded &&
                    !simulation.playerBody.inWater &&
                    abs(simulation.playerPose.y - groundRowY) <= 5f
                ) {
                    simulation.snowPhysicsController.computeFootSinkWorldPx(simulation.playerPose.x) * 0.55f
                } else {
                    0f
                }
                val nightFactorGodRod = CelestialOrbitMath.earthNightFactor(sunElevDraw).coerceIn(0f, 1f)
                CharacterRenderer.drawGodRodNightGlow(
                    drawScope = this,
                    equippedRodTier = uiState.inventoryState.equippedRodTier,
                    fishing = simulation.fishingController,
                    playerX = simulation.playerPose.x,
                    playerY = simulation.playerPose.y + devilSnowSinkY,
                    facingRight = simulation.playerPose.facingRight,
                    playerAnimName = simulation.playerPose.animName,
                    playerAnimElapsedMs = simulation.playerPose.animElapsedMs,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    nightFactor = nightFactorGodRod,
                    isHellZone = uiState.currentZone == WorldZone.HELL,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
            }

            // Pendaran api unggun hangat Hearth Bot & aura kehangatan Devil saat badai salju.
            if (simulation.seasonController.snowstormIntensity > 0.05f) {
                ParallaxBackgroundRenderer.drawHearthWarmthGlow(
                    drawScope = this,
                    hearthWorldX = worldLayout.hearthBotX,
                    hearthWorldY = worldLayout.hearthBotY,
                    playerWorldX = simulation.playerPose.x,
                    playerWorldY = simulation.playerPose.y,
                    stormIntensity = simulation.seasonController.snowstormIntensity,
                    playerWarmthLevel = simulation.playerWarmthLevel,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
            }

            simulation.particlePool.draw(
                drawScope = this,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                worldScale = worldScale,
                reduceFlashing = uiState.reduceFlashing
            )

            // Efek musim & badai salju (Semi / Kemarau / Gugur / Salju) berjalan di SEMUA tingkat grafik (Off..Max).
            WorldSeasonRenderer.draw(
                drawScope = this,
                season = uiState.activeSeason,
                controller = simulation.seasonController,
                world = worldLayout,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                worldScale = worldScale,
                reduceFlashing = uiState.reduceFlashing,
                playerWarmthLevel = simulation.playerWarmthLevel,
                hasDynamicSnowSurface = hasDynamicSnow
            )

            if (hdShaderEnabled) {
                hdShaderPipeline.drawForegroundAndPostProcessEffects(
                    drawScope = this,
                    weather = simulation.weatherController,
                    world = worldLayout,
                    skipColorGradeAndVignette = skipColorGradeAndVignette
                )
            }
        }

        fun DrawScope.drawNameplateAndEscapeOverlay(
            worldScale: Float,
            effectiveCamX: Float,
            effectiveCamY: Float
        ) {
            val nameplateDevilAtlas = spriteBundle?.characters?.get("devil")
            val headClearanceWorldPx = nameplateDevilAtlas?.atlas?.anchor?.y?.let {
                (it - 6f).coerceIn(38f, 84f)
            } ?: 82f
            CharacterRenderer.drawPlayerNameplate(
                drawScope = this,
                textLayout = playerNameLayout,
                worldX = simulation.playerPose.x,
                worldY = simulation.playerPose.y,
                spriteHeadHeightWorldPx = headClearanceWorldPx,
                cameraOriginX = effectiveCamX,
                cameraOriginY = effectiveCamY,
                worldScale = worldScale
            )
            if (simulation.livingInteraction.isPlayerGrabbed) {
                CharacterRenderer.drawEscapePromptGauge(
                    drawScope = this,
                    promptLayout = escapePromptLayout,
                    progress = simulation.livingInteraction.escapeProgress,
                    worldX = simulation.playerPose.x,
                    worldY = simulation.playerPose.y,
                    spriteHeadHeightWorldPx = headClearanceWorldPx,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale
                )
            }
            if (simulation.seasonController.snowstormIntensity > 0.05f && simulation.playerWarmthLevel > 0.15f) {
                CharacterRenderer.drawWarmthBadge(
                    drawScope = this,
                    textLayout = hearthWarmthBadgeLayout,
                    worldX = worldLayout.hearthBotX,
                    worldY = worldLayout.hearthBotY,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    warmthLevel = simulation.playerWarmthLevel
                )
            }
            // HUD Minigame Tarik-Ulur Memancing (track zona hijau-emas, ikon ikan, progres & ketegangan senar).
            if (simulation.fishingController.isFighting) {
                KrakenBossRenderer.drawFishingMinigameHud(
                    drawScope = this,
                    fishing = simulation.fishingController,
                    inventoryItems = spriteBundle?.inventoryItems,
                    playerX = simulation.playerPose.x,
                    playerY = simulation.playerPose.y,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing
                )
            }

            val caughtPopupFish = simulation.fishingController.catchPopupFish
            if (caughtPopupFish != null && !simulation.livingInteraction.isPlayerGrabbed) {
                val popupLayout = fishPopupLayouts[caughtPopupFish]
                if (popupLayout != null) {
                    CharacterRenderer.drawFishCatchPopup(
                        drawScope = this,
                        fish = caughtPopupFish,
                        remainingSec = simulation.fishingController.catchPopupRemainingSec,
                        labelLayout = popupLayout,
                        inventoryItems = spriteBundle?.inventoryItems,
                        worldX = simulation.playerPose.x,
                        worldY = simulation.playerPose.y,
                        spriteHeadHeightWorldPx = headClearanceWorldPx,
                        cameraOriginX = effectiveCamX,
                        cameraOriginY = effectiveCamY,
                        worldScale = worldScale
                    )
                }
            }
        }

        if (useMaxRenderEffectLayers) {
            // Layer 1 (EXTREME & MAX API 33+): Parallax latar + awan/asap volumetrik + god rays + haze dengan DoF GPU.
            // `clip = true` wajib agar blur tidak pernah bocor keluar viewport, tanpa invalidasi frameTick di layer.
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        clip = true
                        renderEffect = hdShaderPipeline.backdropDofRenderEffect()
                    }
            ) {
                simulation.frameTick.longValue
                val viewportW = size.width
                val viewportH = size.height
                if (viewportW <= 1f || viewportH <= 1f) return@Canvas

                val worldScale = WorldZoomMath.computeEffectiveWorldScale(
                    viewportW = viewportW,
                    viewportH = viewportH,
                    worldHeightPx = worldLayout.tileMap.worldHeightPx,
                    isLandscape = isLandscape,
                    zoomFactor = simulation.currentZoomFactor
                )
                val snap = simulation.cameraSnapshot
                snap.worldScale = worldScale
                snap.zoomFactor = simulation.currentZoomFactor
                snap.viewportWidthPx = viewportW
                snap.viewportHeightPx = viewportH

                val shakeWorldX = snap.shakeOffsetX / worldScale
                val shakeWorldY = snap.shakeOffsetY / worldScale
                val effectiveCamX = snap.cameraOriginX - shakeWorldX
                val effectiveCamY = snap.cameraOriginY - shakeWorldY
                val currentDaySeconds = CelestialOrbitMath.currentLocalSecondsOfDay()
                val activeZoneNow = worldLayout.zoneBounds.zoneAtWorldX(simulation.playerPose.x)

                val hdEnabled = hdShaderPipeline.prepareFrame(
                    viewportW = viewportW,
                    viewportH = viewportH,
                    world = worldLayout,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    daySeconds = currentDaySeconds,
                    elapsedMs = simulation.elapsedMs,
                    currentZone = activeZoneNow,
                    requestedLevel = uiState.hdShaderLevel,
                    effectiveLevel = uiState.effectiveHdShaderLevel,
                    reduceFlashing = uiState.reduceFlashing,
                    playerWorldX = simulation.playerPose.x,
                    playerWorldY = simulation.playerPose.y,
                    playerFacingRight = simulation.playerPose.facingRight,
                    agentNodes = uiState.agentNodes,
                    booths = worldLayout.booths,
                    activeDoorSessionName = uiState.activeDoorSessionName,
                    isPlayerAtDoor = uiState.isPlayerAtDoor,
                    cinematicPostFxEnabled = uiState.cinematicPostFxEnabled,
                    isSnowstormActive = simulation.seasonController.snowstormIntensity > 0.05f,
                    hearthWarmthLevel = simulation.playerWarmthLevel,
                    isLakeFrozen = uiState.activeSeason == WorldSeason.WINTER,
                    isHoldingDefaultSwords = uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive,
                    weatherRainIntensity = simulation.weatherController.rainIntensity,
                    weatherDawnFogIntensity = simulation.weatherController.dawnFogIntensity,
                    torchLitStates = simulation.torchLighterController.torchLitStates,
                    butlerWorldX = if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.x
                    } else {
                        worldLayout.butlerX
                    },
                    butlerWorldY = if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.y
                    } else {
                        worldLayout.butlerY
                    }
                )

                ParallaxBackgroundRenderer.draw(
                    drawScope = this,
                    backgrounds = spriteBundle?.backgrounds,
                    zoneBounds = worldLayout.zoneBounds,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    daySeconds = currentDaySeconds,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing,
                    activeSeason = uiState.activeSeason
                )
                if (hdEnabled) {
                    hdShaderPipeline.drawBackgroundEffects(this, simulation.weatherController)
                }
            }

            // Layer 2 (EXTREME & MAX API 33+): Dunia depan dibungkus GPU RenderEffect dengan `clip = true`
            // agar distorsi UV / HDR Bloom tidak pernah merembes ke status bar, banner, atau navigation bar.
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        clip = true
                        simulation.frameTick.longValue
                        val lw = size.width
                        val lh = size.height
                        if (lw > 1f && lh > 1f) {
                            val layerScale = WorldZoomMath.computeEffectiveWorldScale(
                                viewportW = lw,
                                viewportH = lh,
                                worldHeightPx = worldLayout.tileMap.worldHeightPx,
                                isLandscape = isLandscape,
                                zoomFactor = simulation.currentZoomFactor
                            )
                            val snap = simulation.cameraSnapshot
                            val layerCamX = snap.cameraOriginX - (snap.shakeOffsetX / layerScale)
                            val layerCamY = snap.cameraOriginY - (snap.shakeOffsetY / layerScale)
                            hdShaderPipeline.prepareFrame(
                                viewportW = lw,
                                viewportH = lh,
                                world = worldLayout,
                                cameraOriginX = layerCamX,
                                cameraOriginY = layerCamY,
                                worldScale = layerScale,
                                daySeconds = CelestialOrbitMath.currentLocalSecondsOfDay(),
                                elapsedMs = simulation.elapsedMs,
                                currentZone = worldLayout.zoneBounds.zoneAtWorldX(simulation.playerPose.x),
                                requestedLevel = uiState.hdShaderLevel,
                                effectiveLevel = uiState.effectiveHdShaderLevel,
                                reduceFlashing = uiState.reduceFlashing,
                                playerWorldX = simulation.playerPose.x,
                                playerWorldY = simulation.playerPose.y,
                                playerFacingRight = simulation.playerPose.facingRight,
                                agentNodes = uiState.agentNodes,
                                booths = worldLayout.booths,
                                activeDoorSessionName = uiState.activeDoorSessionName,
                                isPlayerAtDoor = uiState.isPlayerAtDoor,
                                cinematicPostFxEnabled = uiState.cinematicPostFxEnabled,
                                isSnowstormActive = simulation.seasonController.snowstormIntensity > 0.05f,
                                hearthWarmthLevel = simulation.playerWarmthLevel,
                                isLakeFrozen = uiState.activeSeason == WorldSeason.WINTER,
                                isHoldingDefaultSwords = uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive,
                                weatherRainIntensity = simulation.weatherController.rainIntensity,
                                weatherDawnFogIntensity = simulation.weatherController.dawnFogIntensity,
                                torchLitStates = simulation.torchLighterController.torchLitStates,
                                butlerWorldX = if (simulation.torchLighterController.isBusyLightingTorches) {
                                    simulation.torchLighterController.x
                                } else {
                                    worldLayout.butlerX
                                },
                                butlerWorldY = if (simulation.torchLighterController.isBusyLightingTorches) {
                                    simulation.torchLighterController.y
                                } else {
                                    worldLayout.butlerY
                                }
                            )
                            renderEffect = hdShaderPipeline.buildWorldChainRenderEffect(
                                weather = simulation.weatherController,
                                cinematicPostFxEnabled = uiState.cinematicPostFxEnabled,
                                viewportWidthOverride = lw,
                                viewportHeightOverride = lh
                            )
                        } else {
                            renderEffect = null
                        }
                    }
            ) {
                simulation.frameTick.longValue
                val viewportW = size.width
                val viewportH = size.height
                if (viewportW <= 1f || viewportH <= 1f) return@Canvas

                val worldScale = WorldZoomMath.computeEffectiveWorldScale(
                    viewportW = viewportW,
                    viewportH = viewportH,
                    worldHeightPx = worldLayout.tileMap.worldHeightPx,
                    isLandscape = isLandscape,
                    zoomFactor = simulation.currentZoomFactor
                )
                val snap = simulation.cameraSnapshot
                val visibleWorldW = viewportW / worldScale
                val visibleWorldH = viewportH / worldScale
                val effectiveCamX = snap.cameraOriginX - (snap.shakeOffsetX / worldScale)
                val effectiveCamY = snap.cameraOriginY - (snap.shakeOffsetY / worldScale)
                val currentDaySeconds = CelestialOrbitMath.currentLocalSecondsOfDay()

                drawForegroundWorldPass(
                    worldScale = worldScale,
                    visibleWorldW = visibleWorldW,
                    visibleWorldH = visibleWorldH,
                    effectiveCamX = effectiveCamX,
                    effectiveCamY = effectiveCamY,
                    currentDaySeconds = currentDaySeconds,
                    hdShaderEnabled = hdShaderPipeline.frameContext.features.isAnyHdEffectEnabled,
                    skipColorGradeAndVignette = true
                )
            }

            // Layer 3 (MAX API 33+): Nameplate & gauge terpisah tanpa RenderEffect agar teks 100% tajam.
            Canvas(modifier = Modifier.fillMaxSize()) {
                simulation.frameTick.longValue
                val viewportW = size.width
                val viewportH = size.height
                if (viewportW <= 1f || viewportH <= 1f) return@Canvas

                val worldScale = WorldZoomMath.computeEffectiveWorldScale(
                    viewportW = viewportW,
                    viewportH = viewportH,
                    worldHeightPx = worldLayout.tileMap.worldHeightPx,
                    isLandscape = isLandscape,
                    zoomFactor = simulation.currentZoomFactor
                )
                val snap = simulation.cameraSnapshot
                val effectiveCamX = snap.cameraOriginX - (snap.shakeOffsetX / worldScale)
                val effectiveCamY = snap.cameraOriginY - (snap.shakeOffsetY / worldScale)
                drawNameplateAndEscapeOverlay(
                    worldScale = worldScale,
                    effectiveCamX = effectiveCamX,
                    effectiveCamY = effectiveCamY
                )
            }
        } else {
            // Jalur cepat 1-Canvas (OFF / BALANCED / ULTRA serta MAX fallback API 29-32): 0 layer tambahan.
            Canvas(modifier = Modifier.fillMaxSize()) {
                simulation.frameTick.longValue

                val viewportW = size.width
                val viewportH = size.height
                if (viewportW <= 1f || viewportH <= 1f) return@Canvas

                val worldScale = WorldZoomMath.computeEffectiveWorldScale(
                    viewportW = viewportW,
                    viewportH = viewportH,
                    worldHeightPx = worldLayout.tileMap.worldHeightPx,
                    isLandscape = isLandscape,
                    zoomFactor = simulation.currentZoomFactor
                )
                val snap = simulation.cameraSnapshot
                snap.worldScale = worldScale
                snap.zoomFactor = simulation.currentZoomFactor
                snap.viewportWidthPx = viewportW
                snap.viewportHeightPx = viewportH

                val visibleWorldW = viewportW / worldScale
                val visibleWorldH = viewportH / worldScale
                val shakeWorldX = snap.shakeOffsetX / worldScale
                val shakeWorldY = snap.shakeOffsetY / worldScale
                val effectiveCamX = snap.cameraOriginX - shakeWorldX
                val effectiveCamY = snap.cameraOriginY - shakeWorldY
                val currentDaySeconds = CelestialOrbitMath.currentLocalSecondsOfDay()
                val activeZoneNow = worldLayout.zoneBounds.zoneAtWorldX(simulation.playerPose.x)

                val hdShaderEnabled = hdShaderPipeline.prepareFrame(
                    viewportW = viewportW,
                    viewportH = viewportH,
                    world = worldLayout,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    daySeconds = currentDaySeconds,
                    elapsedMs = simulation.elapsedMs,
                    currentZone = activeZoneNow,
                    requestedLevel = uiState.hdShaderLevel,
                    effectiveLevel = uiState.effectiveHdShaderLevel,
                    reduceFlashing = uiState.reduceFlashing,
                    playerWorldX = simulation.playerPose.x,
                    playerWorldY = simulation.playerPose.y,
                    playerFacingRight = simulation.playerPose.facingRight,
                    agentNodes = uiState.agentNodes,
                    booths = worldLayout.booths,
                    activeDoorSessionName = uiState.activeDoorSessionName,
                    isPlayerAtDoor = uiState.isPlayerAtDoor,
                    cinematicPostFxEnabled = uiState.cinematicPostFxEnabled,
                    isSnowstormActive = simulation.seasonController.snowstormIntensity > 0.05f,
                    hearthWarmthLevel = simulation.playerWarmthLevel,
                    isLakeFrozen = uiState.activeSeason == WorldSeason.WINTER,
                    isHoldingDefaultSwords = uiState.inventoryState.isHoldingDefaultSwords && !simulation.hellBattleController.isBattleModeActive,
                    weatherRainIntensity = simulation.weatherController.rainIntensity,
                    weatherDawnFogIntensity = simulation.weatherController.dawnFogIntensity,
                    torchLitStates = simulation.torchLighterController.torchLitStates,
                    butlerWorldX = if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.x
                    } else {
                        worldLayout.butlerX
                    },
                    butlerWorldY = if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.y
                    } else {
                        worldLayout.butlerY
                    }
                )

                ParallaxBackgroundRenderer.draw(
                    drawScope = this,
                    backgrounds = spriteBundle?.backgrounds,
                    zoneBounds = worldLayout.zoneBounds,
                    cameraOriginX = effectiveCamX,
                    cameraOriginY = effectiveCamY,
                    worldScale = worldScale,
                    daySeconds = currentDaySeconds,
                    elapsedMs = simulation.elapsedMs,
                    reduceFlashing = uiState.reduceFlashing,
                    activeSeason = uiState.activeSeason
                )

                if (hdShaderEnabled) {
                    hdShaderPipeline.drawBackgroundEffects(this, simulation.weatherController)
                }

                drawForegroundWorldPass(
                    worldScale = worldScale,
                    visibleWorldW = visibleWorldW,
                    visibleWorldH = visibleWorldH,
                    effectiveCamX = effectiveCamX,
                    effectiveCamY = effectiveCamY,
                    currentDaySeconds = currentDaySeconds,
                    hdShaderEnabled = hdShaderEnabled,
                    skipColorGradeAndVignette = false
                )

                drawNameplateAndEscapeOverlay(
                    worldScale = worldScale,
                    effectiveCamX = effectiveCamX,
                    effectiveCamY = effectiveCamY
                )
            }
        }

        if (!simulation.hellBattleController.isBattleModeActive) {
            AgentSpeechBubblesOverlay(
                nodes = uiState.agentNodes,
                activeBotSessionName = uiState.activeBotSessionName,
                focusedEmptyBooth = uiState.focusedEmptyBooth,
                cameraSnapshot = simulation.cameraSnapshot,
                frameTickProvider = { simulation.frameTick.longValue },
                reduceFlashing = uiState.reduceFlashing,
                onBotTapped = onBotTapped,
                onEmptyBoothTapped = onEmptyBoothTapped,
                butlerSummary = butlerSummary,
                butlerX = worldLayout.butlerX,
                butlerY = worldLayout.butlerY,
                butlerXProvider = {
                    if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.x
                    } else {
                        worldLayout.butlerX
                    }
                },
                butlerYProvider = {
                    if (simulation.torchLighterController.isBusyLightingTorches) {
                        simulation.torchLighterController.y
                    } else {
                        worldLayout.butlerY
                    }
                },
                isButlerBubbleHidden = isButlerBubbleHidden,
                onButlerTapped = onButlerTapped,
                onHideButlerBubble = onHideButlerBubble,
                outboxActiveAgents = outboxHighlightAgents,
                modifier = Modifier.fillMaxSize()
            )
        }

        WorldZoomResetPill(
            zoomProvider = { simulation.zoomBadgeState.floatValue },
            isLandscape = isLandscape,
            onResetZoom = { simulation.resetZoomToDefault() },
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}

@Composable
private fun WorldZoomResetPill(
    zoomProvider: () -> Float,
    isLandscape: Boolean,
    onResetZoom: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zoom = zoomProvider()
    val isZoomed = abs(zoom - WorldZoomMath.DEFAULT_ZOOM_FACTOR) >= 0.04f
    AnimatedVisibility(
        visible = isZoomed,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(140)),
        modifier = modifier.padding(
            top = if (isLandscape) 48.dp else 8.dp,
            start = 8.dp
        )
    ) {
        val label = String.format(Locale.US, "%.1fx ↺", zoom)
        val iconAtlas = rememberDriveUiIconAtlas()
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(GrowtopiaOutline.copy(alpha = 0.84f))
                .border(1.5.dp, GrowtopiaGoldBorder, RoundedCornerShape(6.dp))
                .clickable(onClick = onResetZoom)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                DrivePixelIcon(
                    atlas = iconAtlas,
                    name = "magnifier",
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    color = Color(0xFFFFF3C4),
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

internal const val DEFAULT_WORLD_HEADER_HIDDEN = true

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}
