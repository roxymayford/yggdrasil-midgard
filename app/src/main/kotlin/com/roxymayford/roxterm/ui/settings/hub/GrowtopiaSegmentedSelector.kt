package com.roxymayford.roxterm.ui.settings.hub

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.audio.LocalRoxSfx
import com.roxymayford.roxterm.audio.SfxId
import com.roxymayford.roxterm.ui.theme.GrowtopiaBubbleWhite
import com.roxymayford.roxterm.ui.theme.GrowtopiaEmeraldOnline
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldBorder
import com.roxymayford.roxterm.ui.theme.GrowtopiaGoldTrim
import com.roxymayford.roxterm.ui.theme.GrowtopiaOutline
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBevel
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaPanelHighlight
import com.roxymayford.roxterm.ui.theme.GrowtopiaSlotBg
import com.roxymayford.roxterm.ui.theme.GrowtopiaTealDark
import com.roxymayford.roxterm.ui.theme.GrowtopiaWoodDark
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import com.roxymayford.roxterm.ui.theme.RoxStatusWorking
import com.roxymayford.roxterm.ui.theme.RoxTextSecondary
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaFramePanel
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaOutlinedPixelText
import com.roxymayford.roxterm.ui.world.hud.GrowtopiaWoodButton
import kotlin.math.roundToInt

/**
 * Kartu seksi bergaya panel kayu-obsidian Growtopia untuk mengelompokkan kontrol terkait di dalam tab.
 */
@Composable
internal fun SettingsSectionCard(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    GrowtopiaFramePanel(
        modifier = modifier.fillMaxWidth(),
        containerColor = GrowtopiaPanelBg,
        bevelColor = GrowtopiaWoodDark,
        highlightColor = GrowtopiaPanelHighlight,
        borderColor = GrowtopiaOutline,
        rivetColor = GrowtopiaGoldBorder,
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GrowtopiaOutlinedPixelText(
                text = title,
                color = GrowtopiaGoldTrim,
                fontSize = 13.sp
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = RoxTextSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            content()
        }
    }
}

/**
 * Pemilih segmen bergaya Growtopia yang menampilkan seluruh opsi secara eksplisit.
 * Secara adaptif menempatkan seluruh segmen dalam 1 baris di layar lebar atau membagi menjadi
 * baris seimbang di ponsel potret sempit agar label tidak terpotong dan tetap memenuhi tinggi `>= 48dp`.
 */
@Composable
internal fun <T> GrowtopiaSegmentedSelector(
    title: String,
    options: List<T>,
    selected: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    optionEnabled: (T) -> Boolean = { true },
    accentColorOf: (T) -> Color = { GrowtopiaTealDark }
) {
    val playSfx = LocalRoxSfx.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(GrowtopiaSlotBg)
            .border(1.dp, GrowtopiaPanelHighlight)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            color = GrowtopiaBubbleWhite,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val minSegmentWidthDp = 64.dp
            val useSingleRow = options.size <= 3 || maxWidth >= minSegmentWidthDp * options.size
            val rows = if (useSingleRow) {
                listOf(options)
            } else {
                val perRow = ((maxWidth.value / 88f).toInt()).coerceIn(2, 3)
                options.chunked(perRow)
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (rowOptions in rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        for (option in rowOptions) {
                            val isSelected = option == selected
                            val itemEnabled = enabled && optionEnabled(option)
                            val label = labelOf(option)
                            GrowtopiaWoodButton(
                                onClick = {
                                    playSfx(SfxId.TOGGLE_ON)
                                    onSelect(option)
                                },
                                enabled = itemEnabled,
                                containerColor = if (isSelected) accentColorOf(option) else GrowtopiaPanelBg,
                                topHighlightColor = if (isSelected) GrowtopiaGoldBorder else GrowtopiaPanelHighlight,
                                bottomShadowColor = GrowtopiaOutline,
                                rivetColor = if (isSelected) GrowtopiaEmeraldOnline else null,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                accessibilityLabel = "$title: $label"
                            ) {
                                GrowtopiaOutlinedPixelText(
                                    text = label,
                                    color = if (isSelected) GrowtopiaGoldTrim else GrowtopiaBubbleWhite,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
        if (!enabled && !disabledReason.isNullOrBlank()) {
            Text(
                text = disabledReason,
                color = GrowtopiaGoldTrim,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Baris switch preferensi bergaya Growtopia dengan tinggi minimal `48dp` dan dukungan alasan penonaktifan.
 */
@Composable
internal fun GrowtopiaPreferenceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    disabledReason: String? = null
) {
    val playSfx = LocalRoxSfx.current
    val handleToggle: (Boolean) -> Unit = { next ->
        if (enabled) {
            onCheckedChange(next)
            playSfx(if (next) SfxId.TOGGLE_ON else SfxId.TOGGLE_OFF)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .background(GrowtopiaSlotBg)
            .border(1.dp, GrowtopiaPanelHighlight)
            .alpha(if (enabled) 1f else 0.58f)
            .clickable(enabled = enabled, role = Role.Switch) { handleToggle(!checked) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = GrowtopiaBubbleWhite,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (!enabled && !disabledReason.isNullOrBlank()) disabledReason else subtitle,
                color = if (!enabled && !disabledReason.isNullOrBlank()) GrowtopiaGoldTrim else RoxTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = handleToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = GrowtopiaBubbleWhite,
                checkedTrackColor = RoxStatusWorking
            )
        )
    }
}

/**
 * Baris slider preferensi bergaya Growtopia dengan tampilan persentase piksel.
 */
@Composable
internal fun GrowtopiaPreferenceSliderRow(
    title: String,
    subtitle: String,
    valuePercent: Int,
    enabled: Boolean,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clamped = valuePercent.coerceIn(0, 100)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(GrowtopiaSlotBg)
            .border(1.dp, GrowtopiaPanelHighlight)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = if (enabled) GrowtopiaBubbleWhite else RoxTextSecondary,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            GrowtopiaOutlinedPixelText(
                text = "$clamped%",
                color = if (enabled) GrowtopiaGoldTrim else RoxTextSecondary,
                fontSize = 12.sp
            )
        }
        Text(
            text = subtitle,
            color = RoxTextSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Slider(
            value = clamped.toFloat(),
            onValueChange = { raw -> onValueChange(raw.roundToInt()) },
            valueRange = 0f..100f,
            enabled = enabled,
            onValueChangeFinished = onValueChangeFinished,
            colors = SliderDefaults.colors(
                thumbColor = GrowtopiaGoldTrim,
                activeTrackColor = RoxStatusWorking,
                inactiveTrackColor = GrowtopiaPanelBevel,
                disabledThumbColor = RoxTextSecondary,
                disabledActiveTrackColor = GrowtopiaPanelHighlight,
                disabledInactiveTrackColor = GrowtopiaPanelBg
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
