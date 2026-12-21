package com.roxymayford.roxterm.ui.settings.hub

import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.PowerDowngradeReason
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.domain.model.WorldSeason

/**
 * Daftar tab pada layar terpusat Pengaturan Hub.
 */
enum class SettingsTab(
    val storageName: String,
    val label: String,
    val shortLabel: String
) {
    GRAFIK(storageName = "GRAFIK", label = "GRAFIK", shortLabel = "Grafik"),
    SUARA(storageName = "SUARA", label = "SUARA", shortLabel = "Suara"),
    KONTROL(storageName = "KONTROL", label = "KONTROL", shortLabel = "Kontrol"),
    FILE(storageName = "FILE", label = "FILE", shortLabel = "File"),
    SERVER(storageName = "SERVER", label = "SERVER", shortLabel = "Server"),
    SISTEM(storageName = "SISTEM", label = "SISTEM", shortLabel = "Sistem");

    companion object {
        fun fromStoredName(raw: String?): SettingsTab {
            val clean = raw?.trim().orEmpty()
            return entries.firstOrNull {
                it.storageName.equals(clean, ignoreCase = true) ||
                    it.name.equals(clean, ignoreCase = true)
            } ?: GRAFIK
        }
    }
}

/**
 * Fungsi logika murni untuk aturan ketersediaan opsi, deskripsi shader, dan catatan kompatibilitas
 * pada layar Pengaturan Hub sehingga mudah diuji di JVM tanpa dependensi Android.
 */
object SettingsHubLogic {

    /**
     * Cuaca dinamis aktif pada tingkat `ULTRA`/`EXTREME`/`MAX`, atau kapan saja saat musim `Salju`
     * (untuk badai salju instan).
     */
    fun isWeatherSelectable(
        shaderLevel: HdShaderLevel,
        activeSeason: WorldSeason
    ): Boolean = shaderLevel.isUltraOrHigher || activeSeason == WorldSeason.WINTER

    /**
     * Alasan penonaktifan selector cuaca jika tingkat shader & musim belum mendukungnya.
     */
    fun weatherDisabledReason(
        shaderLevel: HdShaderLevel,
        activeSeason: WorldSeason
    ): String? = if (isWeatherSelectable(shaderLevel, activeSeason)) {
        null
    } else {
        "Aktif mulai tingkat Ultra atau saat musim Salju."
    }

    /**
     * Efek Post-FX sinematik (grain & chromatic aberration) hanya tersedia pada `EXTREME`/`MAX`
     * dan otomatis dimatikan bila mode aksesibilitas Kurangi Kilat aktif.
     */
    fun isPostFxSelectable(
        shaderLevel: HdShaderLevel,
        reduceFlashing: Boolean
    ): Boolean = shaderLevel.isExtremeOrMax && !reduceFlashing

    /**
     * Alasan penonaktifan toggle Post-FX sinematik.
     */
    fun postFxDisabledReason(
        shaderLevel: HdShaderLevel,
        reduceFlashing: Boolean
    ): String? = when {
        reduceFlashing -> "Dinonaktifkan saat Kurangi Kilat aktif."
        !shaderLevel.isExtremeOrMax -> "Hanya tersedia pada tingkat Extreme dan Max."
        else -> null
    }

    /**
     * Label opsi cuaca menyesuaikan musim aktif (`Hujan` berubah menjadi `Badai` pada musim Salju).
     */
    fun weatherOptionLabel(
        mode: WeatherOverrideMode,
        activeSeason: WorldSeason
    ): String = if (activeSeason == WorldSeason.WINTER && mode == WeatherOverrideMode.RAIN) {
        "Badai"
    } else {
        mode.displayLabel
    }

    /**
     * Ringkasan fitur tiap tingkat HD Shader untuk membantu pemain memilih keseimbangan visual & FPS.
     */
    fun shaderLevelDescription(level: HdShaderLevel): String = when (level) {
        HdShaderLevel.OFF ->
            "Pencahayaan standar paling hemat baterai tanpa efek HD maupun partikel ekstra."
        HdShaderLevel.BALANCED ->
            "4 efek ringan 60 fps: color grading, vignette, selective bloom, god rays, & 48 partikel."
        HdShaderLevel.ULTRA ->
            "Menambah bayangan arah cahaya 2D, kabut atmosfer, cuaca dinamis, pantulan danau, rim-light, & shimmer."
        HdShaderLevel.EXTREME ->
            "Shader 1-pass: bayangan penumbra dual-light, genangan hujan interaktif, distorsi UV, HDR bloom, & Post-FX."
        HdShaderLevel.MAX ->
            "Kualitas puncak: bayangan shader multi-cahaya penuh, genangan hujan reflektif, HDR bloom multi-pass, normal map, & DoF."
    }

    /**
     * Catatan gabungan bila shader diturunkan oleh pemantau daya/suhu atau fitur GPU butuh Android 13+.
     */
    fun resolveShaderNotice(
        requestedLevel: HdShaderLevel,
        effectiveLevel: HdShaderLevel,
        powerDowngradeReason: PowerDowngradeReason?,
        sdkInt: Int
    ): String? {
        val needsAndroid13Note = requestedLevel.isUltraOrHigher &&
            sdkInt < HdShaderFeatureResolver.AGSL_MIN_API_LEVEL
        val activeDowngrade = powerDowngradeReason?.takeIf { effectiveLevel != requestedLevel }
        if (!needsAndroid13Note && activeDowngrade == null) return null

        return buildString {
            if (activeDowngrade != null) {
                append("Aktif: ${effectiveLevel.displayLabel} (${activeDowngrade.shortLabel})")
            }
            if (needsAndroid13Note) {
                if (isNotEmpty()) append(" • ")
                append(
                    if (requestedLevel.isExtremeOrMax) {
                        "Efek ${requestedLevel.displayLabel} GPU butuh Android 13+"
                    } else {
                        "Shimmer & rim-light butuh Android 13+"
                    }
                )
            }
        }
    }
}
