package com.roxymayford.roxterm.ui.navigation

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.roxymayford.roxterm.domain.model.AgentStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Jenis peristiwa umpan balik haptik terstruktur pada RoxTerm (Tahap 6 / T6.2).
 */
enum class RoxHapticEvent {
    PROXIMITY_BUMP,
    EXTRA_KEY_TICK,
    STATUS_ALERT
}

/**
 * Abstraksi penyimpanan preferensi UI agar pengaturan haptik, layanan latar belakang,
 * dan nama tampilan player dapat disimpan secara persisten di Android maupun diuji
 * secara murni pada unit test JVM.
 */
interface UiPreferencesStorage {
    fun readBoolean(key: String, defaultValue: Boolean): Boolean

    fun writeBoolean(key: String, value: Boolean)

    fun readString(key: String, defaultValue: String = ""): String = defaultValue

    fun writeString(key: String, value: String) {}

    fun readInt(key: String, defaultValue: Int): Int = defaultValue

    fun writeInt(key: String, value: Int) {}
}

/**
 * Implementasi [UiPreferencesStorage] berbasis [SharedPreferences] privat aplikasi.
 */
class SharedPreferencesUiStorage(
    context: Context
) : UiPreferencesStorage {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    override fun readBoolean(key: String, defaultValue: Boolean): Boolean {
        return prefs.getBoolean(key, defaultValue)
    }

    override fun writeBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun readString(key: String, defaultValue: String): String {
        return prefs.getString(key, defaultValue) ?: defaultValue
    }

    override fun writeString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun readInt(key: String, defaultValue: Int): Int {
        return prefs.getInt(key, defaultValue)
    }

    override fun writeInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    companion object {
        private const val PREFS_NAME = "roxterm_ui_preferences"
    }
}

/**
 * Implementasi in-memory [UiPreferencesStorage] untuk keperluan pengujian unit deterministik.
 */
class InMemoryUiPreferencesStorage : UiPreferencesStorage {
    private val map = HashMap<String, Boolean>()
    private val stringMap = HashMap<String, String>()
    private val intMap = HashMap<String, Int>()

    override fun readBoolean(key: String, defaultValue: Boolean): Boolean {
        return map[key] ?: defaultValue
    }

    override fun writeBoolean(key: String, value: Boolean) {
        map[key] = value
    }

    override fun readString(key: String, defaultValue: String): String {
        return stringMap[key] ?: defaultValue
    }

    override fun writeString(key: String, value: String) {
        stringMap[key] = value
    }

    override fun readInt(key: String, defaultValue: Int): Int {
        return intMap[key] ?: defaultValue
    }

    override fun writeInt(key: String, value: Int) {
        intMap[key] = value
    }
}

/**
 * Pengendali haptik terpusat (Tahap 6 / T6.2) dengan toggle persisten dan pembatas laju (*debounce*)
 * untuk proximity karakter (`<= 56 px`), tombol ekstra terminal, serta peringatan status agen.
 */
