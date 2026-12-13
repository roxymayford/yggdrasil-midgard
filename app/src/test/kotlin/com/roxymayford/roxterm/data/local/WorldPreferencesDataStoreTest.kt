package com.roxymayford.roxterm.data.local

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/**
 * Pengujian unit persistensi [WorldPreferencesDataStore] untuk tingkat HD Shader (`Off..Max`),
 * opsi Post-FX & Cuaca mode `MAX`, serta 3 toggle aksesibilitas/kontrol dunia.
 */
class WorldPreferencesDataStoreTest {

    @TempDir
    lateinit var tempDir: Path

    private val testDispatchers = object : AppDispatchers {
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Test
    fun `defaults to BALANCED shader and persists all world and MAX preferences`() = runTest {
        val storeFile = tempDir.resolve("world_prefs.preferences_pb").toFile()
        val store = WorldPreferencesDataStore(
            produceFile = { storeFile },
            dispatchers = testDispatchers,
            scope = backgroundScope
        )

        val initial = store.preferencesFlow.first()
        assertEquals(HdShaderLevel.BALANCED, initial.hdShaderLevel)
        assertFalse(initial.reduceFlashing)
        assertFalse(initial.reduceCameraShake)
        assertFalse(initial.leftHandedDpad)
        assertTrue(initial.cinematicPostFxEnabled)
        assertEquals(WeatherOverrideMode.AUTO, initial.weatherOverrideMode)
        assertEquals(SeasonOverrideMode.AUTO, initial.seasonOverrideMode)
        assertEquals(0L, initial.seasonAnchorEpochMs)

        // Jangkar 7-hari musim hanya ditulis sekali dan tidak tertimpa saat aplikasi dibuka ulang.
        val firstAnchor = store.ensureSeasonAnchorInitialized(1_750_000_000_000L)
        assertEquals(1_750_000_000_000L, firstAnchor)
        val secondAnchor = store.ensureSeasonAnchorInitialized(1_750_100_000_000L)
        assertEquals(1_750_000_000_000L, secondAnchor)

        store.setHdShaderLevel(HdShaderLevel.EXTREME)
        assertEquals(HdShaderLevel.EXTREME, store.preferencesFlow.first().hdShaderLevel)

        store.setHdShaderLevel(HdShaderLevel.MAX)
        store.setReduceFlashing(true)
        store.setReduceCameraShake(true)
        store.setLeftHandedDpad(true)
        store.setCinematicPostFxEnabled(false)
        store.setWeatherOverrideMode(WeatherOverrideMode.RAIN)
        store.setSeasonOverrideMode(SeasonOverrideMode.WINTER)

        val updated = store.preferencesFlow.first()
        assertEquals(HdShaderLevel.MAX, updated.hdShaderLevel)
        assertTrue(updated.reduceFlashing)
        assertTrue(updated.reduceCameraShake)
        assertTrue(updated.leftHandedDpad)
        assertFalse(updated.cinematicPostFxEnabled)
        assertEquals(WeatherOverrideMode.RAIN, updated.weatherOverrideMode)
        assertEquals(SeasonOverrideMode.WINTER, updated.seasonOverrideMode)
        assertEquals(1_750_000_000_000L, updated.seasonAnchorEpochMs)

        store.setHdShaderLevel(HdShaderLevel.OFF)
        store.setWeatherOverrideMode(WeatherOverrideMode.CLEAR)
        val afterReset = store.preferencesFlow.first()
        assertEquals(HdShaderLevel.OFF, afterReset.hdShaderLevel)
        assertEquals(WeatherOverrideMode.CLEAR, afterReset.weatherOverrideMode)
    }
}
