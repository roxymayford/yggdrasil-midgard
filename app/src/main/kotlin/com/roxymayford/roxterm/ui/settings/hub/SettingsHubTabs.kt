package com.roxymayford.roxterm.ui.settings.hub

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.BuildConfig
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.domain.model.AgentUploadPreset
import com.roxymayford.roxterm.domain.model.DownloadNetworkPolicy
import com.roxymayford.roxterm.domain.model.HdShaderFeatureResolver
import com.roxymayford.roxterm.domain.model.HdShaderLevel
import com.roxymayford.roxterm.domain.model.SeasonOverrideMode
import com.roxymayford.roxterm.domain.model.UploadNetworkPolicy
import com.roxymayford.roxterm.domain.model.WeatherOverrideMode
import com.roxymayford.roxterm.ui.settings.GrowtopiaPixelInputField
import com.roxymayford.roxterm.ui.theme.GrowtopiaAmberAction
import com.roxymayford.roxterm.ui.theme.GrowtopiaArcanaPurple
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimson
import com.roxymayford.roxterm.ui.theme.GrowtopiaCrimsonDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldDeep
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphire
import com.roxymayford.roxterm.ui.theme.GrowtopiaSapphireLight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodMid
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxTextPrimary
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton

/**
 * Tab **GRAFIK**: HD Shader (`Off..Max`), Musim 7-hari, Cuaca dinamis, Post-FX sinematik,
 * serta opsi kenyamanan visual (kurangi kilat, goyang kamera, animasi).
 */
@Composable
internal fun GraphicsSettingsTab(
    uiState: SettingsHubUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val worldPrefs = uiState.worldPrefs
    val shaderLevel = worldPrefs.hdShaderLevel
    val activeSeason = uiState.activeSeason

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingsSectionCard(title = "GRAFIK & HD SHADER") {
            GrowtopiaSegmentedSelector(
                title = "Tingkat Shader Dunia",
                options = HdShaderLevel.entries,
                selected = shaderLevel,
                labelOf = { it.displayLabel },
                onSelect = { level -> onEvent(SettingsHubEvent.SelectShaderLevel(level)) },
                accentColorOf = { level ->
                    when (level) {
                        HdShaderLevel.OFF -> GrowtopiaPanelBevel
                        HdShaderLevel.BALANCED -> GrowtopiaWoodMid
                        HdShaderLevel.ULTRA -> GrowtopiaArcanaPurple
                        HdShaderLevel.EXTREME -> GrowtopiaAmberAction
                        HdShaderLevel.MAX -> GrowtopiaCrimsonDark
                    }
                }
            )

            AnimatedContent(
                targetState = shaderLevel,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "shaderDescription"
            ) { targetLevel ->
                Text(
                    text = SettingsHubLogic.shaderLevelDescription(targetLevel),
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GrowtopiaPanelBevel)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }

            val shaderNotice = SettingsHubLogic.resolveShaderNotice(
                requestedLevel = shaderLevel,
                effectiveLevel = uiState.effectiveHdShaderLevel,
                powerDowngradeReason = uiState.powerDowngradeReason,
                sdkInt = Build.VERSION.SDK_INT
            )
            AnimatedContent(
                targetState = shaderNotice,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "shaderNotice"
            ) { notice ->
                if (!notice.isNullOrBlank()) {
                    Text(
                        text = notice,
                        color = GrowtopiaGoldTrim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GrowtopiaOutline)
                            .border(1.dp, GrowtopiaGoldBorder)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }

        SettingsSectionCard(title = "MUSIM & CUACA") {
            val seasonCaption = if (worldPrefs.seasonOverrideMode == SeasonOverrideMode.AUTO) {
                "Aktif: ${activeSeason.displayLabel} • Sisa ${uiState.seasonRemainingDays} hari (siklus 2 hari)"
            } else {
                "Dikunci manual ke musim ${activeSeason.displayLabel}"
            }
            GrowtopiaSegmentedSelector(
                title = "Musim Dunia",
                subtitle = seasonCaption,
                options = SeasonOverrideMode.entries,
                selected = worldPrefs.seasonOverrideMode,
                labelOf = { it.displayLabel },
                onSelect = { mode -> onEvent(SettingsHubEvent.SelectSeasonMode(mode)) },
                accentColorOf = { mode ->
                    when (mode) {
                        SeasonOverrideMode.AUTO -> GrowtopiaTealDark
                        SeasonOverrideMode.SPRING -> GrowtopiaEmeraldDeep
                        SeasonOverrideMode.SUMMER -> GrowtopiaAmberAction
                        SeasonOverrideMode.AUTUMN -> GrowtopiaWoodMid
                        SeasonOverrideMode.WINTER -> GrowtopiaSapphire
                    }
                }
            )

            val weatherEnabled = SettingsHubLogic.isWeatherSelectable(shaderLevel, activeSeason)
            val weatherDisabledNote = SettingsHubLogic.weatherDisabledReason(shaderLevel, activeSeason)
            GrowtopiaSegmentedSelector(
                title = "Cuaca Dinamis",
                subtitle = "Hujan, lantai basah & petir Neraka (atau badai salju saat musim Salju)",
                options = WeatherOverrideMode.entries,
                selected = worldPrefs.weatherOverrideMode,
                labelOf = { mode -> SettingsHubLogic.weatherOptionLabel(mode, activeSeason) },
                onSelect = { mode -> onEvent(SettingsHubEvent.SelectWeatherMode(mode)) },
                enabled = weatherEnabled,
                disabledReason = weatherDisabledNote
            )

            val postFxEnabled = SettingsHubLogic.isPostFxSelectable(shaderLevel, worldPrefs.reduceFlashing)
            val postFxReason = SettingsHubLogic.postFxDisabledReason(shaderLevel, worldPrefs.reduceFlashing)
            GrowtopiaPreferenceToggleRow(
                title = "Post-FX Sinematik",
                subtitle = "Efek film grain & chromatic aberration halus pada mode Extreme/Max",
                checked = worldPrefs.cinematicPostFxEnabled && postFxEnabled,
                enabled = postFxEnabled,
                disabledReason = postFxReason,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleCinematicPostFx(enabled)) }
            )
        }

        SettingsSectionCard(title = "KENYAMANAN VISUAL") {
            GrowtopiaPreferenceToggleRow(
                title = "Kurangi Kilat (Redupkan Kedipan)",
                subtitle = "Matikan kilatan petir global, denyut intens, dan Post-FX sinematik",
                checked = worldPrefs.reduceFlashing,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleReduceFlashing(enabled)) }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Kurangi Goyang Kamera",
                subtitle = "Redam getaran trauma shake saat ada alert error atau aksi berat",
                checked = worldPrefs.reduceCameraShake,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleReduceCameraShake(enabled)) }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Kurangi Animasi UI",
                subtitle = "Nonaktifkan transisi antar layar & animasi latar login",
                checked = uiState.reducedMotionEnabled,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleReducedMotion(enabled)) }
            )
        }
    }
}