class RoxHapticsController(
    private val storage: UiPreferencesStorage,
    private val clockMs: () -> Long = System::currentTimeMillis
) {

    private val _hapticsEnabled = MutableStateFlow(
        storage.readBoolean(KEY_HAPTICS_ENABLED, true)
    )
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    @Volatile
    private var lastProximityTarget: String? = null

    @Volatile
    private var lastProximityTimeMs: Long = 0L

    private val lastAlertStatusByAgent = HashMap<String, AgentStatus>()
    private val lastAlertTimeByAgent = HashMap<String, Long>()
    private val alertLock = Any()

    /**
     * Mengaktifkan atau menonaktifkan seluruh umpan balik haptik dan menyimpannya ke preferensi.
     */
    fun setHapticsEnabled(enabled: Boolean) {
        storage.writeBoolean(KEY_HAPTICS_ENABLED, enabled)
        _hapticsEnabled.value = enabled
    }

    /**
     * Menentukan apakah haptik proximity boleh dipicu saat mendekati agen tertentu.
     */
    fun shouldPerformProximityBump(targetAgentKey: String? = null): Boolean {
        if (!_hapticsEnabled.value) {
            return false
        }
        val now = clockMs()
        val sameTarget = targetAgentKey != null && targetAgentKey == lastProximityTarget
        if (sameTarget && (now - lastProximityTimeMs) < PROXIMITY_COOLDOWN_MS) {
            return false
        }
        if ((now - lastProximityTimeMs) < GLOBAL_PROXIMITY_DEBOUNCE_MS) {
            return false
        }
        lastProximityTarget = targetAgentKey
        lastProximityTimeMs = now
        return true
    }

    /**
     * Mereset target proximity aktif saat pemain meninggalkan zona interaksi semua agen.
     */
    fun clearProximityTarget() {
        lastProximityTarget = null
    }

    /**
     * Menentukan apakah haptik ketukan tombol ekstra terminal diizinkan.
     */
    fun shouldPerformExtraKeyTick(): Boolean = _hapticsEnabled.value

    /**
     * Menentukan apakah haptik peringatan untuk status `WAITING_APPROVAL` atau `ERROR` harus bergetar.
     */
    fun shouldPerformStatusAlert(
        agentKey: String,
        status: AgentStatus
    ): Boolean {
        if (!_hapticsEnabled.value) {
            return false
        }
        if (status != AgentStatus.WAITING_APPROVAL && status != AgentStatus.ERROR) {
            synchronized(alertLock) {
                lastAlertStatusByAgent[agentKey] = status
            }
            return false
        }
        val now = clockMs()
        synchronized(alertLock) {
            val prevStatus = lastAlertStatusByAgent[agentKey]
            val prevTime = lastAlertTimeByAgent[agentKey] ?: 0L
            val statusChangedToAlert = prevStatus != status
            val cooldownElapsed = (now - prevTime) >= ALERT_COOLDOWN_MS
            if (!statusChangedToAlert && !cooldownElapsed) {
                return false
            }
            lastAlertStatusByAgent[agentKey] = status
            lastAlertTimeByAgent[agentKey] = now
            return true
        }
    }

    /**
     * Memicu haptik `TextHandleMove` saat pengguna memasuki jarak interaksi dengan agen.
     */
    fun onProximityEnter(
        hapticFeedback: HapticFeedback?,
        targetAgentKey: String? = null
    ) {
        if (hapticFeedback != null && shouldPerformProximityBump(targetAgentKey)) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    /**
     * Memicu haptik ketukan ringan pada tombol ekstra terminal jika toggle aktif.
     */
    fun onExtraKeyPress(hapticFeedback: HapticFeedback?) {
        if (hapticFeedback != null && shouldPerformExtraKeyTick()) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    /**
     * Memicu haptik peringatan (`LongPress`) ketika agen memasuki status [AgentStatus.WAITING_APPROVAL]
     * atau [AgentStatus.ERROR].
     */
    fun onAgentStatusAlert(
        hapticFeedback: HapticFeedback?,
        agentKey: String,
        status: AgentStatus
    ) {
        if (hapticFeedback != null && shouldPerformStatusAlert(agentKey, status)) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    companion object {
        const val KEY_HAPTICS_ENABLED = "roxterm_haptics_enabled"
        const val KEY_SFX_ENABLED = "roxterm_sfx_enabled"
        const val KEY_SFX_VOLUME = "roxterm_sfx_volume"
        const val KEY_BACKGROUND_KEEPALIVE_ENABLED = "roxterm_bg_keepalive_enabled"
        const val KEY_WAKELOCK_ENABLED = "roxterm_wakelock_enabled"
        const val KEY_SESSION_SHOULD_PERSIST = "roxterm_session_should_persist"
        const val KEY_BATTERY_OPT_PROMPT_SHOWN = "roxterm_battery_opt_prompt_shown"
        const val KEY_MIDGARD_MIUI_GUIDE_SHOWN = "midgard_miui_guide_shown"
        const val KEY_REDUCED_MOTION_ENABLED = "roxterm_reduced_motion_enabled"
        const val KEY_PLAYER_DISPLAY_NAME = "roxterm_player_display_name"
        const val PROXIMITY_COOLDOWN_MS = 1_200L
        const val GLOBAL_PROXIMITY_DEBOUNCE_MS = 220L
        const val ALERT_COOLDOWN_MS = 5_000L
    }
}
