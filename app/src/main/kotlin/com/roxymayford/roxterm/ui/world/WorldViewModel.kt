package com.roxymayford.roxterm.ui.world

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.power.PowerConstraintProvider
import com.roxymayford.roxterm.core.power.PowerShaderConstraint
import com.roxymayford.roxterm.core.power.PowerShaderPolicy
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.data.export.HomeDirectoryBrowser
import com.roxymayford.roxterm.data.local.RosterDataStore
import com.roxymayford.roxterm.data.local.WorldPreferencesDataStore
import com.roxymayford.roxterm.data.ssh.ConnectionStateMachine
import com.roxymayford.roxterm.data.ssh.NetworkMonitor
import com.roxymayford.roxterm.data.ssh.NetworkStatus
import com.roxymayford.roxterm.domain.model.AgentReconciler
import com.roxymayford.roxterm.domain.model.AgentRosterEntry
import com.roxymayford.roxterm.domain.model.AgentSession
import com.roxymayford.roxterm.domain.model.AgentStatus
import com.roxymayford.roxterm.domain.model.BaitShopSchedule
import com.roxymayford.roxterm.domain.model.BotAppearanceRandomizer
import com.roxymayford.roxterm.domain.model.CharacterSkin
import com.roxymayford.roxterm.domain.model.ConnectionState
import com.roxymayford.roxterm.domain.model.CreatedHomeDirectory
import com.roxymayford.roxterm.domain.model.DailyBaitResetSchedule
import com.roxymayford.roxterm.domain.model.FishRarity
import com.roxymayford.roxterm.domain.model.FishSpecies
import com.roxymayford.roxterm.domain.model.FishingBaitType
import com.roxymayford.roxterm.domain.model.FishingRodTier
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.HostKeyMismatchInfo
import com.roxymayford.roxterm.domain.model.HostKeyPin
import com.roxymayford.roxterm.domain.model.PaletteVariant
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.ProjectDirectoryResolver
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldInventoryState
import com.roxymayford.roxterm.domain.model.WorldSeason
import com.roxymayford.roxterm.domain.model.WorldSeasonCalendar
import com.roxymayford.roxterm.domain.repository.TmuxRepository
import com.roxymayford.roxterm.domain.repository.VaultRepository
import com.roxymayford.roxterm.ui.world.input.InputState
import com.roxymayford.roxterm.ui.world.render.CelestialOrbitMath
import com.roxymayford.roxterm.ui.world.tile.BoothSlot
import com.roxymayford.roxterm.ui.world.tile.RealmLayout
import com.roxymayford.roxterm.ui.world.tile.RealmWorld
import com.roxymayford.roxterm.ui.world.tile.WorldZone
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Jenis umpan balik haptik dan efek suara kontekstual dari dunia platformer *Seven Sins Realm*.
 */
enum class WorldFeedbackCue {
    PROXIMITY_ENTER,
    INTERACT_TRIGGERED,
    DOOR_ENTERED,
    QUICK_REPLY_SENT,
    CONTROL_TICK,
    AGENT_ATTENTION_ALERT,
    AGENT_ERROR_ALERT,
    AGENT_TASK_DONE
}

/**
 * Pose lengkap pemain di jalur simulasi 60 Hz tanpa alokasi objek frame-per-frame.
 */
class WorldPlayerPose(
    var x: Float = RealmLayout.DEFAULT_SPAWN_X,
    var y: Float = RealmLayout.DEFAULT_SPAWN_Y,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var facingRight: Boolean = true,
    var grounded: Boolean = true,
    var animName: String = "idle",
    var animElapsedMs: Long = 0L
)

/**
 * Representasi satu agen yang terpasang pada bilik dunia 2D *Seven Sins Realm* lengkap dengan pintu portal,
 * status `tmux`, dan konfigurasi skin/paletnya.
 */
@Immutable
data class WorldAgentNode(
    val sessionName: String,
    val slotIndex: Int,
    val pedestalX: Float,
    val pedestalY: Float,
    val assignedSkin: CharacterSkin,
    val paletteVariant: PaletteVariant,
    val status: AgentStatus,
    val currentCommand: String,
    val lastLineSnippet: String,
    val isSessionMissing: Boolean,
    val windowCount: Int,
    val attachedClients: Int,
    val lastActivityEpochSeconds: Long,
    val doorX: Float = pedestalX - 48f,
    val doorY: Float = pedestalY,
    val workdir: String = "~"
) {
    /**
     * Label status ringkas yang konsisten untuk lencana gelembung percakapan dan aksesibilitas.
     */
    fun statusBadgeText(): String = when {
        isSessionMissing || status == AgentStatus.OFFLINE -> "OFFLINE"
        status == AgentStatus.WAITING_APPROVAL -> "WAIT"
        status == AgentStatus.ERROR -> "ERR"
        status == AgentStatus.WORKING -> "WORK"
        else -> "IDLE"
    }
}

/**
 * Kondisi lengkap UI non-60Hz untuk dunia platformer *Hell Kingdom*, HUD koneksi, modal agen,
 * status pintu portal, dan daftar roster.
 */
@Immutable
data class WorldUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val networkStatus: NetworkStatus = NetworkStatus(),
    val hasConfiguredProfile: Boolean = false,
    val configuredHostLabel: String? = null,
    val agentNodes: List<WorldAgentNode> = emptyList(),
    val allRosterEntries: List<AgentRosterEntry> = emptyList(),
    val activeBotSessionName: String? = null,
    val focusedEmptyBooth: BoothSlot? = null,
    val isPlayerAtDoor: Boolean = false,
    val activeDoorSessionName: String? = null,
    val modalBotSessionName: String? = null,
    val showCreateSessionDialog: Boolean = false,
    val createDialogSuggestedName: String = "",
    val createDialogSuggestedSkin: CharacterSkin = CharacterSkin.ENGINEER,
    val createDialogSuggestedVariant: PaletteVariant = PaletteVariant.DEFAULT,
    val createDialogNonce: Long = 0L,
    val createDialogTargetSlotIndex: Int? = null,
    val createDialogInitialWorkdir: String = "~",
    val showRosterSheet: Boolean = false,
    val isPollingActive: Boolean = false,
    val isQuickReplySending: Boolean = false,
    val quickReplyDraft: String = "",
    val bannerMessage: String? = null,
    val isBannerError: Boolean = false,
    val leftHandedDpad: Boolean = false,
    val reduceFlashing: Boolean = false,
    val reduceCameraShake: Boolean = false,
    val hdShaderLevel: HdShaderLevel = HdShaderLevel.DEFAULT,
    val effectiveHdShaderLevel: HdShaderLevel = HdShaderLevel.DEFAULT,
    val powerDowngradeReason: PowerDowngradeReason? = null,
    val cinematicPostFxEnabled: Boolean = true,
    val weatherOverrideMode: WeatherOverrideMode = WeatherOverrideMode.DEFAULT,
    val seasonOverrideMode: SeasonOverrideMode = SeasonOverrideMode.DEFAULT,
    val activeSeason: WorldSeason = WorldSeason.DEFAULT,
    val seasonRemainingDays: Int = WorldSeasonCalendar.SEASON_DURATION_DAYS,
    val customPlayerName: String = "",
    val playerDisplayName: String = PlayerNamePolicy.DEFAULT_FALLBACK_NAME,
    val pendingHostKeyPin: HostKeyPin? = null,
    val hostKeyMismatchInfo: HostKeyMismatchInfo? = null,
    val projectDirectories: List<ProjectDirectory> = emptyList(),
    val isLoadingProjectDirectories: Boolean = false,
    val projectDirectoriesError: String? = null,
    val isCreatingProjectDirectory: Boolean = false,
    val createProjectDirectoryError: String? = null,
    val currentZone: WorldZone = WorldZone.EARTH,
    val isNearButler: Boolean = false,
    val isNearYggdrasil: Boolean = false,
    val isNearErebus: Boolean = false,
    val inventoryState: WorldInventoryState = WorldInventoryState(),
    val worldHeaderHiddenByDefault: Boolean = true,
    val worldInventoryHiddenByDefault: Boolean = true,
    val isNearFishingRack: Boolean = false,
    val isNearDining: Boolean = false,
    val isNearLakeShore: Boolean = false,
    val fishingPhase: FishingPhase = FishingPhase.IDLE,
    val diningFishCount: Int = 0,
    val showBaitShopDialog: Boolean = false
)

/**
 * Kebijakan deterministik penentuan username di atas kepala player (*Devil*):
 * memakai nama kustom bila diisi, username SSH aktif saat terhubung/menyambung,
 * dan fallback `"ygg"` saat offline.
 */
object PlayerNamePolicy {
    const val DEFAULT_FALLBACK_NAME = "ygg"
    const val MAX_NAME_LENGTH = 24
    private val whitespaceRegex = Regex("""\s+""")

    /**
     * Membersihkan input nama kustom: menghapus karakter kontrol, merapikan spasi,
     * dan membatasi hingga [MAX_NAME_LENGTH] karakter (`""` berarti mode otomatis).
     */
    fun sanitizeCustomName(raw: String): String {
        val cleaned = raw
            .filter { !it.isISOControl() }
            .replace(whitespaceRegex, " ")
            .trim()
        if (cleaned.isEmpty()) return ""
        return cleaned.take(MAX_NAME_LENGTH).trim()
    }

    /**
     * Mengambil username SSH aktif saat status koneksi terhubung, menyambung, atau menyambung ulang.
     */
    fun extractActiveSshUsername(
        connectionState: ConnectionState,
        configuredHostLabel: String? = null
    ): String? {
        val hostLabel = when (connectionState) {
            is ConnectionState.Connected -> connectionState.hostLabel
            is ConnectionState.Connecting -> connectionState.hostLabel
            is ConnectionState.Reconnecting -> connectionState.hostLabel
            is ConnectionState.Disconnected,
            is ConnectionState.Failed,
            is ConnectionState.AwaitingHostKeyTrust,
            is ConnectionState.HostKeyMismatch -> return null
        }
        return parseUsernameFromHostLabel(hostLabel) ?: parseUsernameFromHostLabel(configuredHostLabel)
    }

    /**
     * Menentukan nama final yang ditampilkan di atas kepala player.
     */
    fun resolveDisplayName(
        customName: String,
        connectionState: ConnectionState,
        configuredHostLabel: String? = null
    ): String {
        val custom = sanitizeCustomName(customName)
        if (custom.isNotEmpty()) {
            return custom
        }
        return extractActiveSshUsername(connectionState, configuredHostLabel) ?: DEFAULT_FALLBACK_NAME
    }

    private fun parseUsernameFromHostLabel(hostLabel: String?): String? {
        if (hostLabel.isNullOrBlank()) return null
        val atIdx = hostLabel.indexOf('@')
        if (atIdx <= 0) return null
        val user = sanitizeCustomName(hostLabel.substring(0, atIdx))
        return user.ifEmpty { null }
    }
}

/**
 * Utilitas murni dan bebas-alokasi untuk deteksi kedekatan bilik/pintu, pembersihan gelembung ANSI,
 * serta validasi nama sesi `tmux`.
 */
object WorldMovementMath {