/**
 * Tab **SUARA**: Toggle efek suara, slider volume SFX, dan umpan balik haptik.
 */
@Composable
internal fun AudioSettingsTab(
    uiState: SettingsHubUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val playSfx = LocalRoxSfx.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingsSectionCard(title = "SUARA & EFEK") {
            GrowtopiaPreferenceToggleRow(
                title = "Efek Suara (SFX)",
                subtitle = "SFX gerakan, interaksi objek, alert agen & koneksi SSH",
                checked = uiState.sfxEnabled,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleSfx(enabled)) }
            )
            GrowtopiaPreferenceSliderRow(
                title = "Volume Efek Suara",
                subtitle = if (uiState.sfxEnabled) {
                    "Level ${uiState.sfxVolumePercent}% (mengikuti volume media perangkat)"
                } else {
                    "Nonaktif (aktifkan Efek Suara di atas)"
                },
                valuePercent = uiState.sfxVolumePercent,
                enabled = uiState.sfxEnabled,
                onValueChange = { percent -> onEvent(SettingsHubEvent.ChangeSfxVolume(percent)) },
                onValueChangeFinished = { playSfx(SfxId.INTERACT) }
            )
        }

        SettingsSectionCard(title = "GETARAN") {
            GrowtopiaPreferenceToggleRow(
                title = "Umpan Balik Haptik",
                subtitle = "Getar proximity karakter, tombol ekstra terminal & alert agen",
                checked = uiState.hapticsEnabled,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleHaptics(enabled)) }
            )
        }
    }
}

/**
 * Tab **KONTROL**: Tata letak D-Pad kidal, tampilan default HUD/Inventory, dan Nama Player.
 */
@Composable
internal fun ControlsSettingsTab(
    uiState: SettingsHubUiState,
    onOpenPlayerNameDialog: () -> Unit,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val worldPrefs = uiState.worldPrefs
    val playSfx = LocalRoxSfx.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingsSectionCard(title = "TATA LETAK & HUD DUNIA") {
            GrowtopiaPreferenceToggleRow(
                title = "D-Pad Kidal",
                subtitle = "Pindahkan tombol arah ke kanan dan tombol Jump/Act ke kiri layar",
                checked = worldPrefs.leftHandedDpad,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleLeftHandedDpad(enabled)) }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Sembunyikan Header HUD Default",
                subtitle = "Header atas mulai tersembunyi saat masuk dunia; pakai tombol HUD untuk buka cepat",
                checked = worldPrefs.worldHeaderHiddenByDefault,
                onCheckedChange = { hidden ->
                    onEvent(SettingsHubEvent.ToggleWorldHeaderHiddenDefault(hidden))
                }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Sembunyikan Inventory Default",
                subtitle = "Kotak inventory mulai ringkas menjadi tab panah kecil di tepi bawah",
                checked = worldPrefs.worldInventoryHiddenByDefault,
                onCheckedChange = { hidden ->
                    onEvent(SettingsHubEvent.ToggleWorldInventoryHiddenDefault(hidden))
                }
            )
        }

        SettingsSectionCard(title = "IDENTITAS PLAYER") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .background(GrowtopiaSlotBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
                    .clickable(role = Role.Button) {
                        playSfx(SfxId.INTERACT)
                        onOpenPlayerNameDialog()
                    }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nama Player",
                        color = GrowtopiaBubbleWhite,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (uiState.customPlayerName.isBlank()) {
                            "Otomatis (${uiState.effectivePlayerDisplayName})"
                        } else {
                            "Kustom: ${uiState.customPlayerName}"
                        },
                        color = RoxTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                GrowtopiaOutlinedPixelText(
                    text = "Ubah",
                    color = GrowtopiaGoldTrim,
                    fontSize = 12.sp
                )
            }
        }
    }
}

/**
 * Tab **FILE**: Preferensi Upload ke agent, Outbox/Export, kebijakan jaringan, dan allowlist folder proyek.
 */