    private val ansiEscapeRegex = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]|\u001B\][^\u0007\u001B]*(\u0007|\u001B\\)""")
    private val safeSessionNameRegex = Regex("""^[A-Za-z0-9._-]{1,48}$""")

    /**
     * Menentukan agen terdekat dalam radius kedekatan (bawaan `<= 56` piksel dunia).
     */
    fun findNearestBotInRange(
        playerX: Float,
        playerY: Float,
        nodes: List<WorldAgentNode>,
        radius: Float = RealmLayout.PROXIMITY_RADIUS_PX
    ): WorldAgentNode? {
        val maxDistSq = radius * radius
        var bestDistSq = Float.MAX_VALUE
        var bestNode: WorldAgentNode? = null

        for (i in nodes.indices) {
            val node = nodes[i]
            val dx = playerX - node.pedestalX
            val dy = playerY - node.pedestalY
            val distSq = dx * dx + dy * dy
            if (distSq <= maxDistSq) {
                if (bestNode == null ||
                    distSq < bestDistSq - 0.01f ||
                    (abs(distSq - bestDistSq) <= 0.01f && node.slotIndex < bestNode.slotIndex)
                ) {
                    bestDistSq = distSq
                    bestNode = node
                }
            }
        }
        return bestNode
    }

    /**
     * Memeriksa apakah pemain berdiri tepat di area pintu portal bilik agen ([doorX], [doorY]).
     */
    fun findDoorAtPlayer(
        playerX: Float,
        playerY: Float,
        nodes: List<WorldAgentNode>,
        halfWidth: Float = RealmLayout.DOOR_HALF_WIDTH_PX,
        halfHeight: Float = RealmLayout.DOOR_HALF_HEIGHT_PX
    ): WorldAgentNode? {
        var bestDistSq = Float.MAX_VALUE
        var bestNode: WorldAgentNode? = null
        for (i in nodes.indices) {
            val node = nodes[i]
            val dx = abs(playerX - node.doorX)
            val dy = abs(playerY - node.doorY)
            if (dx <= halfWidth && dy <= halfHeight) {
                val distSq = dx * dx + dy * dy
                if (bestNode == null || distSq < bestDistSq) {
                    bestDistSq = distSq
                    bestNode = node
                }
            }
        }
        return bestNode
    }

    /**
     * Menemukan bilik kosong terdekat dalam radius kedekatan agar pemain bisa membuat sesi `tmux` baru.
     */
    fun findNearestEmptyBooth(
        playerX: Float,
        playerY: Float,
        nodes: List<WorldAgentNode>,
        booths: List<BoothSlot>,
        radius: Float = RealmLayout.PROXIMITY_RADIUS_PX
    ): BoothSlot? {
        val maxDistSq = radius * radius
        var bestDistSq = Float.MAX_VALUE
        var bestSlot: BoothSlot? = null

        for (i in booths.indices) {
            val slot = booths[i]
            var isOccupied = false
            for (j in nodes.indices) {
                if (nodes[j].slotIndex == slot.slotIndex) {
                    isOccupied = true
                    break
                }
            }
            if (isOccupied) continue

            val dxBot = playerX - slot.x
            val dyBot = playerY - slot.y
            val distBotSq = dxBot * dxBot + dyBot * dyBot

            val dxDoor = playerX - slot.doorX
            val dyDoor = playerY - slot.doorY
            val distDoorSq = dxDoor * dxDoor + dyDoor * dyDoor

            val distSq = minOf(distBotSq, distDoorSq)
            if (distSq <= maxDistSq && distSq < bestDistSq) {
                bestDistSq = distSq
                bestSlot = slot
            }
        }
        return bestSlot
    }

    /**
     * Memotong pratinjau keluaran agen agar bebas ANSI, maksimal 2 baris non-kosong, dan maksimal 34 karakter/baris.
     */
    fun formatBubbleSnippetLines(rawSnippet: String, fallbackStatus: AgentStatus, isMissing: Boolean): List<String> {
        if (isMissing) {
            return listOf("Sesi hilang di server", "Ketuk untuk hidupkan ulang")
        }
        val cleaned = ansiEscapeRegex.replace(rawSnippet, "")
            .replace("\r", "")
            .split('\n')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(2)
            .map { line ->
                if (line.length <= 34) line else "${line.take(33)}…"
            }
            .toList()

        if (cleaned.isNotEmpty()) return cleaned

        return when (fallbackStatus) {
            AgentStatus.WORKING -> listOf("Sedang memproses perintah...")
            AgentStatus.WAITING_APPROVAL -> listOf("Menunggu konfirmasi Anda")
            AgentStatus.ERROR -> listOf("Terdeteksi error di terminal")
            AgentStatus.OFFLINE -> listOf("Koneksi agen terputus")
            AgentStatus.IDLE -> listOf("Siap menerima instruksi")
        }
    }

    /**
     * Memvalidasi nama sesi tmux baru agar aman terhadap karakter khusus dan shell injection.
     */
    fun isValidSessionName(sessionName: String): Boolean =
        safeSessionNameRegex.matches(sessionName.trim())

    /**
     * Memeriksa apakah posisi pemain berada dalam radius interaksi NPC Royal Butler.
     */
    fun isWithinButlerRange(
        playerX: Float,
        playerY: Float,
        world: RealmWorld,
        radiusX: Float = 40f,
        toleranceY: Float = 44f,
        butlerX: Float = world.butlerX,
        butlerY: Float = world.butlerY
    ): Boolean {
        return abs(playerX - butlerX) <= radiusX &&
            abs(playerY - butlerY) <= toleranceY
    }

    /**
     * Memeriksa apakah posisi pemain berada dalam radius interaksi Pohon Yggdrasil.
     */
    fun isWithinYggdrasilRange(
        playerX: Float,
        playerY: Float,
        world: RealmWorld,
        radiusX: Float = 52f,
        toleranceY: Float = 56f
    ): Boolean {
        return abs(playerX - world.yggdrasilX) <= radiusX &&
            abs(playerY - world.yggdrasilY) <= toleranceY
    }

    /**
     * Memeriksa apakah posisi pemain berada dalam radius interaksi NPC Erebus Penjaga Brankas.
     */
    fun isWithinErebusRange(
        playerX: Float,
        playerY: Float,
        world: RealmWorld,
        radiusX: Float = 40f,
        toleranceY: Float = 44f
    ): Boolean {
        return abs(playerX - world.erebusX) <= radiusX &&
            abs(playerY - world.erebusY) <= toleranceY
    }

    /**
     * Memeriksa apakah posisi pemain berada di dekat Rak Pancingan di sisi kiri dalam Sarang NPC.
     */
    fun isWithinFishingRackRange(
        playerX: Float,
        playerY: Float,
        world: RealmWorld,
        radiusX: Float = 38f,
        toleranceY: Float = 44f
    ): Boolean {
        return abs(playerX - world.fishingRackX) <= radiusX &&
            abs(playerY - world.fishingRackY) <= toleranceY
    }

    /**
     * Memeriksa apakah posisi pemain berada di dekat meja Tempat Makan NPC (`npc_dining`).
     */
    fun isWithinDiningRange(
        playerX: Float,
        playerY: Float,
        world: RealmWorld,
        radiusX: Float = 68f,
        toleranceY: Float = 44f
    ): Boolean {
        return abs(playerX - world.diningX) <= radiusX &&
            abs(playerY - world.diningY) <= toleranceY
    }

    /**
     * Memeriksa apakah posisi pemain berada di tepi Danau Bumi dan siap melempar kail pancing.
     */
    fun isWithinLakeShoreRange(
        playerX: Float,
        playerY: Float,
        world: RealmWorld
    ): Boolean = FishingController.isWithinShore(playerX, playerY, world)

    /**
     * Memvalidasi path direktori kerja agar aman terhadap path traversal dan karakter kontrol.
     * String kosong dianggap valid karena akan jatuh kembali ke direktori `~`.
     */
    fun isValidWorkdir(workdir: String): Boolean {
        val trimmed = workdir.trim()
        if (trimmed.isEmpty()) return true
        return try {
            ShellQuoteEscaper.validateWorkdir(trimmed)
            true
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

/**
 * Penilai perubahan status agen untuk memicu [WorldFeedbackCue] secara deterministik dan mudah diuji unit test.
 */
object WorldFeedbackPolicy {

    /**
     * Mengembalikan [WorldFeedbackCue.AGENT_ERROR_ALERT] bila ada agen baru memasuki status `ERROR`,
     * atau [WorldFeedbackCue.AGENT_ATTENTION_ALERT] bila ada agen baru memasuki `WAITING_APPROVAL`.
     */
    fun detectStatusAlertCue(
        previousStatuses: Map<String, AgentStatus>,
        updatedNodes: List<WorldAgentNode>
    ): WorldFeedbackCue? {
        var approvalCue: WorldFeedbackCue? = null
        for (i in updatedNodes.indices) {
            val node = updatedNodes[i]
            val prev = previousStatuses[node.sessionName]
            if (node.status == AgentStatus.ERROR && prev != AgentStatus.ERROR) {
                return WorldFeedbackCue.AGENT_ERROR_ALERT
            }
            if (node.status == AgentStatus.WAITING_APPROVAL &&
                prev != AgentStatus.WAITING_APPROVAL &&
                prev != AgentStatus.ERROR &&
                approvalCue == null
            ) {
                approvalCue = WorldFeedbackCue.AGENT_ATTENTION_ALERT
            }
        }
        return approvalCue
    }

    /**
     * Mengembalikan [WorldFeedbackCue.AGENT_TASK_DONE] bila ada agen bertransisi dari `WORKING` ke `IDLE`.
     */
    fun detectTaskDoneCue(
        previousStatuses: Map<String, AgentStatus>,
        updatedNodes: List<WorldAgentNode>
    ): WorldFeedbackCue? {
        for (i in updatedNodes.indices) {
            val node = updatedNodes[i]
            val prev = previousStatuses[node.sessionName]
            if (prev == AgentStatus.WORKING && node.status == AgentStatus.IDLE) {
                return WorldFeedbackCue.AGENT_TASK_DONE
            }
        }
        return null
    }

    /**
     * Mengembalikan [WorldFeedbackCue.PROXIMITY_ENTER] saat pemain memasuki radius bilik/pintu baru.
     */
    fun detectProximityEnterCue(
        previousSessionName: String?,
        newSessionName: String?
    ): WorldFeedbackCue? {
        return if (newSessionName != null && newSessionName != previousSessionName) {
            WorldFeedbackCue.PROXIMITY_ENTER
        } else {
            null
        }
    }
}

/**
 * ViewModel pengendali dunia platformer *Hell Kingdom*, polling tmux lifecycle-aware `1.8s`,
 * akses pintu portal terminal, quick reply, dan manajemen roster.
 */
class WorldViewModel(
    private val tmuxRepository: TmuxRepository,
    private val vaultRepository: VaultRepository,
    private val connectionStateMachine: ConnectionStateMachine,
    private val networkMonitor: NetworkMonitor,
    private val rosterDataStore: RosterDataStore,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers,
    private val customPlayerNameFlow: StateFlow<String> = MutableStateFlow(""),
    private val onUpdateCustomPlayerName: (String) -> Unit = {},
    private val homeDirectoryBrowser: HomeDirectoryBrowser? = null,
    private val worldPreferencesDataStore: WorldPreferencesDataStore? = null,
    private val powerConstraintProvider: PowerConstraintProvider = PowerConstraintProvider.UNCONSTRAINED
) : ViewModel() {

    private val initialCustomName = PlayerNamePolicy.sanitizeCustomName(customPlayerNameFlow.value)
    private val _uiState = MutableStateFlow(
        WorldUiState(
            customPlayerName = initialCustomName,
            playerDisplayName = PlayerNamePolicy.resolveDisplayName(
                customName = initialCustomName,
                connectionState = connectionStateMachine.state.value,
                configuredHostLabel = null
            )
        )
    )
    val uiState: StateFlow<WorldUiState> = _uiState.asStateFlow()

    private val _inputState = MutableStateFlow(InputState.IDLE)
    val inputState: StateFlow<InputState> = _inputState.asStateFlow()

    private val _feedbackCues = MutableSharedFlow<WorldFeedbackCue>(extraBufferCapacity = 16)
    val feedbackCues: SharedFlow<WorldFeedbackCue> = _feedbackCues.asSharedFlow()

    private val _openTerminalEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val openTerminalEvents: SharedFlow<String> = _openTerminalEvents.asSharedFlow()

    private val _openButlerEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val openButlerEvents: SharedFlow<Unit> = _openButlerEvents.asSharedFlow()

    private val _openYggdrasilEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val openYggdrasilEvents: SharedFlow<Unit> = _openYggdrasilEvents.asSharedFlow()

    private val _openErebusEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val openErebusEvents: SharedFlow<Unit> = _openErebusEvents.asSharedFlow()

    /**
     * State simulasi platformer 60 Hz yang diikat ke siklus hidup [WorldViewModel] agar posisi
     * karakter, arah hadap, dan kamera tetap bertahan saat pengguna membuka terminal lalu kembali.
     */
    val simulationState = WorldSimulationState()

    @Volatile
    private var isForegroundActive = false
    private var pollingJob: Job? = null
    private var projectDirectoryJob: Job? = null
    private val pollMutex = Mutex()
    private val projectDirectoryMutex = Mutex()
    private val autoConnectMutex = Mutex()
    private val inventoryPersistMutex = Mutex()
    private val pendingInventoryWrites = AtomicInteger(0)
    @Volatile
    private var hasLoadedProjectDirectories = false
    @Volatile
    private var lastLiveSessions: List<AgentSession> = emptyList()
    @Volatile
    private var lastRosterEntries: List<AgentRosterEntry> = emptyList()
    @Volatile
    private var currentWorld: RealmWorld = RealmLayout.build()
    @Volatile
    private var currentBoothSlots: List<BoothSlot> = currentWorld.booths
    private val previousStatuses = HashMap<String, AgentStatus>()
    private val createdHomeWorkdirs = linkedSetOf<String>()
    private var allIdleSinceMs: Long = 0L
    @Volatile
    private var autoConnectAttempted = false
    @Volatile
    private var lastRolledBotSkin: CharacterSkin? = null
    @Volatile
    private var latestPowerConstraint: PowerShaderConstraint = PowerShaderConstraint.NONE
    @Volatile
    private var persistedSeasonAnchorEpochMs: Long = 0L

    init {
        loadInitialState()
        observeConnectionAndNetwork()
        observeRosterEntries()
        observeCustomPlayerName()
        observeWorldPreferences()
        observePowerConstraints()
    }

    private fun observeWorldPreferences() {
        val prefsStore = worldPreferencesDataStore ?: return
        viewModelScope.launch(dispatchers.io) {
            val anchorNow = prefsStore.ensureSeasonAnchorInitialized(System.currentTimeMillis())
            persistedSeasonAnchorEpochMs = anchorNow
            prefsStore.preferencesFlow.collect { snapshot ->
                val effectiveAnchor = if (snapshot.seasonAnchorEpochMs > 0L) {
                    snapshot.seasonAnchorEpochMs
                } else {
                    persistedSeasonAnchorEpochMs
                }
                persistedSeasonAnchorEpochMs = effectiveAnchor
                val seasonStatus = WorldSeasonCalendar.resolveStatus(
                    nowEpochMs = System.currentTimeMillis(),
                    anchorEpochMs = effectiveAnchor,
                    overrideMode = snapshot.seasonOverrideMode
                )
                val effective = PowerShaderPolicy.resolveEffectiveLevel(
                    requestedLevel = snapshot.hdShaderLevel,
                    constraint = latestPowerConstraint
                )
                val activeReason = if (effective != snapshot.hdShaderLevel) {
                    latestPowerConstraint.reason
                } else {
                    null
                }
                _uiState.update { state ->
                    state.copy(
                        hdShaderLevel = snapshot.hdShaderLevel,
                        effectiveHdShaderLevel = effective,
                        powerDowngradeReason = activeReason,
                        reduceFlashing = snapshot.reduceFlashing,
                        reduceCameraShake = snapshot.reduceCameraShake,
                        leftHandedDpad = snapshot.leftHandedDpad,
                        cinematicPostFxEnabled = snapshot.cinematicPostFxEnabled,
                        weatherOverrideMode = snapshot.weatherOverrideMode,
                        seasonOverrideMode = snapshot.seasonOverrideMode,
                        activeSeason = seasonStatus.activeSeason,
                        seasonRemainingDays = seasonStatus.remainingDays,
                        inventoryState = if (pendingInventoryWrites.get() == 0) {
                            snapshot.inventoryState
                        } else {
                            state.inventoryState
                        },
                        worldHeaderHiddenByDefault = snapshot.worldHeaderHiddenByDefault,
                        worldInventoryHiddenByDefault = snapshot.worldInventoryHiddenByDefault
                    )
                }
            }
        }
    }

    private fun observePowerConstraints() {
        viewModelScope.launch(dispatchers.io) {
            powerConstraintProvider.constraintFlow.collect { constraint ->
                latestPowerConstraint = constraint
                _uiState.update { state ->
                    val newEffective = PowerShaderPolicy.resolveEffectiveLevel(
                        requestedLevel = state.hdShaderLevel,
                        constraint = constraint
                    )
                    val activeReason = if (newEffective != state.hdShaderLevel) {
                        constraint.reason
                    } else {
                        null
                    }
                    val bannerNotice = PowerShaderPolicy.transitionBannerMessage(
                        previousEffective = state.effectiveHdShaderLevel,
                        newEffective = newEffective,
                        requestedLevel = state.hdShaderLevel,
                        reason = constraint.reason
                    )
                    state.copy(
                        effectiveHdShaderLevel = newEffective,
                        powerDowngradeReason = activeReason,
                        bannerMessage = bannerNotice ?: state.bannerMessage,
                        isBannerError = if (bannerNotice != null) false else state.isBannerError
                    )
                }
            }
        }
    }

    private fun observeCustomPlayerName() {
        viewModelScope.launch(dispatchers.main) {
            customPlayerNameFlow.collect { rawName ->
                val clean = PlayerNamePolicy.sanitizeCustomName(rawName)
                _uiState.update { state ->
                    state.copy(
                        customPlayerName = clean,
                        playerDisplayName = PlayerNamePolicy.resolveDisplayName(
                            customName = clean,
                            connectionState = state.connectionState,
                            configuredHostLabel = state.configuredHostLabel
                        )
                    )
                }
            }
        }
    }

    /**
     * Memperbarui nama tampilan kustom player secara persisten; string kosong mengembalikan mode otomatis.
     */
    fun updateCustomPlayerName(rawName: String) {
        val clean = PlayerNamePolicy.sanitizeCustomName(rawName)
        onUpdateCustomPlayerName(clean)
        _uiState.update { state ->
            state.copy(
                customPlayerName = clean,
                playerDisplayName = PlayerNamePolicy.resolveDisplayName(
                    customName = clean,
                    connectionState = state.connectionState,
                    configuredHostLabel = state.configuredHostLabel
                )
            )
        }
    }

    private fun loadInitialState() {
        viewModelScope.launch(dispatchers.io) {
            try {
                val profile = vaultRepository.loadDefaultProfile()
                val roster = rosterDataStore.loadRoster()
                lastRosterEntries = roster
                val nodes = buildWorldAgentNodes(
                    roster = roster,
                    liveSessions = lastLiveSessions,
                    connectionState = connectionStateMachine.state.value
                )
                val hostLabel = profile?.let { "${it.username}@${it.host}:${it.port}" }
                val fallbackDirs = ProjectDirectoryResolver.mergeWithFallback(
                    discovered = emptyList(),
                    knownRosterWorkdirs = roster.map { it.workdir }
                )
                _uiState.update { state ->
                    state.copy(
                        hasConfiguredProfile = profile != null,
                        configuredHostLabel = hostLabel,
                        playerDisplayName = PlayerNamePolicy.resolveDisplayName(
                            customName = state.customPlayerName,
                            connectionState = state.connectionState,
                            configuredHostLabel = hostLabel
                        ),
                        allRosterEntries = roster,
                        agentNodes = nodes,
                        projectDirectories = if (state.projectDirectories.isEmpty()) fallbackDirs else state.projectDirectories
                    )
                }
                maybeAutoConnect()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                SafeLogger.w(TAG, "Gagal memuat profil awal vault atau roster: ${ex.message}", ex)
            }
        }
    }

    private fun observeConnectionAndNetwork() {
        viewModelScope.launch(dispatchers.main) {
            connectionStateMachine.state.collect { connState ->
                val pendingPin = (connState as? ConnectionState.AwaitingHostKeyTrust)?.pendingPin
                val mismatchInfo = (connState as? ConnectionState.HostKeyMismatch)?.info
                _uiState.update { state ->
                    val updatedNodes = buildWorldAgentNodes(
                        roster = state.allRosterEntries,
                        liveSessions = lastLiveSessions,
                        connectionState = connState
                    )
                    state.copy(
                        connectionState = connState,
                        agentNodes = updatedNodes,
                        playerDisplayName = PlayerNamePolicy.resolveDisplayName(
                            customName = state.customPlayerName,
                            connectionState = connState,
                            configuredHostLabel = state.configuredHostLabel
                        ),
                        pendingHostKeyPin = pendingPin,
                        hostKeyMismatchInfo = mismatchInfo
                    )
                }
                reconcilePollingLoop()
                if (connState is ConnectionState.Connected) {
                    if (!hasLoadedProjectDirectories) {
                        refreshProjectDirectories(force = false)
                    }
                } else if (connState is ConnectionState.Disconnected || connState is ConnectionState.Failed) {
                    hasLoadedProjectDirectories = false
                    projectDirectoryJob?.cancel()
                    projectDirectoryJob = null
                    _uiState.update { it.copy(isLoadingProjectDirectories = false) }
                }
            }
        }

        viewModelScope.launch(dispatchers.main) {
            networkMonitor.networkStatus.collect { status ->
                _uiState.update { it.copy(networkStatus = status) }
                if (status.isConnected) {
                    maybeAutoConnect()
                }
            }
        }
    }

    private fun observeRosterEntries() {
        viewModelScope.launch(dispatchers.main) {
            rosterDataStore.entriesFlow.collectLatest { entries ->
                lastRosterEntries = entries
                _uiState.update { state ->
                    val updatedNodes = buildWorldAgentNodes(
                        roster = entries,
                        liveSessions = lastLiveSessions,
                        connectionState = state.connectionState
                    )
                    state.copy(
                        allRosterEntries = entries,
                        agentNodes = updatedNodes
                    )
                }
            }
        }
    }

    /**
     * Mengaktifkan atau menjeda polling tmux `1.8s` sesuai status foreground UI (`Lifecycle.State.STARTED`).
     */
    fun setForegroundActive(active: Boolean) {
        if (isForegroundActive == active) return
        isForegroundActive = active
        reconcilePollingLoop()
        if (active) {
            viewModelScope.launch(dispatchers.io) {
                val profile = vaultRepository.loadDefaultProfile()
                val hostLabel = profile?.let { "${it.username}@${it.host}:${it.port}" }
                _uiState.update { state ->
                    state.copy(
                        hasConfiguredProfile = profile != null,
                        configuredHostLabel = hostLabel,
                        playerDisplayName = PlayerNamePolicy.resolveDisplayName(
                            customName = state.customPlayerName,
                            connectionState = state.connectionState,
                            configuredHostLabel = hostLabel
                        )
                    )
                }
                if (_uiState.value.connectionState !is ConnectionState.Connected) {
                    maybeAutoConnect()
                }
            }
        }
    }

    private fun reconcilePollingLoop() {
        val shouldPoll = isForegroundActive && _uiState.value.connectionState is ConnectionState.Connected
        if (!shouldPoll) {
            pollingJob?.cancel()
            pollingJob = null
            _uiState.update { it.copy(isPollingActive = false) }
            return
        }
        if (pollingJob?.isActive == true) return

        _uiState.update { it.copy(isPollingActive = true) }
        pollingJob = viewModelScope.launch(dispatchers.io) {
            while (isActive && isForegroundActive) {
                pollSessionsOnce()
                val intervalMs = computePollingIntervalMs()
                delay(intervalMs)
            }
        }
    }

    private fun computePollingIntervalMs(): Long {
        val nodes = _uiState.value.agentNodes
        val nowMs = System.currentTimeMillis()
        val allIdle = nodes.isEmpty() || nodes.all { it.status == AgentStatus.IDLE || it.status == AgentStatus.OFFLINE }
        return if (allIdle) {
            if (allIdleSinceMs == 0L) {
                allIdleSinceMs = nowMs
            }
            if ((nowMs - allIdleSinceMs) >= IDLE_BACKOFF_THRESHOLD_MS) {
                IDLE_POLLING_INTERVAL_MS
            } else {
                ACTIVE_POLLING_INTERVAL_MS
            }
        } else {
            allIdleSinceMs = 0L
            ACTIVE_POLLING_INTERVAL_MS
        }
    }

    private suspend fun pollSessionsOnce() {
        pollMutex.withLock {
            if (_uiState.value.connectionState !is ConnectionState.Connected) return
            when (val result = tmuxRepository.listAgentSessions()) {
                is SshResult.Success -> {
                    lastLiveSessions = result.data
                    val reconciled = rosterDataStore.reconcileAndSave(result.data)
                    lastRosterEntries = reconciled.updatedRoster
                    val updatedNodes = buildWorldAgentNodes(
                        roster = reconciled.updatedRoster,
                        liveSessions = result.data,
                        connectionState = _uiState.value.connectionState
                    )
                    val alertCue = WorldFeedbackPolicy.detectStatusAlertCue(previousStatuses, updatedNodes)
                    val doneCue = if (alertCue == null) {
                        WorldFeedbackPolicy.detectTaskDoneCue(previousStatuses, updatedNodes)
                    } else {
                        null
                    }
                    previousStatuses.clear()
                    for (i in updatedNodes.indices) {
                        previousStatuses[updatedNodes[i].sessionName] = updatedNodes[i].status
                    }
                    _uiState.update { state ->
                        state.copy(
                            allRosterEntries = reconciled.updatedRoster,
                            agentNodes = updatedNodes
                        )
                    }
                    if (alertCue != null) {
                        _feedbackCues.tryEmit(alertCue)
                    } else if (doneCue != null) {
                        _feedbackCues.tryEmit(doneCue)
                    }
                }

                is SshResult.Failure -> {
                    SafeLogger.w(TAG, "Polling tmux gagal: ${result.message}")
                    if (result is SshResult.Failure.NetworkUnreachable ||
                        result is SshResult.Failure.UnknownError
                    ) {
                        connectionStateMachine.onConnectionLost(result.message)
                    }
                }
            }
        }
    }

    private fun maybeAutoConnect() {
        if (autoConnectAttempted || !isForegroundActive) return
        val conn = _uiState.value.connectionState
        if (conn !is ConnectionState.Disconnected) return
        viewModelScope.launch(dispatchers.io) {
            autoConnectMutex.withLock {
                if (autoConnectAttempted || !isForegroundActive) return@withLock
                if (_uiState.value.connectionState !is ConnectionState.Disconnected) return@withLock
                val profile = vaultRepository.loadDefaultProfile() ?: return@withLock
                autoConnectAttempted = true
                connectionStateMachine.connect(profile)
            }
        }
    }

    /**
     * Memperbarui snapshot [InputState] pemain apabila konsumen luar membutuhkan pemantauan status tombol.
     */
    fun onInputStateChanged(input: InputState) {
        if (_inputState.value != input) {
            _inputState.value = input
        }
    }

    /**
     * Mengevaluasi zona aktif (*Neraka / Bumi / Surga*), pintu portal, agen terdekat, atau bilik
     * kosong terdekat ketika posisi Devil berpindah.
     */
    fun onPlayerPositionUpdated(x: Float, y: Float) {
        val state = _uiState.value
        val newZone = currentWorld.zoneBounds.zoneAtWorldX(x)
        val doorNode = WorldMovementMath.findDoorAtPlayer(x, y, state.agentNodes)
        val nearestBot = WorldMovementMath.findNearestBotInRange(x, y, state.agentNodes)
        val emptyBooth = if (doorNode == null && nearestBot == null) {
            WorldMovementMath.findNearestEmptyBooth(x, y, state.agentNodes, currentBoothSlots)
        } else {
            null
        }
        val liveButlerX = if (simulationState.torchLighterController.isBusyLightingTorches) {
            simulationState.torchLighterController.x
        } else {
            currentWorld.butlerX
        }
        val liveButlerY = if (simulationState.torchLighterController.isBusyLightingTorches) {
            simulationState.torchLighterController.y
        } else {
            currentWorld.butlerY
        }
        val nearButler = doorNode == null &&
            nearestBot == null &&
            emptyBooth == null &&
            WorldMovementMath.isWithinButlerRange(
                playerX = x,
                playerY = y,
                world = currentWorld,
                radiusX = BUTLER_INTERACT_RADIUS_PX,
                toleranceY = BUTLER_VERTICAL_TOLERANCE_PX,
                butlerX = liveButlerX,
                butlerY = liveButlerY
            )
        val nearYggdrasil = doorNode == null &&
            nearestBot == null &&
            emptyBooth == null &&
            !nearButler &&
            WorldMovementMath.isWithinYggdrasilRange(
                playerX = x,
                playerY = y,
                world = currentWorld,
                radiusX = YGGDRASIL_INTERACT_RADIUS_PX,
                toleranceY = YGGDRASIL_VERTICAL_TOLERANCE_PX
            )
        val nearErebus = doorNode == null &&
            nearestBot == null &&
            emptyBooth == null &&
            !nearButler &&
            !nearYggdrasil &&
            WorldMovementMath.isWithinErebusRange(
                playerX = x,
                playerY = y,
                world = currentWorld,
                radiusX = EREBUS_INTERACT_RADIUS_PX,
                toleranceY = EREBUS_VERTICAL_TOLERANCE_PX
            )
        val noCoreTarget = doorNode == null &&
            nearestBot == null &&
            emptyBooth == null &&
            !nearButler &&
            !nearYggdrasil &&
            !nearErebus
        val nearFishingRack = noCoreTarget &&
            WorldMovementMath.isWithinFishingRackRange(x, y, currentWorld)
        val nearDining = noCoreTarget &&
            !nearFishingRack &&
            WorldMovementMath.isWithinDiningRange(x, y, currentWorld)
        val nearLakeShore = noCoreTarget &&
            !nearFishingRack &&
            !nearDining &&
            WorldMovementMath.isWithinLakeShoreRange(x, y, currentWorld)

        val newBotSession = nearestBot?.sessionName
        val newDoorSession = doorNode?.sessionName
        val atDoor = doorNode != null
        val prevTarget = state.activeBotSessionName ?: state.activeDoorSessionName
        val newTarget = newBotSession ?: newDoorSession

        if (state.currentZone != newZone ||
            state.activeBotSessionName != newBotSession ||
            state.focusedEmptyBooth?.slotIndex != emptyBooth?.slotIndex ||
            state.isPlayerAtDoor != atDoor ||
            state.activeDoorSessionName != newDoorSession ||
            state.isNearButler != nearButler ||
            state.isNearYggdrasil != nearYggdrasil ||
            state.isNearErebus != nearErebus ||
            state.isNearFishingRack != nearFishingRack ||
            state.isNearDining != nearDining ||
            state.isNearLakeShore != nearLakeShore
        ) {
            _uiState.update { current ->
                current.copy(
                    currentZone = newZone,
                    activeBotSessionName = newBotSession,
                    focusedEmptyBooth = emptyBooth,
                    isPlayerAtDoor = atDoor,
                    activeDoorSessionName = newDoorSession,
                    isNearButler = nearButler,
                    isNearYggdrasil = nearYggdrasil,
                    isNearErebus = nearErebus,
                    isNearFishingRack = nearFishingRack,
                    isNearDining = nearDining,
                    isNearLakeShore = nearLakeShore
                )
            }
            val cue = WorldFeedbackPolicy.detectProximityEnterCue(prevTarget, newTarget)
            if (cue != null) {
                _feedbackCues.tryEmit(cue)
            } else if (
                (!state.isNearButler && nearButler) ||
                (!state.isNearYggdrasil && nearYggdrasil) ||
                (!state.isNearErebus && nearErebus) ||
                (!state.isNearFishingRack && nearFishingRack) ||
                (!state.isNearDining && nearDining && state.inventoryState.heldFishSpecies != null)
            ) {
                _feedbackCues.tryEmit(WorldFeedbackCue.PROXIMITY_ENTER)
            }
        }
    }

    /**
     * Memicu umpan balik teleportasi pulang ke *White Door* di pusat Bumi dan menutup dialog bilik.
     */
    fun onRespawnToHome() {
        _feedbackCues.tryEmit(WorldFeedbackCue.DOOR_ENTERED)
        _uiState.update { current ->
            current.copy(
                modalBotSessionName = null,
                activeBotSessionName = null,
                focusedEmptyBooth = null,
                isPlayerAtDoor = false,
                activeDoorSessionName = null,
                currentZone = WorldZone.EARTH,
                isNearButler = false,
                isNearYggdrasil = false,
                isNearErebus = false,
                isNearFishingRack = false,
                isNearDining = false,
                isNearLakeShore = false,
                fishingPhase = FishingPhase.IDLE
            )
        }
    }

    /**
     * Menjalankan aksi kontekstual tombol `ACT`:
     * - Jika berdiri di pintu bilik (`isPlayerAtDoor`), langsung masuk terminal (`tmux attach`) atau buka modal bila sesi hilang;
     * - Jika dekat dengan Bot, membuka `BotInteractModalDialog` & Quick Reply;
     * - Jika dekat dengan bilik kosong, membuka dialog pembuatan sesi baru.
     */
    fun onActionPressed(playerX: Float, playerY: Float) {
        val state = _uiState.value

        if (simulationState.fishingController.isActive) {
            handleActiveFishingAction()
            return
        }

        val doorNode = WorldMovementMath.findDoorAtPlayer(playerX, playerY, state.agentNodes)
        if (doorNode != null) {
            if (doorNode.isSessionMissing) {
                _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
                _uiState.update { current ->
                    current.copy(
                        activeBotSessionName = doorNode.sessionName,
                        modalBotSessionName = doorNode.sessionName
                    )
                }
            } else {
                _feedbackCues.tryEmit(WorldFeedbackCue.DOOR_ENTERED)
                _uiState.update { it.copy(modalBotSessionName = null) }
                _openTerminalEvents.tryEmit(doorNode.sessionName)
            }
            return
        }

        val nearestBot = WorldMovementMath.findNearestBotInRange(playerX, playerY, state.agentNodes)
        if (nearestBot != null) {
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            _uiState.update { current ->
                current.copy(
                    activeBotSessionName = nearestBot.sessionName,
                    modalBotSessionName = nearestBot.sessionName
                )
            }
            return
        }

        val emptyBooth = WorldMovementMath.findNearestEmptyBooth(
            playerX = playerX,
            playerY = playerY,
            nodes = state.agentNodes,
            booths = currentBoothSlots
        )
        if (emptyBooth != null) {
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            onOpenCreateSessionDialog(
                targetSlotIndex = emptyBooth.slotIndex
            )
            return
        }

        val liveButlerX = if (simulationState.torchLighterController.isBusyLightingTorches) {
            simulationState.torchLighterController.x
        } else {
            currentWorld.butlerX
        }
        val liveButlerY = if (simulationState.torchLighterController.isBusyLightingTorches) {
            simulationState.torchLighterController.y
        } else {
            currentWorld.butlerY
        }
        val nearButler = WorldMovementMath.isWithinButlerRange(
            playerX = playerX,
            playerY = playerY,
            world = currentWorld,
            radiusX = BUTLER_INTERACT_RADIUS_PX,
            toleranceY = BUTLER_VERTICAL_TOLERANCE_PX,
            butlerX = liveButlerX,
            butlerY = liveButlerY
        )
        if (nearButler) {
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            _openButlerEvents.tryEmit(Unit)
            return
        }

        val nearYggdrasil = WorldMovementMath.isWithinYggdrasilRange(
            playerX = playerX,
            playerY = playerY,
            world = currentWorld,
            radiusX = YGGDRASIL_INTERACT_RADIUS_PX,
            toleranceY = YGGDRASIL_VERTICAL_TOLERANCE_PX
        )
        if (nearYggdrasil) {
            _feedbackCues.tryEmit(WorldFeedbackCue.INTERACT_TRIGGERED)
            _openYggdrasilEvents.tryEmit(Unit)
            return
        }

        val nearErebus = WorldMovementMath.isWithinErebusRange(
            playerX = playerX,
            playerY = playerY,
            world = currentWorld,
            radiusX = EREBUS_INTERACT_RADIUS_PX,
            toleranceY = EREBUS_VERTICAL_TOLERANCE_PX
        )
        if (nearErebus) {
            _feedbackCues.tryEmit(WorldFeedbackCue.INTERACT_TRIGGERED)
            _openErebusEvents.tryEmit(Unit)
            return
        }

        if (WorldMovementMath.isWithinFishingRackRange(playerX, playerY, currentWorld)) {
            onInteractFishingRack()
            return
        }

        val heldFish = state.inventoryState.heldFishSpecies
        if (heldFish != null && WorldMovementMath.isWithinDiningRange(playerX, playerY, currentWorld)) {
            onPlaceFishAtDining(heldFish)
            return
        }

        if (state.inventoryState.isHoldingFishingRod &&
            WorldMovementMath.isWithinLakeShoreRange(playerX, playerY, currentWorld)
        ) {
            startFishingCast(playerX, playerY)
            return
        }

        _feedbackCues.tryEmit(WorldFeedbackCue.INTERACT_TRIGGERED)
    }

    /** Memilih item di kotak Inventory bergaya Growtopia (Pedang Ganda Default, Pancingan, atau Ikan). */
    fun onEquipInventoryItem(itemId: String) {
        val current = _uiState.value.inventoryState
        val next = current.equipItem(itemId)
        if (next == current) return
        if (!next.isHoldingFishingRod && simulationState.fishingController.isActive) {
            simulationState.fishingController.cancel()
        }
        _uiState.update { state ->
            state.copy(
                inventoryState = next,
                fishingPhase = simulationState.fishingController.phase
            )
        }
        _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
        persistInventoryState()
    }

    /** Menangani interaksi ambil atau taruh Pancingan pada Rak Pancingan di dalam Sarang NPC. */
    fun onInteractFishingRack() {
        val current = _uiState.value.inventoryState
        when {
            !current.hasFishingRod -> {
                val next = current.pickupFishingRod()
                _uiState.update { state ->
                    state.copy(
                        inventoryState = next,
                        bannerMessage = "Pancingan diambil dari rak Sarang! Bawa ke tepi Danau untuk memancing.",
                        isBannerError = false
                    )
                }
                simulationState.particlePool.emitInteractBurst(currentWorld.fishingRackX, currentWorld.fishingRackY - 10f)
                _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
                persistInventoryState()
            }
            current.equippedRodTier == FishingRodTier.BAMBOO -> {
                if (simulationState.fishingController.isActive) {
                    simulationState.fishingController.cancel()
                }
                val next = current.stowFishingRod()
                _uiState.update { state ->
                    state.copy(
                        inventoryState = next,
                        fishingPhase = simulationState.fishingController.phase,
                        bannerMessage = "Pancingan ditaruh kembali di rak Sarang.",
                        isBannerError = false
                    )
                }
                _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
                persistInventoryState()
            }
            else -> {
                _uiState.update { state ->
                    state.copy(
                        bannerMessage = "Pancingan sudah ada di tas. Pegang Pancingan dulu untuk menaruhnya di rak.",
                        isBannerError = false
                    )
                }
                _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            }
        }
    }

    /** Menangani ketukan langsung pada Rak Pancingan di Canvas (ambil/taruh bila dekat, beri petunjuk bila jauh). */
    fun onFishingRackTapped(playerX: Float, playerY: Float) {
        if (WorldMovementMath.isWithinFishingRackRange(playerX, playerY, currentWorld)) {
            onInteractFishingRack()
        } else {
            _uiState.update { state ->
                state.copy(
                    bannerMessage = "Dekati Rak Pancingan di dalam Sarang untuk mengambil atau menaruh pancingan.",
                    isBannerError = false
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
        }
    }

    /** Menangani ketukan langsung pada meja Tempat Makan NPC di Canvas. */
    fun onDiningTableTapped(playerX: Float, playerY: Float) {
        val heldFish = _uiState.value.inventoryState.heldFishSpecies
        if (heldFish == null) {
            val count = simulationState.diningFeastController.fishCount
            val msg = if (count > 0) {
                "Ada $count ikan di Tempat Makan! Hewan roaming sedang menyantapnya."
            } else {
                "Pegang ikan dari tas lalu ketuk Tempat Makan untuk memberi makan hewan roaming."
            }
            _uiState.update { it.copy(bannerMessage = msg, isBannerError = false) }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        if (WorldMovementMath.isWithinDiningRange(playerX, playerY, currentWorld)) {
            onPlaceFishAtDining(heldFish)
        } else {
            _uiState.update {
                it.copy(
                    bannerMessage = "Dekati Tempat Makan untuk menaruh ${heldFish.displayName} bagi hewan roaming.",
                    isBannerError = false
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
        }
    }

    /**
     * Menangani ketukan langsung pada **Bait Shop** di Canvas (tanpa tombol & tanpa auto-interact):
     * - Tutup pukul `00:00–03:00`: hanya memberi tahu status tutup.
     * - Buka pukul `03:00–24:00`: membuka dialog Jual Ikan & Beli 7 Rod spesial.
     */
    fun onBaitShopTapped(daySeconds: Float = CelestialOrbitMath.currentLocalSecondsOfDay()) {
        if (!BaitShopSchedule.isOpen(daySeconds)) {
            _uiState.update { state ->
                state.copy(
                    showBaitShopDialog = false,
                    bannerMessage = "Toko Umpan tutup pukul 00:00–03:00 — Pak Nelayan sedang istirahat.",
                    isBannerError = false
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        _uiState.update { state -> state.copy(showBaitShopDialog = true) }
        _feedbackCues.tryEmit(WorldFeedbackCue.INTERACT_TRIGGERED)
    }

    /** Menutup dialog Bait Shop. */
    fun onDismissBaitShop() {
        _uiState.update { state -> state.copy(showBaitShopDialog = false) }
    }

    /** Menjual [quantity] ekor [species] di Bait Shop untuk mendapatkan Koin Emas. */
    fun onSellFish(species: FishSpecies, quantity: Int = 1) {
        val sold = _uiState.value.inventoryState.sellFish(species, quantity) ?: return
        val (nextInv, earned) = sold
        _uiState.update { state ->
            state.copy(
                inventoryState = nextInv,
                bannerMessage = "Terjual ${quantity.coerceAtMost(_uiState.value.inventoryState.fishCounts[species] ?: 1)}x ${species.displayName} (+$earned koin)!",
                isBannerError = false
            )
        }
        _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
        persistInventoryState()
    }

    /** Menjual cepat ikan kategori Biasa hingga Langka (melindungi ikan Epik & Mitos tetap di tas). */
    fun onSellCommonRareFish() {
        val sold = _uiState.value.inventoryState.sellAllFish(includeHighRarity = false) ?: return
        val (nextInv, count, earned) = sold
        _uiState.update { state ->
            state.copy(
                inventoryState = nextInv,
                bannerMessage = "Terjual $count ikan (+$earned koin)! Ikan Epik & Mitos tetap aman.",
                isBannerError = false
            )
        }
        _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
        persistInventoryState()
    }

    /** Membeli joran spesial [tier] di Bait Shop dan langsung memakainya. */
    fun onBuyFishingRod(tier: FishingRodTier) {
        val current = _uiState.value.inventoryState
        if (current.ownsRod(tier)) {
            onEquipFishingRod(tier)
            return
        }
        val bought = current.buyShopRod(tier)
        if (bought == null) {
            val missing = (tier.priceCoins - current.coins).coerceAtLeast(1)
            _uiState.update { state ->
                state.copy(
                    bannerMessage = "Koin belum cukup untuk ${tier.displayName} (kurang $missing koin). Jual ikan dulu!",
                    isBannerError = true
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        _uiState.update { state ->
            state.copy(
                inventoryState = bought,
                bannerMessage = "Membeli & memakai ${tier.displayName} (+${tier.easeBonusPct}% mudah lawan ikan)!",
                isBannerError = false
            )
        }
        simulationState.particlePool.emitInteractBurst(currentWorld.baitShopX, currentWorld.baitShopY - 36f)
        _feedbackCues.tryEmit(WorldFeedbackCue.AGENT_TASK_DONE)
        persistInventoryState()
    }

    /** Memakai joran [tier] yang sudah dimiliki langsung dari Bait Shop. */
    fun onEquipFishingRod(tier: FishingRodTier) {
        val current = _uiState.value.inventoryState
        if (!current.ownsRod(tier)) return
        val next = current.equipItem(tier.itemId)
        _uiState.update { state ->
            state.copy(
                inventoryState = next,
                bannerMessage = "Memakai ${tier.displayName} (+${tier.easeBonusPct}% mudah).",
                isBannerError = false
            )
        }
        _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
        persistInventoryState()
    }

    /** Membeli umpan [type] (1x atau paket 5x) di Bait Shop dan menjadikannya umpan aktif. */
    fun onBuyBait(type: FishingBaitType, packOfFive: Boolean) {
        val qty = if (packOfFive) 5 else 1
        val cost = if (packOfFive) type.pricePack5Coins else type.priceSingleCoins
        val current = _uiState.value.inventoryState
        val bought = current.buyBait(type, quantity = qty, totalCost = cost)
        if (bought == null) {
            val missing = (cost - current.coins).coerceAtLeast(1)
            _uiState.update { state ->
                state.copy(
                    bannerMessage = "Koin belum cukup untuk ${qty}x ${type.displayName} (kurang $missing koin).",
                    isBannerError = true
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        _uiState.update { state ->
            state.copy(
                inventoryState = bought,
                bannerMessage = "Membeli ${qty}x ${type.displayName} (stok: ${bought.baitCount(type)})!",
                isBannerError = false
            )
        }
        _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
        persistInventoryState()
    }

    /** Memilih umpan [type] yang dimiliki sebagai umpan aktif untuk lemparan pancing berikutnya. */
    fun onSelectBait(type: FishingBaitType) {
        val current = _uiState.value.inventoryState
        if (current.baitCount(type) <= 0) return
        val next = current.selectBait(type)
        _uiState.update { state ->
            state.copy(
                inventoryState = next,
                bannerMessage = "Umpan aktif: ${type.displayName} (sisa ${next.baitCount(type)}).",
                isBannerError = false
            )
        }
        _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
        persistInventoryState()
    }

    /** Mengklaim `10x Normal Bait` gratis harian dari Pak Nelayan (reset setiap pukul `07:00` pagi). */
    fun onClaimDailyFreeBait(nowEpochMs: Long = System.currentTimeMillis()) {
        val cycleKey = DailyBaitResetSchedule.cycleKeyFor(nowEpochMs)
        val claimed = _uiState.value.inventoryState.claimDailyFreeNormalBait(cycleKey)
        if (claimed == null) {
            _uiState.update { state ->
                state.copy(
                    bannerMessage = "Umpan gratis hari ini sudah diambil. Reset lagi besok pukul 07:00 pagi!",
                    isBannerError = false
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        _uiState.update { state ->
            state.copy(
                inventoryState = claimed,
                bannerMessage = "Pak Nelayan memberimu +10 Normal Bait gratis! (Stok: ${claimed.baitCount(FishingBaitType.NORMAL)})",
                isBannerError = false
            )
        }
        simulationState.particlePool.emitInteractBurst(currentWorld.baitShopX, currentWorld.baitShopY - 36f)
        _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
        persistInventoryState()
    }

    /** Menangani ketukan langsung pada area Danau Bumi di Canvas untuk melempar atau menarik kail pancing. */
    fun onLakeTapped(playerX: Float, playerY: Float) {
        if (simulationState.fishingController.isActive) {
            handleActiveFishingAction()
            return
        }
        val state = _uiState.value
        if (!state.inventoryState.isHoldingFishingRod) {
            val hasAnyRod = state.inventoryState.hasFishingRod || state.inventoryState.ownedShopRods.isNotEmpty()
            val msg = if (state.activeSeason == WorldSeason.WINTER) {
                "Danau Bumi membeku di musim salju — bisa diinjak dan diseberangi (atau gunakan Yggdrasil Rod)!"
            } else if (!hasAnyRod) {
                "Ambil Pancingan dulu di Rak dalam Sarang NPC untuk memancing di danau."
            } else {
                "Pilih Pancingan dari kotak Inventory untuk memancing di danau."
            }
            _uiState.update { it.copy(bannerMessage = msg, isBannerError = false) }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        startFishingCast(playerX, playerY)
    }

    /** Meletakkan 1 ekor ikan [species] dari Inventory ke meja Tempat Makan NPC (`npc_dining`). */
    fun onPlaceFishAtDining(species: FishSpecies) {
        val current = _uiState.value.inventoryState
        val consumed = current.consumeFish(species) ?: return
        val placed = simulationState.diningFeastController.placeFish(species)
        if (!placed) {
            _uiState.update { state ->
                state.copy(
                    bannerMessage = "Meja Tempat Makan penuh (maksimal ${DiningFeastController.MAX_PLACED_FISH} ikan). Tunggu pet menghabiskannya!",
                    isBannerError = false
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        val isStormNow = simulationState.seasonController.isSnowstormActive
        val phaseNow = AmbientSchedule.resolvePhase(
            CelestialOrbitMath.currentLocalSecondsOfDay(),
            isStormNow
        )
        val banner = when (phaseNow) {
            AmbientSchedulePhase.STORM_SHELTER ->
                "${species.displayName} ditaruh di Tempat Makan! Hewan sedang berteduh dari badai salju."
            AmbientSchedulePhase.NEST_SLEEP ->
                "${species.displayName} ditaruh di Tempat Makan! Hewan akan memakannya saat bangun pagi."
            else ->
                "${species.displayName} ditaruh di Tempat Makan! Hewan roaming segera datang makan."
        }
        val diningCount = simulationState.diningFeastController.fishCount
        _uiState.update { state ->
            state.copy(
                inventoryState = consumed,
                diningFishCount = diningCount,
                bannerMessage = banner,
                isBannerError = false
            )
        }
        simulationState.particlePool.emitDiningFeastCrumbs(currentWorld.diningX, currentWorld.diningY - 22f)
        _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
        persistInventoryState()
    }

    /** Dipanggil dari loop simulasi saat ikan berhasil dipancing hingga masuk ke tangan Devil. */
    fun onFishCaught(
        species: FishSpecies,
        count: Int = 1,
        bonusCoins: Int = 0,
        noticeMessage: String? = null
    ) {
        val next = _uiState.value.inventoryState
            .addFish(species, delta = count)
            .addCoins(bonusCoins)
        _uiState.update { state ->
            state.copy(
                inventoryState = next,
                fishingPhase = simulationState.fishingController.phase,
                bannerMessage = noticeMessage ?: "Dapat ${species.displayName} (${species.dropRateLabel})!",
                isBannerError = false
            )
        }
        val cue = when (species.rarity) {
            FishRarity.MYTHIC,
            FishRarity.EPIC -> WorldFeedbackCue.AGENT_TASK_DONE
            else -> WorldFeedbackCue.QUICK_REPLY_SENT
        }
        _feedbackCues.tryEmit(cue)
        persistInventoryState()
    }

    /** Menyinkronkan perubahan fase memancing & pesan notifikasi non-60Hz ke [WorldUiState]. */
    fun onFishingRuntimeSync(
        phase: FishingPhase,
        noticeMessage: String?,
        biteTriggered: Boolean
    ) {
        val current = _uiState.value
        if (current.fishingPhase != phase || noticeMessage != null) {
            _uiState.update { state ->
                state.copy(
                    fishingPhase = phase,
                    bannerMessage = noticeMessage ?: state.bannerMessage,
                    isBannerError = if (noticeMessage != null) false else state.isBannerError
                )
            }
        }
        if (biteTriggered) {
            _feedbackCues.tryEmit(WorldFeedbackCue.AGENT_ATTENTION_ALERT)
        }
    }

    /** Menyinkronkan jumlah ikan tersisa di meja Tempat Makan saat hewan roaming menghabiskan ikan. */
    fun onDiningFishCountChanged(newCount: Int) {
        if (_uiState.value.diningFishCount != newCount) {
            _uiState.update { it.copy(diningFishCount = newCount) }
        }
    }

    private fun startFishingCast(playerX: Float, playerY: Float) {
        val state = _uiState.value
        val isFrozen = state.activeSeason == WorldSeason.WINTER
        val activeRod = state.inventoryState.equippedRodTier ?: FishingRodTier.BAMBOO
        if (!simulationState.fishingController.isWithinFishingShore(playerX, playerY, currentWorld)) {
            _uiState.update {
                it.copy(
                    bannerMessage = "Berdiri di dermaga atau tepi Danau untuk melempar kail pancing.",
                    isBannerError = false
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        if (isFrozen && !activeRod.canFishFrozenLake) {
            _uiState.update {
                it.copy(
                    bannerMessage = "Danau membeku di musim salju — gunakan Yggdrasil Rod untuk menembus es!",
                    isBannerError = false
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        // Konsumsi tepat 1 umpan setiap kali melempar kail pancing!
        val consumed = state.inventoryState.consumeOneBait()
        if (consumed == null) {
            _uiState.update {
                it.copy(
                    bannerMessage = "Umpan habis! Beli bait di Bait Shop atau tunggu Pak Nelayan reset 10 Normal Bait jam 07:00.",
                    isBannerError = true
                )
            }
            _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            return
        }
        val (nextInventory, usedBait) = consumed
        val daySec = CelestialOrbitMath.currentLocalSecondsOfDay()
        val isNight = daySec >= 18f * 3_600f || daySec < 6f * 3_600f
        val isWeather = simulationState.weatherController.rainIntensity > 0.1f ||
            state.activeSeason == WorldSeason.WINTER
        val outcome = simulationState.fishingController.startCast(
            playerX = playerX,
            playerY = playerY,
            world = currentWorld,
            isLakeFrozen = isFrozen,
            rodTier = activeRod,
            isNightOrWeather = isNight || isWeather,
            baitType = usedBait
        )
        when (outcome) {
            FishingCastOutcome.STARTED -> {
                simulationState.playerBody.facingRight = simulationState.fishingController.castFacingRight
                simulationState.playerPose.facingRight = simulationState.fishingController.castFacingRight
                simulationState.lastUserActivityWallMs = System.currentTimeMillis()
                _uiState.update {
                    it.copy(
                        inventoryState = nextInventory,
                        fishingPhase = simulationState.fishingController.phase
                    )
                }
                _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
                persistInventoryState()
            }
            FishingCastOutcome.LAKE_FROZEN -> {
                _uiState.update {
                    it.copy(
                        bannerMessage = "Danau membeku di musim salju — gunakan Yggdrasil Rod untuk menembus es!",
                        isBannerError = false
                    )
                }
                _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            }
            FishingCastOutcome.NOT_AT_SHORE -> {
                _uiState.update {
                    it.copy(
                        bannerMessage = "Berdiri di dermaga atau tepi Danau untuk melempar kail pancing.",
                        isBannerError = false
                    )
                }
                _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
            }
        }
    }

    private fun handleActiveFishingAction() {
        val result = simulationState.fishingController.onActionPressed()
        if (result.splashWorldX != null && result.splashWorldY != null) {
            simulationState.particlePool.emitWaterSplash(
                result.splashWorldX,
                result.splashWorldY,
                isBig = result.bigSplash
            )
        }
        if (result.cameraTrauma > 0f) {
            simulationState.addTrauma(result.cameraTrauma, _uiState.value.reduceCameraShake)
        }
        if (result.overrideFacingRight != null) {
            simulationState.playerBody.facingRight = result.overrideFacingRight
            simulationState.playerPose.facingRight = result.overrideFacingRight
        }
        simulationState.lastUserActivityWallMs = System.currentTimeMillis()
        _uiState.update { state ->
            state.copy(
                fishingPhase = simulationState.fishingController.phase,
                bannerMessage = result.noticeMessage ?: state.bannerMessage,
                isBannerError = if (result.noticeMessage != null) false else state.isBannerError
            )
        }
        _feedbackCues.tryEmit(WorldFeedbackCue.INTERACT_TRIGGERED)
    }

    private fun persistInventoryState() {
        val prefsStore = worldPreferencesDataStore ?: return
        pendingInventoryWrites.incrementAndGet()
        viewModelScope.launch(dispatchers.io) {
            try {
                inventoryPersistMutex.withLock {
                    prefsStore.setInventoryState(_uiState.value.inventoryState)
                }
            } finally {
                pendingInventoryWrites.decrementAndGet()
            }
        }
    }

    /**
     * Menangani ketukan langsung pada bilik kosong di Canvas atau gelembung `[EMPTY]`.
     */
    fun onEmptyBoothTapped(booth: BoothSlot) {
        _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
        onOpenCreateSessionDialog(
            targetSlotIndex = booth.slotIndex
        )
    }

    /**
     * Menangani ketukan langsung di Canvas pada sprite agen atau gelembung percakapan.
     */
    fun onBotTapped(sessionName: String) {
        _feedbackCues.tryEmit(WorldFeedbackCue.CONTROL_TICK)
        val node = _uiState.value.agentNodes.firstOrNull { it.sessionName == sessionName }
        _uiState.update { state ->
            state.copy(
                activeBotSessionName = sessionName,
                modalBotSessionName = sessionName
            )
        }
        if (node?.isSessionMissing == true &&
            _uiState.value.connectionState is ConnectionState.Connected &&
            !hasLoadedProjectDirectories
        ) {
            refreshProjectDirectories(force = false)
        }
    }

    /**
     * Menutup modal aksi agen yang sedang terbuka.
     */
    fun onDismissBotModal() {
        _uiState.update { it.copy(modalBotSessionName = null) }
    }

    /**
     * Memicu navigasi layar penuh ke terminal PTY interaktif untuk [sessionName].
     */
    fun onOpenTerminalConfirmed(sessionName: String) {
        _feedbackCues.tryEmit(WorldFeedbackCue.DOOR_ENTERED)
        _uiState.update { it.copy(modalBotSessionName = null) }
        _openTerminalEvents.tryEmit(sessionName)
    }

    /**
     * Memperbarui draf teks balasan cepat pada bilah gelembung atau modal.
     */
    fun onQuickReplyDraftChanged(text: String) {
        _uiState.update { it.copy(quickReplyDraft = text) }
    }

    /**
     * Mengirim balasan atau perintah cepat ke sesi tmux target menggunakan `tmuxRepository.sendKeys`.
     */
    fun onQuickReply(sessionName: String, text: String, pressEnter: Boolean = true) {
        if (_uiState.value.isQuickReplySending) return
        _uiState.update { it.copy(isQuickReplySending = true, bannerMessage = null) }
        viewModelScope.launch(dispatchers.io) {
            try {
                when (val res = tmuxRepository.sendKeys(sessionName, text, pressEnter)) {
                    is SshResult.Success -> {
                        _uiState.update { state ->
                            state.copy(
                                isQuickReplySending = false,
                                quickReplyDraft = "",
                                bannerMessage = "Terkirim ke $sessionName",
                                isBannerError = false
                            )
                        }
                        _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
                        delay(300L)
                        pollSessionsOnce()
                    }
                    is SshResult.Failure -> {
                        _uiState.update { state ->
                            state.copy(
                                isQuickReplySending = false,
                                bannerMessage = "Gagal mengirim ke $sessionName: ${res.message}",
                                isBannerError = true
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _uiState.update { it.copy(isQuickReplySending = false) }
            }
        }
    }

    /**
     * Membuka dialog pembuatan sesi agen tmux baru dengan pemilihan acak skin & varian bot yang
     * bervariasi, saran nama sesi, slot bilik opsional, serta auto-detect direktori proyek.
     */
    fun onOpenCreateSessionDialog(
        suggestedName: String = "",
        suggestedSkin: CharacterSkin? = null,
        targetSlotIndex: Int? = null,
        initialWorkdir: String = "~"
    ) {
        val cleanInitialWorkdir = initialWorkdir.trim().ifEmpty { "~" }
        if (cleanInitialWorkdir != "~" && WorldMovementMath.isValidWorkdir(cleanInitialWorkdir)) {
            createdHomeWorkdirs.add(cleanInitialWorkdir)
        }
        val randomized = BotAppearanceRandomizer.pickRandomAppearance(
            existingRoster = lastRosterEntries,
            previousSkin = lastRolledBotSkin
        )
        val resolvedSkin = suggestedSkin ?: randomized.skin
        lastRolledBotSkin = resolvedSkin
        val defaultName = if (suggestedName.isNotBlank()) {
            suggestedName
        } else {
            suggestSessionNameForSkin(resolvedSkin, _uiState.value.agentNodes)
        }
        _uiState.update { state ->
            val seededDirs = ProjectDirectoryResolver.mergeWithFallback(
                discovered = state.projectDirectories,
                knownRosterWorkdirs = state.allRosterEntries.map { it.workdir } + createdHomeWorkdirs
            )
            state.copy(
                showCreateSessionDialog = true,
                createDialogSuggestedName = defaultName,
                createDialogSuggestedSkin = resolvedSkin,
                createDialogSuggestedVariant = randomized.paletteVariant,
                createDialogNonce = state.createDialogNonce + 1L,
                createDialogTargetSlotIndex = targetSlotIndex,
                createDialogInitialWorkdir = cleanInitialWorkdir,
                projectDirectories = seededDirs,
                createProjectDirectoryError = null
            )
        }
        if (_uiState.value.connectionState is ConnectionState.Connected) {
            refreshProjectDirectories(force = true)
        }
    }

    /**
     * Menambahkan folder baru yang dibuat lewat penjelajah direktori Home ke daftar pilihan `+ Agen Baru`.
     */
    fun onHomeDirectoryCreated(created: CreatedHomeDirectory) {
        if (WorldMovementMath.isValidWorkdir(created.createdPath)) {
            createdHomeWorkdirs.add(created.createdPath)
        }
        _uiState.update { state ->
            val newEntry = ProjectDirectoryResolver.buildEntry(
                rawPath = created.createdPath,
                homeDir = created.homeRealPath,
                rawMarkers = listOf("folder"),
                isActiveTmuxWorkdir = false
            )
            val merged = ProjectDirectoryResolver.mergeWithFallback(
                discovered = state.projectDirectories + newEntry,
                knownRosterWorkdirs = state.allRosterEntries.map { it.workdir } + createdHomeWorkdirs
            )
            state.copy(projectDirectories = merged)
        }
    }

    /**
     * Membuat folder baru di `$HOME` langsung dari dialog `+ Agen Baru` lalu menyinkronkannya ke picker.
     */
    fun onCreateProjectDirectory(
        parentPath: String,
        rawFolderName: String,
        onCreated: (String) -> Unit
    ) {
        val browser = homeDirectoryBrowser ?: run {
            _uiState.update {
                it.copy(createProjectDirectoryError = "Pembuat direktori Home belum tersedia.")
            }
            return
        }
        if (_uiState.value.isCreatingProjectDirectory) return
        _uiState.update {
            it.copy(
                isCreatingProjectDirectory = true,
                createProjectDirectoryError = null
            )
        }
        viewModelScope.launch(dispatchers.main) {
            try {
                when (val res = browser.createDirectory(parentPath = parentPath, rawFolderName = rawFolderName)) {
                    is SshResult.Success -> {
                        val created = res.data
                        onHomeDirectoryCreated(created)
                        _uiState.update {
                            it.copy(
                                isCreatingProjectDirectory = false,
                                createProjectDirectoryError = null
                            )
                        }
                        onCreated(created.createdPath)
                    }
                    is SshResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                isCreatingProjectDirectory = false,
                                createProjectDirectoryError = res.message
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isCreatingProjectDirectory = false) }
                throw ce
            }
        }
    }

    fun clearCreateProjectDirectoryError() {
        _uiState.update { it.copy(createProjectDirectoryError = null) }
    }

    /**
     * Memindai ulang daftar folder proyek (`git`, `docker`, `node`, `gradle`, dll.) di server SSH aktif.
     */
    fun onRefreshProjectDirectories() {
        refreshProjectDirectories(force = true)
    }

    private fun refreshProjectDirectories(force: Boolean) {
        if (!force && hasLoadedProjectDirectories) return
        if (_uiState.value.connectionState !is ConnectionState.Connected) {
            _uiState.update { state ->
                state.copy(
                    projectDirectories = ProjectDirectoryResolver.mergeWithFallback(
                        discovered = state.projectDirectories,
                        knownRosterWorkdirs = state.allRosterEntries.map { it.workdir } + createdHomeWorkdirs
                    ),
                    isLoadingProjectDirectories = false,
                    projectDirectoriesError = null
                )
            }
            return
        }
        if (projectDirectoryJob?.isActive == true) return
        projectDirectoryJob = viewModelScope.launch(dispatchers.io) {
            projectDirectoryMutex.withLock {
                if (_uiState.value.connectionState !is ConnectionState.Connected) {
                    _uiState.update { it.copy(isLoadingProjectDirectories = false) }
                    return@withLock
                }
                _uiState.update {
                    it.copy(
                        isLoadingProjectDirectories = true,
                        projectDirectoriesError = null
                    )
                }
                try {
                    when (val res = tmuxRepository.discoverProjectDirectories()) {
                        is SshResult.Success -> {
                            hasLoadedProjectDirectories = true
                            val merged = ProjectDirectoryResolver.mergeWithFallback(
                                discovered = res.data,
                                knownRosterWorkdirs = lastRosterEntries.map { it.workdir } + createdHomeWorkdirs
                            )
                            _uiState.update {
                                it.copy(
                                    projectDirectories = merged,
                                    isLoadingProjectDirectories = false,
                                    projectDirectoriesError = null
                                )
                            }
                        }
                        is SshResult.Failure -> {
                            SafeLogger.w(TAG, "Gagal auto-detect direktori proyek: ${res.message}")
                            _uiState.update { state ->
                                state.copy(
                                    projectDirectories = ProjectDirectoryResolver.mergeWithFallback(
                                        discovered = state.projectDirectories,
                                        knownRosterWorkdirs = lastRosterEntries.map { it.workdir } + createdHomeWorkdirs
                                    ),
                                    isLoadingProjectDirectories = false,
                                    projectDirectoriesError = res.message
                                )
                            }
                        }
                    }
                } finally {
                    _uiState.update { it.copy(isLoadingProjectDirectories = false) }
                }
            }
        }
    }

    /**
     * Menutup dialog pembuatan sesi agen baru.
     */
    fun onDismissCreateSessionDialog() {
        _uiState.update {
            it.copy(
                showCreateSessionDialog = false,
                createDialogTargetSlotIndex = null,
                createDialogInitialWorkdir = "~",
                createProjectDirectoryError = null
            )
        }
    }

    /**
     * Membuat sesi tmux baru di server remote dan menyimpan preferensi skin/palet/slot/direktorinya ke roster lokal.
     */
    fun onCreateAgentSession(
        sessionName: String,
        workdir: String = "~",
        skin: CharacterSkin? = null,
        paletteVariant: PaletteVariant? = null
    ) {
        val trimmed = sessionName.trim()
        if (!WorldMovementMath.isValidSessionName(trimmed)) {
            _uiState.update {
                it.copy(
                    bannerMessage = "Nama sesi harus 1-48 karakter (huruf, angka, '.', '_', '-').",
                    isBannerError = true
                )
            }
            return
        }
        val cleanDir = workdir.trim().ifEmpty { "~" }
        val targetSlotIndex = _uiState.value.createDialogTargetSlotIndex
        _uiState.update {
            it.copy(
                showCreateSessionDialog = false,
                createDialogTargetSlotIndex = null,
                createDialogInitialWorkdir = "~",
                createProjectDirectoryError = null,
                bannerMessage = null
            )
        }

        viewModelScope.launch(dispatchers.io) {
            when (val res = tmuxRepository.createAgentSession(trimmed, cleanDir)) {
                is SshResult.Success -> {
                    rosterDataStore.upsertEntryPreferences(
                        sessionName = trimmed,
                        assignedSkin = skin,
                        paletteVariant = paletteVariant,
                        isVisibleInRoom = true,
                        preferredSlotIndex = targetSlotIndex,
                        workdir = cleanDir
                    )
                    _uiState.update { state ->
                        state.copy(
                            activeBotSessionName = trimmed,
                            projectDirectories = ProjectDirectoryResolver.mergeWithFallback(
                                discovered = state.projectDirectories,
                                knownRosterWorkdirs = (lastRosterEntries.map { it.workdir } + createdHomeWorkdirs + cleanDir)
                            ),
                            bannerMessage = "Sesi $trimmed dibuat di $cleanDir.",
                            isBannerError = false
                        )
                    }
                    _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
                    pollSessionsOnce()
                }
                is SshResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            bannerMessage = "Gagal membuat sesi $trimmed: ${res.message}",
                            isBannerError = true
                        )
                    }
                }
            }
        }
    }

    /**
     * Menghidupkan kembali sesi tmux yang berstatus `SESSION_MISSING` tanpa menghapus riwayat atau skin lokalnya.
     */
    fun onReviveMissingSession(sessionName: String, workdir: String = "~") {
        viewModelScope.launch(dispatchers.io) {
            val currentRoster = rosterDataStore.loadRoster()
            when (val res = AgentReconciler.reviveMissingSession(
                sessionName = sessionName,
                persistedRoster = currentRoster,
                tmuxRepository = tmuxRepository,
                workdir = workdir.trim().ifEmpty { "~" }
            )) {
                is SshResult.Success -> {
                    rosterDataStore.saveRoster(res.data)
                    _uiState.update {
                        it.copy(
                            modalBotSessionName = null,
                            bannerMessage = "Sesi $sessionName dihidupkan kembali.",
                            isBannerError = false
                        )
                    }
                    _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
                    pollSessionsOnce()
                }
                is SshResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            bannerMessage = "Gagal menghidupkan $sessionName: ${res.message}",
                            isBannerError = true
                        )
                    }
                }
            }
        }
    }

    /**
     * Menghapus entri sesi yang sudah tidak dibutuhkan dari roster lokal.
     */
    fun onRemoveMissingSession(sessionName: String) {
        viewModelScope.launch(dispatchers.io) {
            pollMutex.withLock {
                removeAgentFromRosterLocked(
                    sessionName = sessionName,
                    bannerText = "Sesi $sessionName dihapus dari roster."
                )
            }
        }
    }

    /**
     * Menghentikan sesi `tmux` agen di server (bila terhubung dan sesi aktif) lalu menghapus agen
     * dari roster lokal beserta bilik dunia 2D.
     */
    fun onDeleteAgent(sessionName: String) {
        viewModelScope.launch(dispatchers.io) {
            pollMutex.withLock {
                val state = _uiState.value
                val targetNode = state.agentNodes.firstOrNull { it.sessionName == sessionName }
                val targetEntry = state.allRosterEntries.firstOrNull { it.sessionName == sessionName }
                val isConnected = state.connectionState is ConnectionState.Connected
                val isMissing = targetNode?.isSessionMissing ?: targetEntry?.isSessionMissing ?: true
                val currentRoster = rosterDataStore.loadRoster()

                when (
                    val res = AgentReconciler.deleteAgentSession(
                        sessionName = sessionName,
                        persistedRoster = currentRoster,
                        tmuxRepository = tmuxRepository,
                        isConnected = isConnected,
                        isSessionMissing = isMissing
                    )
                ) {
                    is SshResult.Success -> {
                        rosterDataStore.saveRoster(res.data)
                        lastLiveSessions = lastLiveSessions.filterNot { it.sessionName == sessionName }
                        previousStatuses.remove(sessionName)
                        lastRosterEntries = res.data
                        _uiState.update { current ->
                            val updatedNodes = buildWorldAgentNodes(
                                roster = res.data,
                                liveSessions = lastLiveSessions,
                                connectionState = current.connectionState
                            )
                            current.copy(
                                allRosterEntries = res.data,
                                agentNodes = updatedNodes,
                                modalBotSessionName = if (current.modalBotSessionName == sessionName) null else current.modalBotSessionName,
                                activeBotSessionName = if (current.activeBotSessionName == sessionName) null else current.activeBotSessionName,
                                activeDoorSessionName = if (current.activeDoorSessionName == sessionName) null else current.activeDoorSessionName,
                                isPlayerAtDoor = if (current.activeDoorSessionName == sessionName) false else current.isPlayerAtDoor,
                                bannerMessage = "Agen $sessionName dihapus.",
                                isBannerError = false
                            )
                        }
                        _feedbackCues.tryEmit(WorldFeedbackCue.QUICK_REPLY_SENT)
                    }
                    is SshResult.Failure -> {
                        _uiState.update { current ->
                            current.copy(
                                bannerMessage = "Gagal menghapus agen $sessionName: ${res.message}",
                                isBannerError = true
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun removeAgentFromRosterLocked(
        sessionName: String,
        bannerText: String
    ) {
        lastLiveSessions = lastLiveSessions.filterNot { it.sessionName == sessionName }
        previousStatuses.remove(sessionName)
        rosterDataStore.removeSession(sessionName)
        val updatedRoster = lastRosterEntries.filterNot { it.sessionName == sessionName }
        lastRosterEntries = updatedRoster
        _uiState.update { current ->
            val updatedNodes = buildWorldAgentNodes(
                roster = updatedRoster,
                liveSessions = lastLiveSessions,
                connectionState = current.connectionState
            )
            current.copy(
                allRosterEntries = updatedRoster,
                agentNodes = updatedNodes,
                modalBotSessionName = if (current.modalBotSessionName == sessionName) null else current.modalBotSessionName,
                activeBotSessionName = if (current.activeBotSessionName == sessionName) null else current.activeBotSessionName,
                activeDoorSessionName = if (current.activeDoorSessionName == sessionName) null else current.activeDoorSessionName,
                isPlayerAtDoor = if (current.activeDoorSessionName == sessionName) false else current.isPlayerAtDoor,
                bannerMessage = bannerText,
                isBannerError = false
            )
        }
    }

    /**
     * Mengubah skin karakter, varian palet, atau visibilitas agen di dalam dunia *Hell Kingdom*.
     */
    fun onChangeAgentAppearance(
        sessionName: String,
        assignedSkin: CharacterSkin? = null,
        paletteVariant: PaletteVariant? = null,
        isVisibleInRoom: Boolean? = null
    ) {
        viewModelScope.launch(dispatchers.io) {
            rosterDataStore.updateEntryPreferences(
                sessionName = sessionName,
                assignedSkin = assignedSkin,
                paletteVariant = paletteVariant,
                isVisibleInRoom = isVisibleInRoom
            )
        }
    }

    /**
     * Membuka lembaran manajemen roster seluruh agen beserta kustomisasi tampilannya.
     */
    fun onOpenRosterSheet() {
        _uiState.update { it.copy(showRosterSheet = true) }
    }

    /**
     * Menutup lembaran manajemen roster agen.
     */
    fun onDismissRosterSheet() {
        _uiState.update { it.copy(showRosterSheet = false) }
    }

    /**
     * Menyegarkan status kalender musim 7-hari saat aplikasi kembali ke foreground.
     */
    fun refreshSeasonCalendar(nowEpochMs: Long = System.currentTimeMillis()) {
        val current = _uiState.value
        val anchor = if (persistedSeasonAnchorEpochMs > 0L) persistedSeasonAnchorEpochMs else nowEpochMs
        val status = WorldSeasonCalendar.resolveStatus(
            nowEpochMs = nowEpochMs,
            anchorEpochMs = anchor,
            overrideMode = current.seasonOverrideMode
        )
        if (status.activeSeason != current.activeSeason || status.remainingDays != current.seasonRemainingDays) {
            _uiState.update {
                it.copy(
                    activeSeason = status.activeSeason,
                    seasonRemainingDays = status.remainingDays
                )
            }
        }
    }

    /**
     * Menampilkan banner peringatan non-intrusif bila mode `MAX` berjalan di bawah `38 fps` selama `>= 5 detik`.
     */
    fun onMaxLowFpsWarning(avgFps: Int) {
        if (_uiState.value.effectiveHdShaderLevel != HdShaderLevel.MAX) return
        _uiState.update { state ->
            state.copy(
                bannerMessage = "Mode Max berat di perangkat ini (~$avgFps fps). Pertimbangkan turun ke Extreme/Ultra.",
                isBannerError = false
            )
        }
    }

    /**
     * Memaksa sambung ulang segera ke profil SSH default yang tersimpan di Vault.
     */
    fun onRetryNow() {
        viewModelScope.launch(dispatchers.io) {
            val state = _uiState.value.connectionState
            if (state is ConnectionState.Reconnecting || state is ConnectionState.Failed) {
                connectionStateMachine.triggerRetryNow()
                return@launch
            }
            val profile = vaultRepository.loadDefaultProfile()
            if (profile == null) {
                _uiState.update {
                    it.copy(
                        bannerMessage = "Profil SSH belum diatur. Buka Pengaturan terlebih dahulu.",
                        isBannerError = true
                    )
                }
            } else {
                connectionStateMachine.connect(profile)
            }
        }
    }

    /**
     * Mempercayai fingerprint host SSH baru (TOFU) lalu langsung menyambung ulang.
     */
    fun onTrustHostKey(pin: HostKeyPin) {
        viewModelScope.launch(dispatchers.io) {
            vaultRepository.saveHostKeyPin(pin)
            _uiState.update { it.copy(pendingHostKeyPin = null) }
            val profile = vaultRepository.loadDefaultProfile()
            if (profile != null) {
                connectionStateMachine.connect(profile)
            } else {
                connectionStateMachine.triggerRetryNow()
            }
        }
    }

    /**
     * Menghapus pin kunci host yang tidak cocok setelah verifikasi eksplisit oleh pengguna.
     */
    fun onResetHostKeyPin(host: String, port: Int) {
        viewModelScope.launch(dispatchers.io) {
            vaultRepository.deleteHostKeyPin(host, port)
            connectionStateMachine.disconnect()
            _uiState.update {
                it.copy(
                    hostKeyMismatchInfo = null,
                    bannerMessage = "Pin host $host:$port direset. Ketuk Sambung Ulang jika Anda yakin.",
                    isBannerError = false
                )
            }
        }
    }

    /**
     * Menutup dialog keamanan kunci host tanpa mengubah pin tersimpan.
     */
    fun onDismissHostKeyDialogs() {
        viewModelScope.launch(dispatchers.io) {
            connectionStateMachine.disconnect()
            _uiState.update { it.copy(pendingHostKeyPin = null, hostKeyMismatchInfo = null) }
        }
    }

    /**
     * Menghapus pesan banner notifikasi di HUD atas.
     */
    fun onDismissBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    override fun onCleared() {
        pollingJob?.cancel()
        pollingJob = null
        projectDirectoryJob?.cancel()
        projectDirectoryJob = null
        simulationState.inputController.clearAll()
        super.onCleared()
    }

    private fun buildWorldAgentNodes(
        roster: List<AgentRosterEntry>,
        liveSessions: List<AgentSession>,
        connectionState: ConnectionState
    ): List<WorldAgentNode> {
        val visibleRoster = roster.filter { it.isVisibleInRoom }
        if (visibleRoster.isEmpty() && liveSessions.isEmpty()) {
            val emptyCapacity = maxOf(RealmLayout.BASE_BOOTH_CAPACITY, roster.size)
            val builtWorld = RealmLayout.build(emptyCapacity)
            currentWorld = builtWorld
            currentBoothSlots = builtWorld.booths
            return emptyList()
        }

        val liveMap = HashMap<String, AgentSession>(liveSessions.size)
        for (i in liveSessions.indices) {
            liveMap[liveSessions[i].sessionName] = liveSessions[i]
        }

        val activeVisibleCount = if (visibleRoster.isNotEmpty()) visibleRoster.size else liveSessions.size
        val targetCount = maxOf(
            RealmLayout.BASE_BOOTH_CAPACITY,
            maxOf(activeVisibleCount + 1, roster.size)
        )
        val builtWorld = RealmLayout.build(targetCount)
        currentWorld = builtWorld
        val booths = builtWorld.booths
        currentBoothSlots = booths

        val isConnected = connectionState is ConnectionState.Connected
        val usedSlots = HashSet<Int>()
        val result = ArrayList<WorldAgentNode>(activeVisibleCount)

        if (visibleRoster.isNotEmpty()) {
            val assignedSlots = arrayOfNulls<BoothSlot>(visibleRoster.size)
            for (i in visibleRoster.indices) {
                val explicitIdx = visibleRoster[i].preferredSlotIndex
                if (explicitIdx != null) {
                    assignedSlots[i] = RealmLayout.assignBoothSlot(
                        indexInList = i,
                        skin = visibleRoster[i].assignedSkin,
                        usedSlotIndices = usedSlots,
                        booths = booths,
                        preferredSlotIndex = explicitIdx
                    )
                }
            }
            for (i in visibleRoster.indices) {
                if (assignedSlots[i] == null) {
                    assignedSlots[i] = RealmLayout.assignBoothSlot(
                        indexInList = i,
                        skin = visibleRoster[i].assignedSkin,
                        usedSlotIndices = usedSlots,
                        booths = booths
                    )
                }
            }

            for (i in visibleRoster.indices) {
                val entry = visibleRoster[i]
                val live = liveMap[entry.sessionName]
                val slot = assignedSlots[i] ?: continue
                val status = when {
                    !isConnected -> AgentStatus.OFFLINE
                    entry.isSessionMissing -> AgentStatus.OFFLINE
                    live != null -> live.status
                    else -> AgentStatus.OFFLINE
                }
                result.add(
                    WorldAgentNode(
                        sessionName = entry.sessionName,
                        slotIndex = slot.slotIndex,
                        pedestalX = slot.x,
                        pedestalY = slot.y,
                        assignedSkin = entry.assignedSkin,
                        paletteVariant = entry.paletteVariant,
                        status = status,
                        currentCommand = live?.currentCommand ?: if (entry.isSessionMissing) "missing" else "offline",
                        lastLineSnippet = live?.lastLineSnippet ?: "",
                        isSessionMissing = entry.isSessionMissing,
                        windowCount = live?.windowCount ?: 0,
                        attachedClients = live?.attachedClients ?: 0,
                        lastActivityEpochSeconds = live?.lastActivityEpochSeconds ?: entry.lastSeenEpochSeconds,
                        doorX = slot.doorX,
                        doorY = slot.doorY,
                        workdir = live?.currentPath?.trim()?.takeIf { it.isNotEmpty() } ?: entry.workdir
                    )
                )
            }
        } else {
            for (i in liveSessions.indices) {
                val live = liveSessions[i]
                val slot = RealmLayout.assignBoothSlot(i, live.assignedSkin, usedSlots, booths)
                result.add(
                    WorldAgentNode(
                        sessionName = live.sessionName,
                        slotIndex = slot.slotIndex,
                        pedestalX = slot.x,
                        pedestalY = slot.y,
                        assignedSkin = live.assignedSkin,
                        paletteVariant = PaletteVariant.DEFAULT,
                        status = if (isConnected) live.status else AgentStatus.OFFLINE,
                        currentCommand = live.currentCommand,
                        lastLineSnippet = live.lastLineSnippet,
                        isSessionMissing = false,
                        windowCount = live.windowCount,
                        attachedClients = live.attachedClients,
                        lastActivityEpochSeconds = live.lastActivityEpochSeconds,
                        doorX = slot.doorX,
                        doorY = slot.doorY,
                        workdir = live.currentPath.trim().ifEmpty { "~" }
                    )
                )
            }
        }
        return result
    }

    private fun suggestSessionNameForSkin(skin: CharacterSkin, existing: List<WorldAgentNode>): String {
        val base = BotAppearanceRandomizer.defaultSessionBaseName(skin)
        var candidate = base
        var suffix = 2
        while (existing.any { it.sessionName == candidate }) {
            candidate = "$base-$suffix"
            suffix++
        }
        return candidate
    }

    companion object {
        private const val TAG = "WorldViewModel"
        const val ACTIVE_POLLING_INTERVAL_MS = 1_800L
        const val IDLE_POLLING_INTERVAL_MS = 4_000L
        const val IDLE_BACKOFF_THRESHOLD_MS = 60_000L
        private const val BUTLER_INTERACT_RADIUS_PX = 40f
        private const val BUTLER_VERTICAL_TOLERANCE_PX = 44f
        private const val YGGDRASIL_INTERACT_RADIUS_PX = 52f
        private const val YGGDRASIL_VERTICAL_TOLERANCE_PX = 56f
        private const val EREBUS_INTERACT_RADIUS_PX = 40f
        private const val EREBUS_VERTICAL_TOLERANCE_PX = 44f

        /**
         * Membangun [ViewModelProvider.Factory] dengan injeksi dependensi tunggal milik aplikasi.
         */
        fun provideFactory(
            tmuxRepository: TmuxRepository,
            vaultRepository: VaultRepository,
            connectionStateMachine: ConnectionStateMachine,
            networkMonitor: NetworkMonitor,
            rosterDataStore: RosterDataStore,
            dispatchers: AppDispatchers = DefaultAppDispatchers,
            customPlayerNameFlow: StateFlow<String> = MutableStateFlow(""),
            onUpdateCustomPlayerName: (String) -> Unit = {},
            homeDirectoryBrowser: HomeDirectoryBrowser? = null,
            worldPreferencesDataStore: WorldPreferencesDataStore? = null,
            powerConstraintProvider: PowerConstraintProvider = PowerConstraintProvider.UNCONSTRAINED
        ): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(WorldViewModel::class.java)) {
                        "Kelas ViewModel tidak didukung: ${modelClass.name}"
                    }
                    return WorldViewModel(
                        tmuxRepository = tmuxRepository,
                        vaultRepository = vaultRepository,
                        connectionStateMachine = connectionStateMachine,
                        networkMonitor = networkMonitor,
                        rosterDataStore = rosterDataStore,
                        dispatchers = dispatchers,
                        customPlayerNameFlow = customPlayerNameFlow,
                        onUpdateCustomPlayerName = onUpdateCustomPlayerName,
                        homeDirectoryBrowser = homeDirectoryBrowser,
                        worldPreferencesDataStore = worldPreferencesDataStore,
                        powerConstraintProvider = powerConstraintProvider
                    ) as T
                }
            }
        }
    }
}