@Composable
internal fun FilesSettingsTab(
    uiState: SettingsHubUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    var allowlistDraftInput by rememberSaveable { mutableStateOf("") }
    val uploadPreferences = uiState.uploadPreferences
    val exportPreferences = uiState.exportPreferences

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingsSectionCard(title = "UPLOAD KE AGENT") {
            GrowtopiaPreferenceToggleRow(
                title = "Default Auto-Enter Upload",
                subtitle = "Kirim Enter otomatis setelah path masuk (tetap ditahan jika agen SIBUK)",
                checked = uploadPreferences.defaultAutoEnter,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.UpdateUploadDefaults(autoEnter = enabled))
                }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Perkecil Foto (1568 px)",
                subtitle = "Default mati; konversi foto ke JPEG sisi terpanjang maks 1568 px",
                checked = uploadPreferences.resizeImages1568,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.ToggleUploadResizeImages1568(enabled))
                }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Hapus EXIF & GPS Foto",
                subtitle = "Default aktif; putar orientasi ke piksel lalu hapus tag kamera & lokasi",
                checked = uploadPreferences.stripExifAndGps,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.ToggleUploadStripExifAndGps(enabled))
                }
            )
            GrowtopiaSegmentedSelector(
                title = "Preset Default Chat Upload",
                options = listOf(AgentUploadPreset.PLAIN_PATH, AgentUploadPreset.AT_PATH),
                selected = uploadPreferences.defaultPreset,
                labelOf = { preset ->
                    if (preset == AgentUploadPreset.AT_PATH) "@{path}" else "{path}"
                },
                onSelect = { preset ->
                    onEvent(SettingsHubEvent.UpdateUploadDefaults(preset = preset))
                }
            )
            GrowtopiaSegmentedSelector(
                title = "Jaringan Upload Latar Belakang",
                options = UploadNetworkPolicy.entries,
                selected = uploadPreferences.networkPolicy,
                labelOf = { policy ->
                    when (policy) {
                        UploadNetworkPolicy.ALLOW_CELLULAR -> "Semua"
                        UploadNetworkPolicy.WIFI_ONLY_LARGE -> "WiFi >20M"
                        UploadNetworkPolicy.WIFI_ONLY_ALL -> "Hanya WiFi"
                    }
                },
                onSelect = { policy ->
                    onEvent(SettingsHubEvent.UpdateUploadDefaults(networkPolicy = policy))
                }
            )
        }

        SettingsSectionCard(title = "OUTBOX & EXPORT (READ-ONLY)") {
            GrowtopiaPreferenceToggleRow(
                title = "Tampilkan File Tersembunyi",
                subtitle = "Default mati; menyembunyikan dotfile & folder build berat",
                checked = exportPreferences.showHiddenFiles,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.ToggleExportShowHidden(enabled))
                }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Segarkan Otomatis Outbox (30 dtk)",
                subtitle = "Cek mtime lstat saat Outbox terbuka di layar",
                checked = exportPreferences.autoRefreshEnabled,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.ToggleExportAutoRefresh(enabled))
                }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Peringatan File Sensitif & Berisiko",
                subtitle = "Konfirmasi eksplisit sebelum buka .env/key/.apk/.sh",
                checked = exportPreferences.warnSensitiveAndRisky,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.ToggleExportWarnSensitive(enabled))
                }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Verifikasi SHA-256 Unduhan",
                subtitle = "Cocokkan hash server sesudah unduh (timeout 30–300 dtk)",
                checked = exportPreferences.verifySha256,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.ToggleExportVerifySha256(enabled))
                }
            )
            GrowtopiaPreferenceToggleRow(
                title = "Simpan per Subfolder Agent",
                subtitle = "Aktif = Download/roxterm/<agent>/; mati = datar",
                checked = exportPreferences.savePerAgentSubfolder,
                onCheckedChange = { enabled ->
                    onEvent(SettingsHubEvent.ToggleExportSavePerAgent(enabled))
                }
            )
            GrowtopiaSegmentedSelector(
                title = "Jaringan Unduhan Outbox",
                options = DownloadNetworkPolicy.entries,
                selected = exportPreferences.networkPolicy,
                labelOf = { policy ->
                    when (policy) {
                        DownloadNetworkPolicy.CONFIRM_CELLULAR_OVER_100MB -> "Tanya>100M"
                        DownloadNetworkPolicy.WIFI_ONLY_OVER_100MB -> "WiFi>100M"
                        DownloadNetworkPolicy.WIFI_ONLY_ALL -> "Hanya WiFi"
                        DownloadNetworkPolicy.ALLOW_ALL -> "Semua"
                    }
                },
                onSelect = { policy ->
                    onEvent(SettingsHubEvent.SelectExportNetworkPolicy(policy))
                }
            )
        }

        SettingsSectionCard(
            title = "ALLOWLIST FOLDER PROYEK",
            subtitle = "Batasi direktori proyek di bawah \$HOME yang boleh ditelusuri dari Outbox secara read-only."
        ) {
            GrowtopiaPixelInputField(
                label = "Path Folder Proyek (di bawah \$HOME)",
                value = allowlistDraftInput,
                placeholder = "~/RoxTerm",
                onValueChange = { allowlistDraftInput = it },
                imeAction = ImeAction.Done,
                onImeAction = {
                    if (allowlistDraftInput.isNotBlank()) {
                        onEvent(SettingsHubEvent.AddExportAllowlistRoot(allowlistDraftInput))
                        allowlistDraftInput = ""
                    }
                }
            )
            GrowtopiaWoodButton(
                onClick = {
                    if (allowlistDraftInput.isNotBlank()) {
                        onEvent(SettingsHubEvent.AddExportAllowlistRoot(allowlistDraftInput))
                        allowlistDraftInput = ""
                    }
                },
                enabled = allowlistDraftInput.isNotBlank(),
                containerColor = GrowtopiaTealDark,
                topHighlightColor = GrowtopiaTealTrim,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = null,
                modifier = Modifier.fillMaxWidth(),
                accessibilityLabel = "Tambahkan folder proyek ke allowlist Outbox"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "+ Tambah Allowlist Read-Only",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 11.sp
                )
            }
            if (!uiState.exportAllowlistFeedback.isNullOrBlank()) {
                Text(
                    text = uiState.exportAllowlistFeedback,
                    color = GrowtopiaGoldTrim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
            }
            for (root in exportPreferences.allowedProjectRoots) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .background(GrowtopiaSlotBg)
                        .border(1.dp, GrowtopiaPanelHighlight)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$root [RO]",
                        color = RoxTextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    GrowtopiaWoodButton(
                        onClick = { onEvent(SettingsHubEvent.RemoveExportAllowlistRoot(root)) },
                        containerColor = GrowtopiaCrimsonDark,
                        topHighlightColor = GrowtopiaCrimson,
                        bottomShadowColor = GrowtopiaOutline,
                        rivetColor = null,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        accessibilityLabel = "Hapus allowlist $root"
                    ) {
                        GrowtopiaOutlinedPixelText(
                            text = "Hapus",
                            color = GrowtopiaBubbleWhite,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tab **SISTEM**: WakeLock CPU, optimasi baterai latar belakang, Sandbox Sprite, dan info versi aplikasi.
 */
@Composable
internal fun SystemSettingsTab(
    uiState: SettingsHubUiState,
    onEvent: (SettingsHubEvent) -> Unit
) {
    val playSfx = LocalRoxSfx.current
    val versionClean = BuildConfig.VERSION_NAME.removeSuffix("-debug")
    val agslSupportText = if (Build.VERSION.SDK_INT >= HdShaderFeatureResolver.AGSL_MIN_API_LEVEL) {
        "Tersedia (Android 13+ AGSL/RenderEffect)"
    } else {
        "Mode Kompatibilitas (< Android 13)"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SettingsSectionCard(title = "DAYA & LATAR BELAKANG") {
            GrowtopiaPreferenceToggleRow(
                title = "WakeLock CPU (Layar Mati)",
                subtitle = "Cegah CPU tidur saat SSH aktif (toggle juga ada di notifikasi; WifiLock selalu aktif)",
                checked = uiState.wakeLockEnabled,
                onCheckedChange = { enabled -> onEvent(SettingsHubEvent.ToggleWakeLock(enabled)) }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .background(GrowtopiaSlotBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
                    .clickable(role = Role.Button) {
                        playSfx(SfxId.INTERACT)
                        onEvent(SettingsHubEvent.RequestIgnoreBatteryOptimizations)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Optimasi Baterai (Mode Termux)",
                        color = GrowtopiaBubbleWhite,
                        fontFamily = RoxPixelDisplayFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (uiState.isIgnoringBatteryOptimizations) {
                            "Unrestricted • SSH & tunnel tetap hidup di background"
                        } else {
                            "Restricted • Ketuk agar Android tidak mematikan app"
                        },
                        color = if (uiState.isIgnoringBatteryOptimizations) {
                            RoxStatusWorking
                        } else {
                            GrowtopiaGoldTrim
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                GrowtopiaOutlinedPixelText(
                    text = if (uiState.isIgnoringBatteryOptimizations) "OK" else "Atur",
                    color = if (uiState.isIgnoringBatteryOptimizations) {
                        GrowtopiaEmeraldOnline
                    } else {
                        GrowtopiaGoldTrim
                    },
                    fontSize = 12.sp
                )
            }
        }

        SettingsSectionCard(title = "ALAT PENGEMBANG") {
            GrowtopiaWoodButton(
                onClick = { onEvent(SettingsHubEvent.OpenSandbox) },
                containerColor = GrowtopiaSapphire,
                topHighlightColor = GrowtopiaSapphireLight,
                bottomShadowColor = GrowtopiaPanelBg,
                rivetColor = GrowtopiaGoldBorder,
                modifier = Modifier.fillMaxWidth(),
                accessibilityLabel = "Buka sandbox animasi karakter dan sprite"
            ) {
                GrowtopiaOutlinedPixelText(
                    text = "Buka Sandbox Sprite",
                    color = GrowtopiaBubbleWhite,
                    fontSize = 13.sp
                )
            }
        }

        SettingsSectionCard(title = "INFO APLIKASI") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GrowtopiaSlotBg)
                    .border(1.dp, GrowtopiaPanelHighlight)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "RoxTerm Yggdrasil v$versionClean (Build ${BuildConfig.VERSION_CODE})",
                    color = GrowtopiaGoldTrim,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    text = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                    color = RoxTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                Text(
                    text = "Shader GPU: $agslSupportText",
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }
    }
}
